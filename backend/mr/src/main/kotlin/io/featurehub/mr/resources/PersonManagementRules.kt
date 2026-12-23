package io.featurehub.mr.resources

import io.featurehub.db.api.PersonApi
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Person
import java.util.*

/** who may manage whom, shared by the resources that change people and their tokens */
class PersonManagementRules(
  private val authManager: AuthManagerService,
  private val personApi: PersonApi,
) {
  /**
   * A superadmin may manage anyone. Anyone else may only manage someone who isn't a superadmin and all of whose groups
   * belong to portfolios they administer, so managing them can't reach a portfolio the caller doesn't administer.
   * The caller must also be an admin: callers check that first.
   */
  fun mayManage(caller: Person, targetId: UUID): Boolean =
    authManager.isOrgAdmin(caller) ||
      (!authManager.isOrgAdmin(targetId) &&
        personApi.groupPortfolioIds(targetId).all { authManager.isPortfolioAdmin(it, caller.id!!.id) })

  /**
   * Whether [caller] may hand out or take away an admin service account's tokens: an admin who may [mayManage] it.
   * Only a superadmin may for an account in no group: whoever holds its token gets whatever groups it is put in
   * later, which could be a superadmin's or another portfolio's.
   */
  fun mayManageTokensOf(caller: Person, targetId: UUID): Boolean {
    if (authManager.isOrgAdmin(caller)) {
      return true
    }

    val callerId = caller.id!!.id
    if (!authManager.isAnyAdmin(callerId) || authManager.isOrgAdmin(targetId)) {
      return false
    }

    val portfolios = personApi.groupPortfolioIds(targetId)
    return portfolios.isNotEmpty() && portfolios.all { authManager.isPortfolioAdmin(it, callerId) }
  }
}
