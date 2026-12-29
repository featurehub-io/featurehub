package io.featurehub.db.services

import io.ebean.DuplicateKeyException
import io.ebean.PersistenceContextScope
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.MultiFeatureValueUpdate
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyUpdate
import io.featurehub.db.api.SingleFeatureValueUpdate
import io.featurehub.db.api.SingleNullableFeatureValueUpdate
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.messaging.FeatureValueChangeSource
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbApplicationRolloutStrategy
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbFeatureValueVersion
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolioRolloutStrategy
import io.featurehub.db.model.DbPortfolioStrategyForFeatureValue
import io.featurehub.db.model.DbStrategyForFeatureValue
import io.featurehub.db.model.SharedRolloutStrategyVersion
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbFeatureValueVersion
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.publish.CacheSourceFeatureGroupSqlApi
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.RolloutStrategyInstance
import jakarta.inject.Inject
import jakarta.persistence.OptimisticLockException
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.*

/**
 * The value to give a feature in a feature group: [value] is what the group's strategy serves for that feature.
 */
data class FeatureGroupValueUpdate(val featureGroupId: UUID, val value: Any?)

interface UpdateFeatureApi {
  /**
   * Applies [featureValue] to feature [key] in environment [eid] when it has no value there. A feature has a value in
   * every environment, so one is missing only in data written before that was so (or by a server from before it,
   * during an upgrade). The missing value is first made as it would have been (see [FeatureValueDefaults]), which
   * needs no permission of the person's, and [featureValue] is then applied to it as an update, checked as any update
   * is. The caller can't have read a version of a value that wasn't there, so whatever id and version it sent stand
   * for the value just made. With [keepRetired], from a caller that doesn't send retired (the test SDK), the value
   * stays retired or not as it was made, whatever [featureValue] says.
   *
   * @return the value, or null if the environment or the feature isn't there (or is archived), or the person isn't
   * found
   */
  @Throws(OptimisticLockingException::class, FeatureApi.NoAppropriateRole::class)
  fun updateMissingFeatureValueForEnvironment(
    eid: UUID, key: String, featureValue: FeatureValue,
    person: PersonFeaturePermission,
    changingDefaultValue: Boolean = true,
    updatingLock: Boolean = true,
    keepRetired: Boolean = false,
  ): FeatureValue?

  @Throws(OptimisticLockingException::class, FeatureApi.NoAppropriateRole::class)
  fun onlyUpdateFeatureValueForEnvironment(
    featureValue: FeatureValue,
    person: PersonFeaturePermission,
    existing: DbFeatureValue,
    changingDefaultValue: Boolean,
    updatingLock: Boolean,
  ): FeatureValue?

  /**
   * As [onlyUpdateFeatureValueForEnvironment], but as part of the caller's transaction, which must be open: the value,
   * its history, its publish and its webhook happen if that commits, and none of them do if it rolls back. (Every other
   * update commits on its own, whatever transaction its caller is in.) The caller must have read [existing] in that
   * transaction, and must not change it, or use it again if this throws.
   *
   * [groupValues] also sets what this feature serves in feature groups of the same environment. That is saved with the
   * rest as one version and sent in the one webhook, rather than each having its own as a change to the group does.
   * The other features in the groups don't change. The groups get a new version, so someone who loaded one before this
   * can't save it and put the old value back. They are locked here, but a caller that locks the feature value must have
   * locked them before it, which is the order everything takes them in. The caller
   * must check the person may change the groups, but a locked value's group values can't be changed, as with the rest of it.
   * [featureValue]'s version says what the group values were changed from too. They aren't merged with a later change as
   * the rest is: one that differs from what is there now can only be set from the latest version.
   *
   * [source] is kept in the history and sent in the webhook, as what made the change. With [throughLock], a locked value
   * is changed and stays locked, as if it were unlocked, changed and locked again, so the person needs both roles. It
   * makes no difference to one that isn't locked.
   *
   * [groupStrategyChanges] is for a caller that has itself changed the strategies the feature gets from its groups, in
   * this transaction: what changed in them. It gives the value a new version, and is sent in its webhook.
   *
   * @throws OptimisticLockingException the value has been changed since the one [featureValue] was made from, or a group
   * has since the caller read it
   * @throws FeatureApi.LockedException the value is locked, and this doesn't unlock it
   * @throws IllegalArgumentException a group isn't in the feature value's environment, is archived or doesn't have the
   * feature
   */
  @Throws(OptimisticLockingException::class, FeatureApi.NoAppropriateRole::class)
  fun updateFeatureValueInCallersTransaction(
    featureValue: FeatureValue,
    person: PersonFeaturePermission,
    existing: DbFeatureValue,
    groupValues: List<FeatureGroupValueUpdate> = listOf(),
    source: FeatureValueChangeSource? = null,
    throughLock: Boolean = false,
    groupStrategyChanges: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>? = null,
  ): FeatureValue?

  fun rationaliseStrategyIdsAndAttributeIds(strategies: List<RolloutStrategy>): Boolean

  /**
   * delegates to internalFeatureApi in a new transaction
   *
   * @throws OptimisticLockingException someone else saved the value since it was read
   */
  @Throws(OptimisticLockingException::class)
  fun save(featureValue: DbFeatureValue, forceUpdate: Boolean = false)
}

