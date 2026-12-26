package io.featurehub.db.services

import io.ebean.DB
import io.ebean.annotation.Platform
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.ebean.typequery.QueryBean
import io.featurehub.db.api.FeatureGroupApi
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.MultiFeatureValueUpdate
import io.featurehub.db.api.NotificationApi
import io.featurehub.db.api.RolloutStrategyUpdate
import io.featurehub.db.api.SingleFeatureValueUpdate
import io.featurehub.db.api.SingleNullableFeatureValueUpdate
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.services.strategies.RegexSafety
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.NotificationSeverity
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * The after-migration job `disable-unsafe-regex-strategies`. Saving a rule whose regular expression could take a very
 * long time to check (see [io.featurehub.db.services.strategies.RegexSafety]) is refused, but rules saved before that
 * check keep their pattern, and every SDK, and Edge for server-evaluated keys, runs it for each user. This disables
 * every strategy that has such a rule, wherever it is: on a feature value, an application or portfolio strategy, or a
 * feature group. Edge leaves a disabled strategy out, so SDKs stop running the pattern, and the values that used it are
 * served as if it weren't there.
 *
 * Each strategy disabled is published to Edge and recorded in the feature value's history, in the name of a superuser
 * of its organisation, and a notice is sent to the person who last changed it (a feature group doesn't record who
 * made or changed it, so nobody, for one), if they are still in one of its portfolio's groups, the admins of its portfolio
 * and the superusers. Once someone fixes the rule they can turn the strategy on again: a pattern saved before the check
 * is kept only while its strategy stays disabled.
 *
 * Each strategy is done in a transaction of its own, so one that can't be done is logged and left as it was, and the
 * others, and the after-migration jobs after this one, still run. On every later start (see
 * [io.featurehub.db.utils.ComplexUpdateMigrations]) it runs again, for those left out, and those a server from before
 * the check turned on again during a rolling upgrade; only strategies with a regular expression are read. One already
 * disabled is skipped, and nobody is told of the same strategy twice. An archived organisation is left as it is, as are
 * archived strategies, feature groups, features and environments, none of which Edge serves.
 */
