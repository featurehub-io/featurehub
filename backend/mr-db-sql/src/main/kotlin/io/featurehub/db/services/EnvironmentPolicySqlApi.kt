package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.featurehub.db.api.EnvironmentPolicyApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentPolicy
import io.featurehub.db.model.DbEnvironmentPolicyHistory
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbEnvironmentPolicy
import io.featurehub.db.model.query.QDbEnvironmentPolicyHistory
import io.featurehub.db.model.query.QDbPortfolio
import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicyChangeType
import io.featurehub.mr.model.EnvironmentPolicyColour
import io.featurehub.mr.model.EnvironmentPolicyHistoryItem
import io.featurehub.mr.model.EnvironmentPolicyHistoryResult
import io.featurehub.mr.model.OptionalAnemicPerson
import io.featurehub.mr.model.PaginationResult
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.UpdateEnvironmentPolicy
import jakarta.inject.Inject
import jakarta.inject.Singleton
import jakarta.persistence.OptimisticLockException
import org.slf4j.LoggerFactory
import java.time.ZoneOffset
import java.util.UUID

@Singleton
class EnvironmentPolicySqlApi @Inject constructor(private val conversions: Conversions) : EnvironmentPolicyApi {
  override fun list(portfolioId: UUID, includeEnvironments: Boolean): List<EnvironmentPolicy>? {
    val portfolio = QDbPortfolio().id.eq(portfolioId).findOne() ?: return null
    // makes the portfolio's first policies, if it was made by an older server
    val productionPolicyId = EnvironmentPolicies.productionPolicy(portfolio, portfolio.whoCreated).id

    var finder = QDbEnvironmentPolicy().portfolio.id.eq(portfolioId)
    if (includeEnvironments) {
      finder = finder.environments.fetch()
    }

    return finder.findList()
      .sortedBy { it.name.lowercase() }
      .map { conversions.toEnvironmentPolicy(it, productionPolicyId, includeEnvironments) }
  }

  override fun get(portfolioId: UUID, policyId: UUID, includeEnvironments: Boolean): EnvironmentPolicy? {
    return find(portfolioId, policyId)?.let {
      conversions.toEnvironmentPolicy(it, it.portfolio.productionPolicy?.id, includeEnvironments)
    }
  }

  private fun find(portfolioId: UUID, policyId: UUID): DbEnvironmentPolicy? =
    QDbEnvironmentPolicy().id.eq(policyId).portfolio.id.eq(portfolioId).findOne()

  /**
   * Locks the portfolio, so policies are made and renamed in it one at a time: the unique index on its policies' names
   * doesn't ignore case, so it is the check here that keeps them unique whatever their case. Two policies changed or
   * removed at once also take turns, so each sees what the other left its environments with. Taken before any policy
   * (see [EnvironmentPolicies]), by removing one too: its history entry refers to the portfolio.
   */
  private fun lockPortfolio(portfolioId: UUID): DbPortfolio? =
    QDbPortfolio().id.eq(portfolioId).forUpdate().findOne()

  /** Locks the policy, so an environment being given it waits for the change, or the change for it */
  private fun findForUpdate(portfolioId: UUID, policyId: UUID): DbEnvironmentPolicy? =
    QDbEnvironmentPolicy().id.eq(policyId).portfolio.id.eq(portfolioId).forUpdate().findOne()

  private fun nameTaken(portfolioId: UUID, name: String, except: UUID?): Boolean {
    var finder = QDbEnvironmentPolicy().portfolio.id.eq(portfolioId).name.ieq(name)
    if (except != null) {
      finder = finder.id.ne(except)
    }
    return finder.exists()
  }

