package io.featurehub.db.services

import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.model.query.QDbScimGroupMapping
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.systemcfg.ScimConfig
import java.util.UUID

/**
 * The group mapping switches, read from the database (query beans are only enhanced in this package).
 *
 * A switch going off, a mapping being made and a group becoming a group member manager group each check what the
 * others have done, so each holds the organisation's row lock while it checks and until it commits: otherwise two of
 * them at once could each pass their check against what was there before the other, and leave a mapping the switches
 * don't allow.
 *
 * The lock order everywhere is a directory group's row, then the organisation's, then people's (in id order), then their
 * tokens'. Saving a row that refers to them (its foreign keys) locks them too: a new portfolio, for one, locks the person
 * making it and then the organisation. Anything that does that while it could meet a change holding the organisation takes
 * [lock] first, or the two could each hold what the other waits for.
 *
 * What each reads once it holds the lock is what is committed then, as every connection is READ COMMITTED (the Ebean
 * datasource's default, which MySQL and MariaDB connections are set to too): at REPEATABLE READ, reads after the wait
 * could still see the snapshot of the transaction's first read, from before the change it waited for.
 */
object ScimSwitches {
  /**
   * the organisation's row lock, held until the transaction ends: it serialises the switches with the mappings and roles
   * that need them, and comes before the lock on any person (see the class comment)
   */
  @JvmStatic
  fun lock(orgId: UUID) {
    QDbOrganization().select(QDbOrganization.Alias.id).id.eq(orgId).forUpdate().findOne()
  }

  /**
   * The directory group mappings to groups that [switch] allows: counted with [ScimMembership.switchNeeded], so which
   * groups need which switch is decided in one place (a group's portfolio roles, which can make it need one, can't be
   * asked about in a query)
   */
  @JvmStatic
  fun mappingsNeeding(switch: String, orgId: UUID): Int {
    // a mapping to an archived group gives no one anything, so it doesn't stop a switch going off
    val mappings = QDbScimGroupMapping().organization.id.eq(orgId).group.whenArchived.isNull.fetch("group")
    val candidates = if (switch == ScimConfig.cfg_allow_superuser)
      mappings.group.adminGroup.isTrue.group.owningPortfolio.isNull else mappings.group.owningPortfolio.isNotNull
    return candidates.findList().count { ScimMembership.switchNeeded(it.group) == switch }
  }

  /** whether each switch is on now, read from the database rather than a cache, as the sync checks them */
  @JvmStatic
  fun stored(orgId: UUID): Pair<Boolean, Boolean> {
    val stored = QDbSystemConfig().id.orgId.eq(orgId).id.key.`in`(ScimConfig.cfg_allow_superuser,
      ScimConfig.cfg_allow_portfolio_admin).findList().associate { it.id.key to it.value }
    return Pair(ScimConfig.storedEnabled(stored[ScimConfig.cfg_allow_superuser]),
      ScimConfig.storedEnabled(stored[ScimConfig.cfg_allow_portfolio_admin]))
  }
}
