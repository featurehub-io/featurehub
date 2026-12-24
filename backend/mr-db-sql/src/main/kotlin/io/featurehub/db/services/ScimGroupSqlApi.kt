package io.featurehub.db.services

import io.featurehub.db.api.ScimGroupPatch
import io.featurehub.db.model.query.QDbOrganization
import io.ebean.ExpressionList
import io.ebean.annotation.Transactional
import io.featurehub.db.api.DirectoryGroupInfo
import io.featurehub.db.api.DirectoryGroupPage
import io.featurehub.db.api.MappedGroup
import io.featurehub.db.api.ScimAttribute
import io.featurehub.db.api.ScimGroup
import io.featurehub.db.api.ScimGroupApi
import io.featurehub.db.api.ScimGroupMember
import io.featurehub.db.api.ScimGroups
import io.featurehub.db.api.ScimMemberChanges
import io.featurehub.db.api.ScimQuery
import io.featurehub.db.model.DbDirectoryGroup
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbDirectoryGroupMember
import io.featurehub.db.model.DbScimGroupMapping
import io.featurehub.db.model.query.QDbDirectoryGroup
import io.featurehub.db.model.query.QDbDirectoryGroupMember
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbPerson
import io.featurehub.db.model.query.QDbScimGroupMapping
import io.featurehub.systemcfg.ScimConfig
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.ZoneId
import java.util.UUID

/**
 * Directory groups and their mappings. A change to who is in a directory group, or to what it is mapped to,
 * recomputes the FeatureHub group memberships of everyone it touches (ScimMembership), in the same transaction.
 * Changes to one directory group are serialised by its row lock, taken first. The organisation's row is locked
 * after it where one is needed (an externalId, or a mapping: see [ScimSwitches]), and people's rows, in id order, last.
 */
