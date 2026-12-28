package io.featurehub.db.api

import io.featurehub.mr.model.RoleType

/**
 * What the roles someone (or a service account) has in an environment allow. [RoleType.CHANGE_VALUE] allows both what
 * [RoleType.SET_VALUE] and what [RoleType.RETIRE] do, so ask this rather than looking for one of them.
 */
object EnvironmentPermissions {
  /** set values and strategies */
  @JvmStatic
  fun canSetValue(roles: Collection<RoleType?>): Boolean =
    roles.contains(RoleType.CHANGE_VALUE) || roles.contains(RoleType.SET_VALUE)

  /** retire a feature's value, and bring it back */
  @JvmStatic
  fun canRetire(roles: Collection<RoleType?>): Boolean =
    roles.contains(RoleType.CHANGE_VALUE) || roles.contains(RoleType.RETIRE)

  /** whether someone with [held] can do everything that [needed] allows, whichever roles either has it from */
  @JvmStatic
  fun covers(held: Collection<RoleType?>, needed: Collection<RoleType?>): Boolean =
    held.containsAll(needed - valueRoles) &&
      (canSetValue(held) || !canSetValue(needed)) &&
      (canRetire(held) || !canRetire(needed))

  /**
   * The [given] roles as they are stored. Nobody can have another role without being able to read, so READ goes with any
   * of them, whether or not it was sent. Someone given no roles has no access, and stays that way.
   */
  @JvmStatic
  fun withRead(given: Collection<RoleType>): Set<RoleType> =
    if (given.isEmpty()) setOf() else setOf(RoleType.READ) + given

  /**
   * A service account's [stored] roles as Dacha and Edge are given them: only what they act on. Setting a value is
   * always CHANGE_VALUE to them, and they have no use for retiring, so one of an older release never sees a role it
   * doesn't know. An account with any role can read, and they take one with none as having no access, so it still has
   * READ when all it can do is retire.
   */
  @JvmStatic
  fun forEdge(stored: Collection<RoleType>): List<RoleType> {
    val sent = (withRead(stored) - valueRoles).toList()
    return if (canSetValue(stored)) sent + RoleType.CHANGE_VALUE else sent
  }

  private val valueRoles = setOf(RoleType.CHANGE_VALUE, RoleType.SET_VALUE, RoleType.RETIRE)
}
