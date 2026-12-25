package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.EnvironmentLabelApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentLabel
import io.featurehub.db.model.DbEnvironmentLabelHistory
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbEnvironmentLabel
import io.featurehub.db.model.query.QDbPortfolio
import java.util.UUID

/**
 * Giving environments their labels, and keeping an environment's production flag in step with them: it is set exactly
 * when one of its labels is shown as production in the API. Callers save what they change, in their own transaction.
 *
 * The two can disagree for a while: an older server sets the flag and not the label during a rolling upgrade, and the
 * backfill ([EnvironmentLabelBackfill]) can leave a portfolio for a later start. So the flag is only worked out again
 * when what it comes from is changed: the environment's labels, its `production` field, or whether a label it has is
 * shown as production. Any other change leaves it as it is.
 *
 * Whatever changes labels, or which of them environments have, locks what it needs in this order: the portfolio, its
 * labels in order of id, then the environments (which saving them does). Saving an environment needs no portfolio lock.
 */
object EnvironmentLabels {
  const val PRODUCTION_LABEL_NAME = "production"

  /**
   * The portfolio's production label. A portfolio that has none gets one: a label already named "production" if it has
   * one, which is then shown as production, or a new label that starts new values locked and not retired, as boolean
   * values always have in a production environment.
   *
   * A label made here is committed at once, in a transaction of its own, so the environment saved next (in its own
   * transaction) can refer to it. A label named "production" that becomes shown as production makes the environments
   * that already have it production ones, saved here too. [except], the caller's, has only its flag stored here, with no
   * new version: the caller saves it next, and if that is refused it still agrees with its label.
   *
   * The portfolio is locked first, then the label, as in [EnvironmentLabelSqlApi], so two of these can't both make one.
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  fun productionLabel(portfolio: DbPortfolio, who: DbPerson?, except: UUID? = null): DbEnvironmentLabel {
    portfolio.productionLabel?.let { return it }

    // the one locked is saved, not the caller's, which someone else may have saved since it was read
    val locked = QDbPortfolio().id.eq(portfolio.id).forUpdate().findOne() ?: portfolio
    // another may have made it while this waited
    locked.productionLabel?.let {
      portfolio.refresh()
      return it
    }

    val existing = QDbEnvironmentLabel().portfolio.id.eq(portfolio.id).name.ieq(PRODUCTION_LABEL_NAME).forUpdate()
      .findOne()

    val label = if (existing != null) {
      if (!existing.isLegacyProduction) {
        existing.isLegacyProduction = true
        existing.whoUpdated = who
        existing.save()
        recordChange(existing, DbEnvironmentLabelHistory.ChangeType.UPDATED, who)

        existing.environments.filter { it.id != except }.forEach { env ->
          if (refreshProduction(env, existing)) {
            env.whoUpdated = who
            env.save()
          }
        }
        if (except != null) {
          QDbEnvironment().id.eq(except).labels.id.eq(existing.id).findIds<UUID>().forEach { id ->
            QDbEnvironment().id.eq(id).asUpdate().set(QDbEnvironment.Alias.productionEnvironment, true).update()
          }
        }
      }
      existing
    } else {
      DbEnvironmentLabel(locked, PRODUCTION_LABEL_NAME, who).apply {
        lockDefault = true
        retireDefault = false
        isLegacyProduction = true
        description = "New features start locked here. Environments with this label are shown as production environments."
        save()
        recordChange(this, DbEnvironmentLabelHistory.ChangeType.CREATED, who)
      }
    }

    locked.productionLabel = label
    locked.save()
    // the caller's says so too, and isn't left with changes or an older version
    portfolio.refresh()

    return label
  }

  fun recordChange(label: DbEnvironmentLabel, changeType: DbEnvironmentLabelHistory.ChangeType, who: DbPerson?) {
    DbEnvironmentLabelHistory(label, changeType, who).save()
  }

  /**
   * The environment gets exactly these labels, which must all be its portfolio's.
   */
  @Throws(EnvironmentLabelApi.LabelNotInPortfolioException::class)
  fun setLabels(environment: DbEnvironment, portfolio: DbPortfolio, labelIds: Collection<UUID>) {
    val wanted = labelIds.toSet()
    val labels = if (wanted.isEmpty()) listOf() else QDbEnvironmentLabel().id.`in`(wanted).portfolio.id.eq(portfolio.id).findList()

    if (labels.size != wanted.size) {
      throw EnvironmentLabelApi.LabelNotInPortfolioException()
    }

    environment.labels.removeIf { it.id !in wanted }
    val has = environment.labels.map { it.id }.toSet()
    labels.filter { it.id !in has }.forEach { environment.labels.add(it) }

    environment.isProductionEnvironment = environment.labels.any { it.isLegacyProduction }
  }

  /**
   * true gives the environment the portfolio's production label (making it if the portfolio has none), unless it
   * already has a label shown as production: then it already is one, and keeps the labels it has (a client sends back
   * the production it read, with any other change). false says it is not one: [lockLabels] takes off every label shown
   * as production, once they are locked, so a label made information only meanwhile stays on it.
   */
  fun setProduction(environment: DbEnvironment, portfolio: DbPortfolio, production: Boolean, who: DbPerson?) {
    if (production && environment.labels.any { it.isLegacyProduction }) {
      environment.isProductionEnvironment = true
    } else if (production) {
      val label = productionLabel(portfolio, who, environment.id)
      if (environment.labels.none { it.id == label.id }) {
        environment.labels.add(label)
      }
      // it has the production label, which is shown as production (the one it may already have was read before
      // productionLabel made it so)
      environment.isProductionEnvironment = true
    } else {
      // which labels are shown as production is only known once they are locked
      environment.isProductionEnvironment = false
    }
  }

