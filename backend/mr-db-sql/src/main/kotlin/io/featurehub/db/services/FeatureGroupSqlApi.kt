package io.featurehub.db.services

import io.ebean.DuplicateKeyException
import io.ebean.PersistenceContextScope
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.FeatureGroupApi
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.MultiFeatureValueUpdate
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.api.SingleFeatureValueUpdate
import io.featurehub.db.api.SingleNullableFeatureValueUpdate
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureGroup
import io.featurehub.db.model.DbFeatureGroupFeature
import io.featurehub.db.model.DbFeatureGroupFeatureKey
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbApplication
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QFeatureGroupOrderHighest
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.publish.FeatureGroupHelper
import io.featurehub.db.services.strategies.RolloutStrategyValidationUtils
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.ApplicationPermissions
import io.featurehub.mr.model.FeatureGroup
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureGroupFeature
import io.featurehub.mr.model.FeatureGroupList
import io.featurehub.mr.model.FeatureGroupListFeature
import io.featurehub.mr.model.FeatureGroupListGroup
import io.featurehub.mr.model.FeatureGroupUpdate
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.GroupRolloutStrategy
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RolloutStrategy
import io.featurehub.mr.model.SortOrder
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.*

/**
 * We never check the appId as we assume from the front end that it always does that as part of its
 * permissions check. We do not check permissions either.
 */
