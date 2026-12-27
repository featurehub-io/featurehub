package io.featurehub.db.api

import io.featurehub.mr.model.CreateEnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicy
import io.featurehub.mr.model.EnvironmentPolicyHistoryResult
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.UpdateEnvironmentPolicy
import java.util.UUID

/**
 * A portfolio's environment policies. Changing a policy never changes a feature value that exists: a policy's defaults
 * apply only to values made after it is set (see FeatureValueDefaults). Every change is recorded in the policy's
 * history.
 */
interface EnvironmentPolicyApi {
  class DuplicatePolicyNameException : RuntimeException()
  class PolicyNotFoundException : RuntimeException()
  /** an environment was given a policy that isn't one of its portfolio's */
  class PolicyNotInPortfolioException : RuntimeException()
  /**
   * the portfolio's original production policy was to be removed: an environment created or set as a production one gets
   * it, so it stays
   */
  class ProductionPolicyCantBeRemovedException : RuntimeException()

  fun list(portfolioId: UUID, includeEnvironments: Boolean): List<EnvironmentPolicy>?

  fun get(portfolioId: UUID, policyId: UUID, includeEnvironments: Boolean): EnvironmentPolicy?

  @Throws(DuplicatePolicyNameException::class)
  fun create(portfolioId: UUID, policy: CreateEnvironmentPolicy, createdBy: Person): EnvironmentPolicy?

  @Throws(DuplicatePolicyNameException::class, PolicyNotFoundException::class, OptimisticLockingException::class)
  fun update(portfolioId: UUID, policyId: UUID, policy: UpdateEnvironmentPolicy, updatedBy: Person): EnvironmentPolicy

  /**
   * @param replacementId the policy the environments that have this one are given, or null to leave them with none
   * @throws PolicyNotInPortfolioException the replacement is this policy, or isn't one of the portfolio's
   */
  @Throws(PolicyNotFoundException::class, OptimisticLockingException::class, PolicyNotInPortfolioException::class,
    ProductionPolicyCantBeRemovedException::class)
  fun delete(portfolioId: UUID, policyId: UUID, version: Long, replacementId: UUID?, deletedBy: Person)

  /**
   * @return the policy's changes, newest first (none for a policy the portfolio never had), or null if there is no such
   * portfolio
   */
  fun history(portfolioId: UUID, policyId: UUID, max: Int?, page: Int?): EnvironmentPolicyHistoryResult?
}
