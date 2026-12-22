package io.featurehub.db.services

import io.featurehub.db.model.query.QDbScimGroupMapping
import io.featurehub.db.model.query.QDbSystemConfig
import io.featurehub.systemcfg.ScimConfig
import java.util.UUID

/** the group mapping switches, read from the database (query beans are only enhanced in this package) */
object ScimSwitches {
  /** the directory group mappings to groups that [switch] allows */
  @JvmStatic
  fun mappingsNeeding(switch: String, orgId: UUID): Int {
    // a mapping to an archived group gives no one anything, so it doesn't stop a switch going off
    val mappings = QDbScimGroupMapping().organization.id.eq(orgId).group.adminGroup.isTrue.group.whenArchived.isNull
    return if (switch == ScimConfig.cfg_allow_superuser) mappings.group.owningPortfolio.isNull.findCount()
      else mappings.group.owningPortfolio.isNotNull.findCount()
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