open class ScimGroupSqlApi @Inject constructor(
  private val conversions: Conversions,
  private val internalGroups: InternalGroupSqlApi,
) : ScimGroupApi {
  companion object {
    private val log: Logger = LoggerFactory.getLogger(ScimGroupSqlApi::class.java)
  }

  // ---- SCIM

  override fun find(query: ScimQuery?, startIndex: Int, count: Int, withMembers: Boolean): ScimGroups {
    val q = QDbDirectoryGroup().organization.id.eq(conversions.organizationId()).query()
    query?.let { apply(it, q.where()) }

    val total = q.findCount()
    if (count <= 0 || startIndex > total) return ScimGroups(total, listOf())

    val groups = q.orderBy("whenCreated asc, id asc")
      .setFirstRow((startIndex - 1).coerceAtLeast(0))
      .setMaxRows(count)
      .findList()
    return ScimGroups(total, toScim(groups, withMembers))
  }

  private fun apply(query: ScimQuery, where: ExpressionList<DbDirectoryGroup>) {
    when (query) {
      is ScimQuery.Eq -> when (query.attribute) {
        ScimAttribute.DISPLAY_NAME -> where.ieq("displayName", query.value)
        ScimAttribute.EXTERNAL_ID -> where.eq("externalId", query.value)
        ScimAttribute.USER_NAME -> throw IllegalArgumentException("groups have no userName")
      }
      is ScimQuery.And -> {
        val and = where.and()
        query.parts.forEach { apply(it, and) }
        and.endAnd()
      }
      is ScimQuery.Or -> {
        val or = where.or()
        query.parts.forEach { apply(it, or) }
        or.endOr()
      }
    }
  }

  override fun get(id: UUID, withMembers: Boolean): ScimGroup? =
    QDbDirectoryGroup().id.eq(id).organization.id.eq(conversions.organizationId()).findOne()
      ?.let { toScim(listOf(it), withMembers).first() }

  override fun create(displayName: String, externalId: String?, members: Set<UUID>): ScimGroup {
    val name = validName(displayName)
    val external = validExternalId(externalId)
    checkMemberCount(members)
    return createTx(name, external, members)
  }

  /** its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction carries on */
  @Transactional(noRollbackFor = [ScimGroupApi.ConflictException::class, ScimGroupApi.InvalidException::class,
    ScimGroupApi.VersionMismatchException::class, ScimGroupApi.UnknownMemberException::class,
    ScimGroupApi.MappingNotAllowedException::class, ScimGroupApi.UnknownGroupException::class])
  protected open fun createTx(displayName: String, externalId: String?, members: Set<UUID>): ScimGroup {
    // the organisation's row before its members', the order a mapping change takes them in: saving the group needs the
    // organisation's row too (its foreign key), so taking the members' first could deadlock with one
    lockOrganisation()
    checkExternalIdFree(externalId, null)
    lockMembers(members)
    checkMembers(members)

    val group = DbDirectoryGroup()
    group.id = UUID.randomUUID()
    group.organization = conversions.dbOrganization()
    group.displayName = displayName
    group.externalId = externalId
    group.save()

    addMembers(group, members)
    // a new group has no mappings, so it gives no one anything yet
    log.info("scim: created directory group {} ({}) with {} members", group.id, displayName, members.size)
    return toScim(listOf(group), true).first()
  }

  override fun replace(
    id: UUID, displayName: String, externalId: String?, members: Set<UUID>, expectedVersion: Long?
  ): ScimGroup? = patch(id, displayName, externalId, ScimMemberChanges(replace = members), expectedVersion)

  override fun patch(id: UUID, patch: ScimGroupPatch, expectedVersion: Long?): ScimGroup? {
    val name = patch.displayName?.let { validName(it) }
    val external = if (patch.setsExternalId) validExternalId(patch.externalId) else null
    val members = patch.members
    checkMemberCount(members.replace ?: setOf())
    checkMemberCount(members.add)
    checkMemberCount(members.remove)
    return patchTx(id, name, patch.setsExternalId, external, members, expectedVersion)
  }

  /** its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction carries on */
  @Transactional(noRollbackFor = [ScimGroupApi.ConflictException::class, ScimGroupApi.InvalidException::class,
    ScimGroupApi.VersionMismatchException::class, ScimGroupApi.UnknownMemberException::class,
    ScimGroupApi.MappingNotAllowedException::class, ScimGroupApi.UnknownGroupException::class])
  protected open fun patchTx(
    id: UUID, displayName: String?, setsExternalId: Boolean, newExternalId: String?, changes: ScimMemberChanges,
    expectedVersion: Long?
  ): ScimGroup? {
    val group = lockGroup(id) ?: return null
    if (expectedVersion != null && expectedVersion != group.version) {
      throw ScimGroupApi.VersionMismatchException()
    }
    // what the PATCH doesn't change is kept as the locked row has it, not as it was read before
    val externalId = if (setsExternalId) newExternalId else group.externalId
    if (externalId != group.externalId) {
      lockOrganisation()
      checkExternalIdFree(externalId, id)
    }

    val current = memberIds(id)
    val wanted = ((changes.replace ?: current) + changes.add) - changes.remove
    val added = wanted - current
    val removed = current - wanted
    lockMembers(added + removed)
    checkMembers(added)

    displayName?.let { group.displayName = it }
    group.externalId = externalId
    // the version changes when only the members do, so an ETag a client holds is out of date
    group.markAsDirty()
    group.save()

    if (removed.isNotEmpty()) {
      QDbDirectoryGroupMember().directoryGroup.id.eq(id).person.id.`in`(removed).delete()
    }
    addMembers(group, added)

    if ((added.isNotEmpty() || removed.isNotEmpty()) && hasMappings(id)) {
      ScimMembership.recompute(added + removed, conversions.organizationId(), internalGroups)
    }

    if (added.isNotEmpty() || removed.isNotEmpty()) {
      log.info("scim: directory group {}: {} joined, {} left", id, added.size, removed.size)
    }
    return toScim(listOf(group), true).first()
  }

  override fun delete(id: UUID, expectedVersion: Long?): Boolean = deleteTx(id, expectedVersion)

  /** its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction carries on */
  @Transactional(noRollbackFor = [ScimGroupApi.ConflictException::class, ScimGroupApi.InvalidException::class,
    ScimGroupApi.VersionMismatchException::class, ScimGroupApi.UnknownMemberException::class,
    ScimGroupApi.MappingNotAllowedException::class, ScimGroupApi.UnknownGroupException::class])
  protected open fun deleteTx(id: UUID, expectedVersion: Long?): Boolean {
    val group = lockGroup(id) ?: return false
    if (expectedVersion != null && expectedVersion != group.version) {
      throw ScimGroupApi.VersionMismatchException()
    }

    val members = memberIds(id)
    val mapped = hasMappings(id)
    // its members and mappings go with it (on delete cascade)
    QDbDirectoryGroupMember().directoryGroup.id.eq(id).delete()
    QDbScimGroupMapping().directoryGroup.id.eq(id).delete()
    group.delete()

    if (mapped) {
      ScimMembership.recompute(members, conversions.organizationId(), internalGroups)
    }
    log.info("scim: deleted directory group {} ({}), which had {} members", id, group.displayName, members.size)
    return true
  }

  // ---- superusers

  override fun directoryGroups(filter: String?, max: Int, page: Int): DirectoryGroupPage {
    var q = QDbDirectoryGroup().organization.id.eq(conversions.organizationId())
    filter?.trim()?.takeIf { it.isNotEmpty() }?.let { q = q.displayName.icontains(it) }
    val size = max.coerceIn(1, 100)
    val total = q.findCount()
    val groups = q.orderBy().displayName.asc().orderBy().id.asc()
      .setFirstRow(page.coerceAtLeast(0) * size).setMaxRows(size).findList()
    return DirectoryGroupPage(total, info(groups))
  }

  override fun directoryGroup(id: UUID): DirectoryGroupInfo? =
    QDbDirectoryGroup().id.eq(id).organization.id.eq(conversions.organizationId()).findOne()
      ?.let { info(listOf(it)).first() }

  override fun setMappings(
    directoryGroupId: UUID, groupIds: Set<UUID>, changedBy: UUID, expectedVersion: Long?
  ): DirectoryGroupInfo? = setMappingsTx(directoryGroupId, groupIds, changedBy, expectedVersion)

  /** its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction carries on */
  @Transactional(noRollbackFor = [ScimGroupApi.ConflictException::class, ScimGroupApi.InvalidException::class,
    ScimGroupApi.VersionMismatchException::class, ScimGroupApi.UnknownMemberException::class,
    ScimGroupApi.MappingNotAllowedException::class, ScimGroupApi.UnknownGroupException::class,
    ScimGroupApi.MappingsChangedException::class])
  protected open fun setMappingsTx(
    directoryGroupId: UUID, groupIds: Set<UUID>, changedBy: UUID, expectedVersion: Long?
  ): DirectoryGroupInfo? {
    val directoryGroup = lockGroup(directoryGroupId) ?: return null
    // checked holding the group's lock, which every change to its mappings takes
    if (expectedVersion != null && expectedVersion != directoryGroup.mappingsVersion) {
      throw ScimGroupApi.MappingsChangedException()
    }
    val orgId = directoryGroup.organization.id
    // held until this commits: a switch going off, or a group becoming a group member manager group, meanwhile waits
    // for this and then sees the mapping, and the groups and switches read below are as they are now
    ScimSwitches.lock(orgId)

    val groups = if (groupIds.isEmpty()) listOf() else
      QDbGroup().id.`in`(groupIds).whenArchived.isNull.owningPortfolio.fetch().findList()
        .filter { (it.owningOrganization?.id ?: it.owningPortfolio?.organization?.id) == orgId }

    val existing = QDbScimGroupMapping().directoryGroup.id.eq(directoryGroupId).group.fetch().findList()
    val existingIds = existing.map { it.group.id }.toSet()

    // a mapping already there is known even when its group has been archived since: it is kept or removed as asked
    val unknown = groupIds - groups.map { it.id }.toSet() - existingIds
    if (unknown.isNotEmpty()) {
      throw ScimGroupApi.UnknownGroupException(unknown)
    }

    // only a new mapping is checked against the switches: one that is already there stays (the sync ignores it
    // while its switch is off)
    val (allowSuperuser, allowPortfolioAdmin) = ScimSwitches.stored(orgId)
    groups.filter { !existingIds.contains(it.id) }.forEach { group ->
      val switch = ScimMembership.switchNeeded(group)
      if (switch == ScimConfig.cfg_allow_superuser && !allowSuperuser ||
        switch == ScimConfig.cfg_allow_portfolio_admin && !allowPortfolioAdmin) {
        throw ScimGroupApi.MappingNotAllowedException(switch!!, group.name)
      }
    }

    val removed = existing.filter { !groupIds.contains(it.group.id) }
    removed.forEach { it.delete() }
    val organization = directoryGroup.organization
    val added = groups.filter { !existingIds.contains(it.id) }
    added.forEach { DbScimGroupMapping(organization, directoryGroup, it, changedBy).save() }

    if (removed.isNotEmpty() || added.isNotEmpty()) {
      mappingsChanged(directoryGroup)
      log.info("scim: {} mapped directory group {} ({}) to groups {} (added {}, removed {})", changedBy,
        directoryGroupId, directoryGroup.displayName, groupIds, added.map { it.id }, removed.map { it.group.id })
      ScimMembership.recompute(memberIds(directoryGroupId), conversions.organizationId(), internalGroups)
    }

    return info(listOf(directoryGroup)).first()
  }

  override fun removeMapping(directoryGroupId: UUID, groupId: UUID, changedBy: UUID): Boolean =
    removeMappingTx(directoryGroupId, groupId, changedBy)

  /** its checks throw before anything is written, so there is nothing to roll back, and a surrounding transaction carries on */
  @Transactional(noRollbackFor = [ScimGroupApi.ConflictException::class, ScimGroupApi.InvalidException::class,
    ScimGroupApi.VersionMismatchException::class, ScimGroupApi.UnknownMemberException::class,
    ScimGroupApi.MappingNotAllowedException::class, ScimGroupApi.UnknownGroupException::class])
  protected open fun removeMappingTx(directoryGroupId: UUID, groupId: UUID, changedBy: UUID): Boolean {
    val directoryGroup = lockGroup(directoryGroupId) ?: return false
    val deleted = QDbScimGroupMapping().directoryGroup.id.eq(directoryGroupId).group.id.eq(groupId).delete()
    if (deleted == 0) return false
    mappingsChanged(directoryGroup)
    log.info("scim: {} removed the mapping from directory group {} to group {}", changedBy, directoryGroupId, groupId)
    ScimMembership.recompute(memberIds(directoryGroupId), conversions.organizationId(), internalGroups)
    return true
  }

  // ---- helpers

  /** held while an externalId is checked and taken, so two groups can't take the same one at once */
  private fun lockOrganisation() {
    QDbOrganization().id.eq(conversions.organizationId()).forUpdate().findOne()
  }

  /**
   * counts a change to [group]'s mappings, which its lock is held for. Only this column is written, so the group's own
   * version, which the identity provider's If-Match names, stays as it is
   */
  private fun mappingsChanged(group: DbDirectoryGroup) {
    group.mappingsVersion += 1
    QDbDirectoryGroup().id.eq(group.id).asUpdate().set("mappingsVersion", group.mappingsVersion).update()
  }

  private fun lockGroup(id: UUID): DbDirectoryGroup? =
    QDbDirectoryGroup().id.eq(id).organization.id.eq(conversions.organizationId()).forUpdate().findOne()

  private fun memberIds(id: UUID): Set<UUID> =
    QDbDirectoryGroupMember().select(QDbDirectoryGroupMember.Alias.person.id).directoryGroup.id.eq(id)
      .findList().map { it.person.id }.toSet()

  private fun hasMappings(id: UUID) = QDbScimGroupMapping().directoryGroup.id.eq(id).exists()

  private fun addMembers(group: DbDirectoryGroup, members: Set<UUID>) {
    if (members.isEmpty()) return
    QDbPerson().id.`in`(members).findList().forEach { DbDirectoryGroupMember(group, it).save() }
  }

  /** members must be people SCIM manages (not service accounts or FeatureHub's own) */
  private fun checkMembers(ids: Set<UUID>) {
    if (ids.isEmpty()) return
    val unknown = ids - knownMembers(ids)
    if (unknown.isNotEmpty()) {
      throw ScimGroupApi.UnknownMemberException(unknown)
    }
  }

  /**
   * Called with everyone a change adds to or takes from a group, before they are checked or their membership rows are
   * written. Locks them all, one at a time in [UUID] order as [ScimMembership.recompute] does (a database's `order by`
   * sorts them differently). Writing a directory group membership takes a lock on the person's row too (PostgreSQL's
   * foreign key check), so without this two directory groups adding the same people could each hold one and wait for
   * the other's when recompute locks them.
   */
  protected open fun lockMembers(ids: Set<UUID>) {
    ids.toSortedSet().forEach { QDbPerson().select(QDbPerson.Alias.id).id.eq(it).forUpdate().findOne() }
  }

  /**
   * Those of [ids] that may be a group's members: the people SCIM manages. A server holding more than one
   * organisation narrows this to the current organisation's people.
   */
  protected open fun knownMembers(ids: Set<UUID>): Set<UUID> =
    ScimUserSqlApi.scimPeople().select(QDbPerson.Alias.id).id.`in`(ids).findList().map { it.id }.toSet()

  private fun checkMemberCount(ids: Set<UUID>) {
    if (ids.size > ScimGroupApi.MAX_MEMBERS_PER_CHANGE) {
      throw ScimGroupApi.InvalidException("at most ${ScimGroupApi.MAX_MEMBERS_PER_CHANGE} members may change at once")
    }
  }

  private fun checkExternalIdFree(externalId: String?, except: UUID?) {
    if (externalId == null) return
    var others = QDbDirectoryGroup().organization.id.eq(conversions.organizationId()).externalId.eq(externalId)
    if (except != null) others = others.id.ne(except)
    if (others.exists()) {
      throw ScimGroupApi.ConflictException("a group with this externalId already exists")
    }
  }

  private fun validName(name: String): String {
    val trimmed = name.trim()
    if (trimmed.isEmpty() || trimmed.length > ScimGroupApi.MAX_NAME) {
      throw ScimGroupApi.InvalidException("displayName must be 1 to ${ScimGroupApi.MAX_NAME} characters")
    }
    return trimmed
  }

  private fun validExternalId(externalId: String?): String? {
    val trimmed = externalId?.trim()?.ifEmpty { null } ?: return null
    if (trimmed.length > ScimGroupApi.MAX_EXTERNAL_ID) {
      throw ScimGroupApi.InvalidException("externalId may be at most ${ScimGroupApi.MAX_EXTERNAL_ID} characters")
    }
    return trimmed
  }

  /**
   * The name each person is shown by in a group's members list, which should be the name `/Users` shows them by:
   * their own name, or else their email.
   */
  protected open fun memberNames(people: Collection<DbPerson>): Map<UUID, String> =
    people.associate { it.id to (it.name ?: it.email) }

  private fun toScim(groups: List<DbDirectoryGroup>, withMembers: Boolean): List<ScimGroup> {
    val members = if (!withMembers || groups.isEmpty()) mapOf() else {
      val found = QDbDirectoryGroupMember().directoryGroup.id.`in`(groups.map { it.id })
        .person.fetch(QDbPerson.Alias.id, QDbPerson.Alias.name, QDbPerson.Alias.email)
        .findList()
      val names = memberNames(found.map { it.person }.distinctBy { it.id })
      found.groupBy({ it.directoryGroup.id },
        { ScimGroupMember(it.person.id, names[it.person.id] ?: it.person.name ?: it.person.email) })
    }

    return groups.map { g ->
      ScimGroup(
        g.id, g.displayName, g.externalId, g.version,
        g.whenCreated?.atZone(ZoneId.systemDefault())?.toInstant(),
        g.whenUpdated?.atZone(ZoneId.systemDefault())?.toInstant(),
        if (withMembers) members[g.id] ?: listOf() else null
      )
    }
  }

  private fun info(groups: List<DbDirectoryGroup>): List<DirectoryGroupInfo> {
    if (groups.isEmpty()) return listOf()
    val ids = groups.map { it.id }
    // a mapping to an archived group gives no one anything, so it isn't shown
    val mappings = QDbScimGroupMapping().directoryGroup.id.`in`(ids)
      .group.whenArchived.isNull
      .group.fetch().group.owningPortfolio.fetch()
      .findList()
      .groupBy { it.directoryGroup.id }

    return groups.map { g ->
      DirectoryGroupInfo(
        g.id, g.displayName, g.externalId,
        QDbDirectoryGroupMember().directoryGroup.id.eq(g.id).findCount(),
        (mappings[g.id] ?: listOf()).map {
          MappedGroup(it.group.id, it.group.name, it.group.owningPortfolio?.id, it.group.owningPortfolio?.name)
        }.sortedWith(compareBy({ it.portfolioName ?: "" }, { it.groupName })),
        g.mappingsVersion
      )
    }
  }
}