  @Transactional
  override fun create(portfolioId: UUID, policy: CreateEnvironmentPolicy, createdBy: Person): EnvironmentPolicy? {
    val portfolio = lockPortfolio(portfolioId)?.takeIf { it.whenArchived == null } ?: return null
    val person = conversions.byPerson(createdBy)
    val name = policy.name.trim()

    // always first, so nobody's own policy takes the place, or the name, of the original production policy
    val production = portfolio.productionPolicy ?: EnvironmentPolicies.makeFirstPolicies(portfolio, person)

    if (nameTaken(portfolioId, name, null)) {
      throw EnvironmentPolicyApi.DuplicatePolicyNameException()
    }

    val dbPolicy = DbEnvironmentPolicy(portfolio, name, firstUnusedColour(portfolioId), person).apply {
      applySettings(this, policy)
      save()
    }

    EnvironmentPolicies.recordChange(dbPolicy, DbEnvironmentPolicyHistory.ChangeType.CREATED, person)

    log.info("environment policy '{}' created in portfolio {} by {}", name, portfolioId, person?.id)

    return conversions.toEnvironmentPolicy(dbPolicy, production.id)
  }

  /** slate, the plainest, only once each of the others has been used: the Admin UI starts a new policy the same way */
  private fun firstUnusedColour(portfolioId: UUID): DbEnvironmentPolicy.Colour {
    val used = QDbEnvironmentPolicy().portfolio.id.eq(portfolioId).findList().map { it.colour }.toSet()
    return DbEnvironmentPolicy.Colour.entries.firstOrNull { it != DbEnvironmentPolicy.Colour.SLATE && it !in used }
      ?: DbEnvironmentPolicy.Colour.SLATE
  }

  /** A setting that isn't sent stays as it is: for a new policy, as [DbEnvironmentPolicy] starts it */
  private fun applySettings(dbPolicy: DbEnvironmentPolicy, policy: CreateEnvironmentPolicy) {
    policy.description?.let { dbPolicy.description = it.trim().ifEmpty { null } }
    policy.colour?.let { dbPolicy.colour = DbEnvironmentPolicy.Colour.valueOf(it.name) }
    policy.lockDefault?.let { dbPolicy.isLockDefault = it }
    policy.retireDefault?.let { dbPolicy.isRetireDefault = it }
    policy.aiChanges?.let { dbPolicy.isAiChanges = it }
    policy.deleteWarning?.let { dbPolicy.isDeleteWarning = it }
    policy.legacyProduction?.let { dbPolicy.isLegacyProduction = it }
  }

  @Transactional
  override fun update(
    portfolioId: UUID,
    policyId: UUID,
    policy: UpdateEnvironmentPolicy,
    updatedBy: Person
  ): EnvironmentPolicy {
    lockPortfolio(portfolioId) ?: throw EnvironmentPolicyApi.PolicyNotFoundException()
    val dbPolicy = findForUpdate(portfolioId, policyId) ?: throw EnvironmentPolicyApi.PolicyNotFoundException()

    if (dbPolicy.version != policy.version) {
      throw OptimisticLockingException()
    }

    if (nameTaken(portfolioId, policy.name.trim(), policyId)) {
      throw EnvironmentPolicyApi.DuplicatePolicyNameException()
    }

    val person = conversions.byPerson(updatedBy)
    val wasLegacyProduction = dbPolicy.isLegacyProduction

    dbPolicy.name = policy.name.trim()
    applySettings(dbPolicy, CreateEnvironmentPolicy().name(policy.name).description(policy.description)
      .colour(policy.colour).lockDefault(policy.lockDefault).retireDefault(policy.retireDefault)
      .aiChanges(policy.aiChanges).deleteWarning(policy.deleteWarning).legacyProduction(policy.legacyProduction))
    dbPolicy.whoUpdated = person
    dbPolicy.markAsDirty()
    dbPolicy.save()

    EnvironmentPolicies.recordChange(dbPolicy, DbEnvironmentPolicyHistory.ChangeType.UPDATED, person)

    // its environments are production ones exactly when it has legacy production on
    if (wasLegacyProduction != dbPolicy.isLegacyProduction) {
      dbPolicy.environments.filter { it.isProductionEnvironment != dbPolicy.isLegacyProduction }.forEach { env ->
        env.isProductionEnvironment = dbPolicy.isLegacyProduction
        env.whoUpdated = person
        saveEnvironment(env)
      }
    }

    return conversions.toEnvironmentPolicy(dbPolicy, dbPolicy.portfolio.productionPolicy?.id)
  }

