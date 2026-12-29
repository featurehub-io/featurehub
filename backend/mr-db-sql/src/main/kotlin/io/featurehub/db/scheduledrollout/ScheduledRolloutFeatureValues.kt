package io.featurehub.db.scheduledrollout

import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.Opts
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.messaging.FeatureValueChangeSource
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbScheduledRollout
import io.featurehub.db.model.DbScheduledRolloutChange
import io.featurehub.db.model.DbScheduledRolloutTick
import io.featurehub.db.model.query.QDbAcl
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbFeatureGroupFeature
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbGroupMember
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbScheduledRolloutEditor
import io.featurehub.db.services.Conversions
import io.featurehub.db.services.FeatureGroupValueUpdate
import io.featurehub.db.services.FieldChange
import io.featurehub.db.services.RolloutFeatureValue
import io.featurehub.db.services.ScheduledRolloutSteps
import io.featurehub.db.services.ScheduledRollouts
import io.featurehub.db.services.StepsApplied
import io.featurehub.db.services.UpdateFeatureApi
import io.featurehub.mr.model.PersonType
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.ScheduledRolloutOwnerCheck
import io.featurehub.mr.model.ScheduledRolloutRefusalCode
import io.featurehub.mr.model.ScheduledRolloutRefusalReason
import io.featurehub.mr.model.ScheduledRolloutTargetType
import jakarta.inject.Inject
import java.time.Instant
import java.util.UUID

internal fun reason(
  code: ScheduledRolloutRefusalCode, message: String, featureValueId: UUID? = null
): ScheduledRolloutRefusalReason =
  ScheduledRolloutRefusalReason().code(code).message(message).featureValueId(featureValueId)