class FeatureGroupSqlApi @Inject constructor(
  private val conversions: Conversions,
  private val cacheSource: CacheSource,
  private val internalFeatureApi: InternalFeatureApi,
  archiveStrategy: ArchiveStrategy,
  private val featureGroupApi: CacheSourceFeatureGroupApi,
  private val featureMessagePublisher: FeatureMessagingPublisher
) : FeatureGroupApi {
  private val log: Logger = LoggerFactory.getLogger(FeatureGroupSqlApi::class.java)

  companion object {
    const val featureGroupStrategyPrefix = "!"
  }

  init {
    archiveStrategy.environmentArchiveListener {
      archiveEnvironment(it)
    }
  }

  fun archiveEnvironment(env: DbEnvironment) {
    // ok, now archive all those feature groups. We don't need to do anything else as the feature values will be deleted across the board
    // because we send a "delete environment" message
    QDbFeatureGroup().environment.id.eq(env.id).whenArchived.isNull.asUpdate()
      .set(QDbFeatureGroup.Alias.whenArchived, Instant.now()).update()
  }

  override fun createGroup(appId: UUID, current: Person, featureGroup: FeatureGroupCreate): FeatureGroup? {

    val env =
      QDbEnvironment().id.eq(featureGroup.environmentId).parentApplication.id.eq(appId).findOne() ?: return null
    val person = conversions.byPerson(current.id?.id) ?: return null
    val mappedFeatures =
      QDbApplicationFeature().parentApplication.id.eq(appId).id.`in`(featureGroup.features.map { it.id }).whenArchived.isNull.findList()

    if (mappedFeatures.size != featureGroup.features.size) {
      log.trace("Features passed do not belong to the application")
      return null
    }

    val highest: Int =
      (QFeatureGroupOrderHighest()
        .select(QFeatureGroupOrderHighest.Alias.highest)
        .environmentId.eq(env.id).findSingleAttribute() ?: 0) + 10

    // we have to create it without the features as we don't know the ID yet
    val made = mutableListOf<DbFeatureValue>()
    val fg = createFeatureGroup(env, person, mappedFeatures, highest, featureGroup, made)
    fg.refresh()

    if (mappedFeatures.isNotEmpty() && featureGroup.strategies?.isNotEmpty() == true) {
      // the group didn't exist before, so there is nothing to diff against - every feature is gaining a strategy
      republishFeatureValues(fg.environment, featureGroup.features.map { it.id }, person, emptyMap())
    } else {
      // nothing else publishes them, and a value made may start otherwise than Edge served a missing one (locked)
      made.forEach { cacheSource.publishFeatureChange(it) }
    }

    return toFeatureGroup(fg)
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  private fun republishFeatureValues(
    env: DbEnvironment,
    featureIds: List<UUID>,
    person: DbPerson,
    beforeStrategies: Map<UUID, List<RolloutStrategy>>
  ) {
    internalFeatureApi.forceVersionBump(featureIds, env.id, person)

    // one batched lookup for every affected feature, rather than a query per feature value
    val afterStrategies = if (featureIds.isNotEmpty())
      featureGroupApi.collectStrategiesFromGroupsForEnvironmentFeatures(env.id, featureIds)
    else emptyMap()

    QDbFeatureValue().feature.id.`in`(featureIds).environment.id.eq(env.id).findList().forEach { fv ->
      // we can't push the strategy as this feature may be in several strategies
      cacheSource.publishFeatureChange(fv)
      publishFeatureGroupStrategyMessage(
        fv,
        beforeStrategies[fv.feature.id] ?: listOf(),
        afterStrategies[fv.feature.id] ?: listOf()
      )
    }
  }

  /**
   * Feature group membership/strategy changes don't go through the normal feature-value update path, so they
   * need their own (much simpler) webhook message: diff what feature-group strategy applied to this feature
   * before vs after the group change, and publish it if it differs.
   */
  private fun publishFeatureGroupStrategyMessage(fv: DbFeatureValue, before: List<RolloutStrategy>, after: List<RolloutStrategy>) {
    val diff = FeatureGroupStrategies.diff(before, after)

    if (!diff.hasChanged) {
      return
    }

    // only the group's strategies changed: the value's lock and default value are as they were
    val noChange = SingleFeatureValueUpdate(hasChanged = false, updated = false, previous = false)

    try {
      featureMessagePublisher.publish(
        FeatureMessagingParameter(
          fv, noChange,
          SingleNullableFeatureValueUpdate(false, null, null), noChange,
          MultiFeatureValueUpdate(),
          MultiFeatureValueUpdate(), MultiFeatureValueUpdate(),
          SingleNullableFeatureValueUpdate(true, fv.version, fv.version - 1),
          diff,
          FeatureMessagingOperation.UPDATE
        ), conversions.organizationId()
      )
    } catch (e: Exception) {
      log.error(
        "failed to process feature-group messaging publish for feature {} (id {} in app {})",
        fv.feature.key, fv.feature.id, fv.feature.parentApplication.id, e
      )
    }
  }

  @Transactional
  private fun createFeatureGroup(
    env: DbEnvironment,
    person: DbPerson,
    mappedFeatures: List<DbApplicationFeature>,
    highest: Int,
    featureGroup: FeatureGroupCreate,
    made: MutableList<DbFeatureValue>,
  ): DbFeatureGroup {
    val fg = with(DbFeatureGroup(featureGroup.name, env)) {
      order = highest
      featureGroup.strategies?.let {
        rationaliseStrategyIdsAndAttributeIds(it)
        refuseUnsafeRegex(it, null)
      }
      strategies = if (featureGroup.strategies?.isEmpty() == false) featureGroup.strategies else null
      description = featureGroup.description

      whoCreated = person
      whoUpdated = person

      save()
      this
    }

    // because we are using an Embedded object here, we need to use the id of the newly created group
    mappedFeatures.forEach { feat ->
      with(DbFeatureGroupFeature(DbFeatureGroupFeatureKey(feat.id, fg.id))) {
        value = featureGroup.features.find { it.id == feat.id }?.value?.toString()

        // boolean features must have a value
        if (feat.valueType == FeatureValueType.BOOLEAN && value == null) {
          value = "false"
        }

        save()
      }

      made.addAll(ensureFeatureValueExists(feat, env, person))
    }

    return fg
  }

  // a value is made with a feature, and with an environment, so these only find one missing in data from before that.
  // They return the values made, which the caller publishes to Edge
  private fun ensureFeatureValueExists(feat: DbApplicationFeature, env: DbEnvironment, person: DbPerson): List<DbFeatureValue> {
    return ensureFeatureValuesExist(listOf(feat), env, person)
  }

  private fun ensureFeatureValuesExist(features: List<DbApplicationFeature>, env: DbEnvironment, person: DbPerson): List<DbFeatureValue> {
    return internalFeatureApi.createMissingFeatureValues(features, env, person).onEach { publishFeatureValueCreatedMessage(it) }
  }

  /**
   * ensureFeatureValueExists/ensureFeatureValuesExist make the value a feature starts with in an environment, as it
   * would have had, for a feature that joined a feature group and had no value in this environment. That's never gone
   * through the normal feature-value create/update path, so it never fired a "created" webhook - fix that here.
   *
   * It is only sent once the value is committed: the save it is made in can still be refused after this.
   */
  private fun publishFeatureValueCreatedMessage(fv: DbFeatureValue) {
    val created = FeatureMessagingParameter(
      fv, SingleFeatureValueUpdate(hasChanged = fv.isLocked, updated = fv.isLocked, previous = false),
      SingleNullableFeatureValueUpdate(fv.defaultValue != null, fv.defaultValue, null),
      // a label can say the value starts retired
      SingleFeatureValueUpdate(hasChanged = fv.retired, updated = fv.retired, previous = false),
      MultiFeatureValueUpdate(), MultiFeatureValueUpdate(), MultiFeatureValueUpdate(),
      SingleNullableFeatureValueUpdate(true, fv.version, null),
      operation = FeatureMessagingOperation.CREATE
    )
    val organizationId = conversions.organizationId()

    AfterCommit.run {
      try {
        featureMessagePublisher.publish(created, organizationId)
      } catch (e: Exception) {
        log.error(
          "failed to publish feature-value-created messaging update for feature {} (id {} in app {})",
          fv.feature.key, fv.feature.id, fv.feature.parentApplication.id, e
        )
      }
    }
  }

  private fun toFeatureGroup(featureGroup: DbFeatureGroup): FeatureGroup {
    val featureIds = featureGroup.features.map { it.feature.id }

    val features = QDbApplicationFeature()
      .id.`in`(featureIds)
      .whenArchived.isNull
      .findList().map { feature ->
      FeatureGroupFeature().id(feature.id)
        .key(feature.key).type(feature.valueType)
        .name(feature.name)
        .locked(false)
    }.sortedBy { it.key }

    QDbFeatureValue()
      .environment.id.eq(featureGroup.environment.id)
      .feature.id.`in`(featureIds)
      .feature.fetch(
        QDbApplicationFeature.Alias.key,
        QDbApplicationFeature.Alias.valueType,
        QDbApplicationFeature.Alias.id
      )
      .retired.isFalse.findList()
      .forEach {
        features.find { f -> f.id == it.feature.id }?.let { fv ->
          fv.locked = it.isLocked
          fv.value = FeatureGroupHelper.cast(it.defaultValue, it.feature.valueType)
        }
      }

    QDbFeatureGroupFeature().key.feature.`in`(featureIds).key.group.eq(featureGroup.id).findList()
      .forEach {
        features.find { f -> f.id == it.key.feature }?.let { fv ->
          fv.value = FeatureGroupHelper.cast(it.value, it.feature.valueType)
        }
      }

    return FeatureGroup()
      .id(featureGroup.id)
      .order(featureGroup.order)
      .description(featureGroup.description ?: "")
      .environmentId(featureGroup.environment.id)
      .environmentName(featureGroup.environment.name)
      .strategies(featureGroup.strategies)
      .name(featureGroup.name)
      .version(featureGroup.version)
      .features(features)
  }

  override fun deleteGroup(appId: UUID, current: Person, fgId: UUID): Boolean {
    val person = conversions.byPerson(current.id?.id) ?: return false

    // snapshot what's about to disappear BEFORE we archive the group, since once archived its strategies
    // no longer resolve for any feature
    val preDeleteGroup = QDbFeatureGroup()
      .select(QDbFeatureGroup.Alias.id, QDbFeatureGroup.Alias.strategies, QDbFeatureGroup.Alias.environment.id)
      .id.eq(fgId).environment.parentApplication.id.eq(appId).whenArchived.isNull.findOne()
    val featureIds =
      QDbFeatureGroupFeature().select(QDbFeatureGroupFeature.Alias.key.feature).key.group.eq(fgId).findList()
        .map { it.key.feature }
    val beforeStrategies = if (preDeleteGroup?.strategies?.isNotEmpty() == true && featureIds.isNotEmpty())
      featureGroupApi.collectStrategiesFromGroupsForEnvironmentFeatures(preDeleteGroup.environment.id, featureIds)
    else emptyMap()

    val group = deleteSelectedGroup(appId, current, fgId) ?: return false

    if (beforeStrategies.isNotEmpty()) {
      // now republish these attached features
      republishFeatureValues(group.environment, featureIds, person, beforeStrategies)
    }

    // last, as the changes above are made in transactions of their own
    ScheduledRolloutHooks.featureGroupChanged(group.id, person)

    return true
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  private fun deleteSelectedGroup(appId: UUID, current: Person, fgId: UUID): DbFeatureGroup? {
    val found =
      QDbFeatureGroup().select(QDbFeatureGroup.Alias.id, QDbFeatureGroup.Alias.whenArchived,
            QDbFeatureGroup.Alias.environment, QDbFeatureGroup.Alias.strategies)
        .id.eq(fgId).environment.parentApplication.id.eq(appId).whenArchived.isNull.forUpdate().findOne()
        ?: return null

    found.whenArchived = Instant.now()
    found.whoUpdated = conversions.byPerson(current)
    found.save()
    return found
  }

  override fun getGroup(appId: UUID, fgId: UUID): FeatureGroup? {
    return QDbFeatureGroup()
      .id.eq(fgId)
      .environment.fetch(QDbEnvironment.Alias.id)
      .environment.parentApplication.id.eq(appId)
      .whenArchived.isNull
      .features.feature.fetch(QDbApplicationFeature.Alias.id)
      .findOne()?.let { toFeatureGroup(it) }
  }

  /**
   * Leaves out the groups whose features are all archived (one with no features at all stays in). It uses subqueries, as
   * asking for `features.feature.whenArchived.isNull` in the query itself makes it a `select distinct`, which Oracle
   * refuses for a query that reads a CLOB (the strategies).
   */
  private fun QDbFeatureGroup.withoutOnlyArchivedFeatures(): QDbFeatureGroup =
    or()
      .features.isEmpty
      .id.`in`(
        QDbFeatureGroupFeature().select(QDbFeatureGroupFeature.Alias.key.group).feature.whenArchived.isNull.query()
      )
      .endOr()

  override fun listGroups(
    appId: UUID,
    maxPerPage: Int,
    filter: String?,
    pageNum: Int,
    sortOrder: SortOrder,
    environmentId: UUID?,
    appPerms: ApplicationPermissions
  ): FeatureGroupList {
    val max = maxPerPage.coerceAtLeast(1).coerceAtMost(100)
    var finder = QDbFeatureGroup()
      .select(
        QDbFeatureGroup.Alias.id, QDbFeatureGroup.Alias.name, QDbFeatureGroup.Alias.order,
        QDbFeatureGroup.Alias.strategies,
        QDbFeatureGroup.Alias.description,
        QDbFeatureGroup.Alias.version,
        QDbFeatureGroup.Alias.environment.id, QDbFeatureGroup.Alias.environment.name,
        QDbFeatureGroup.Alias.features.feature.key
      )
      .environment.id.`in`(appPerms.environments.map { it.id })
      .environment.parentApplication.id.eq(appId) // extra security, relates to SaaS
      .whenArchived.isNull
      .setMaxRows(max)
      .setFirstRow(max * pageNum)
      .withoutOnlyArchivedFeatures()
      .features.fetch() // grab the features
      .features.feature.fetch() // grab the app-features

    if (filter != null) {
      finder = finder.name.ilike("%${filter}%")
    }

    environmentId?.let { envId ->
      finder = finder.environment.id.eq(envId)
    }

    finder = if (sortOrder == SortOrder.ASC) {
      finder.order.asc()
    } else {
      finder.order.desc()
    }

    val items = finder.findFutureList()
    val count = finder.findCount()

    return FeatureGroupList()
      .count(count)
      .featureGroups(
        items.get().map {
          FeatureGroupListGroup().id(it.id).name(it.name)
            .order(it.order).environmentId(it.environment.id).environmentName(it.environment.name)
            .version(it.version)
            .hasStrategy(it.strategies?.isNotEmpty() ?: false)
            .description(it.description ?: "")
            .features((it.features.map { feat -> FeatureGroupListFeature().key(feat.feature.key) }).sortedBy { sb -> sb.key })
        }
      )
  }

  override fun updateGroup(
    appId: UUID,
    current: Person,
    update: FeatureGroupUpdate
  ): FeatureGroup? {
    val group = QDbFeatureGroup()
      .id.eq(update.id)
      .environment.parentApplication.id.eq(appId)
      .withoutOnlyArchivedFeatures()
      .features.fetch()
      .findOne() ?: return null

    if (group.version != update.version) {
      log.trace("Group {} is version {} and update is version {}, lock error", update.id, group.version, update.version)
      throw FeatureGroupApi.OptimisticLockingException()
    }

    if (group.whenArchived != null) {
      log.trace("Attempt to update archived group")
      throw FeatureGroupApi.ArchivedGroup()
    }

    if (group.environment.whenArchived != null) {
      log.trace("Group {} has an expired environment", group.id)
      throw FeatureGroupApi.ArchivedEnvironment()
    }

    val person = conversions.byPerson(current.id?.id) ?: return null

    // snapshot what currently applies to each existing feature BEFORE we make any changes, so we can diff
    // old-vs-new feature-group strategies for the audit trail/webhook once the update is done
    val existingFeatureIds = group.features.map { it.key.feature }
    val beforeStrategies = if (existingFeatureIds.isNotEmpty())
      featureGroupApi.collectStrategiesFromGroupsForEnvironmentFeatures(group.environment.id, existingFeatureIds)
    else emptyMap()

    var orderChanged = false

    update.order?.let { newOrder ->
      if (newOrder != group.order) {
        if (QDbFeatureGroup().environment.id.eq(group.environment.id).order.eq(newOrder).exists()) {
          log.trace(
            "Attempting to change feature group {} from order {} to order {} and there is already one of that order",
            update.id,
            group.order,
            newOrder
          )
          throw FeatureGroupApi.DuplicateOrder()
        }

        group.order = newOrder
        orderChanged = true
      }
    }

    // we need to keep a track of this, so we can publish it out
    var nameChanged = false

    update.name?.let { newName ->
      if (newName != group.name) {
        group.name = newName
        nameChanged = true
      }
    }

    var descChanged = false

    update.description?.let { newDesc ->
      if (newDesc != group.description) {
        group.description = newDesc
        descChanged = true
      }
    }

    var strategyChanged = false
    // are they changing the strategy - they can never change it back to "null"
    update.strategies?.let { newStrat ->
      if (group.strategies == null || newStrat != group.strategies) {

        rationaliseStrategyIdsAndAttributeIds(newStrat)
        refuseUnsafeRegex(newStrat, group.strategies)
        strategyChanged = !Objects.deepEquals(newStrat, group.strategies)
        if (strategyChanged) {
          group.strategies = newStrat
        }
      }
    }

    val updates = FeatureUpdates(mutableListOf(), mutableListOf(), mutableListOf())

    update.features?.let { newFeatList ->
      val newFeatures = newFeatList.toMutableList()
      // go through the existing list (ignoring the archived ones)
      group.features.filter { it.feature.whenArchived == null  }.forEach { feat ->
        val found = newFeatures.find { it.id == feat.feature.id }
        if (found == null) { // existing feature not in the list
          updates.deletedFeatures.add(feat)
        } else { // it is there already
          val newVal =
            found.value?.toString() ?: (if (feat.feature.valueType == FeatureValueType.BOOLEAN) "false" else null)

          if (!sameValue(feat.value, newVal, feat.feature.valueType)) {
            feat.value = newVal
            updates.updatedFeatures.add(feat)
          }

          newFeatures.remove(found)
        }
      }

      // we should now have just the new features
      if (newFeatures.isNotEmpty()) {
        val actualNewFeatures =
          QDbApplicationFeature().id.`in`(newFeatures.map { it.id }).whenArchived.isNull.parentApplication.id.eq(appId).findList()
            .toMutableList()
        updates.addedFeatures.addAll(actualNewFeatures.map { feat ->
          val found = newFeatures.find { it.id == feat.id }
          val newVal = found?.value?.toString() ?: (if (feat.valueType == FeatureValueType.BOOLEAN) "false" else null)
          with(DbFeatureGroupFeature(DbFeatureGroupFeatureKey(feat.id, group.id))) {
            value = newVal
            this
          }
        })
      }
    }

    if (nameChanged || orderChanged || strategyChanged || descChanged || updates.updatedFeatures.isNotEmpty() || updates.deletedFeatures.isNotEmpty() || updates.addedFeatures.isNotEmpty()) {
      log.trace("Updating group {} with updates {}", group, updates)
      try {
        updateGroup(group, updates, person)
      } catch (_: DuplicateKeyException) {
        // a value the save made for a feature without one was made by someone else first: they changed it first
        throw FeatureGroupApi.OptimisticLockingException()
      }

      group.refresh()
      log.trace("Group refreshed is now {}", group)
      if (strategyChanged) {
        log.trace("Strategy changed so publishing all features {}", group.features)
        republishFeatureValues(group.environment, group.features.map { it.key.feature }, person, beforeStrategies)
      } else {
        if (updates.updatedFeatures.isNotEmpty()) {
          log.trace("Publishing updated features {}", updates.updatedFeatures)
          republishFeatureValues(group.environment, updates.updatedFeatures.map { it.key.feature }, person, beforeStrategies)
        }
        if (updates.deletedFeatures.isNotEmpty()) {
          log.trace("Publishing deleted features {}", updates.deletedFeatures)
          republishFeatureValues(group.environment, updates.deletedFeatures.map { it.key.feature }, person, beforeStrategies)
        }
        if (updates.addedFeatures.isNotEmpty()) {
          log.trace("Publishing added features {}", updates.addedFeatures)
          republishFeatureValues(group.environment, updates.addedFeatures.map { it.key.feature }, person, beforeStrategies)
        }
      }

      if (updates.deletedFeatures.isNotEmpty()) {
        // last, as the changes above are made in transactions of their own
        ScheduledRolloutHooks.featureGroupChanged(group.id, person)
      }
    }
    return toFeatureGroup(group)
  }

  /** a number can come back written another way than it was saved, such as 2.0 for 2 */
  private fun sameValue(saved: String?, sent: String?, type: FeatureValueType): Boolean {
    if (saved == sent) return true
    if (saved == null || sent == null || type != FeatureValueType.NUMBER) return false
    val was = saved.toBigDecimalOrNull() ?: return false
    return sent.toBigDecimalOrNull()?.compareTo(was) == 0
  }

  /**
   * What a locked feature serves to those the group's strategy matches is as locked as the rest of its value. The group
   * itself (its strategy, name, order and which features are in it) isn't any one feature's, so it isn't.
   *
   * It is called in the transaction that saves the group, and holds the features' values until that ends: one being
   * locked at the same time is waited for, and none can be locked before the group is saved.
   *
   * The values the save itself has [made] are left out: one can start locked (a boolean does), but nobody locked it, and
   * the group showed the feature as not locked.
   */
  private fun refuseLocked(
    environment: DbEnvironment, changed: List<DbFeatureGroupFeature>, made: List<DbFeatureValue>
  ) {
    if (changed.isEmpty()) return
    val locked = QDbFeatureValue().environment.id.eq(environment.id).feature.id.`in`(changed.map { it.key.feature })
      .orderBy().id.asc().setPersistenceContextScope(PersistenceContextScope.QUERY).forUpdate().findList()
      .filter { value -> value.isLocked && made.none { it.id == value.id } }.map { it.feature.key }.sorted()
    if (locked.isNotEmpty()) throw FeatureGroupApi.LockedFeatures(locked)
  }

  /**
   * Every SDK runs a strategy's regular expressions, so one that could take exponential time is refused. A rule keeps
   * the patterns it was saved with ([saved], the group's strategies before this change), as library strategies do.
   */
  private fun refuseUnsafeRegex(strategies: List<GroupRolloutStrategy>, saved: List<GroupRolloutStrategy>?) {
    val savedById = (saved ?: listOf()).filter { it.id != null }.associateBy { it.id }
    val unsafe = strategies.flatMap { strategy ->
      RolloutStrategyValidationUtils.unsafeRegexRules(strategy.attributes, strategy.id?.let { savedById[it] }?.attributes)
    }
    if (unsafe.isNotEmpty()) throw RolloutStrategyValidator.UnsafeRegexException(unsafe)
  }

  private fun rationaliseStrategyIdsAndAttributeIds(strategies: List<GroupRolloutStrategy>): Boolean {
    var changes = false

    strategies.forEach { strategy ->
      if (strategy.id == null || strategy.id!!.length > Conversions.strategyIdLength || !strategy.id!!.startsWith(featureGroupStrategyPrefix)) {
        var id = Conversions.strategyCodeGenerator(featureGroupStrategyPrefix)
        // make sure it is unique
        while (strategies.any { id == strategy.id }) {
          id = Conversions.strategyCodeGenerator(featureGroupStrategyPrefix)
        }
        changes = true
        strategy.id = id
      }

      strategy.attributes?.forEach { attribute ->
        if (attribute.id == null || attribute.id!!.length > Conversions.strategyIdLength) {
          var id = Conversions.strategyCodeGenerator(featureGroupStrategyPrefix)
          // make sure it is unique
          while (strategy.attributes!!.any { id == attribute.id }) {
            id = Conversions.strategyCodeGenerator(featureGroupStrategyPrefix)
          }

          changes = true
          attribute.id = id
        }
      }
    }

    return changes
  }


  override fun getFeaturesForEnvironment(appId: UUID, envId: UUID): List<FeatureGroupFeature> {
    val features =
      QDbApplicationFeature().parentApplication.id.eq(appId).whenArchived.isNull.findList().map { feature ->
        FeatureGroupFeature().id(feature.id)
          .key(feature.key).type(feature.valueType)
          .name(feature.name)
          .locked(false)
      }.sortedBy { it.key }

    QDbFeatureValue()
      .environment.id.eq(envId)
      .feature.whenArchived.isNull
      .feature.fetch(QDbApplicationFeature.Alias.id)
      .retired.isFalse.findList().forEach {
        features.find { f -> f.id == it.feature.id }?.let { fv ->
          fv.locked = it.isLocked
          fv.value = null // because Irina wants it like this
        }
      }

    return features
  }

  @Transactional
  private fun updateGroup(group: DbFeatureGroup, features: FeatureUpdates, person: DbPerson) {
    // someone else may have changed it, or a feature's value in it, since its version was checked
    val current = QDbFeatureGroup().select(QDbFeatureGroup.Alias.version).id.eq(group.id)
      .setPersistenceContextScope(PersistenceContextScope.QUERY).forUpdate().findOne()
    if (current?.version != group.version) {
      log.debug("Group {} was changed by someone else before it was saved", group.id)
      throw FeatureGroupApi.OptimisticLockingException()
    }

    group.save()
    // a feature already in the group may have no value in this environment (one from before every feature had one), so
    // nothing to hold: its value is made here, in this transaction, so one made locked at the same time either waits
    // for this one or is refused as already there. It is only published once that is committed
    val made = internalFeatureApi.createMissingFeatureValues(
      applicationFeatures(group.environment, features.updatedFeatures), group.environment, person)
    refuseLocked(group.environment, features.updatedFeatures, made)
    made.forEach { publishFeatureValueCreatedMessage(it) }

    features.deletedFeatures.forEach { it.delete() }
    features.updatedFeatures.forEach { it.update() }
    if (features.addedFeatures.isNotEmpty()) {
      features.addedFeatures.forEach { it.save() }

      log.trace("update added features ")
      ensureFeatureValuesExist(applicationFeatures(group.environment, features.addedFeatures), group.environment, person)
    }
  }

  /** the features of [groupFeatures], as features of the application [environment] is in */
  private fun applicationFeatures(
    environment: DbEnvironment, groupFeatures: List<DbFeatureGroupFeature>
  ): List<DbApplicationFeature> {
    if (groupFeatures.isEmpty()) return listOf()
    val parentApp = QDbApplication().select(QDbApplication.Alias.id).environments.id.eq(environment.id).findOne()
    return groupFeatures.mapNotNull {
      QDbApplicationFeature().select(QDbApplicationFeature.Alias.id).id.eq(it.key.feature).parentApplication.eq(
        parentApp
      ).findOne()
    }
  }
}

private data class FeatureUpdates(
  val deletedFeatures: MutableList<DbFeatureGroupFeature>,
  val addedFeatures: MutableList<DbFeatureGroupFeature>,
  val updatedFeatures: MutableList<DbFeatureGroupFeature>
)
