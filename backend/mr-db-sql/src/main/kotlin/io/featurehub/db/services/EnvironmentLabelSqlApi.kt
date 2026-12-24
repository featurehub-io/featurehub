package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.featurehub.db.api.EnvironmentLabelApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentLabel
import io.featurehub.db.model.DbEnvironmentLabelHistory
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbEnvironmentLabel
import io.featurehub.db.model.query.QDbEnvironmentLabelHistory
import io.featurehub.db.model.query.QDbPortfolio
import io.featurehub.mr.model.CreateEnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabel
import io.featurehub.mr.model.EnvironmentLabelChangeType
import io.featurehub.mr.model.EnvironmentLabelHistoryItem
import io.featurehub.mr.model.EnvironmentLabelHistoryResult
import io.featurehub.mr.model.EnvironmentLabelMcpWrites
import io.featurehub.mr.model.OptionalAnemicPerson
import io.featurehub.mr.model.PaginationResult
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.UpdateEnvironmentLabel
import jakarta.inject.Inject
import jakarta.inject.Singleton
import jakarta.persistence.OptimisticLockException
import org.slf4j.LoggerFactory
import java.time.ZoneOffset
import java.util.UUID

@Singleton
class EnvironmentLabelSqlApi @Inject constructor(private val conversions: Conversions) : EnvironmentLabelApi {
  override fun list(portfolioId: UUID, includeEnvironments: Boolean): List<EnvironmentLabel>? {
    val portfolio = QDbPortfolio().id.eq(portfolioId).findOne() ?: return null
    val productionLabelId = portfolio.productionLabel?.id

    var finder = QDbEnvironmentLabel().portfolio.id.eq(portfolioId)
    if (includeEnvironments) {
      finder = finder.environments.fetch()
    }

    return finder.findList()
      .sortedBy { it.name.lowercase() }
      .map { conversions.toEnvironmentLabel(it, productionLabelId, includeEnvironments) }
  }

  override fun get(portfolioId: UUID, labelId: UUID, includeEnvironments: Boolean): EnvironmentLabel? {
    return find(portfolioId, labelId)?.let {
      conversions.toEnvironmentLabel(it, it.portfolio.productionLabel?.id, includeEnvironments)
    }
  }

  private fun find(portfolioId: UUID, labelId: UUID): DbEnvironmentLabel? =
    QDbEnvironmentLabel().id.eq(labelId).portfolio.id.eq(portfolioId).findOne()

  /**
   * Locks the portfolio, so labels are made and renamed in it one at a time: the unique index on its labels' names
   * doesn't ignore case, so it is the check here that keeps them unique whatever their case. Two labels changed or
   * removed at once also take turns, so each sees what the other left its environments with. Taken before any label
   * (see [EnvironmentLabels]), by removing one too: its history entry refers to the portfolio.
   */
  private fun lockPortfolio(portfolioId: UUID): DbPortfolio? =
    QDbPortfolio().id.eq(portfolioId).forUpdate().findOne()

  /** Locks the label, so an environment being given it waits for the change, or the change for it */
  private fun findForUpdate(portfolioId: UUID, labelId: UUID): DbEnvironmentLabel? =
    QDbEnvironmentLabel().id.eq(labelId).portfolio.id.eq(portfolioId).forUpdate().findOne()

  private fun nameTaken(portfolioId: UUID, name: String, except: UUID?): Boolean {
    var finder = QDbEnvironmentLabel().portfolio.id.eq(portfolioId).name.ieq(name)
    if (except != null) {
      finder = finder.id.ne(except)
    }
    return finder.exists()
  }

  @Transactional
  override fun create(portfolioId: UUID, label: CreateEnvironmentLabel, createdBy: Person): EnvironmentLabel? {
    val portfolio = lockPortfolio(portfolioId)?.takeIf { it.whenArchived == null } ?: return null
    val person = conversions.byPerson(createdBy)
    val name = label.name.trim()

    if (nameTaken(portfolioId, name, null)) {
      throw EnvironmentLabelApi.DuplicateLabelNameException()
    }

    val dbLabel = DbEnvironmentLabel(portfolio, name, person).apply {
      applySettings(this, label.name, label.description, label.lockDefault, label.retireDefault, label.shownAsProduction, label.mcpWrites)
      save()
    }

    EnvironmentLabels.recordChange(dbLabel, DbEnvironmentLabelHistory.ChangeType.CREATED, person)

    log.info("environment label '{}' created in portfolio {} by {}", name, portfolioId, person?.id)

    return conversions.toEnvironmentLabel(dbLabel, portfolio.productionLabel?.id)
  }

  private fun applySettings(
    dbLabel: DbEnvironmentLabel, name: String, description: String?, lockDefault: Boolean?, retireDefault: Boolean?,
    shownAsProduction: Boolean?, mcpWrites: EnvironmentLabelMcpWrites?
  ) {
    dbLabel.name = name.trim()
    dbLabel.description = description?.trim()?.ifEmpty { null }
    dbLabel.lockDefault = lockDefault
    dbLabel.retireDefault = retireDefault
    dbLabel.isLegacyProduction = shownAsProduction == true
    dbLabel.mcpWrites = mcpWrites?.let { DbEnvironmentLabel.McpWrites.valueOf(it.name) }
  }