open class UnsafeRegexStrategies @Inject constructor(
  private val conversions: Conversions,
  private val internalFeatureApi: InternalFeatureApi,
  private val internalPersonApi: InternalPersonApi,
  private val featureGroupApi: FeatureGroupApi,
  private val notificationApi: NotificationApi,
  private val cacheSource: CacheSource,
  private val featureMessagePublisher: FeatureMessagingPublisher,
) {
  private val log: Logger = LoggerFactory.getLogger(UnsafeRegexStrategies::class.java)

  /** what holds a strategy, as a notice about it names it */
  enum class Kind { FEATURE_VALUE, APPLICATION_STRATEGY, PORTFOLIO_STRATEGY, FEATURE_GROUP }

  /**
   * @return how many strategies were disabled
   */
  fun disableAll(): Int {
    if (!conversions.hasOrganisation()) return 0

    var disabled = 0
    var failed = 0

    QDbOrganization().whenArchived.isNull.findIds<UUID>().forEach { orgId ->
      val work = try {
        inOrganisation(orgId) { findWork(orgId) }
      } catch (e: Exception) {
        log.error("could not look for strategies with a regular expression too slow to check in organisation {}", orgId, e)
        failed++
        listOf()
      }

      work.forEach { (what, disable) ->
        // one that can't be done mustn't stop the rest, nor the after-migration jobs after this one
        try {
          disabled += inOrganisation(orgId, disable)
        } catch (e: Exception) {
          log.error("could not disable the strategies of {} with a regular expression too slow to check: left as it was",
            what, e)
          failed++
        }
      }
    }

    log.info("disabled {} strategies with a regular expression too slow to check", disabled)
    if (failed > 0) {
      log.error("{} could not have their strategies with a regular expression too slow to check disabled (see above); " +
        "they will be tried again on the next start", failed)
    }
    return disabled
  }

  /** what has strategies to disable in the organisation, and how to disable them */
  private fun findWork(orgId: UUID): List<Pair<String, () -> Int>> {
    // looked up in the organisation, like everything else here, as what it reads can record its organisation; and only
    // once there is something to disable, as there mostly isn't when this runs again on a later start
    val blame by lazy(LazyThreadSafetyMode.NONE) {
      try {
        internalPersonApi.findSuperUserToBlame(orgId)
      } catch (e: Exception) {
        log.warn("could not find a superuser of organisation {} to record the strategies disabled as changed by", orgId, e)
        null
      }
    }

    return featureValues(orgId).map { id -> "feature value $id" to { disableFeatureValue(orgId, id, blame) } } +
      applicationStrategies(orgId).map { id -> "application strategy $id" to { disableApplicationStrategy(orgId, id, blame) } } +
      portfolioStrategies(orgId).map { id -> "portfolio strategy $id" to { disablePortfolioStrategy(orgId, id, blame) } } +
      featureGroups(orgId).map { id -> "feature group $id" to { disableFeatureGroup(orgId, id, blame) } }
  }

  /**
   * Runs [work], for organisation [orgId], in that organisation: where what is read and saved records its organisation,
   * it is set for them here.
   */
  protected open fun <T> inOrganisation(orgId: UUID, work: () -> T): T = work()

  private fun unsafe(attributes: List<RolloutStrategyAttribute>?): List<RolloutStrategyAttribute> =
    (attributes ?: listOf()).filter { RolloutStrategyValidationUtils.slowRegex(it) }

  private fun needsDisabling(disabled: Boolean?, attributes: List<RolloutStrategyAttribute>?) =
    disabled != true && unsafe(attributes).isNotEmpty()

  /** the ids of those [query] finds that need disabling, read one at a time: an organisation can have a great many */
  private fun <T : Any> idsOf(query: QueryBean<T, *>, id: (T) -> UUID, needed: (T) -> Boolean): List<UUID> {
    val ids = mutableListOf<UUID>()
    query.findEach { if (needed(it)) ids.add(id(it)) }
    return ids
  }

  /**
   * SQL for whether the JSON in [property] names the regular expression conditional. This runs on every start, and most
   * strategies have no such rule, so the database leaves them out before any is read. It also finds the word in a name
   * or value, which does no harm: what is found is read and checked. On Oracle and H2 the JSON is a CLOB, which `like`
   * takes, as it takes MySQL's and MariaDB's JSON; PostgreSQL's has to be made text first.
   */
  private fun namesRegex(property: String): String {
    val text = if (DB.getDefault().platform().base() == Platform.POSTGRES) "cast($property as text)" else property
    return "$text like '%${RolloutStrategyAttributeConditional.REGEX.name}%'"
  }

  private fun featureValues(orgId: UUID): List<UUID> = idsOf(
    QDbFeatureValue().select(QDbFeatureValue.Alias.id, QDbFeatureValue.Alias.rolloutStrategies)
      .raw(namesRegex("rolloutStrategies"))
      .environment.whenArchived.isNull
      .feature.whenArchived.isNull
      .environment.parentApplication.portfolio.organization.id.eq(orgId),
    { it.id }) { fv -> fv.rolloutStrategies.any { needsDisabling(it.disabled, it.attributes) } }

  private fun applicationStrategies(orgId: UUID): List<UUID> = idsOf(
    QDbApplicationRolloutStrategy().whenArchived.isNull
      .raw(namesRegex("strategy"))
      .application.portfolio.organization.id.eq(orgId),
    { it.id }) { needsDisabling(it.strategy.disabled, it.strategy.attributes) }

  private fun portfolioStrategies(orgId: UUID): List<UUID> = idsOf(
    QDbPortfolioRolloutStrategy().whenArchived.isNull
      .raw(namesRegex("strategy"))
      .portfolio.organization.id.eq(orgId),
    { it.id }) { needsDisabling(it.strategy.disabled, it.strategy.attributes) }

  private fun featureGroups(orgId: UUID): List<UUID> = idsOf(
    QDbFeatureGroup().whenArchived.isNull
      .raw(namesRegex("strategies"))
      .environment.whenArchived.isNull
      .environment.parentApplication.portfolio.organization.id.eq(orgId),
    { it.id }) { fg -> (fg.strategies ?: listOf()).any { needsDisabling(it.disabled, it.attributes) } }

  @Transactional(type = TxType.REQUIRES_NEW)
  open fun disableFeatureValue(orgId: UUID, id: UUID, blame: DbPerson?): Int {
    val fv = QDbFeatureValue().id.eq(id).forUpdate().findOne() ?: return 0
    val disabling = fv.rolloutStrategies.filter { needsDisabling(it.disabled, it.attributes) }
    if (disabling.isEmpty()) return 0

    // a strategy saved long ago can have no id: the notices, and the feature's webhooks, tell strategies apart by theirs
    fv.rolloutStrategies.filter { it.id.isNullOrEmpty() }.forEach { strategy ->
      strategy.id = generateSequence { Conversions.strategyCodeGenerator() }
        .first { id -> fv.rolloutStrategies.none { it.id == id } }
    }

    val lastChanged = fv.whoUpdated
    val prior = internalFeatureApi.collectFeatureValueStrategies(fv).map { copy(it) }
    val before = disabling.map { copy(it) }

    disabling.forEach { it.disabled = true }
    fv.rolloutStrategies = fv.rolloutStrategies.toMutableList()
    fv.whoUpdated = blame ?: lastChanged
    internalFeatureApi.saveFeatureValue(fv, true)
    cacheSource.publishFeatureChange(fv)

    publishStrategyChanges(fv, before.zip(disabling.map { copy(it) }), prior, orgId)

    val feature = fv.feature
    val application = feature.parentApplication
    val portfolio = application.portfolio
    disabling.forEach { strategy ->
      notify(
        orgId, portfolio.id, lastChanged?.id, Kind.FEATURE_VALUE, fv.id, strategy.id!!, strategy.name,
        unsafe(strategy.attributes), mapOf(
          "portfolioName" to portfolio.name,
          "applicationId" to application.id.toString(),
          "applicationName" to application.name,
          "environmentId" to fv.environment.id.toString(),
          "environmentName" to fv.environment.name,
          "featureId" to feature.id.toString(),
          "featureKey" to feature.key,
        )
      )
    }

    return disabling.size
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  open fun disableApplicationStrategy(orgId: UUID, id: UUID, blame: DbPerson?): Int {
    val strategy = QDbApplicationRolloutStrategy().id.eq(id).whenArchived.isNull.forUpdate().findOne() ?: return 0
    if (!needsDisabling(strategy.strategy.disabled, strategy.strategy.attributes)) return 0

    val lastChanged = strategy.whoChanged
    val person = blame ?: lastChanged ?: strategy.application.whoCreated
    val original = InternalFeatureApi.toRolloutStrategy(strategy)
    val attached = strategy.sharedRolloutStrategies ?: listOf()
    val prior = attached.associate { it.featureValue.id to internalFeatureApi.collectFeatureValueStrategies(it.featureValue.id) }

    strategy.strategy.disabled = true
    strategy.whoChanged = person
    strategy.markAsDirty()
    strategy.save()

    attached.forEach { internalFeatureApi.updatedApplicationStrategy(it, original, person, prior[it.featureValue.id] ?: listOf()) }

    val application = strategy.application
    notify(
      orgId, application.portfolio.id, lastChanged?.id, Kind.APPLICATION_STRATEGY, strategy.id,
      strategy.shortUniqueCode, strategy.name, unsafe(strategy.strategy.attributes), mapOf(
        "portfolioName" to application.portfolio.name,
        "applicationId" to application.id.toString(),
        "applicationName" to application.name,
      )
    )

    return 1
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  open fun disablePortfolioStrategy(orgId: UUID, id: UUID, blame: DbPerson?): Int {
    val strategy = QDbPortfolioRolloutStrategy().id.eq(id).whenArchived.isNull.forUpdate().findOne() ?: return 0
    if (!needsDisabling(strategy.strategy.disabled, strategy.strategy.attributes)) return 0

    val lastChanged = strategy.whoChanged
    val person = blame ?: lastChanged ?: strategy.portfolio.whoCreated
      ?: throw IllegalStateException("portfolio strategy $id has no one to record its change as")
    val original = InternalFeatureApi.toRolloutStrategy(strategy)
    val attached = strategy.sharedRolloutStrategies ?: listOf()
    val prior = attached.associate { it.featureValue.id to internalFeatureApi.collectFeatureValueStrategies(it.featureValue.id) }

    strategy.strategy.disabled = true
    strategy.whoChanged = person
    strategy.markAsDirty()
    strategy.save()

    attached.forEach { internalFeatureApi.updatedPortfolioStrategy(it, original, person, prior[it.featureValue.id] ?: listOf()) }

    notify(
      orgId, strategy.portfolio.id, lastChanged?.id, Kind.PORTFOLIO_STRATEGY, strategy.id,
      strategy.shortUniqueCode, strategy.name, unsafe(strategy.strategy.attributes),
      mapOf("portfolioName" to strategy.portfolio.name)
    )

    return 1
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  open fun disableFeatureGroup(orgId: UUID, id: UUID, blame: DbPerson?): Int {
    val group = QDbFeatureGroup().id.eq(id).whenArchived.isNull.findOne() ?: return 0
    val disabling = (group.strategies ?: listOf()).filter { it.id != null && needsDisabling(it.disabled, it.attributes) }
    if (disabling.isEmpty()) return 0

    // a feature group doesn't record who made or last changed it (those fields aren't stored), so only the
    // portfolio's admins and the superusers are told
    val person = blame ?: group.environment.parentApplication.whoCreated
    if (!featureGroupApi.disableStrategies(group.id, disabling.mapNotNull { it.id }.toSet(), conversions.toPerson(person)!!)) {
      return 0
    }

    // a group only applies its first strategy: a later one is turned off in case it ever becomes the first, but it was
    // never served, so nobody is told that it stopped
    val served = group.strategies?.firstOrNull { it.id != null }?.id
    val environment = group.environment
    val application = environment.parentApplication
    disabling.filter { it.id == served }.forEach { strategy ->
      notify(
        orgId, application.portfolio.id, null, Kind.FEATURE_GROUP, group.id, strategy.id!!, strategy.name,
        unsafe(strategy.attributes), mapOf(
          "portfolioName" to application.portfolio.name,
          "applicationId" to application.id.toString(),
          "applicationName" to application.name,
          "environmentId" to environment.id.toString(),
          "environmentName" to environment.name,
          "groupName" to group.name,
        )
      )
    }

    return disabling.size
  }

  private fun notify(
    orgId: UUID, portfolioId: UUID, personId: UUID?, kind: Kind, subjectId: UUID, strategyId: String,
    strategyName: String?, unsafeRules: List<RolloutStrategyAttribute>, where: Map<String, String?>
  ) {
    val pattern = unsafeRules.flatMap { it.values ?: listOf() }.mapNotNull { it?.toString() }
      .firstOrNull { RegexSafety.costly(RegexSafety.check(it)) } ?: ""

    val params = (where + mapOf(
      "kind" to kind.name,
      "portfolioId" to portfolioId.toString(),
      "strategyId" to strategyId,
      "strategyName" to (strategyName ?: ""),
      // enough to recognise it by; the notice is also kept to the size there is room for (NotificationSqlApi)
      "pattern" to if (pattern.length > MAX_PATTERN) pattern.take(MAX_PATTERN) + "…" else pattern,
      "attribute" to (unsafeRules.firstOrNull()?.fieldName ?: ""),
    )).mapNotNull { (k, v) -> v?.let { k to it } }.toMap()

    notificationApi.notifyPersonAndAdmins(
      orgId, portfolioId, personId, NotificationSqlApi.STRATEGY_UNSAFE_REGEX_DISABLED, NotificationSeverity.WARNING,
      NotificationSqlApi.SUBJECT_STRATEGY, subjectId,
      "${NotificationSqlApi.STRATEGY_UNSAFE_REGEX_DISABLED}:${kind.name}:$subjectId:$strategyId", params
    )
  }

  // the feature's webhooks and integrations are told the strategy changed, as when someone changes it
  private fun publishStrategyChanges(
    fv: DbFeatureValue, changes: List<Pair<RolloutStrategy, RolloutStrategy>>,
    prior: List<RolloutStrategy>, orgId: UUID
  ) {
    val notChanged = SingleFeatureValueUpdate(hasChanged = false, updated = false, previous = false)

    try {
      featureMessagePublisher.publish(
        FeatureMessagingParameter(
          fv, notChanged, SingleNullableFeatureValueUpdate(false, null, null), notChanged,
          MultiFeatureValueUpdate(
            true,
            changes.map { (old, new) -> RolloutStrategyUpdate(type = "changed", old = old, new = new) }.toMutableList(),
            mutableListOf(), prior
          ),
          MultiFeatureValueUpdate(), MultiFeatureValueUpdate(),
          SingleNullableFeatureValueUpdate(true, fv.version, fv.version - 1),
          operation = FeatureMessagingOperation.UPDATE
        ), orgId
      )
    } catch (e: Exception) {
      log.error("failed to publish the change to the strategies of feature {} (id {})", fv.feature.key, fv.feature.id, e)
    }
  }

  private fun copy(strategy: RolloutStrategy): RolloutStrategy =
    CacheJsonMapper.mapper.convertValue(strategy, RolloutStrategy::class.java)

  companion object {
    private const val MAX_PATTERN = 200
  }
}