class UpdateFeatureApiImpl@Inject constructor(
  private val convertUtils: Conversions,
  private val cacheSource: CacheSource,
  private val featureMessagePublisher: FeatureMessagingPublisher,
) : UpdateFeatureApi {
  private val internalFeatureApi: InternalFeatureApi =
    InternalFeatureSqlApi(convertUtils, cacheSource, featureMessagePublisher)
  private val featureGroupApi: CacheSourceFeatureGroupApi = CacheSourceFeatureGroupSqlApi()

  @Throws(OptimisticLockingException::class, FeatureApi.NoAppropriateRole::class)
  override fun onlyUpdateFeatureValueForEnvironment(
    featureValue: FeatureValue,
    person: PersonFeaturePermission,
    existing: DbFeatureValue,
    changingDefaultValue: Boolean,
    updatingLock: Boolean,
  ): FeatureValue? = update(featureValue, person, existing, changingDefaultValue, updatingLock, null)

  @Transactional(type = TxType.MANDATORY)
  @Throws(OptimisticLockingException::class, FeatureApi.NoAppropriateRole::class)
  override fun updateFeatureValueInCallersTransaction(
    featureValue: FeatureValue,
    person: PersonFeaturePermission,
    existing: DbFeatureValue,
    groupValues: List<FeatureGroupValueUpdate>,
    source: FeatureValueChangeSource?,
    throughLock: Boolean,
    groupStrategyChanges: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>?,
  ): FeatureValue? {
    if (throughLock && existing.isLocked && !(person.hasUnlockRole() && person.hasLockRole())) {
      log.debug("changing a locked value and leaving it locked needs both the unlock and lock roles")
      throw FeatureApi.NoAppropriateRole()
    }

    return update(featureValue, person, existing, changingDefaultValue = true, updatingLock = true,
      JoinedUpdate(groupValues, source, throughLock, groupStrategyChanges?.takeIf { it.hasChanged }))
  }

  /** what is particular to an update that is part of the caller's transaction */
  private class JoinedUpdate(
    val groupValues: List<FeatureGroupValueUpdate>, val source: FeatureValueChangeSource?, val throughLock: Boolean,
    val groupStrategyChanges: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>?
  )

  /**
   * @param joined set when this is part of the caller's transaction, or null when it is saved in one of its own
   */
  private fun update(
    featureValue: FeatureValue,
    person: PersonFeaturePermission,
    existing: DbFeatureValue,
    changingDefaultValue: Boolean,
    updatingLock: Boolean,
    joined: JoinedUpdate?,
  ): FeatureValue? {

    val dbPerson = convertUtils.byPerson(person.person) ?: return null

    takeAsFirstValue(featureValue, existing)

    // saving changes the version, and by then it is too late to tell
    val fromLatest = existing.version == featureValue.version

    val historical = QDbFeatureValueVersion().id.id.eq(featureValue.id).id.version.eq(featureValue.version).findOne()
    if (historical == null && existing.version != featureValue.version) {
      // there is no historical value to compare against and we aren't updating the existing version
      throw OptimisticLockingException()
    }

    if (historical == null) {
      log.trace("historical is null, updating old way")
      val wasLocked = existing.isLocked
      val wasRetired = existing.retired
      updateFeatureValue(featureValue, person, existing, existing.feature.valueType, dbPerson,
        changingDefaultValue, updatingLock, joined?.throughLock == true)
      val groupUpdates = updateGroupValues(existing, joined?.groupValues, wasLocked && existing.isLocked && joined?.throughLock != true,
        fromLatest) ?: joined?.groupStrategyChanges

      if (joined == null) saveAndPublish(existing) else saveAndPublishInCurrentTransaction(existing, joined.source)
      publishFirstRecord(existing, featureValue, wasRetired, groupUpdates ?: MultiFeatureValueUpdate(), joined)
    } else {
      // saving is done inside here as it detects it
      updateSelectively(featureValue, person, existing, dbPerson, historical, changingDefaultValue, updatingLock,
        joined, fromLatest)
    }

    return convertUtils.toFeatureValue(existing, Opts.opts(FillOpts.RolloutStrategies))
  }


  /**
   * Sets what the feature serves in each group, and gives the group a new version, which is all that stops a save of the
   * group as it was before. The caller saves the feature value next, whose history then has the group strategies as they
   * are after this.
   *
   * @return what changed in the strategies the feature gets from its groups, for the message about it, or null if no
   * value was changed. A group with no strategy serves nothing yet, so a change to its value alone has nothing to tell.
   */
  private fun updateGroupValues(
    existing: DbFeatureValue, groupValues: List<FeatureGroupValueUpdate>?, staysLocked: Boolean, fromLatest: Boolean
  ): MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>? {
    if (groupValues.isNullOrEmpty()) return null

    val environmentId = existing.environment.id
    val feature = existing.feature

    // locked before what they serve is changed, as saving a group does, so that neither can be waiting for the other
    val versions = groupValues.map { it.featureGroupId }.distinct().sorted().associateWith { groupId ->
      QDbFeatureGroup().select(QDbFeatureGroup.Alias.version).id.eq(groupId)
        .setPersistenceContextScope(PersistenceContextScope.QUERY).forUpdate().findOne()?.version
    }

    val changing = groupValues.map { update ->
      val member = QDbFeatureGroupFeature()
        .key.group.eq(update.featureGroupId)
        .key.feature.eq(feature.id)
        .group.environment.id.eq(environmentId)
        .group.whenArchived.isNull
        .group.fetch()
        .findOne()
      requireNotNull(member) { "feature ${feature.key} is not in feature group ${update.featureGroupId}" }
      Pair(member, update.value?.toString() ?: if (feature.valueType == FeatureValueType.BOOLEAN) "false" else null)
    }.filter { (member, value) -> comparable(member.value, feature.valueType) != comparable(value, feature.valueType) }

    if (changing.isEmpty()) return null

    if (!fromLatest) {
      // someone may have changed it since, and history doesn't have the value of a group with no strategy to tell by
      log.debug("feature value has a later version, its values in feature groups cannot be changed from an earlier one")
      throw OptimisticLockingException()
    }

    if (changing.any { (member, _) -> member.group.version != versions[member.group.id] }) {
      // the caller read it before it was locked here
      log.debug("a feature group was changed by someone else since it was read")
      throw OptimisticLockingException()
    }

    if (staysLocked) {
      log.debug("feature value is locked, its values in feature groups cannot be changed")
      throw FeatureApi.LockedException()
    }

    val before = featureGroupApi.collectStrategiesFromGroupsForEnvironmentFeature(environmentId, feature.id)
    changing.forEach { (member, value) ->
      member.value = value
      member.update()
      member.group.markAsDirty()
      member.group.save()
    }
    val after = featureGroupApi.collectStrategiesFromGroupsForEnvironmentFeature(environmentId, feature.id)

    return FeatureGroupStrategies.diff(before, after)
  }

  /**
   * A string, number or JSON feature had no value until someone first saved one, so a client may still send a first
   * value with no version (or one below 1), as it would to make the value. Every feature has a value in every
   * environment now, so that is taken as a change to the value the feature started with, as long as no one has changed
   * it since it was made: it is still as a value starts ([FeatureValueDefaults.isAsItStarted]), and so is every entry of
   * its history. (It can have several, as
   * a change to the feature's key or type, or to a feature group it is in, gives the value a new version without
   * changing it. Before every feature had a value, someone's first save made the value with what they saved, as its
   * only history entry.) Otherwise the client hasn't seen the change, and its version is left to be refused.
   */
  private fun takeAsFirstValue(featureValue: FeatureValue, existing: DbFeatureValue) {
    val version = featureValue.version
    if (version != null && version > 0) return
    if (!FeatureValueDefaults.isAsItStarted(existing)) return

    val history = QDbFeatureValueVersion().id.id.eq(existing.id).findList()
    if (history.any { it.id.version == existing.version } && history.all { FeatureValueDefaults.isUnchanged(existing, it) }) {
      featureValue.id(existing.id).version(existing.version)
    }
  }

  @Throws(OptimisticLockingException::class, FeatureApi.NoAppropriateRole::class)
  private fun updateSelectively(
    featureValue: FeatureValue,
    person: PersonFeaturePermission,
    existing: DbFeatureValue,
    dbPerson: DbPerson,
    historical: DbFeatureValueVersion,
    changingDefaultValue: Boolean,
    isFeatureValueChangeUpdatingLockValue: Boolean, // this can be false when the update is coming from Edge
    joined: JoinedUpdate? = null, // see [update]
    fromLatest: Boolean = false // the update was made from the latest version
  ) {
    val feature = existing.feature

    val lockUpdate =
      if (isFeatureValueChangeUpdatingLockValue) updateSelectivelyLocked(featureValue, historical, existing, person)
      else SingleFeatureValueUpdate(hasChanged = false, updated = false, previous = false)

    // whether a locked value can be changed: its lock is changing, or it is being changed through its lock
    val lockChanged = lockUpdate.hasChanged || joined?.throughLock == true

    log.trace("before-update-default: {}, {}", existing.defaultValue, changingDefaultValue)
    // allow them to change the value and lock it at the same time
    val defaultValueUpdate = if (changingDefaultValue)
      updateSelectivelyDefaultValue(feature, featureValue, historical, existing, person, lockChanged)
    else SingleNullableFeatureValueUpdate()
    log.trace("after-update-default: {}, {}", existing.defaultValue, changingDefaultValue)

    val strategyUpdates = updateSelectivelyRolloutStrategies(person, featureValue, historical, existing, lockChanged)
    val applicationStrategyUpdates = updateSelectivelyApplicationRolloutStrategies(person, featureValue, historical,
      existing, lockChanged, existing.feature.parentApplication.id)
    val portfolioStrategyUpdates = updateSelectivelyPortfolioRolloutStrategies(person, featureValue, historical, existing, lockChanged, existing.feature.parentApplication.portfolio.id)
    val retiredUpdate = updateSelectivelyRetired(person, featureValue, historical, existing, lockChanged)

    // if the existing value is locked and this update didn't change it and we are actually changing something
    // we have an issue
    if (existing.isLocked && !lockChanged && (defaultValueUpdate.hasChanged || strategyUpdates.hasChanged || retiredUpdate.hasChanged)) {
      throw OptimisticLockingException()
    }

    val groupUpdates = updateGroupValues(existing, joined?.groupValues, existing.isLocked && !lockChanged, fromLatest)
      ?: joined?.groupStrategyChanges

    val featureValueChanged = lockUpdate.hasChanged || defaultValueUpdate.hasChanged || strategyUpdates.hasChanged || retiredUpdate.hasChanged || applicationStrategyUpdates.hasChanged || portfolioStrategyUpdates.hasChanged

    if (featureValueChanged || groupUpdates != null) {
      existing.whoUpdated = dbPerson
      val versionBeforeSave = existing.version
      if (joined == null) saveAndPublish(existing) else saveAndPublishInCurrentTransaction(existing, joined.source)
      if (!featureValueChanged && groupUpdates?.hasChanged != true) return

      publishChangesForMessaging(
        existing, lockUpdate, defaultValueUpdate, retiredUpdate, strategyUpdates,
        applicationStrategyUpdates,
        portfolioStrategyUpdates,
        // the version this save made, and the one it replaced
        SingleNullableFeatureValueUpdate(true, existing.version, versionBeforeSave),
        FeatureMessagingOperation.UPDATE,
        groupUpdates ?: MultiFeatureValueUpdate(),
        joined
      )
    } else {
      log.trace("update created no changes, not saving or publishing")
    }
  }

  fun updateSelectivelyRetired(
    person: PersonFeaturePermission,
    featureValue: FeatureValue,
    historical: DbFeatureValueVersion,
    existing: DbFeatureValue,
    lockChanged: Boolean
  ): SingleFeatureValueUpdate<Boolean> {
    val retiredFeatureValueUpdate = SingleFeatureValueUpdate(updated = false, previous = false)
    val existingRetired = existing.retired // it can be null, which is also false

    // leaving it out keeps it as it is
    val updated = featureValue.retired ?: return retiredFeatureValueUpdate

    // is it different from what it is now? if not, exit
    if (updated == existingRetired) {
      return retiredFeatureValueUpdate
    }

    // did they actually change it? if not, exit
    if (updated == historical.isRetired) {
      return retiredFeatureValueUpdate
    }

    if (historical.isRetired == existingRetired) { // but historical is the same as current
      if (existing.isLocked && !lockChanged) { // if its locked and we didn't change it to locked, we have to reject this change
        log.debug("feature value is locked, you cannot change it")
        throw FeatureApi.LockedException() // not really? its just locked so you can't change it
      }

      if (!person.hasRetireRole()) {
        log.debug("trying to change retired and no permission")
        throw FeatureApi.NoAppropriateRole()
      }

      existing.retired = updated

      updateSingleFeatureValueUpdate(retiredFeatureValueUpdate, updated, historical.isRetired)

      return retiredFeatureValueUpdate
    }

    // otherwise they changed it from historical and existing has already changed
    throw OptimisticLockingException()
  }


  fun updateSelectivelyApplicationRolloutStrategies(
    person: PersonFeaturePermission,
    featureValue: FeatureValue,
    historicalFeatureValueVersion: DbFeatureValueVersion,
    existingDbFeatureValue: DbFeatureValue,
    lockChanged: Boolean,
    appId: UUID
  ): MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy> {
    val strategyUpdates = MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>()

    val incomingStrategyUpdates = featureValue.rolloutStrategyInstances ?: return strategyUpdates

    var changed = false
    val personCanChangeValues = person.hasChangeValueRole()
    val valueType = existingDbFeatureValue.feature.valueType

    val historical = historicalFeatureValueVersion.sharedRolloutStrategies.toList()
    val existing = existingDbFeatureValue.sharedRolloutStrategies.map { srs ->
      SharedRolloutStrategyVersion(srs.rolloutStrategy.id, srs.rolloutStrategy.version, true, srs.value, srs.percentageOverride)
    }.toMutableList()
    val originalSharedStategyList = existingDbFeatureValue.sharedRolloutStrategies

    // we need a map of the existing strategies in the historical version, and as we
    // loop over the passed strategies, we will detect if they are in  the map and if so, remove them.
    // this leaves us with a map of strategies in the historical entry that are deleted.
    val strategiesToDelete = historical.map { it.strategyId }.associateBy { it }.toMutableMap()

    // allows us to keep track of them
    val foundApplicationStrategies = mutableMapOf<UUID,DbApplicationRolloutStrategy>()

    for ((index, unresolvedIncomingStrategy) in incomingStrategyUpdates.withIndex()) {
      if (unresolvedIncomingStrategy == null) continue

      val appStrategy =
        QDbApplicationRolloutStrategy().application.id.eq(appId).whenArchived.isNull.id.eq(unresolvedIncomingStrategy.strategyId).findOne()
          ?: run {
            // archived (archiving already detached it) or unknown: the client didn't delete it, so it must not
            // count as a deletion, or a stale save by someone who can only lock/unlock would be refused
            strategiesToDelete.remove(unresolvedIncomingStrategy.strategyId)
            continue
          }

      foundApplicationStrategies[appStrategy.id] = appStrategy

      val incomingSharedStrategy = toSharedApplicationRolloutStrategyVersion(appStrategy, unresolvedIncomingStrategy)

      // we are tracking strategies which don't turn up from the client update, if this one turned up, remove it from the delete list
      strategiesToDelete.remove(appStrategy.id)

      // does the strategy we have been passed exist in the historical strategy list?
      val historicalStrategy = historical.find { it.strategyId == appStrategy.id }

      // is this strategy  new? if so, it won't be in the list. the client adds ids, but only to associate
      // errors - we need to make sure they adhere to our rules now
      if (historicalStrategy == null) { // strategy.id == null || <- can never be because we removed all the null ones in rationaliseStrategyIdsAndAttributeIds
        if (!personCanChangeValues) {
          log.debug("trying to add strategy and no permission")
          throw FeatureApi.NoAppropriateRole()
        }

        changed = true

        val added = DbStrategyForFeatureValue.Builder().rolloutStrategy(appStrategy).enabled(true).value(incomingSharedStrategy.value?.toString())
          .percentageOverride(incomingSharedStrategy.getpOride())
          .build()
        if (index >= existing.size) {
          existing.add(incomingSharedStrategy)
          originalSharedStategyList.add(added)
        } else {
          // try and insert this new strategy where they have placed it
          existing.add(index, incomingSharedStrategy)
          originalSharedStategyList.add(index, added)
        }

        addToStrategyUpdates(
          type = "added",
          newStrategy = appStrategyToRolloutStrategyForReporting(incomingSharedStrategy, foundApplicationStrategies),
          strategyUpdates = strategyUpdates
        )
      } else {
        // its the same as the HISTORICAL one, then we have to assume that they haven't changed it, so we skip it
        if (sameSharedStrategy(incomingSharedStrategy, historicalStrategy, valueType)) {
          continue
        }

        // if this criteria matches, they have changed one that has been deleted, so thats a locking issue
        val currentStrategy = existing.find { it.strategyId == unresolvedIncomingStrategy.strategyId }
        if (currentStrategy == null) { // historically it existed, but its been deleted, so ignore it
          log.debug("feature value strategy was deleted")
          throw OptimisticLockingException() // it's been deleted
        }

        // now we have to detect if they have changed it
        // if the strategy is the same as the CURRENT one - it doesn't matter if they changed it, its the same as the current one
        if (sameSharedStrategy(incomingSharedStrategy, currentStrategy, valueType)) {
          continue
        }

        // when they changed it against their historical copy, is it the same as the current version?
        if (sameSharedStrategy(historicalStrategy, currentStrategy, valueType)) { // it hasn't changed from the historical one
          if (!personCanChangeValues) {
            log.debug("trying to add strategy and no permission")
            throw FeatureApi.NoAppropriateRole()
          }

          // ok - its all good to replace this one
          changed = true
          val pos = existing.indexOfFirst { it.strategyId == unresolvedIncomingStrategy.strategyId }
          existing[pos] = incomingSharedStrategy
          originalSharedStategyList[pos] = DbStrategyForFeatureValue.Builder().rolloutStrategy(appStrategy)
            .enabled(true).value(incomingSharedStrategy.value?.toString()).percentageOverride(incomingSharedStrategy.getpOride()).build()

          addToStrategyUpdates(
            type = "changed",
            newStrategy = appStrategyToRolloutStrategyForReporting(incomingSharedStrategy, foundApplicationStrategies),
            oldStrategy = appStrategyToRolloutStrategyForReporting(historicalStrategy, foundApplicationStrategies),
            strategyUpdates = strategyUpdates
          )
        } else {
          throw OptimisticLockingException() // it has changed since its history and user wants to change it again
        }
      }
    }

    // now we have to modify the _actual_ list that is attached to this feature value
    if (strategiesToDelete.isNotEmpty()) {
      if (!personCanChangeValues) {
        log.debug("trying to delete strategies and no permission")
        throw FeatureApi.NoAppropriateRole()
      }

      // remove all strategies where the strategy-id is in  the "to-delete" column
      originalSharedStategyList.removeIf { strategy ->
        // cache this as we need it for the historical mapping
        foundApplicationStrategies[strategy.rolloutStrategy.id] = strategy.rolloutStrategy

        val todel = strategiesToDelete.containsKey(strategy.rolloutStrategy.id)
        if (todel) {
          // only a strategy actually removed is a change: a kept one isn't
          changed = true
          addToStrategyUpdates(type = "deleted",
            oldStrategy = InternalFeatureApi.toRolloutStrategy(strategy),
            strategyUpdates = strategyUpdates)
        }
        todel
      }
    }

    // none of the above checks if we simply _reordered_ the existing list of strategies, so now we need do check that
    // ok, now just honour the order of the incoming strategies and keep track if they actually changed

    // at this point, originalSharedStategyList contains all of the strategies but not in any particular order

    // this maps all the incoming updates to their now DbStrategyForFeatureValue variants
    // the strategies attached now, after this update's own additions and deletions
    val currentOrderedIds = originalSharedStategyList.map { it.rolloutStrategy.id }

    // did the client change the order of the strategies it loaded? if not, the order attached now stands (someone
    // else may have reordered them since the client loaded its copy)
    val incomingOrderedIds = incomingStrategyUpdates.mapNotNull { it?.strategyId }
    val historicalOrderedIds = historical.map { it.strategyId }
    val clientReordered = incomingOrderedIds.filter { historicalOrderedIds.contains(it) } !=
      historicalOrderedIds.filter { incomingOrderedIds.contains(it) }

    val desiredList = if (clientReordered) {
      incomingStrategyUpdates.mapNotNull { newStrategy ->
        originalSharedStategyList.find { it.rolloutStrategy.id == newStrategy.strategyId } }
        .toMutableList()
    } else {
      placeAddedStrategies(originalSharedStategyList, incomingOrderedIds, historicalOrderedIds.toSet()) {
        it.rolloutStrategy.id
      }
    }

    // keep every strategy the client didn't send. Anything it removed from the version it loaded has already been
    // deleted above, so what is left was attached by someone else after the client loaded its copy (e.g. a stale
    // page saving a lock change). Leaving it out here would delete it, as the list is orphan-removed.
    val desiredIds = desiredList.map { it.rolloutStrategy.id }.toSet()
    desiredList.addAll(originalSharedStategyList.filter { !desiredIds.contains(it.rolloutStrategy.id) })

    val desiredOrderedIds = desiredList.map { it.rolloutStrategy.id }

    // compared with what is attached now (not the client's historical copy), so any change of order this save would
    // make needs permission to change values
    if (desiredOrderedIds != currentOrderedIds) {
      if (!personCanChangeValues) {
        log.debug("trying to reorder strategies and no change value permission")
        throw FeatureApi.NoAppropriateRole()
      }
      addToStrategyReorders(strategyUpdates, desiredList.map { InternalFeatureApi.toRolloutStrategy(it) }.toMutableList(),
        historical.map { appStrategyToRolloutStrategyForReporting(it, foundApplicationStrategies) })

      changed = true
    }

    if (changed && existingDbFeatureValue.isLocked && !lockChanged) {
      throw FeatureApi.LockedException()
    }

    // now the desiredList has been ordered according to the incoming strategies but picked from the
    // list of DbStrategyForFeatureValue's - stamp that order onto each row so it survives a reload
    desiredList.forEachIndexed { pos, strategy -> strategy.sortOrder = pos }

    existingDbFeatureValue.sharedRolloutStrategies = desiredList

    strategyUpdates.hasChanged = changed

    return strategyUpdates
  }

  fun updateSelectivelyPortfolioRolloutStrategies(
    person: PersonFeaturePermission,
    featureValue: FeatureValue,
    historicalFeatureValueVersion: DbFeatureValueVersion,
    existingDbFeatureValue: DbFeatureValue,
    lockChanged: Boolean,
    portfolioId: UUID
  ): MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy> {
    val strategyUpdates = MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>()

    val incomingStrategyUpdates = featureValue.portfolioStrategyInstances ?: return strategyUpdates

    var changed = false
    val personCanChangeValues = person.hasChangeValueRole()
    val valueType = existingDbFeatureValue.feature.valueType

    val historical = historicalFeatureValueVersion.sharedPortfolioRolloutStrategies.toList()
    val existing = existingDbFeatureValue.sharedPortfolioRolloutStrategies.map { srs ->
      SharedRolloutStrategyVersion(srs.rolloutStrategy.id, srs.rolloutStrategy.version, true, srs.value, srs.percentageOverride)
    }.toMutableList()
    val originalSharedStategyList = existingDbFeatureValue.sharedPortfolioRolloutStrategies

    // we need a map of the existing strategies in the historical version, and as we
    // loop over the passed strategies, we will detect if they are in  the map and if so, remove them.
    // this leaves us with a map of strategies in the historical entry that are deleted.
    val strategiesToDelete = historical.map { it.strategyId }.associateBy { it }.toMutableMap()

    // allows us to keep track of them
    val foundPortfolioStrategies = mutableMapOf<UUID, DbPortfolioRolloutStrategy>()

    for ((index, unresolvedIncomingStrategy) in incomingStrategyUpdates.withIndex()) {
      if (unresolvedIncomingStrategy == null) continue

      val portfolioStrategy =
        QDbPortfolioRolloutStrategy().portfolio.id.eq(portfolioId).whenArchived.isNull.id.eq(unresolvedIncomingStrategy.strategyId).findOne()
          ?: run {
            // archived (archiving already detached it) or unknown: the client didn't delete it, so it must not
            // count as a deletion, or a stale save by someone who can only lock/unlock would be refused
            strategiesToDelete.remove(unresolvedIncomingStrategy.strategyId)
            continue
          }

      foundPortfolioStrategies[portfolioStrategy.id] = portfolioStrategy

      val incomingSharedStrategy =  toSharedPortfolioRolloutStrategyVersion(portfolioStrategy, unresolvedIncomingStrategy)

      // we are tracking strategies which don't turn up from the client update, if this one turned up, remove it from the delete list
      strategiesToDelete.remove(portfolioStrategy.id)

      // does the strategy we have been passed exist in the historical strategy list?
      val historicalStrategy = historical.find { it.strategyId == portfolioStrategy.id }

      // is this strategy  new? if so, it won't be in the list. the client adds ids, but only to associate
      // errors - we need to make sure they adhere to our rules now
      if (historicalStrategy == null) { // strategy.id == null || <- can never be because we removed all the null ones in rationaliseStrategyIdsAndAttributeIds
        if (!personCanChangeValues) {
          log.debug("trying to add strategy and no permission")
          throw FeatureApi.NoAppropriateRole()
        }

        changed = true

        val added = DbPortfolioStrategyForFeatureValue.Builder().rolloutStrategy(portfolioStrategy).enabled(true).value(incomingSharedStrategy.value?.toString())
          .percentageOverride(incomingSharedStrategy.getpOride())
          .build()
        if (index >= existing.size) {
          existing.add(incomingSharedStrategy)
          originalSharedStategyList.add(added)
        } else {
          // try and insert this new strategy where they have placed it
          existing.add(index, incomingSharedStrategy)
          originalSharedStategyList.add(index, added)
        }

        addToStrategyUpdates(
          type = "added",
          newStrategy = portfolioStrategyToRolloutStrategyForReporting(incomingSharedStrategy, foundPortfolioStrategies),
          strategyUpdates = strategyUpdates
        )
      } else {
        // its the same as the HISTORICAL one, then we have to assume that they haven't changed it, so we skip it
        if (sameSharedStrategy(incomingSharedStrategy, historicalStrategy, valueType)) {
          continue
        }

        // if this criteria matches, they have changed one that has been deleted, so thats a locking issue
        val currentStrategy = existing.find { it.strategyId == unresolvedIncomingStrategy.strategyId }
        if (currentStrategy == null) { // historically it existed, but its been deleted, so ignore it
          log.debug("feature value strategy was deleted")
          throw OptimisticLockingException() // it's been deleted
        }

        // now we have to detect if they have changed it
        // if the strategy is the same as the CURRENT one - it doesn't matter if they changed it, its the same as the current one
        if (sameSharedStrategy(incomingSharedStrategy, currentStrategy, valueType)) {
          continue
        }

        // when they changed it against their historical copy, is it the same as the current version?
        if (sameSharedStrategy(historicalStrategy, currentStrategy, valueType)) { // it hasn't changed from the historical one
          if (!personCanChangeValues) {
            log.debug("trying to add strategy and no permission")
            throw FeatureApi.NoAppropriateRole()
          }

          // ok - its all good to replace this one
          changed = true
          val pos = existing.indexOfFirst { it.strategyId == unresolvedIncomingStrategy.strategyId }
          existing[pos] = incomingSharedStrategy
          originalSharedStategyList[pos] = DbPortfolioStrategyForFeatureValue.Builder().rolloutStrategy(portfolioStrategy)
            .enabled(true).value(incomingSharedStrategy.value?.toString()).percentageOverride(incomingSharedStrategy.getpOride()).build()

          addToStrategyUpdates(
            type = "changed",
            newStrategy = portfolioStrategyToRolloutStrategyForReporting(incomingSharedStrategy, foundPortfolioStrategies),
            oldStrategy = portfolioStrategyToRolloutStrategyForReporting(historicalStrategy, foundPortfolioStrategies),
            strategyUpdates = strategyUpdates
          )
        } else {
          throw OptimisticLockingException() // it has changed since its history and user wants to change it again
        }
      }
    }

    // now we have to modify the _actual_ list that is attached to this feature value
    if (strategiesToDelete.isNotEmpty()) {
      if (!personCanChangeValues) {
        log.debug("trying to delete strategies and no permission")
        throw FeatureApi.NoAppropriateRole()
      }

      // remove all strategies where the strategy-id is in  the "to-delete" column
      originalSharedStategyList.removeIf { strategy ->
        // cache this as we need it for the historical mapping
        foundPortfolioStrategies[strategy.rolloutStrategy.id] = strategy.rolloutStrategy

        val todel = strategiesToDelete.containsKey(strategy.rolloutStrategy.id)
        if (todel) {
          // only a strategy actually removed is a change: a kept one isn't
          changed = true
          addToStrategyUpdates(type = "deleted",
            oldStrategy = InternalFeatureApi.toRolloutStrategy(strategy),
            strategyUpdates = strategyUpdates)
        }
        todel
      }
    }

    // none of the above checks if we simply _reordered_ the existing list of strategies, so now we need do check that
    // ok, now just honour the order of the incoming strategies and keep track if they actually changed

    // at this point, originalSharedStategyList contains all of the strategies but not in any particular order

    // this maps all the incoming updates to their now DbStrategyForFeatureValue variants
    // the strategies attached now, after this update's own additions and deletions
    val currentOrderedIds = originalSharedStategyList.map { it.rolloutStrategy.id }

    // did the client change the order of the strategies it loaded? if not, the order attached now stands (someone
    // else may have reordered them since the client loaded its copy)
    val incomingOrderedIds = incomingStrategyUpdates.mapNotNull { it?.strategyId }
    val historicalOrderedIds = historical.map { it.strategyId }
    val clientReordered = incomingOrderedIds.filter { historicalOrderedIds.contains(it) } !=
      historicalOrderedIds.filter { incomingOrderedIds.contains(it) }

    val desiredList = if (clientReordered) {
      incomingStrategyUpdates.mapNotNull { newStrategy ->
        originalSharedStategyList.find { it.rolloutStrategy.id == newStrategy.strategyId } }
        .toMutableList()
    } else {
      placeAddedStrategies(originalSharedStategyList, incomingOrderedIds, historicalOrderedIds.toSet()) {
        it.rolloutStrategy.id
      }
    }

    // keep every strategy the client didn't send. Anything it removed from the version it loaded has already been
    // deleted above, so what is left was attached by someone else after the client loaded its copy (e.g. a stale
    // page saving a lock change). Leaving it out here would delete it, as the list is orphan-removed.
    val desiredIds = desiredList.map { it.rolloutStrategy.id }.toSet()
    desiredList.addAll(originalSharedStategyList.filter { !desiredIds.contains(it.rolloutStrategy.id) })

    val desiredOrderedIds = desiredList.map { it.rolloutStrategy.id }

    // compared with what is attached now (not the client's historical copy), so any change of order this save would
    // make needs permission to change values
    if (desiredOrderedIds != currentOrderedIds) {
      if (!personCanChangeValues) {
        log.debug("trying to reorder strategies and no change value permission")
        throw FeatureApi.NoAppropriateRole()
      }
      addToStrategyReorders(strategyUpdates, desiredList.map { InternalFeatureApi.toRolloutStrategy(it) }.toMutableList(),
        historical.map { portfolioStrategyToRolloutStrategyForReporting(it, foundPortfolioStrategies) })

      changed = true
    }

    if (changed && existingDbFeatureValue.isLocked && !lockChanged) {
      throw FeatureApi.LockedException()
    }

    // now the desiredList has been ordered according to the incoming strategies but picked from the
    // list of DbStrategyForFeatureValue's - stamp that order onto each row so it survives a reload
    desiredList.forEachIndexed { pos, strategy -> strategy.sortOrder = pos }

    existingDbFeatureValue.sharedPortfolioRolloutStrategies = desiredList

    strategyUpdates.hasChanged = changed

    return strategyUpdates
  }

  private fun appStrategyToRolloutStrategyForReporting(sharedRolloutStrategyVersion: SharedRolloutStrategyVersion,
                                                       appStrategies: Map<UUID,DbApplicationRolloutStrategy>): RolloutStrategy {
    val appStrategy = appStrategies[sharedRolloutStrategyVersion.strategyId] ?: QDbApplicationRolloutStrategy().id.eq(sharedRolloutStrategyVersion.strategyId).findOne()!!
    return RolloutStrategy().id(appStrategy.shortUniqueCode).name(appStrategy.name).value(sharedRolloutStrategyVersion.value).disabled(false)
      .attributes(appStrategy.strategy.attributes)
      .percentage(sharedRolloutStrategyVersion.getpOride() ?: appStrategy.strategy.percentage)
      .percentageAttributes(appStrategy.strategy.percentageAttributes)
  }

  private fun portfolioStrategyToRolloutStrategyForReporting(sharedRolloutStrategyVersion: SharedRolloutStrategyVersion,
                                                          appStrategies: Map<UUID, DbPortfolioRolloutStrategy>): RolloutStrategy {
    val appStrategy = appStrategies[sharedRolloutStrategyVersion.strategyId] ?: QDbPortfolioRolloutStrategy().id.eq(sharedRolloutStrategyVersion.strategyId).findOne()!!
    return RolloutStrategy().id(appStrategy.shortUniqueCode)
      .name(appStrategy.name).value(sharedRolloutStrategyVersion.value).disabled(false)
      .attributes(appStrategy.strategy.attributes)
      .percentage(sharedRolloutStrategyVersion.getpOride() ?: appStrategy.strategy.percentage)
      .percentageAttributes(appStrategy.strategy.percentageAttributes)
  }

  /**
   * The order attached now, with each strategy the client added (one not in the version it loaded) moved to where the
   * client placed it: just before the strategy that follows it in the client's list, or just after the one before it
   * if it came last. They were inserted at the client's index, but that is out once the client's deletions are made,
   * or when someone else attached a strategy since the client loaded its copy.
   */
  private fun <T, ID> placeAddedStrategies(
    current: List<T>,
    incomingOrderedIds: List<ID>,
    historicalIds: Set<ID>,
    strategyId: (T) -> ID
  ): MutableList<T> {
    val result = current.toMutableList()
    fun positionOf(id: ID) = result.indexOfFirst { strategyId(it) == id }.takeIf { it >= 0 }

    // from the last, so a strategy that follows an added one is already where it belongs
    for (i in incomingOrderedIds.indices.reversed()) {
      val id = incomingOrderedIds[i]
      if (historicalIds.contains(id)) continue
      val strategy = positionOf(id)?.let { result.removeAt(it) } ?: continue

      val before = incomingOrderedIds.drop(i + 1).firstNotNullOfOrNull { positionOf(it) }
      // only one the client loaded: an added one before this hasn't been placed yet
      val after = incomingOrderedIds.take(i).reversed().filter { historicalIds.contains(it) }
        .firstNotNullOfOrNull { positionOf(it) }

      when {
        before != null -> result.add(before, strategy)
        after != null -> result.add(after + 1, strategy)
        else -> result.add(strategy)
      }
    }

    return result
  }

  /**
   * The value of a shared strategy is stored (and so held in the current and historical copies) as a string, but a
   * client reads it back typed (e.g. a boolean), so compare what the values mean: otherwise every strategy sent back
   * unchanged looks changed, which needs permission to change values (so someone who can only lock can't lock).
   */
  private fun sameSharedStrategy(
    a: SharedRolloutStrategyVersion, b: SharedRolloutStrategyVersion, valueType: FeatureValueType
  ): Boolean =
    a.strategyId == b.strategyId && a.version == b.version && a.isEnabled == b.isEnabled &&
      comparable(a.value, valueType) == comparable(b.value, valueType) && a.getpOride() == b.getpOride()

  private fun toSharedApplicationRolloutStrategyVersion(
    appStrategy: DbApplicationRolloutStrategy,
    incomingStrategyUpdate: RolloutStrategyInstance
  ): SharedRolloutStrategyVersion {
    return SharedRolloutStrategyVersion(appStrategy.id, appStrategy.version, true, incomingStrategyUpdate.value, incomingStrategyUpdate.percentageOverride)
  }

  private fun toSharedPortfolioRolloutStrategyVersion(
    portfolioStrategy: DbPortfolioRolloutStrategy,
    incomingStrategyUpdate: RolloutStrategyInstance
  ): SharedRolloutStrategyVersion {
    return SharedRolloutStrategyVersion(portfolioStrategy.id, portfolioStrategy.version, true, incomingStrategyUpdate.value, incomingStrategyUpdate.percentageOverride)
  }

  /**
   * here deleting and adding new ones isn't the issue. the issue is checking for updates to existing ones, and
   * we need to treat them the same as we do for a "default value".
   */
  fun updateSelectivelyRolloutStrategies(
    person: PersonFeaturePermission,
    featureValue: FeatureValue,
    historical: DbFeatureValueVersion,
    existing: DbFeatureValue,
    lockChanged: Boolean
  ): MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy> {
    val strategyUpdates = MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>()
    var changed = false
    val personCanChangeValues = person.hasChangeValueRole()
    val valueType = existing.feature.valueType

    val historicalStrategies = historical.rolloutStrategies.toList() // not mutable
    val existingStrategies = existing.rolloutStrategies.toMutableList()

    featureValue.rolloutStrategies?.let { strategies ->
      rationaliseStrategyIdsAndAttributeIds(strategies)

      // we need a map of the existing strategies in the historical version, and as we
      // loop over the passed strategies, we will detect if they are in  the map and if so, remove them.
      // this leaves us with a map of strategies in the historical entry that are deleted.
      val strategiesToDelete = historicalStrategies.map { it.id }.associateBy { it }.toMutableMap()

      for ((index, strategy) in strategies.withIndex()) {
        // we found this one, so remove it from the list
        strategiesToDelete.remove(strategy.id)

        // if the id = null, then there won't be one, otherwise try and match it
        val historicalStrategy = historicalStrategies.find { it.id == strategy.id }

        // is this strategy  new? if so, it won't be in the list. the client adds ids, but only to associate
        // errors - we need to make sure they adhere to our rules now
        if (historicalStrategy == null) { // strategy.id == null || <- can never be because we removed all the null ones in rationaliseStrategyIdsAndAttributeIds
          if (!personCanChangeValues) {
            log.debug("trying to add strategy and no permission")
            throw FeatureApi.NoAppropriateRole()
          }

          changed = true
          if (index >= existingStrategies.size) {
            existingStrategies.add(strategy)
          } else {
            // try and insert this new strategy where they have placed it
            existingStrategies.add(index, strategy)
          }
          addToStrategyUpdates(type = "added", newStrategy = strategy, strategyUpdates = strategyUpdates)
        } else {
          // its the same as the HISTORICAL one, then we have to assume that they haven't changed it, so we skip it
          if (comparable(strategy, valueType) == comparable(historicalStrategy, valueType)) {
            continue
          }

          // if this criteria matches, they have changed one that has been deleted, so thats a locking issue
          val currentStrategy = existingStrategies.find { it.id == strategy.id }
          if (currentStrategy == null) { // historically it existed, but its been deleted, so ignore it
            log.debug("feature value strategy was deleted")
            throw OptimisticLockingException() // it's been deleted
          }

          // now we have to detect if they have changed it
          // if the strategy is the same as the CURRENT one - it doesn't matter if they changed it, its the same as the current one
          if (comparable(strategy, valueType) == comparable(currentStrategy, valueType)) {
            continue
          }

          // when they changed it against their historical copy, is it the same as the current version?
          if (comparable(historicalStrategy, valueType) == comparable(currentStrategy, valueType)) { // it hasn't changed from the historical one
            if (!personCanChangeValues) {
              log.debug("trying to add strategy and no permission")
              throw FeatureApi.NoAppropriateRole()
            }

            // ok - its all good to replace this one
            changed = true
            existingStrategies[existingStrategies.indexOfFirst { it.id == strategy.id }] = strategy
            if (strategy.id!!.length > Conversions.strategyIdLength) {
              var newId = Conversions.strategyCodeGenerator()
              while (existingStrategies.any { it.id == newId } || historicalStrategies.any { it.id == newId }) {
                newId = Conversions.strategyCodeGenerator()
              }
              strategy.id = newId
            }
            addToStrategyUpdates(
              type = "changed",
              newStrategy = strategy,
              oldStrategy = historicalStrategy,
              strategyUpdates = strategyUpdates
            )
          } else {
            throw OptimisticLockingException() // it has changed since its history and user wants to change it again
          }
        }
      }

      if (strategiesToDelete.isNotEmpty()) {
        if (!personCanChangeValues) {
          log.debug("trying to delete strategies and no permission")
          throw FeatureApi.NoAppropriateRole()
        }

        // Collect strategies to delete and add to the strategy updates list
        existingStrategies.filter { existing -> strategiesToDelete.contains(existing.id) }
          .forEach { strategyToDelete ->
            changed = true
            existingStrategies.remove(strategyToDelete)
            addToStrategyUpdates(type = "deleted", oldStrategy = strategyToDelete, strategyUpdates = strategyUpdates)
          }
      }

      // did the client change the order of the strategies it loaded? if not, the order there now stands (someone else
      // may have reordered them since the client loaded its copy)
      val incomingOrderedIds = strategies.map { it.id }
      val historicalOrderedIds = historicalStrategies.map { it.id }
      val clientReordered = incomingOrderedIds.filter { historicalOrderedIds.contains(it) } !=
        historicalOrderedIds.filter { incomingOrderedIds.contains(it) }

      val newlyOrderedList = if (clientReordered) {
        strategies.mapNotNull { newStrategy -> existingStrategies.find { it.id == newStrategy.id } }.toMutableList()
      } else {
        placeAddedStrategies(existingStrategies, incomingOrderedIds, historicalOrderedIds.toSet()) { it.id }
      }
      val newlyOrderedListIds = newlyOrderedList.map { it.id }
      newlyOrderedList.addAll(existingStrategies.filter { !newlyOrderedListIds.contains(it.id) })
      val reorderedList = newlyOrderedList.map { it.id }

      // compared with what is there now (not the client's historical copy), so any change of order this save would make
      // needs permission to change values, whatever version it says it was made from
      if (existingStrategies.map { it.id } != reorderedList) {
        if (!personCanChangeValues) {
          log.debug("trying to reorder strategies and no change value permission")
          throw FeatureApi.NoAppropriateRole()
        }
        // otherwise it is only where a strategy the client added went, which is reported as added
        if (clientReordered) {
          addToStrategyReorders(strategyUpdates, newlyOrderedList, historicalStrategies)
          changed = true
        }
      }

      existing.rolloutStrategies = newlyOrderedList
    }

    if (changed && existing.isLocked && !lockChanged) {
      throw FeatureApi.LockedException()
    }

    return strategyUpdates
  }

  private fun addToStrategyUpdates(
    strategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
    type: String, newStrategy: RolloutStrategy? = null, oldStrategy: RolloutStrategy? = null
  ) {
    strategyUpdates.hasChanged = true
    val rollingStrategyUpdate = RolloutStrategyUpdate(type = type, new = newStrategy, old = oldStrategy)
    strategyUpdates.updated.add(rollingStrategyUpdate)
  }

  private fun addToStrategyReorders(
    strategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
    reordered: MutableList<RolloutStrategy>, previous: List<RolloutStrategy>
  ) {
    strategyUpdates.hasChanged = true
    strategyUpdates.reordered = reordered
    strategyUpdates.previous = previous
  }

  private fun <T> updateSingleFeatureValueUpdate(
    featureValueUpdate: SingleFeatureValueUpdate<T>, updated: T, previous: T
  ): SingleFeatureValueUpdate<T> {
    featureValueUpdate.hasChanged = true
    featureValueUpdate.updated = updated
    featureValueUpdate.previous = previous
    return featureValueUpdate
  }

  /**
   * What we are trying to achieve is that if someone changes the value from what it was on the historical value
   * and the value hasn't changed between the historical value and the current value, then we can accept the change.
   */
  fun updateSelectivelyDefaultValue(
    feature: DbApplicationFeature,
    featureValue: FeatureValue,
    historical: DbFeatureValueVersion,
    existing: DbFeatureValue,
    person: PersonFeaturePermission,
    lockChanged: Boolean
  ): SingleNullableFeatureValueUpdate<String?> {
    val defaultValueUpdate = SingleNullableFeatureValueUpdate<String?>()
    val defaultValueChanged: String? = convertFeatureValueToDefaultValue(featureValue, feature.valueType)

    val sent = comparable(defaultValueChanged, feature.valueType)
    val current = comparable(existing.defaultValue, feature.valueType)
    val loaded = comparable(historical.defaultValue, feature.valueType)

    // they aren't changing this value, so skip out
    if (sent == current) {
      return defaultValueUpdate // nothing is changing, don't worry about it
    }

    // if it changed from the historical version
    if (sent == loaded) {
      return defaultValueUpdate
    }
    // it didn't change between the  historical version and the current version?
    if (loaded == current) {
      if (existing.isLocked && !lockChanged) { // if its locked and we didn't change it to locked, we have to reject this change
        log.debug("feature value is locked, you cannot change it")
        throw FeatureApi.LockedException() // not really? its just locked so you can't change it
      }

      // as the value is different from the historical one, and the historical one is the _same_ as the current one
      // there must be an update, so we now check permissions
      if (!person.hasChangeValueRole()) {
        log.debug("Attempted to change value and has no permission")
        throw FeatureApi.NoAppropriateRole()
      }

      existing.defaultValue = defaultValueChanged

      defaultValueUpdate.hasChanged = true
      defaultValueUpdate.updated = defaultValueChanged
      defaultValueUpdate.previous = historical.defaultValue
      return defaultValueUpdate
    }

    // someone changed it in the meantime so they can't change it
    throw OptimisticLockingException()
  }

  // if they  are trying to change the locked status from the version they were on
  // AND it is also changing on the current version  then we  need to check if they can
  // change locked  permissions and reject them if they can't.
  // if they aren't changing the lock value from what it used to be, or they are changing it to
  // the value it currently is, it doesn't matter
  fun updateSelectivelyLocked(
    featureValue: FeatureValue,
    historical: DbFeatureValueVersion,
    existing: DbFeatureValue,
    person: PersonFeaturePermission
  ): SingleFeatureValueUpdate<Boolean> {
    val lockUpdate = SingleFeatureValueUpdate(updated = false, previous = false)
    val updatedValue = featureValue.locked
    if (updatedValue == existing.isLocked) {
      return lockUpdate
    }

    // if we changed the value from the historical version
    if (updatedValue != historical.isLocked) {
      // if the existing version is the same as the locked version, we can continue to check
      if (existing.isLocked == historical.isLocked) {
        if (updatedValue && !person.hasLockRole()) {
          log.debug("User is trying to lock a feature value and does not have lock permission")
          throw FeatureApi.NoAppropriateRole()
        }
        if (!updatedValue && !person.hasUnlockRole()) {
          log.debug("User is trying to unlock feature  value and does not have permission")
          throw FeatureApi.NoAppropriateRole()
        }

        existing.isLocked = updatedValue

        return updateSingleFeatureValueUpdate(lockUpdate, updatedValue, historical.isLocked)
      } else {
        // i can't actually see how this can happen
        throw OptimisticLockingException()
      }
    } // else didn't change it

    return lockUpdate
  }




  /**
   * The update for a value with no history to compare against (one saved before history was kept). The admin UI
   * sends the whole value and changes both, so for it this is the original logic. The test SDK changes only the value
   * or only the lock, and sends nothing else: so the value changes only when [changingDefaultValue], the lock only
   * when [updatingLock], and strategies only when they are sent. Retired stays as it is when it isn't sent, and is
   * otherwise sent as it is stored, unless it is being changed: as with a value that has history, changing it on a
   * locked value (one not unlocked in the same update) is refused. So is changing its value or strategies, or changing
   * any of them without the role for it.
   */
  @Throws(FeatureApi.NoAppropriateRole::class, FeatureApi.LockedException::class)
  private fun updateFeatureValue(
    featureValue: FeatureValue,
    person: PersonFeaturePermission,
    dbFeatureValue: DbFeatureValue,
    valueType: FeatureValueType,
    dbPerson: DbPerson,
    changingDefaultValue: Boolean,
    updatingLock: Boolean,
    throughLock: Boolean
  ) {
    // a locked value can only be changed by someone unlocking it in the same update, or through its lock, which the
    // person has been checked for
    val unlocking = throughLock ||
      (updatingLock && java.lang.Boolean.FALSE == featureValue.locked && person.hasUnlockRole())
    val canChangeValue = changingDefaultValue && person.hasChangeValueRole() &&
      (!dbFeatureValue.isLocked || unlocking)

    val retired = featureValue.retired ?: dbFeatureValue.retired
    val changingRetired = retired != dbFeatureValue.retired
    val changingValue = changingDefaultValue && valueOrStrategiesDiffer(featureValue, dbFeatureValue, valueType)
    if (changingRetired || changingValue) {
      // trying to unlock it without the role for that is refused as such, as it is for a value that has history
      if (dbFeatureValue.isLocked && updatingLock && java.lang.Boolean.FALSE == featureValue.locked && !unlocking) {
        log.debug("trying to unlock a feature value and no permission")
        throw FeatureApi.NoAppropriateRole()
      }
      if (dbFeatureValue.isLocked && !unlocking) {
        log.debug("feature value is locked, its value, strategies and retired flag cannot be changed")
        throw FeatureApi.LockedException()
      }
      if (changingValue && !person.hasChangeValueRole()) {
        log.debug("trying to change value or strategies and no permission")
        throw FeatureApi.NoAppropriateRole()
      }
      if (changingRetired && !person.hasRetireRole()) {
        log.debug("trying to change retired and no permission")
        throw FeatureApi.NoAppropriateRole()
      }
    }

    if (canChangeValue) {
      dbFeatureValue.defaultValue = convertFeatureValueToDefaultValue(featureValue, valueType)
      if (featureValue.rolloutStrategies != null) {
        dbFeatureValue.rolloutStrategies = convertStrategiesToDbFeatureValueStrategies(featureValue)
      }
      if (featureValue.rolloutStrategyInstances != null) {
        // this should only hit on the 1st try around.
        dbFeatureValue.sharedRolloutStrategies =
          updateSharedRolloutStrategies(featureValue, dbFeatureValue, dbFeatureValue.feature.parentApplication.id)
      }
      if (featureValue.portfolioStrategyInstances != null) {
        dbFeatureValue.sharedPortfolioRolloutStrategies =
          updateSharedPortfolioStrategies(featureValue, dbFeatureValue, dbFeatureValue.feature.parentApplication.portfolio.id)
      }
    }

    // change locked before changing value, as may not be able to change value if locked
    if (updatingLock) {
      val newValue = convertUtils.safeConvert(featureValue.locked)
      if (newValue != dbFeatureValue.isLocked) {
        if (!newValue && person.hasUnlockRole()) {
          dbFeatureValue.isLocked = false
        } else if (newValue && person.hasLockRole()) {
          dbFeatureValue.isLocked = true
        } else {
          throw FeatureApi.NoAppropriateRole()
        }
      }
    }

    dbFeatureValue.whoUpdated = dbPerson
    dbFeatureValue.retired = retired
  }

  /**
   * Is the value, or are any strategies that were sent, different from what is stored?
   */
  private fun valueOrStrategiesDiffer(
    featureValue: FeatureValue, existing: DbFeatureValue, valueType: FeatureValueType
  ): Boolean {
    return comparable(convertFeatureValueToDefaultValue(featureValue, valueType), valueType) !=
        comparable(existing.defaultValue, valueType) ||
      featureValue.rolloutStrategies?.let { sent ->
        sent.map { comparable(it, valueType) } != existing.rolloutStrategies.map { comparable(it, valueType) }
      } ?: false ||
      featureValue.rolloutStrategyInstances?.let { sent ->
        sent.map { comparable(it, valueType) } != existing.sharedRolloutStrategies.map {
          Triple(it.rolloutStrategy.id, comparable(it.value, valueType), it.percentageOverride)
        }
      } ?: false ||
      featureValue.portfolioStrategyInstances?.let { sent ->
        sent.map { comparable(it, valueType) } != existing.sharedPortfolioRolloutStrategies.map {
          Triple(it.rolloutStrategy.id, comparable(it.value, valueType), it.percentageOverride)
        }
      } ?: false
  }

  /**
   * A value in a form that is equal whenever it is the same value to the person who reads it and sends it back: 5, 5.0
   * and 5.00 are one number, and a boolean that was never set is read as false.
   */
  private fun comparable(value: Any?, valueType: FeatureValueType): Any? {
    val text = value?.toString()
    return when (valueType) {
      FeatureValueType.BOOLEAN -> text ?: "false"
      FeatureValueType.NUMBER -> text?.toBigDecimalOrNull()?.stripTrailingZeros() ?: text
      FeatureValueType.STRING, FeatureValueType.JSON -> text
    }
  }

  private fun comparable(strategy: RolloutStrategyInstance, valueType: FeatureValueType) =
    Triple(strategy.strategyId, comparable(strategy.value, valueType), strategy.percentageOverride)

  // everything else about the strategy has to be equal as it is
  private fun comparable(strategy: RolloutStrategy, valueType: FeatureValueType): RolloutStrategy =
    strategy.copy().value(comparable(strategy.value, valueType))

  private fun updateSharedPortfolioStrategies(
    featureValue: FeatureValue,
    dbFeatureValue: DbFeatureValue,
    portfolioId: UUID
  ): MutableList<DbPortfolioStrategyForFeatureValue> {
    val existing = dbFeatureValue.sharedPortfolioRolloutStrategies.associateBy { it.rolloutStrategy.id }

    val sent = featureValue.portfolioStrategyInstances ?: listOf()
    // only strategies being newly attached have to be in this portfolio and not archived
    val added = convertPortfolioStrategiesToSharedStrategies(
      dbFeatureValue, sent.filter { existing[it.strategyId] == null }, portfolioId
    ).associateBy { it.rolloutStrategy.id }

    // in the order they were sent, keeping the rows of the ones already attached
    return sent.mapIndexedNotNull { pos, s ->
      existing[s.strategyId]?.also {
        it.value = s.value?.toString()
        it.percentageOverride = s.percentageOverride
        it.sortOrder = pos
      } ?: added[s.strategyId]?.also { it.sortOrder = pos }
    }.toMutableList()
  }

  private fun updateSharedRolloutStrategies(
    featureValue: FeatureValue,
    dbFeatureValue: DbFeatureValue,
    appId: UUID
  ): MutableList<DbStrategyForFeatureValue> {
    val updatedStrategies = featureValue.rolloutStrategyInstances?.toMutableList() ?: mutableListOf()
    val existing = dbFeatureValue.sharedRolloutStrategies.toMutableList()
    val newList = mutableListOf<DbStrategyForFeatureValue>()

    // we have to preserve this new order, so we do it in the order they give us
    updatedStrategies.forEachIndexed { pos, s ->
      val match = existing.find { strategy -> strategy.rolloutStrategy.id == s.strategyId }
      if (match != null) { // already in the list
        match.value = s.value?.toString()
        match.percentageOverride = s.percentageOverride
        match.sortOrder = pos
        newList.add(match)
      } else { // new shared strategy reference
        QDbApplicationRolloutStrategy().application.id.eq(appId).whenArchived.isNull.id.eq(s.strategyId).findOne()
          ?.let { foundAppStrategy ->
            newList.add(
              DbStrategyForFeatureValue.Builder().featureValue(dbFeatureValue)
                .rolloutStrategy(foundAppStrategy).value(s.value?.toString())
                .percentageOverride(s.percentageOverride).enabled(true).sortOrder(pos).build()
            )
          }
      }
    }

    return newList
  }

  override fun updateMissingFeatureValueForEnvironment(
    eid: UUID, key: String, featureValue: FeatureValue,
    person: PersonFeaturePermission,
    changingDefaultValue: Boolean,
    updatingLock: Boolean,
    keepRetired: Boolean,
  ): FeatureValue? {
    // someone who can change nothing has no reason to have the value made
    if (!person.hasWriteRole()) {
      log.debug("roles {} are not enough to change {} in environment {}", person, key, eid)
      throw FeatureApi.NoAppropriateRole()
    }

    val environ = QDbEnvironment().id.eq(eid).whenArchived.isNull.findOne() ?: return null
    val dbPerson = convertUtils.byPerson(person.person) ?: return null
    val appFeature = QDbApplicationFeature()
      .key.eq(key)
      .whenArchived.isNull
      .parentApplication.id.eq(environ.parentApplication.id)
      .findOne() ?: return null

    // made, or found made by someone else since the caller looked: either way it is a change they haven't seen
    val created = try {
      makeMissingFeatureValue(appFeature, environ, dbPerson)
    } catch (e: DuplicateKeyException) {
      null
    } ?: throw OptimisticLockingException()

    featureValue.id(created.id).version(created.version)
    // what the caller didn't send stays as the value was made
    if (featureValue.locked == null) featureValue.locked(created.isLocked)
    if (keepRetired || featureValue.retired == null) featureValue.retired(created.retired)

    return onlyUpdateFeatureValueForEnvironment(featureValue, person, created, changingDefaultValue, updatingLock)
  }

  /**
   * Committed on its own, whatever transaction the caller is in: the change made to the value afterwards is saved in a
   * transaction of its own (see [saveAndPublish]), which can't see it until it is.
   *
   * It is published, and its "created" webhook sent, as it was made: Edge serves what is stored, and a webhook's
   * receiver knows of it, even if the caller's change is then refused or changes nothing (its environment's policy may lock it). A
   * change that is then made publishes, and sends an "updated" webhook, of its own.
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  private fun makeMissingFeatureValue(
    feature: DbApplicationFeature, environment: DbEnvironment, person: DbPerson
  ): DbFeatureValue? {
    val created = internalFeatureApi.createMissingFeatureValues(listOf(feature), environment, person).firstOrNull()
      ?: return null

    // a copy of its own, as the caller changes `created` before its change can be refused, and Edge's is read later on
    // another thread
    QDbFeatureValue().setPersistenceContextScope(PersistenceContextScope.QUERY).id.eq(created.id).findOne()?.let {
      publish(it)
      publishCreated(it)
    }

    return created
  }

  private fun publishCreated(made: DbFeatureValue) {
    publishChangesForMessaging(
      made,
      // not strictly a change, but it tells the other end exactly how the value starts
      SingleFeatureValueUpdate(hasChanged = true, updated = made.isLocked, previous = made.isLocked),
      SingleNullableFeatureValueUpdate(true, made.defaultValue, null),
      SingleFeatureValueUpdate(hasChanged = made.retired, updated = made.retired, previous = false),
      MultiFeatureValueUpdate(), MultiFeatureValueUpdate(), MultiFeatureValueUpdate(),
      SingleNullableFeatureValueUpdate(true, made.version, null),
      FeatureMessagingOperation.CREATE
    )
  }

  private fun convertPortfolioStrategiesToSharedStrategies(dfv: DbFeatureValue, portfolioStrategies: List<RolloutStrategyInstance>,
                                                           portfolioId: UUID): MutableList<DbPortfolioStrategyForFeatureValue> {
    val strategies = QDbPortfolioRolloutStrategy()
      .id.`in`(portfolioStrategies.map {it.strategyId}.toSet() )
      .portfolio.id.eq(portfolioId)
      .whenArchived.isNull
      .findList().associateBy { it.id }

    return portfolioStrategies
      .filter { strat -> strategies[strat.strategyId] != null }
      .mapIndexed { pos, it -> DbPortfolioStrategyForFeatureValue.Builder()
        .featureValue(dfv)
        .value(it.value?.toString())
        .percentageOverride(it.percentageOverride)
        .rolloutStrategy(strategies[it.strategyId])
        .enabled(true)
        .sortOrder(pos)
        .build()
      }.toMutableList()
  }

  private fun convertApplicationStrategiesToSharedStrategies(
    dfv: DbFeatureValue,
    sharedStrategies: List<RolloutStrategyInstance>,
    appId: UUID
  ): MutableList<DbStrategyForFeatureValue> {
    val strategies = QDbApplicationRolloutStrategy().id.`in`(sharedStrategies.map { it.strategyId }.toSet()).application.id.eq(appId).whenArchived.isNull.findList().associateBy { it.id }

    return sharedStrategies
      .filter { strat ->  strategies[strat.strategyId] != null }
      .mapIndexed { pos, it -> DbStrategyForFeatureValue.Builder()
        .featureValue(dfv)
        .value(it.value?.toString())
        .enabled(true)
        .percentageOverride(it.percentageOverride)
        .rolloutStrategy(strategies[it.strategyId])
        .sortOrder(pos)
        .build() }
      .toMutableList()
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  @Throws(OptimisticLockingException::class)
  override fun save(featureValue: DbFeatureValue, forceUpdate: Boolean) {
    saveOrRefuse(featureValue, forceUpdate)
  }

  private fun saveOrRefuse(featureValue: DbFeatureValue, forceUpdate: Boolean, source: FeatureValueChangeSource? = null) {
    try {
      internalFeatureApi.saveFeatureValue(featureValue, forceUpdate, source)
    } catch (e: OptimisticLockException) {
      // saved by someone else since it was read: a conflict for the caller, as when its version was already out of date
      log.debug("feature value {} was changed by someone else before it was saved", featureValue.id, e)
      throw OptimisticLockingException()
    }
  }

  /**
   * Published in the transaction it is saved in. A caller changing several values can be in a transaction of its own,
   * and if a later one is refused that rolls back, but this value stays saved, so Edge has to be sent it.
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  @Throws(OptimisticLockingException::class)
  private fun saveAndPublish(featureValue: DbFeatureValue) {
    saveOrRefuse(featureValue, true)
    publish(featureValue)
  }

  /**
   * As [saveAndPublish], but it is the caller's transaction that has to commit. The publish waits for that, as it always
   * waits for the transaction it is made in.
   */
  @Throws(OptimisticLockingException::class)
  private fun saveAndPublishInCurrentTransaction(featureValue: DbFeatureValue, source: FeatureValueChangeSource?) {
    saveOrRefuse(featureValue, true, source)
    publish(featureValue)
  }

  private fun publish(featureValue: DbFeatureValue) {
    log.trace("publishing update for {}", featureValue)
    cacheSource.publishFeatureChange(featureValue)
  }


  private fun convertStrategiesToDbFeatureValueStrategies(featureValue: FeatureValue): List<RolloutStrategy> {
    return featureValue.rolloutStrategies?.let { strategies ->
      rationaliseStrategyIdsAndAttributeIds(strategies)
      strategies
    } ?: listOf()
  }

  override fun rationaliseStrategyIdsAndAttributeIds(strategies: List<RolloutStrategy>): Boolean {
    var changes = false

    strategies.forEach { strategy ->
      if (strategy.id == null || strategy.id!!.length > Conversions.strategyIdLength) {
        var id = Conversions.strategyCodeGenerator()
        // make sure it is unique
        while (strategies.any { id == strategy.id }) {
          id = Conversions.strategyCodeGenerator()
        }
        changes = true
        strategy.id = id
      }

      strategy.attributes?.forEach { attribute ->
        if (attribute.id == null || attribute.id!!.length > Conversions.strategyIdLength) {
          var id = Conversions.strategyCodeGenerator()
          // make sure it is unique
          while (strategy.attributes!!.any { id == attribute.id }) {
            id = Conversions.strategyCodeGenerator()
          }

          changes = true
          attribute.id = id
        }
      }
    }

    return changes
  }

  private fun convertFeatureValueToDefaultValue(featureValue: FeatureValue, valueType: FeatureValueType): String? {
    when (valueType) {
      FeatureValueType.NUMBER -> {
        return featureValue.value?.toString() ?: featureValue.valueNumber?.toString()
      }

      FeatureValueType.STRING -> {
        return featureValue.value?.toString() ?: featureValue.valueString
      }

      FeatureValueType.JSON -> {
        return featureValue.value?.toString()  ?: featureValue.valueJson
      }

      FeatureValueType.BOOLEAN -> {
        val converted = featureValue.value?.toString() ?: (featureValue.valueBoolean?.toString() ?: "false")
        return if (BOOLEANY.contains(converted)) converted else "false"
      }
    }
  }

  /**
   * This happens because we have never published this record before, so we need to gather it all up into a
   * brand new message
   */
  private fun publishFirstRecord(
    existing: DbFeatureValue, featureValue: FeatureValue, wasRetired: Boolean,
    groupUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>, joined: JoinedUpdate?
  ) {
    val lockUpdate =
      SingleFeatureValueUpdate(hasChanged = featureValue.locked, updated = featureValue.locked, previous = false)
    val defaultValueUpdate = if (existing.feature.valueType == FeatureValueType.BOOLEAN)
      SingleNullableFeatureValueUpdate<String?>(
        hasChanged = existing.defaultValue !== "false",
        previous = "false",
        updated = existing.defaultValue
      )
    else SingleNullableFeatureValueUpdate<String?>(
      hasChanged = existing.defaultValue !== null,
      previous = null,
      updated = existing.defaultValue
    )
    val strategyUpdates = MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>()
    featureValue.rolloutStrategies?.let { rs ->
      strategyUpdates.hasChanged = rs.isNotEmpty()

      rs.forEach { strategy ->
        strategyUpdates.updated.add(RolloutStrategyUpdate(type = "added", new = strategy))
      }
    }
    val applicationStrategyUpdates = MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>()
    applicationStrategyUpdates.hasChanged = existing.sharedRolloutStrategies.isNotEmpty()
    existing.sharedRolloutStrategies.forEach { rsi ->
      applicationStrategyUpdates.updated.add(RolloutStrategyUpdate(type = "added", new = InternalFeatureApi.toRolloutStrategy(rsi)))
    }
    val portfolioStrategyUpdates = MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>()
    portfolioStrategyUpdates.hasChanged = existing.sharedPortfolioRolloutStrategies.isNotEmpty()
    existing.sharedPortfolioRolloutStrategies.forEach { rsi ->
      portfolioStrategyUpdates.updated.add(RolloutStrategyUpdate(type = "added", new = InternalFeatureApi.toRolloutStrategy(rsi)))
    }
    val retiredUpdate =
      SingleFeatureValueUpdate(hasChanged = existing.retired != wasRetired, updated = existing.retired, previous = wasRetired)
    publishChangesForMessaging(
      existing, lockUpdate, defaultValueUpdate, retiredUpdate, strategyUpdates,
      applicationStrategyUpdates, portfolioStrategyUpdates,
      SingleNullableFeatureValueUpdate(true, existing.version, null), // as saved: the client's version can be null
      FeatureMessagingOperation.CREATE,
      groupUpdates,
      joined
    )
  }

  private fun publishChangesForMessaging(
    featureValue: DbFeatureValue,
    lockUpdate: SingleFeatureValueUpdate<Boolean>,
    defaultValueUpdate: SingleNullableFeatureValueUpdate<String?>,
    retiredUpdate: SingleFeatureValueUpdate<Boolean>,
    strategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
    applicationStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
    portfolioStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy>,
    versionUpdate: SingleNullableFeatureValueUpdate<Long>,
    operation: FeatureMessagingOperation,
    featureGroupStrategyUpdates: MultiFeatureValueUpdate<RolloutStrategyUpdate, RolloutStrategy> = MultiFeatureValueUpdate(),
    // if this is set, the change is in a transaction still to commit, so nobody can be told of it yet
    joined: JoinedUpdate? = null
  ) {
    try {
      val featureMessagingParameter =
        FeatureMessagingParameter(
          featureValue,
          lockUpdate,
          defaultValueUpdate,
          retiredUpdate,
          strategyUpdates,
          applicationStrategyUpdates,
          portfolioStrategyUpdates,
          versionUpdate,
          featureGroupStrategyUpdates,
          operation = operation,
          source = joined?.source
        )
      val organizationId = convertUtils.organizationId()
      if (joined != null) {
        AfterCommit.run { publishMessage(featureMessagingParameter, organizationId) }
      } else {
        publishMessage(featureMessagingParameter, organizationId)
      }
    } catch (e: Exception) {
      log.error("Failed to publish feature messaging update {}", featureValue, e)
    }
  }

  private fun publishMessage(message: FeatureMessagingParameter, organizationId: UUID) {
    try {
      log.trace("publishing {}", message)
      featureMessagePublisher.publish(message, organizationId)
    } catch (e: Exception) {
      log.error("Failed to publish feature messaging update {}", message.featureValue, e)
    }
  }

  companion object {
    val log: Logger = LoggerFactory.getLogger(UpdateFeatureApiImpl::class.java)
    val BOOLEANY = listOf("true","false")
  }
}
