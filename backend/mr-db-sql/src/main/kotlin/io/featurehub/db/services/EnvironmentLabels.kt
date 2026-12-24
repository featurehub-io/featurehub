package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.EnvironmentLabelApi
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentLabel
import io.featurehub.db.model.DbEnvironmentLabelHistory
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbEnvironmentLabel
import io.featurehub.db.model.query.QDbPortfolio
import java.util.UUID

/**
 * Giving environments their labels, and keeping an environment's production flag in step with them: it is set exactly
 * when one of its labels is shown as production in the API. Callers save what they change, in their own transaction.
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
   * that already have it production ones, saved here too, all but [except] (the caller's, which the caller saves).
   *
   * The portfolio is locked first, then the label, as in [EnvironmentLabelSqlApi], so two of these can't both make one.
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  fun productionLabel(portfolio: DbPortfolio, who: DbPerson?, except: UUID? = null): DbEnvironmentLabel {
    portfolio.productionLabel?.let { return it }

    // another may have made it while this waited
    QDbPortfolio().id.eq(portfolio.id).forUpdate().findOne()?.productionLabel?.let { return it }

    val existing = QDbEnvironmentLabel().portfolio.id.eq(portfolio.id).name.ieq(PRODUCTION_LABEL_NAME).forUpdate()
      .findOne()

    val label = if (existing != null) {
      if (!existing.isLegacyProduction) {
        existing.isLegacyProduction = true
        existing.whoUpdated = who
        existing.save()
        recordChange(existing, DbEnvironmentLabelHistory.ChangeType.UPDATED, who)

        existing.environments.filter { it.id != except }.forEach { env ->
          if (refreshProduction(env)) {
            env.whoUpdated = who
            env.save()
          }
        }
      }
      existing
    } else {
      DbEnvironmentLabel(portfolio, PRODUCTION_LABEL_NAME, who).apply {
        lockDefault = true
        retireDefault = false
        isLegacyProduction = true
        description = "New features start locked here. Environments with this label are shown as production environments."
        save()
        recordChange(this, DbEnvironmentLabelHistory.ChangeType.CREATED, who)
      }
    }

    portfolio.productionLabel = label
    portfolio.save()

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

    refreshProduction(environment)
  }

  /**
   * true gives the environment the portfolio's production label (making it if the portfolio has none), false takes off
   * every label shown as production.
   */
  fun setProduction(environment: DbEnvironment, portfolio: DbPortfolio, production: Boolean, who: DbPerson?) {
    if (production) {
      val label = productionLabel(portfolio, who, environment.id)
      if (environment.labels.none { it.id == label.id }) {
        environment.labels.add(label)
      }
      // it has the production label, which is shown as production (the one it may already have was read before
      // productionLabel made it so)
      environment.isProductionEnvironment = true
    } else {
      environment.labels.removeIf { it.isLegacyProduction }
      refreshProduction(environment)
    }
  }

  /**
   * Called in the transaction that saves the environment, once its labels are set: locks them, in order of id (and
   * after the portfolio, by anything that locks that too), so saves can't deadlock, and sets its production flag from
   * them as they are now. A label being made shown as production, or not, at the same time then either waits for the
   * save, and finds the environment has it, or the save waits for the label, and sees what it now is.
   */
  fun lockLabels(environment: DbEnvironment) {
    val ids = environment.labels.map { it.id }
    val locked = if (ids.isEmpty()) listOf() else
      QDbEnvironmentLabel().id.`in`(ids).orderBy().id.asc().forUpdate().findList()

    environment.isProductionEnvironment = locked.any { it.isLegacyProduction }
  }

  /** @return whether the environment's production flag changed */
  fun refreshProduction(environment: DbEnvironment): Boolean {
    val production = environment.labels.any { it.isLegacyProduction }

    if (production != environment.isProductionEnvironment) {
      environment.isProductionEnvironment = production
      return true
    }

    return false
  }
}
