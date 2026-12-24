package io.featurehub.db.api

import java.time.Instant
import java.util.UUID

/** a member of a directory group, as SCIM shows them */
data class ScimGroupMember(val id: UUID, val display: String?)

data class ScimGroup(
  val id: UUID,
  val displayName: String,
  val externalId: String?,
  val version: Long,
  val whenCreated: Instant?,
  val whenUpdated: Instant?,
  /** null when the caller asked to leave members out */
  val members: List<ScimGroupMember>?,
)

data class ScimGroups(val total: Int, val groups: List<ScimGroup>)

/**
 * What a SCIM PATCH does to a group's members, in the order its operations came: [replace] (if any) sets them, then
 * [add] and [remove] change that.
 */
data class ScimMemberChanges(
  val replace: Set<UUID>? = null,
  val add: Set<UUID> = setOf(),
  val remove: Set<UUID> = setOf(),
)

/**
 * What a PATCH changes. A displayName left null, or an externalId with [setsExternalId] false, is kept as the group
 * has it when the change is made, so a PATCH that names no version changes only what it says.
 */
data class ScimGroupPatch(
  val displayName: String? = null,
  val externalId: String? = null,
  val setsExternalId: Boolean = false,
  val members: ScimMemberChanges = ScimMemberChanges(),
)

/** a FeatureHub group a directory group is mapped to */
data class MappedGroup(val groupId: UUID, val groupName: String, val portfolioId: UUID?, val portfolioName: String?)

data class DirectoryGroupInfo(
  val id: UUID,
  val displayName: String,
  val externalId: String?,
  val memberCount: Int,
  val mappedGroups: List<MappedGroup>,
  /** counts the changes to the mappings: a save of them names the one it was made from */
  val mappingsVersion: Long = 0,
)

data class DirectoryGroupPage(val total: Int, val groups: List<DirectoryGroupInfo>)

/**
 * The groups an identity provider pushes through SCIM ("directory groups"), and the superusers' mappings from them
 * to FeatureHub groups. Directory groups give no access by themselves: their members are in the FeatureHub groups
 * they are mapped to, for as long as they are members (see ScimMembership).
 */
interface ScimGroupApi {
  class ConflictException(message: String) : RuntimeException(message)
  class InvalidException(message: String) : RuntimeException(message)
  class VersionMismatchException : RuntimeException("the group has changed since this version")

  /** a member that isn't one of the people SCIM manages */
  class UnknownMemberException(val ids: Collection<UUID>) :
    RuntimeException("not people SCIM manages: ${ids.joinToString(", ")}")

  /** a mapping to a group the switch (a System Config key) doesn't allow now */
  class MappingNotAllowedException(val switch: String, val groupName: String) :
    RuntimeException("$switch is off, so no directory group may be mapped to $groupName")

  class UnknownGroupException(val ids: Collection<UUID>) :
    RuntimeException("no such groups: ${ids.joinToString(", ")}")

  /** a save of a directory group's mappings made from an older list of them than is stored now */
  class MappingsChangedException :
    RuntimeException("the directory group's mappings have been changed elsewhere, please refresh and try again")

  // ---- SCIM

  /** [query] may compare displayName and externalId only */
  fun find(query: ScimQuery?, startIndex: Int, count: Int, withMembers: Boolean): ScimGroups

  fun get(id: UUID, withMembers: Boolean): ScimGroup?

  fun create(displayName: String, externalId: String?, members: Set<UUID>): ScimGroup

  /** null if there is no such group */
  fun replace(id: UUID, displayName: String, externalId: String?, members: Set<UUID>, expectedVersion: Long?): ScimGroup?

  /** null if there is no such group */
  fun patch(
    id: UUID, displayName: String, externalId: String?, members: ScimMemberChanges, expectedVersion: Long?
  ): ScimGroup? = patch(id, ScimGroupPatch(displayName, externalId, true, members), expectedVersion)

  /** null if there is no such group */
  fun patch(id: UUID, patch: ScimGroupPatch, expectedVersion: Long?): ScimGroup?

  /** false if there is no such group; its members leave the groups it put them in */
  fun delete(id: UUID, expectedVersion: Long?): Boolean

  // ---- superusers

  fun directoryGroups(filter: String?, max: Int, page: Int): DirectoryGroupPage

  fun directoryGroup(id: UUID): DirectoryGroupInfo?

  /**
   * replaces the directory group's mappings; null if there is no such directory group. With [expectedVersion], the
   * mappings' version the list was made from, it throws [ScimGroupApi.MappingsChangedException] if they have changed
   * since.
   */
  fun setMappings(
    directoryGroupId: UUID, groupIds: Set<UUID>, changedBy: UUID, expectedVersion: Long?
  ): DirectoryGroupInfo?

  /** false if there was no such mapping */
  fun removeMapping(directoryGroupId: UUID, groupId: UUID, changedBy: UUID): Boolean

  companion object {
    const val MAX_NAME = 255
    const val MAX_EXTERNAL_ID = 200
    /** the most members one request may add, remove or set */
    const val MAX_MEMBERS_PER_CHANGE = 10000
  }
}
