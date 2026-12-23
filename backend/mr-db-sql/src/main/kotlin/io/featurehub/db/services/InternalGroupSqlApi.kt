package io.featurehub.db.services

import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPerson
import java.util.*

// if we just added a person to a group, don't add them again
class SuperuserChanges(var organization: DbOrganization) {
  val removedSuperusers = mutableListOf<UUID>()
  val addedSuperuserPersonIds = mutableListOf<UUID>()
  val addedSuperusers = mutableListOf<DbPerson>()
  val ignoredGroups = mutableListOf<UUID>()
  /**
   * A directory group made or unmade these superusers: the portfolio admin memberships that come with it are its own
   * (not manual), and taking it away leaves those an admin gave by hand
   */
  var fromDirectory = false
}

interface InternalGroupSqlApi {
  fun updateSuperusersFromPortfolioGroups(superuserChanges: SuperuserChanges)
  fun superuserGroup(org: DbOrganization): DbGroup?
  fun superuserGroup(orgId: UUID): DbGroup?

  /**
   * This returns an anemic list of groups that is populated ONLY by the "adminGroup" field and the
   * "owningPortfolio.id" (which might be null on a superuser group)
   */
  fun adminGroupsPersonBelongsTo(personId: UUID): List<DbGroup>
}
