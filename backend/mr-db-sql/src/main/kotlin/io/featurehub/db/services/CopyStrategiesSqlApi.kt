package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.featurehub.db.api.CopyStrategiesApi
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.EnvironmentRoles
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureGroup
import io.featurehub.db.model.DbFeatureGroupFeature
import io.featurehub.db.model.DbFeatureGroupFeatureKey
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QFeatureGroupOrderHighest
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.model.CopiedStrategies
import io.featurehub.mr.model.CopiedStrategiesFeature
import io.featurehub.mr.model.CopiedStrategiesGroup
import io.featurehub.mr.model.CopyStrategies
import io.featurehub.mr.model.CopyStrategiesFeature
import io.featurehub.mr.model.CopyStrategiesGroup
import io.featurehub.mr.model.CopyStrategiesRefusalCode
import io.featurehub.mr.model.CopyStrategiesRefusalReason
import io.featurehub.mr.model.CopyStrategy
import io.featurehub.mr.model.CopyStrategyType
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyCollectionViolationType
import io.featurehub.mr.model.RolloutStrategyInstance
import io.featurehub.mr.model.RolloutStrategyViolationType
import jakarta.inject.Inject
import jakarta.persistence.OptimisticLockException
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

class CopyStrategiesSqlApi @Inject constructor(
  private val conversions: Conversions,
  private val environmentApi: EnvironmentApi,
  private val updateFeatureApi: UpdateFeatureApi,
  private val validator: RolloutStrategyValidator,
  private val featureGroupApi: CacheSourceFeatureGroupApi,
) : CopyStrategiesApi {
  private val log: Logger = LoggerFactory.getLogger(CopyStrategiesSqlApi::class.java)

  override fun copy(toEnvironmentId: UUID, copy: CopyStrategies, personId: UUID): CopiedStrategies? {
    val person = conversions.byPerson(personId) ?: return null
    val caller = conversions.toPerson(person, Opts.empty()) ?: return null

    val to = QDbEnvironment().id.eq(toEnvironmentId).whenArchived.isNull.findOne() ?: return null
    val from = QDbEnvironment().id.eq(copy.fromEnvironmentId).whenArchived.isNull
      .parentApplication.id.eq(to.parentApplication.id).findOne() ?: return null

    val roles = environmentApi.personRoles(caller, to.id).takeIf { canSee(it) } ?: return null
    if (!canSee(environmentApi.personRoles(caller, from.id))) return null

    val permission = PersonFeaturePermission.Builder().person(caller).roles(roles.environmentRoles)
      .appRoles(roles.applicationRoles).build()
    if (!permission.hasChangeValueRole()) {
      throw CopyStrategiesApi.NotAllowed("Changing values in ${to.name} needs the CHANGE_VALUE permission")
    }

    return try {
      copyAll(from, to, copy, person, permission)
    } catch (e: OptimisticLockingException) {
      throw changedMeanwhile(e)
    } catch (e: OptimisticLockException) {
      throw changedMeanwhile(e)
    } catch (e: FeatureApi.NoAppropriateRole) {
      throw CopyStrategiesApi.NotAllowed("Copying these to ${to.name} needs a permission you don't have there")
    }
  }

  private fun canSee(roles: EnvironmentRoles?): Boolean = roles?.environmentRoles?.contains(RoleType.READ) == true

  private fun changedMeanwhile(e: Exception): CopyStrategiesApi.Refused {
    log.debug("a value was changed by someone else while strategies were being copied to it", e)
    return CopyStrategiesApi.Refused(
      listOf(reason(CopyStrategiesRefusalCode.CHANGED, "Someone else was changing one of the features"))
    )
  }

  /** a feature being copied, and its value in each environment */
  private class Copying(
    val asked: CopyStrategiesFeature, val feature: DbApplicationFeature, val source: FeatureValue, val target: DbFeatureValue
  )

  /** a group being copied, and what its copy gives each of its features */
  private class CopyingGroup(val asked: CopyStrategiesGroup, val source: DbFeatureGroup, val values: Map<UUID, Any?>)

  /** every problem is found before anything is saved, and whatever is saved rolls back if a later one is refused */
  @Transactional
  private fun copyAll(
    from: DbEnvironment, to: DbEnvironment, copy: CopyStrategies, person: DbPerson, permission: PersonFeaturePermission
  ): CopiedStrategies {
    val problems = mutableListOf<CopyStrategiesRefusalReason>()

    checkRequest(from, to, copy, problems)
    refuse(problems)

    val copying = readFeatures(from, to, copy, permission, problems)
    val groups = readGroups(from, copy, copying, problems)
    val updates = copying.associateWith { withCopies(it, problems) }
    refuse(problems)

    val changedIds = groups.flatMap { it.values.keys }.distinct()
    val before = groupStrategies(to, changedIds)
    val copiedGroups = groups.map { group ->
      val made = createGroup(group, to, person)
      CopiedStrategiesGroup().fromFeatureGroupId(group.source.id).featureGroupId(made.id).name(made.name)
    }
    val after = groupStrategies(to, changedIds)

    val copied = updates.mapNotNull { (feature, update) ->
      val id = feature.feature.id
      val version = feature.target.version
      updateFeatureApi.updateFeatureValueInCallersTransaction(
        update, permission, feature.target,
        throughLock = feature.target.isLocked,
        groupStrategyChanges = FeatureGroupStrategies.diff(before[id] ?: listOf(), after[id] ?: listOf())
      )
      if (feature.target.version == version) null
      else CopiedStrategiesFeature().featureId(id).version(feature.target.version)
    }

    return CopiedStrategies().features(copied).groups(copiedGroups)
  }

  private fun groupStrategies(environment: DbEnvironment, featureIds: List<UUID>): Map<UUID, List<RolloutStrategy>> =
    if (featureIds.isEmpty()) mapOf()
    else featureGroupApi.collectStrategiesFromGroupsForEnvironmentFeatures(environment.id, featureIds)

  private fun refuse(problems: List<CopyStrategiesRefusalReason>) {
    if (problems.isNotEmpty()) throw CopyStrategiesApi.Refused(problems.distinct())
  }

  private fun reason(
    code: CopyStrategiesRefusalCode, message: String, featureId: UUID? = null, groupId: UUID? = null
  ): CopyStrategiesRefusalReason =
    CopyStrategiesRefusalReason().code(code).message(message).featureId(featureId).featureGroupId(groupId)

  private fun checkRequest(
    from: DbEnvironment, to: DbEnvironment, copy: CopyStrategies, problems: MutableList<CopyStrategiesRefusalReason>
  ) {
    fun invalid(message: String, featureId: UUID? = null, groupId: UUID? = null) =
      problems.add(reason(CopyStrategiesRefusalCode.INVALID, message, featureId, groupId))

    if (from.id == to.id) invalid("Strategies can't be copied to the environment they are in")
    if (copy.features.isEmpty()) invalid("There are no features to copy")
    repeated(copy.features) { it.featureId }.forEach { invalid("The feature is there more than once", featureId = it) }
    repeated(copy.groups ?: listOf()) { it.featureGroupId }
      .forEach { invalid("The feature group is there more than once", groupId = it) }

    copy.features.forEach { feature ->
      val strategies = feature.strategies ?: listOf()
      if (repeated(strategies) { Pair(it.type, it.strategyId) }.isNotEmpty()) {
        invalid("A strategy is there more than once", feature.featureId)
      }
      if (repeated(strategies.filter { it.targetStrategyId != null }) { it.targetStrategyId }.isNotEmpty()) {
        invalid("Two strategies can't be copied to the same one", feature.featureId)
      }
      if (strategies.any { it.type != CopyStrategyType.FEATURE && (it.name != null || it.targetStrategyId != null) }) {
        invalid("Only a feature's own strategy can have another name, or be copied to one that is there", feature.featureId)
      }
      if (strategies.any { it.targetStrategyId != null && it.name != null }) {
        invalid("A strategy that is already there keeps its name", feature.featureId)
      }
      if (strategies.any { s -> s.percentage?.let { it < 0 || it > ScheduledRolloutSteps.EVERYONE } == true }) {
        invalid("A percentage must be from 0 to 100", feature.featureId)
      }
    }
  }

  private fun <T, K> repeated(items: List<T>, key: (T) -> K): Set<K> =
    items.groupingBy(key).eachCount().filter { it.value > 1 }.keys

  /** The values copied to are locked until this is done, in the order everything locks them in. */
  private fun readFeatures(
    from: DbEnvironment, to: DbEnvironment, copy: CopyStrategies, permission: PersonFeaturePermission,
    problems: MutableList<CopyStrategiesRefusalReason>
  ): List<Copying> {
    val ids = copy.features.map { it.featureId }
    val features = QDbApplicationFeature().parentApplication.id.eq(to.parentApplication.id).id.`in`(ids)
      .whenArchived.isNull.findList().associateBy { it.id }
    val targets = QDbFeatureValue().environment.id.eq(to.id).feature.id.`in`(ids).orderBy().id.asc()
      .forUpdate().findList().associateBy { it.feature.id }
    val sources = QDbFeatureValue().environment.id.eq(from.id).feature.id.`in`(ids).findList().associateBy { it.feature.id }

    return copy.features.mapNotNull { asked ->
      val feature = features[asked.featureId]
      val source = sources[asked.featureId]
      val target = targets[asked.featureId]
      fun problem(code: CopyStrategiesRefusalCode, message: String) {
        problems.add(reason(code, message, asked.featureId))
      }

      if (feature == null || source == null || target == null) {
        problem(CopyStrategiesRefusalCode.MISSING,
          if (feature == null) "The feature isn't there" else "${feature.name} has no value in one of the environments")
        return@mapNotNull null
      }

      if (source.version != asked.fromVersion) {
        problem(CopyStrategiesRefusalCode.CHANGED, "${feature.name} has changed in ${from.name}")
      }
      if (target.version != asked.version) {
        problem(CopyStrategiesRefusalCode.CHANGED, "${feature.name} has changed in ${to.name}")
      }
      if (target.isLocked) {
        if (asked.unlock != true) {
          problem(CopyStrategiesRefusalCode.LOCKED, "${feature.name} is locked in ${to.name}")
        } else if (!permission.hasUnlockRole() || !permission.hasLockRole()) {
          throw CopyStrategiesApi.NotAllowed("Copying to a locked feature in ${to.name} needs the UNLOCK and LOCK permissions")
        }
      }

      Copying(asked, feature, conversions.toFeatureValue(source, Opts.opts(FillOpts.RolloutStrategies))!!, target)
    }
  }

  private fun readGroups(
    from: DbEnvironment, copy: CopyStrategies, copying: List<Copying>, problems: MutableList<CopyStrategiesRefusalReason>
  ): List<CopyingGroup> {
    val byId = copying.associateBy { it.feature.id }

    return (copy.groups ?: listOf()).mapNotNull { asked ->
      fun problem(code: CopyStrategiesRefusalCode, message: String, featureId: UUID? = null) {
        problems.add(reason(code, message, featureId, asked.featureGroupId))
      }

      val group = QDbFeatureGroup().id.eq(asked.featureGroupId).environment.id.eq(from.id).whenArchived.isNull.findOne()
      if (group == null) {
        problem(CopyStrategiesRefusalCode.MISSING, "The feature group isn't in ${from.name}")
        return@mapNotNull null
      }
      if (group.version != asked.version) {
        problem(CopyStrategiesRefusalCode.CHANGED, "The feature group ${group.name} has changed in ${from.name}")
        return@mapNotNull null
      }
      if (group.strategies.isNullOrEmpty()) {
        problem(CopyStrategiesRefusalCode.INVALID, "The feature group ${group.name} has no strategy to copy")
      }
      if (asked.name?.isBlank() == true) {
        problem(CopyStrategiesRefusalCode.INVALID, "The feature group needs a name")
      }

      val members = QDbFeatureGroupFeature().key.group.eq(group.id).feature.whenArchived.isNull.findList()
        .map { it.key.feature }.toSet()
      val values = asked.features.associate { it.featureId to it.value }
      if (values.keys != members || values.size != asked.features.size || !byId.keys.containsAll(members)) {
        problem(CopyStrategiesRefusalCode.GROUP_INCOMPLETE,
          "The feature group ${group.name} can only be copied with all of its features, and no others")
        return@mapNotNull null
      }

      values.forEach { (id, value) ->
        val feature = byId[id]!!.feature
        if (!ScheduledRolloutSteps.suits(value, feature.valueType)) {
          problem(CopyStrategiesRefusalCode.INVALID, "A value doesn't suit ${feature.name}", id)
        }
      }
      if (group.strategies?.any { RolloutStrategyValidationUtils.unsafeRegexRules(it.attributes, null).isNotEmpty() } == true) {
        problem(CopyStrategiesRefusalCode.UNSAFE_REGEX,
          "The feature group ${group.name} has a regular expression that could take too long to match")
      }

      CopyingGroup(asked, group, values)
    }
  }

  /** the feature's value in the environment copied to, as it is now but with what was asked for copied to it */
  private fun withCopies(copying: Copying, problems: MutableList<CopyStrategiesRefusalReason>): FeatureValue {
    val type = copying.feature.valueType
    val result = conversions.toFeatureValue(copying.target, Opts.opts(FillOpts.RolloutStrategies))!!
    val own = (result.rolloutStrategies ?: listOf()).map { it.copy() }.toMutableList()
    val application = (result.rolloutStrategyInstances ?: listOf()).map { it.copy() }.toMutableList()
    val portfolio = (result.portfolioStrategyInstances ?: listOf()).map { it.copy() }.toMutableList()
    val asked = copying.asked.strategies ?: listOf()

    fun problem(code: CopyStrategiesRefusalCode, message: String) {
      problems.add(reason(code, message, copying.feature.id))
    }

    // in the order they are evaluated in where they come from, whatever order they were sent in
    fun <T> ordered(type: CopyStrategyType, sources: List<T>?, id: (T) -> String?): List<Pair<CopyStrategy, T>> {
      val wanted = asked.filter { it.type == type }.associateBy { it.strategyId }
      val found = (sources ?: listOf()).mapNotNull { source -> wanted[id(source)]?.let { it to source } }
      if (found.size < wanted.size) {
        problem(CopyStrategiesRefusalCode.MISSING, "${copying.feature.name} doesn't have one of the strategies to copy")
      }
      return found
    }

    asked.forEach {
      if (!ScheduledRolloutSteps.suits(it.value, type)) {
        problem(CopyStrategiesRefusalCode.INVALID, "A value doesn't suit ${copying.feature.name}")
      }
    }

    ordered(CopyStrategyType.FEATURE, copying.source.rolloutStrategies) { it.id }.forEach { (copy, source) ->
      if (copy.targetStrategyId == null) {
        own.add(asNew(source).name(copy.name ?: source.name).value(ScheduledRolloutSteps.typed(copy.value, type))
          .percentage(copy.percentage ?: source.percentage))
      } else {
        val there = own.find { it.id == copy.targetStrategyId }
        if (there == null) {
          problem(CopyStrategiesRefusalCode.MISSING, "${copying.feature.name} doesn't have one of the strategies to change")
        } else {
          there.value(ScheduledRolloutSteps.typed(copy.value, type))
          copy.percentage?.let { there.percentage(it) }
        }
      }
    }

    fun copyShared(type: CopyStrategyType, sources: List<RolloutStrategyInstance>?, targets: MutableList<RolloutStrategyInstance>) {
      ordered(type, sources) { it.strategyId?.toString() }.forEach { (copy, source) ->
        val value = ScheduledRolloutSteps.typed(copy.value, copying.feature.valueType)
        val there = targets.find { it.strategyId == source.strategyId }
        if (there == null) {
          targets.add(source.copy().value(value).percentageOverride(copy.percentage ?: source.percentageOverride))
        } else {
          there.value(value)
          copy.percentage?.let { there.percentageOverride(it) }
        }
      }
    }
    copyShared(CopyStrategyType.APPLICATION, copying.source.rolloutStrategyInstances, application)
    copyShared(CopyStrategyType.PORTFOLIO, copying.source.portfolioStrategyInstances, portfolio)

    if (asked.any { it.type == CopyStrategyType.FEATURE }) validate(copying, own, application, ::problem)

    return result.rolloutStrategies(own).rolloutStrategyInstances(application).portfolioStrategyInstances(portfolio)
  }

  private fun validate(
    copying: Copying, own: List<RolloutStrategy>, application: List<RolloutStrategyInstance>,
    problem: (CopyStrategiesRefusalCode, String) -> Unit
  ) {
    val name = copying.feature.name
    val failure = validator.validateStrategies(
      copying.feature.valueType, own, application, null, copying.target.rolloutStrategies
    )
    if (failure.collectionViolationType.contains(RolloutStrategyCollectionViolationType.PERCENTAGE_ADDS_OVER_100_PERCENT)) {
      problem(CopyStrategiesRefusalCode.PERCENTAGE_OVER_100,
        "The percentages of the strategies of $name would add up to more than 100%")
    }
    if (failure.collectionViolationType.contains(RolloutStrategyCollectionViolationType.BOOLEAN_HAS_NO_VALUE)) {
      problem(CopyStrategiesRefusalCode.INVALID, "A strategy of $name has no value")
    }
    failure.customStrategyViolations.forEach { (strategy, violations) ->
      violations.forEach { violation ->
        if (violation.violation == RolloutStrategyViolationType.ATTR_VAL_UNSAFE_REGEX) {
          problem(CopyStrategiesRefusalCode.UNSAFE_REGEX,
            "The strategy ${strategy.name} of $name has a regular expression that could take too long to match")
        } else {
          problem(CopyStrategiesRefusalCode.INVALID, "The strategy ${strategy.name} of $name isn't valid: ${violation.violation}")
        }
      }
    }
  }

  /** with none of its ids, so it is given new ones: the original has them, and it is a strategy of its own */
  private fun asNew(source: RolloutStrategy): RolloutStrategy =
    CacheJsonMapper.mapper.convertValue(source, RolloutStrategy::class.java).id(null)
      .also { copy -> copy.attributes?.forEach { it.id(null) } }

  private fun createGroup(copying: CopyingGroup, to: DbEnvironment, person: DbPerson): DbFeatureGroup {
    val group = DbFeatureGroup(copying.asked.name ?: copying.source.name, to).apply {
      description = copying.source.description
      order = (QFeatureGroupOrderHighest().select(QFeatureGroupOrderHighest.Alias.highest)
        .environmentId.eq(to.id).findSingleAttribute() ?: 0) + 10
      strategies = copying.source.strategies?.map { asNew(it) }
      whoCreated = person
      whoUpdated = person
      save()
    }

    val types = QDbApplicationFeature().id.`in`(copying.values.keys).findList().associate { it.id to it.valueType }
    copying.values.forEach { (featureId, value) ->
      DbFeatureGroupFeature(DbFeatureGroupFeatureKey(featureId, group.id)).apply {
        this.value = value?.toString() ?: if (types[featureId] == FeatureValueType.BOOLEAN) "false" else null
        save()
      }
    }

    return group
  }

  private fun asNew(source: GroupRolloutStrategy): GroupRolloutStrategy =
    CacheJsonMapper.mapper.convertValue(source, GroupRolloutStrategy::class.java)
      .id(Conversions.strategyCodeGenerator(FeatureGroupSqlApi.featureGroupStrategyPrefix))
      .also { copy ->
        val used = mutableSetOf<String>()
        copy.attributes?.forEach { attribute ->
          do {
            attribute.id(Conversions.strategyCodeGenerator(FeatureGroupSqlApi.featureGroupStrategyPrefix))
          } while (!used.add(attribute.id!!))
        }
      }
}