  @Transactional
  override fun update(
    portfolioId: UUID,
    labelId: UUID,
    label: UpdateEnvironmentLabel,
    updatedBy: Person
  ): EnvironmentLabel {
    lockPortfolio(portfolioId) ?: throw EnvironmentLabelApi.LabelNotFoundException()
    val dbLabel = findForUpdate(portfolioId, labelId) ?: throw EnvironmentLabelApi.LabelNotFoundException()

    if (dbLabel.version != label.version) {
      throw OptimisticLockingException()
    }

    if (nameTaken(portfolioId, label.name.trim(), labelId)) {
      throw EnvironmentLabelApi.DuplicateLabelNameException()
    }

    // an environment created or set as a production one gets this label: it must stay one that makes it so
    if (dbLabel.portfolio.productionLabel?.id == labelId && label.shownAsProduction != true) {
      throw EnvironmentLabelApi.ProductionLabelMustBeShownAsProductionException()
    }

    val person = conversions.byPerson(updatedBy)
    val shownAsProductionChanged = dbLabel.isLegacyProduction != (label.shownAsProduction == true)

    applySettings(dbLabel, label.name, label.description, label.lockDefault, label.retireDefault, label.shownAsProduction, label.mcpWrites)
    dbLabel.whoUpdated = person
    dbLabel.markAsDirty()
    dbLabel.save()

    EnvironmentLabels.recordChange(dbLabel, DbEnvironmentLabelHistory.ChangeType.UPDATED, person)

    // its environments are production ones exactly when one of their labels is shown as production
    if (shownAsProductionChanged) {
      dbLabel.environments.forEach { env ->
        if (EnvironmentLabels.refreshProduction(env, dbLabel)) {
          env.whoUpdated = person
          saveEnvironment(env)
        }
      }
    }

    return conversions.toEnvironmentLabel(dbLabel, dbLabel.portfolio.productionLabel?.id)
  }

  @Transactional
  override fun delete(portfolioId: UUID, labelId: UUID, version: Long, deletedBy: Person) {
    lockPortfolio(portfolioId) ?: throw EnvironmentLabelApi.LabelNotFoundException()
    val dbLabel = findForUpdate(portfolioId, labelId) ?: throw EnvironmentLabelApi.LabelNotFoundException()

    if (dbLabel.version != version) {
      throw OptimisticLockingException()
    }

    if (dbLabel.portfolio.productionLabel?.id == labelId) {
      throw EnvironmentLabelApi.ProductionLabelCantBeRemovedException()
    }

    val person = conversions.byPerson(deletedBy)

    dbLabel.environments.toList().forEach { env ->
      env.labels.removeIf { it.id == labelId }
      // a label that is there for information only has no say in whether its environments are production ones
      if (dbLabel.isLegacyProduction && EnvironmentLabels.refreshProduction(env, dbLabel, removed = true)) {
        env.whoUpdated = person
      }
      // this only makes a new version if the production flag changed: otherwise it just takes off the label, and an edit
      // by someone who read the environment before isn't a conflict. A save that changes its labels waits for this one's
      // lock on the label (see [EnvironmentLabels.lockLabels]), so the two can't leave the flag wrong
      saveEnvironment(env)
    }

    EnvironmentLabels.recordChange(dbLabel, DbEnvironmentLabelHistory.ChangeType.DELETED, person)

    dbLabel.delete()

    log.info("environment label '{}' removed from portfolio {} by {}", dbLabel.name, portfolioId, person?.id)
  }

  /** An environment someone else has just saved, by something that doesn't lock its labels, is a conflict, not an error */
  @Throws(OptimisticLockingException::class)
  private fun saveEnvironment(env: DbEnvironment) {
    try {
      env.save()
    } catch (e: OptimisticLockException) {
      log.debug("environment {} was changed by someone else before its label's change was saved", env.id, e)
      throw OptimisticLockingException()
    }
  }

  override fun history(portfolioId: UUID, labelId: UUID, max: Int?, page: Int?): EnvironmentLabelHistoryResult? {
    if (!QDbPortfolio().id.eq(portfolioId).exists()) {
      return null
    }

    val pageSize = (max ?: 20).coerceIn(1, 100)
    val pageNumber = (page ?: 0).coerceAtLeast(0)
    val firstRow = pageNumber.toLong() * pageSize

    val finder = QDbEnvironmentLabelHistory().portfolio.id.eq(portfolioId).labelId.eq(labelId)
      .orderBy().whenChanged.desc().labelVersion.desc()

    val result = EnvironmentLabelHistoryResult()

    // a page this far on is past any history there is
    if (firstRow > Int.MAX_VALUE) {
      return result.pagination(PaginationResult().total(finder.findCount()).page(pageNumber).pageSize(pageSize))
        .items(listOf())
    }

    val found = finder.setFirstRow(firstRow.toInt()).setMaxRows(pageSize).findPagedList()

    return result
      .pagination(PaginationResult().total(found.totalCount).page(pageNumber).pageSize(pageSize))
      .items(found.list.map { h ->
        EnvironmentLabelHistoryItem()
          .labelId(h.labelId)
          .version(h.labelVersion)
          .changeType(EnvironmentLabelChangeType.valueOf(h.changeType.name))
          .name(h.name)
          .description(h.description)
          .lockDefault(h.lockDefault)
          .retireDefault(h.retireDefault)
          .shownAsProduction(h.isLegacyProduction)
          .mcpWrites(h.mcpWrites?.let { EnvironmentLabelMcpWrites.valueOf(it.name) })
          .whenChanged(h.whenChanged.atOffset(ZoneOffset.UTC))
          .whoChanged(anemic(h.whoChanged))
      })
  }

  private fun anemic(p: DbPerson?): OptionalAnemicPerson? = p?.let {
    OptionalAnemicPerson()
      .id(it.id)
      .name(if (it.name.isNullOrEmpty()) "No name" else it.name)
      .email(it.email)
      .type(PersonType.PERSON)
  }

  companion object {
    private val log = LoggerFactory.getLogger(EnvironmentLabelSqlApi::class.java)
  }
}