  /** What a change to an environment says about its labels */
  enum class Change {
    /** nothing: its labels and production flag stay as they are */
    NONE,

    /** that it is a production one: one of the labels it keeps must be shown as production */
    PRODUCTION,

    /** that it is not a production one: every label shown as production is taken off it */
    NOT_PRODUCTION,

    /** which labels it has */
    LABELS
  }

  /**
   * Called in the transaction that saves the environment, once its labels are set: locks them, and any it has now that
   * it is losing, in order of id, so it takes turns with a change to one of them: a label being made shown as
   * production, or not, or being removed, either waits for the save, and finds the environment as it left it, or the
   * save waits for the label.
   *
   * Where [change] says what labels the environment has, its production flag is then set from them as they now are.
   * Otherwise it stays as it is: if a label it has was changed since the environment was read and that changed its flag,
   * the environment has a new version, and the save is refused as a conflict.
   *
   * @throws EnvironmentLabelApi.LabelNotInPortfolioException a label it was to be given has been removed
   * @throws OptimisticLockingException it is to be a production one, and the label that made it one is no longer shown
   * as production. That leaves its version as it was when its stored flag (as an older server can leave it) already
   * said it is not one, so the save alone can't see it: the client reads it again.
   */
  @Throws(EnvironmentLabelApi.LabelNotInPortfolioException::class, OptimisticLockingException::class)
  fun lockLabels(environment: DbEnvironment, change: Change) {
    val wanted = environment.labels.map { it.id }.toSet()
    val has = environment.id?.let { QDbEnvironmentLabel().environments.id.eq(it).findIds<UUID>().toSet() } ?: setOf()
    val ids = wanted + has
    val locked = if (ids.isEmpty()) listOf() else
      QDbEnvironmentLabel().id.`in`(ids).orderBy().id.asc().forUpdate().findList()
    val lockedIds = locked.map { it.id }.toSet()

    // one removed since the environment was read is no longer its label, and isn't in what the change answers with
    environment.labels.removeIf { it.id !in lockedIds }

    if (change == Change.NONE) return

    if (change == Change.NOT_PRODUCTION) {
      // decided from the labels as they now are: one may have been made shown as production since it was read, or no
      // longer shown as production, without changing its version, as it was a production one either way
      val nowProduction = locked.filter { it.isLegacyProduction }.map { it.id }.toSet()
      environment.labels.removeIf { it.id in nowProduction }
    }

    val keeps = environment.labels.map { it.id }.toSet()
    val given = locked.filter { it.id in keeps }
    if (change == Change.LABELS && given.size != wanted.size) {
      throw EnvironmentLabelApi.LabelNotInPortfolioException()
    }

    if (change == Change.PRODUCTION && given.none { it.isLegacyProduction }) {
      throw OptimisticLockingException()
    }

    environment.isProductionEnvironment = given.any { it.isLegacyProduction }

    // they were read before they were locked, and how the values of a new environment start comes from them
    given.forEach { now -> environment.labels.find { it.id == now.id && it.version != now.version }?.refresh() }
  }

  /**
   * Called in the transaction that makes a new environment's values, once the environment is saved: locks its labels,
   * in order of id as [lockLabels] does, and gives the environment them as they are now, so the values start as they
   * say. A change to one of them committed since the environment was saved is seen here, as is a label it has been
   * given or has lost since (even while this waited for its lock), and one made now waits for the values.
   */
  fun lockForNewValues(environment: DbEnvironment) {
    val id = environment.id ?: return
    val ids = QDbEnvironmentLabel().environments.id.eq(id).findIds<UUID>()
    val lockedAll = if (ids.isEmpty()) listOf() else
      QDbEnvironmentLabel().id.`in`(ids).orderBy().id.asc().forUpdate().findList()
    // a label can be taken off it after the ids are read and before it is locked: the change that takes it off holds
    // its lock, so once it is locked, which it still has can be read again. One given to it after the ids were read
    // isn't locked, so is left out: its values start as if it had been given once they were made
    val stillHas = if (lockedAll.isEmpty()) setOf() else
      QDbEnvironmentLabel().environments.id.eq(id).findIds<UUID>().toSet()
    val locked = lockedAll.filter { it.id in stillHas }
    val lockedIds = locked.map { it.id }.toSet()

    // only to make its values: the environment isn't saved again here
    environment.labels.removeIf { it.id !in lockedIds }
    val has = environment.labels.map { it.id }.toSet()
    locked.filter { it.id !in has }.forEach { environment.labels.add(it) }
    locked.forEach { now -> environment.labels.find { it.id == now.id && it.version != now.version }?.refresh() }
  }

  /**
   * Whether [label], which the environment has, is shown as production has changed: an environment is a production one
   * once it is, and is no longer one once it isn't, or is taken off it, unless another of its labels is. It never makes
   * an environment that wasn't a production one into one by no longer being shown as production.
   *
   * @return whether the environment's production flag changed
   */
  fun refreshProduction(environment: DbEnvironment, label: DbEnvironmentLabel, removed: Boolean = false): Boolean {
    val production = if (!removed && label.isLegacyProduction) true else
      environment.isProductionEnvironment && environment.labels.any { it.id != label.id && it.isLegacyProduction }

    if (production != environment.isProductionEnvironment) {
      environment.isProductionEnvironment = production
      return true
    }

    return false
  }
}