/** Who may do what with a scheduled rollout */
class ScheduledRolloutPermissions @Inject constructor(
  private val conversions: Conversions,
  private val environmentApi: EnvironmentApi,
  private val organisations: ScheduledRolloutOrganisations,
) {
  /** access to another environment of the application isn't enough: what this says is about this environment's values */
  fun canView(environment: DbEnvironment, personId: UUID): Boolean =
    isAdmin(environment.parentApplication.id, personId) || QDbAcl().environment.id.eq(environment.id)
      .group.whenArchived.isNull.group.groupMembers.person.id.eq(personId).findList().any { !it.roles.isNullOrBlank() }

  fun isAdmin(applicationId: UUID, personId: UUID): Boolean = conversions.isPersonApplicationAdmin(personId, applicationId)

  @JvmOverloads
  fun canEdit(
    rollout: DbScheduledRollout, personId: UUID,
    admin: Boolean = isAdmin(rollout.environment.parentApplication.id, personId)
  ): Boolean {
    // someone who has lost access to the environment has lost it to what is in it
    return admin ||
      ((rollout.owner.id == personId || isEditor(rollout.id, personId)) && canView(rollout.environment, personId))
  }

  private fun isEditor(rolloutId: UUID, personId: UUID): Boolean =
    QDbScheduledRolloutEditor().rollout.id.eq(rolloutId).person.id.eq(personId).exists()

  fun isActive(person: DbPerson, organisationId: UUID): Boolean =
    person.whenArchived == null && organisations.isPersonActive(person, organisationId)

  /**
   * Those [by] can choose as its owner or an editor, by name. People are expected to be able to see who else is in their
   * own groups, and who the portfolio's admins are (every superuser is one), so nobody needs to be an administrator to
   * choose one of those. Only as many as are taken are read, a page at a time, as each has to be checked.
   */
  fun choosable(
    rollout: DbScheduledRollout, filter: String, searchesEveryone: Boolean, without: Collection<UUID>, by: UUID
  ): Sequence<DbPerson> {
    val application = rollout.environment.parentApplication
    val admins = QDbGroup().owningPortfolio.id.eq(application.portfolio.id).adminGroup.isTrue.whenArchived.isNull.findIds<UUID>()
    val shared = QDbAcl().or().application.id.eq(application.id).environment.parentApplication.id.eq(application.id).endOr()
      .group.whenArchived.isNull.group.groupMembers.person.id.eq(by).findList()
      .filter { !it.roles.isNullOrBlank() }.map { it.group.id }
    val known = (admins + shared).toSet()
    val editors = QDbScheduledRolloutEditor().rollout.id.eq(rollout.id).findList().map { it.person.id }

    val groups = if (!searchesEveryone) known else known +
      QDbAcl().environment.id.eq(rollout.environment.id).group.whenArchived.isNull.findList().map { it.group.id }

    fun page(at: Int): List<DbPerson> = QDbPerson().personType.eq(PersonType.PERSON).whenArchived.isNull
      .let { if (filter.isEmpty()) it else it.or().name.icontains(filter).email.icontains(filter).endOr() }
      .let { if (without.isEmpty()) it else it.id.notIn(without) }
      .or()
        .id.`in`(QDbGroupMember().select(QDbGroupMember.Alias.person.id).group.id.`in`(groups).query())
        .id.`in`(editors)
      .endOr()
      .orderBy("(case when t0.name is null then lower(t0.email) else lower(t0.name) end) asc, t0.id asc")
      .setFirstRow(at * PEOPLE_PAGE).setMaxRows(PEOPLE_PAGE).findList()

    val pages = generateSequence(0) { it + 1 }.map { page(it) }
    // someone who is renamed between two pages can be on both
    return sequence {
      for (people in pages) {
        yieldAll(people)
        if (people.size < PEOPLE_PAGE) break
      }
    }.distinctBy { it.id }.filter { isActive(it, rollout.organizationId) && canView(rollout.environment, it.id) }
  }

  fun inEnvironment(person: DbPerson, environmentId: UUID): PersonFeaturePermission {
    val caller = conversions.toPerson(person, Opts.empty())!!
    val roles = environmentApi.personRoles(caller, environmentId)
    return PersonFeaturePermission.Builder().person(caller).roles(roles?.environmentRoles ?: setOf())
      .appRoles(roles?.applicationRoles ?: setOf()).build()
  }

  /** what stops [person] becoming its enabler: nothing if it is empty */
  fun enablerProblems(rollout: DbScheduledRollout, person: DbPerson, relocks: Boolean): List<ScheduledRolloutRefusalReason> {
    val problems = carryOnProblems(rollout, person, relocks).toMutableList()
    if (isActive(person, rollout.organizationId) && !canEdit(rollout, person.id)) {
      problems.add(reason(ScheduledRolloutRefusalCode.NOT_ALLOWED,
        "${person.name ?: person.email} is not the owner, an editor or a portfolio admin"))
    }
    return problems
  }

  /**
   * What stops changes being made in the name of [enabler], who has it enabled. They needn't be able to edit it any more:
   * it carries on when they hand it over, or are no longer one of its editors.
   */
  fun carryOnProblems(rollout: DbScheduledRollout, enabler: DbPerson, relocks: Boolean): List<ScheduledRolloutRefusalReason> =
    if (isActive(enabler, rollout.organizationId)) targetProblems(rollout, enabler, relocks)
    else listOf(reason(ScheduledRolloutRefusalCode.ENABLER_ARCHIVED, "${enabler.name ?: enabler.email} is no longer active"))

  /** what someone it is given to should know: what they couldn't do with it, and whether it is going to pause */
  fun checkOwner(rollout: DbScheduledRollout, owner: DbPerson): ScheduledRolloutOwnerCheck {
    val relocks = ScheduledRolloutParts(rollout).unlocks.values.any { it.isRelockAtEnd }
    val enabler = rollout.enabledBy?.takeIf { ScheduledRollouts.isLive(rollout) }
    val enablerProblems = if (enabler == null) listOf() else carryOnProblems(rollout, enabler, relocks)
    return ScheduledRolloutOwnerCheck()
      .willPause(rollout.status in ScheduledRollouts.started && enablerProblems.isNotEmpty())
      .enablerProblems(enablerProblems)
      .ownerProblems(targetProblems(rollout, owner, relocks))
  }

  /** what stops [person] being able to make every change it makes */
  fun targetProblems(rollout: DbScheduledRollout, person: DbPerson, relocks: Boolean): List<ScheduledRolloutRefusalReason> {
    return lacking(person, inEnvironment(person, rollout.environment.id), unlocks = true, locks = relocks)
  }

  /** what [person] would need to change values, and to unlock or lock them */
  internal fun lacking(
    person: DbPerson, permission: PersonFeaturePermission, unlocks: Boolean, locks: Boolean
  ): List<ScheduledRolloutRefusalReason> {
    return listOfNotNull(
      RoleType.SET_VALUE.takeUnless { permission.hasChangeValueRole() },
      RoleType.UNLOCK.takeUnless { !unlocks || permission.hasUnlockRole() },
      RoleType.LOCK.takeUnless { !locks || permission.hasLockRole() }
    ).map {
      reason(ScheduledRolloutRefusalCode.NO_PERMISSION, "${person.name ?: person.email} needs the $it permission in the environment")
        .permission(it)
    }
  }

  companion object {
    private const val PEOPLE_PAGE = 50
  }
}