  @Transactional
  override fun delete(portfolioId: UUID, policyId: UUID, version: Long, replacementId: UUID?, deletedBy: Person) {
    lockPortfolio(portfolioId) ?: throw EnvironmentPolicyApi.PolicyNotFoundException()
    val locked = QDbEnvironmentPolicy().id.`in`(setOfNotNull(policyId, replacementId)).portfolio.id.eq(portfolioId)
      .orderBy().id.asc().forUpdate().findList()
    val dbPolicy = locked.find { it.id == policyId } ?: throw EnvironmentPolicyApi.PolicyNotFoundException()

    if (dbPolicy.version != version) {
      throw OptimisticLockingException()
    }

    if (dbPolicy.portfolio.productionPolicy?.id == policyId) {
      throw EnvironmentPolicyApi.ProductionPolicyCantBeRemovedException()
    }

    val replacement = replacementId?.let { id ->
      locked.find { it.id == id && id != policyId } ?: throw EnvironmentPolicyApi.PolicyNotInPortfolioException()
    }

    val person = conversions.byPerson(deletedBy)

    dbPolicy.environments.toList().forEach { env ->
      env.policy = replacement
      if (replacement != null) {
        env.isProductionEnvironment = replacement.isLegacyProduction
      } else if (dbPolicy.isLegacyProduction) {
        // otherwise its policy had no say in whether it is one: an older server may have marked it one
        env.isProductionEnvironment = false
      }
      env.whoUpdated = person
      saveEnvironment(env)
    }

    EnvironmentPolicies.recordChange(dbPolicy, DbEnvironmentPolicyHistory.ChangeType.DELETED, person)

    dbPolicy.delete()

    log.info("environment policy '{}' removed from portfolio {} by {}", dbPolicy.name, portfolioId, person?.id)
  }

  /** An environment someone else has just saved, by something that doesn't lock its policies, is a conflict, not an error */
  @Throws(OptimisticLockingException::class)
  private fun saveEnvironment(env: DbEnvironment) {
    try {
      env.save()
    } catch (e: OptimisticLockException) {
      log.debug("environment {} was changed by someone else before its policy's change was saved", env.id, e)
      throw OptimisticLockingException()
    }
  }

  override fun history(portfolioId: UUID, policyId: UUID, max: Int?, page: Int?): EnvironmentPolicyHistoryResult? {
    if (!QDbPortfolio().id.eq(portfolioId).exists()) {
      return null
    }

    val pageSize = (max ?: 20).coerceIn(1, 100)
    val pageNumber = (page ?: 0).coerceAtLeast(0)
    val firstRow = pageNumber.toLong() * pageSize

    val finder = QDbEnvironmentPolicyHistory().portfolio.id.eq(portfolioId).policyId.eq(policyId)
      .orderBy().whenChanged.desc().policyVersion.desc()

    val result = EnvironmentPolicyHistoryResult()

    // a page this far on is past any history there is
    if (firstRow > Int.MAX_VALUE) {
      return result.pagination(PaginationResult().total(finder.findCount()).page(pageNumber).pageSize(pageSize))
        .items(listOf())
    }

    val found = finder.setFirstRow(firstRow.toInt()).setMaxRows(pageSize).findPagedList()

    return result
      .pagination(PaginationResult().total(found.totalCount).page(pageNumber).pageSize(pageSize))
      .items(found.list.map { h ->
        EnvironmentPolicyHistoryItem()
          .policyId(h.policyId)
          .version(h.policyVersion)
          .changeType(EnvironmentPolicyChangeType.valueOf(h.changeType.name))
          .name(h.name)
          .description(h.description)
          .colour(EnvironmentPolicyColour.valueOf(h.colour.name))
          .lockDefault(h.isLockDefault)
          .retireDefault(h.isRetireDefault)
          .aiChanges(h.isAiChanges)
          .deleteWarning(h.isDeleteWarning)
          .legacyProduction(h.isLegacyProduction)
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
    private val log = LoggerFactory.getLogger(EnvironmentPolicySqlApi::class.java)
  }
}