/** Reads and changes the feature values a scheduled rollout covers */
class ScheduledRolloutFeatureValues @Inject constructor(
  private val conversions: Conversions,
  private val updateFeatureApi: UpdateFeatureApi,
) {
  /** Locks what a change to a feature value changes, in the order everything takes them. */
  internal fun lock(featureValueId: UUID, groupIds: Collection<UUID>): DbFeatureValue? {
    groupIds.sorted().forEach { QDbFeatureGroup().id.eq(it).forUpdate().findOne() }
    return QDbFeatureValue().id.eq(featureValueId).forUpdate().findOne()
  }

  /** as it is now */
  fun read(fv: DbFeatureValue): RolloutFeatureValue = RolloutFeatureValue(
    conversions.toFeatureValue(fv, Opts.opts(FillOpts.RolloutStrategies))!!,
    QDbFeatureGroupFeature().key.feature.eq(fv.feature.id).group.environment.id.eq(fv.environment.id)
      .group.whenArchived.isNull.findList().associate { it.key.group to it.value }
  )

  /** what is wrong with a feature value after steps are applied to it, or null */
  fun problem(applied: StepsApplied, fv: DbFeatureValue): String? = when {
    applied.changes.any { it.field == "value" && !ScheduledRolloutSteps.suits(it.after, fv.feature.valueType) } ->
      "A value doesn't suit the feature's type"
    // someone may have left it over 100% already, which isn't for this to stop on unless it is changing one of them
    applied.changes.any { it.type == ScheduledRolloutTargetType.FV_INLINE && it.field == "percentage" } &&
      ScheduledRolloutSteps.percentagesOver100(applied.featureValue) ->
      "The percentages of its strategies would add up to more than 100%"
    else -> null
  }

  /** Saves [applied] as one version, in the caller's transaction, which has locked [fv]. */
  internal fun save(
    fv: DbFeatureValue, applied: StepsApplied, permission: PersonFeaturePermission, source: FeatureValueChangeSource,
    throughLock: Boolean = false
  ) {
    val groupValues = applied.changes.filter { it.type == ScheduledRolloutTargetType.FG_VALUE }.map { it.targetId }.toSet()
    val before = if (groupValues.isEmpty()) mapOf() else read(fv).groupValues
    updateFeatureApi.updateFeatureValueInCallersTransaction(
      applied.featureValue, permission, fv,
      if (groupValues.isEmpty()) listOf() else applied.groupValues
        .filter { (group, value) -> !ScheduledRolloutSteps.sameValue(value, before[group], fv.feature.valueType) }
        .map { (group, value) -> FeatureGroupValueUpdate(group, value) },
      source, throughLock
    )
  }

  /** The [rollout] is locked, and saved afterwards by the caller: it numbers its changes, so they can be undone in turn. */
  internal fun record(
    rollout: DbScheduledRollout, fv: DbFeatureValue, tick: DbScheduledRolloutTick?, now: Instant, change: FieldChange
  ) = record(rollout, fv, tick, now, "STEP", change.targetId, change.kind, change.field, change.before, change.after)

  internal fun recordLock(
    rollout: DbScheduledRollout, fv: DbFeatureValue, tick: DbScheduledRolloutTick?, now: Instant, locked: Boolean
  ) = record(rollout, fv, tick, now, if (locked) "RELOCK" else "UNLOCK", null, "LOCK", null, !locked, locked)

  private fun record(
    rollout: DbScheduledRollout, fv: DbFeatureValue, tick: DbScheduledRolloutTick?, now: Instant, phase: String,
    targetId: UUID?, kind: String, field: String?, before: Any?, after: Any?
  ) {
    rollout.changeCount += 1
    DbScheduledRolloutChange().apply {
      this.rollout = rollout
      featureValue = fv
      this.tick = tick
      changeNo = rollout.changeCount
      this.phase = phase
      this.targetId = targetId
      changeKind = kind
      this.field = field
      beforeV = ScheduledRolloutSteps.setJson(before)
      afterV = ScheduledRolloutSteps.setJson(after)
      fvVersion = fv.version
      whenChanged = now
    }.save()
  }
}
