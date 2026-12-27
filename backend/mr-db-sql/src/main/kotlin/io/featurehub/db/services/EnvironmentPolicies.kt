package io.featurehub.db.services

import io.ebean.PersistenceContextScope
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.EnvironmentPolicyApi
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbEnvironmentPolicy
import io.featurehub.db.model.DbEnvironmentPolicyHistory
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbEnvironmentPolicy
import io.featurehub.db.model.query.QDbPortfolio
import java.util.UUID

/**
 * Making a portfolio's first policies, giving environments theirs, and keeping an environment's production flag in step
 * with its policy: it is set exactly when the policy has legacy production on. Callers save what they change, in their
 * own transaction.
 *
 * The two can disagree for a while: an older server sets the flag and not the policy during a rolling upgrade, and the
 * upgrade job ([EnvironmentPolicyBackfill]) can leave a portfolio for a later start. So the flag is only worked out again
 * when what it comes from is changed: the environment's policy, its `production` field, or whether its policy has legacy
 * production on. Any other change leaves it as it is.
 *
 * Whatever changes policies, or which environments have them, locks what it needs in this order: the portfolio, its
 * policies in order of id, then the environments (which saving them does). Saving an environment needs no portfolio lock.
 */
object EnvironmentPolicies {
  const val DEV_POLICY_NAME = "dev"
  const val TEST_POLICY_NAME = "test"
  const val PRODUCTION_POLICY_NAME = "production"

  /**
   * Makes the three policies every portfolio starts with (dev, test and production), and records the production one as
   * the portfolio's original. The caller has either just inserted the portfolio, or holds its lock and has found it has
   * no original production policy. Nobody can have made a policy in it before this: see
   * [EnvironmentPolicySqlApi.create].
   */
  fun makeFirstPolicies(portfolio: DbPortfolio, who: DbPerson?): DbEnvironmentPolicy {
    make(DbEnvironmentPolicy(portfolio, DEV_POLICY_NAME, DbEnvironmentPolicy.Colour.TEAL, who).apply {
      description = "New features start unlocked."
    }, who)

    make(DbEnvironmentPolicy(portfolio, TEST_POLICY_NAME, DbEnvironmentPolicy.Colour.AMBER, who).apply {
      description = "New features start locked."
      isLockDefault = true
    }, who)

    val production = make(
      DbEnvironmentPolicy(portfolio, PRODUCTION_POLICY_NAME, DbEnvironmentPolicy.Colour.RED, who).apply {
        description = "New features start locked, and AI assistants can't make changes."
        isLockDefault = true
        isAiChanges = false
        isLegacyProduction = true
      }, who)

    portfolio.productionPolicy = production
    portfolio.save()

    return production
  }

  private fun make(policy: DbEnvironmentPolicy, who: DbPerson?): DbEnvironmentPolicy {
    policy.save()
    recordChange(policy, DbEnvironmentPolicyHistory.ChangeType.CREATED, who)
    return policy
  }

  /**
   * The portfolio's original production policy. A portfolio still without its first policies (an older server made it
   * since the upgrade, or the upgrade couldn't do it) gets them, committed at once in a transaction of their own, so an
   * environment saved next, in its own transaction, can refer to one. The portfolio is locked, so two of these can't both
   * make them.
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  fun productionPolicy(portfolio: DbPortfolio, who: DbPerson?): DbEnvironmentPolicy {
    portfolio.productionPolicy?.let { return it }

    // the one locked is saved, not the caller's, which someone else may have saved since it was read
    val locked = QDbPortfolio().id.eq(portfolio.id).forUpdate().findOne() ?: portfolio
    // another may have made them while this waited
    val production = locked.productionPolicy ?: makeFirstPolicies(locked, who)

    // the caller's says so too, and isn't left with changes or an older version
    portfolio.refresh()
    return production
  }

  fun recordChange(policy: DbEnvironmentPolicy, changeType: DbEnvironmentPolicyHistory.ChangeType, who: DbPerson?) {
    DbEnvironmentPolicyHistory(policy, changeType, who).save()
  }

  /**
   * The environment gets this policy, which must be one of its portfolio's, or none. [lockPolicy] then sets its production
   * flag.
   */
  @Throws(EnvironmentPolicyApi.PolicyNotInPortfolioException::class)
  fun setPolicy(environment: DbEnvironment, portfolio: DbPortfolio, policyId: UUID?) {
    environment.policy = policyId?.let {
      QDbEnvironmentPolicy().id.eq(it).portfolio.id.eq(portfolio.id).findOne()
        ?: throw EnvironmentPolicyApi.PolicyNotInPortfolioException()
    }
  }

  /**
   * true gives the environment the portfolio's original production policy, unless the one it has makes it a production one:
   * then it already is one, and keeps it (a client sends back the production it read, with any other change). false says
   * it is not one: [lockPolicy] takes its policy off if, once that is locked, it has legacy production on.
   */
  fun setProduction(environment: DbEnvironment, portfolio: DbPortfolio, production: Boolean, who: DbPerson?) {
    if (production && environment.policy?.isLegacyProduction != true) {
      environment.policy = productionPolicy(portfolio, who)
    }
  }

  /** What a change to an environment says about its policy */
  enum class Change {
    /** nothing: its policy and production flag stay as they are */
    NONE,

    /** that it is a production one: it keeps a policy with legacy production on, or has the original production policy */
    PRODUCTION,

    /** that it is not a production one: a policy with legacy production on is taken off it */
    NOT_PRODUCTION,

    /** which policy it has, or that it has none */
    POLICY
  }

  /**
   * Called in the transaction that saves the environment, once its policy is set: locks that, and the one it has now if
   * it is losing it, in order of id, so it takes turns with a change to one of them: a change to a policy either waits
   * for the save, and finds the environment as it left it, or the save waits for the policy.
   *
   * Where [change] says something of its policy, its production flag is then set from the policy as it now is. Otherwise
   * it stays as it is: if its policy was changed since the environment was read and that changed its flag, the environment
   * has a new version, and the save is refused as a conflict.
   *
   * @throws EnvironmentPolicyApi.PolicyNotInPortfolioException the policy it was to be given has been removed
   * @throws OptimisticLockingException it is to be a production one, and the policy that made it one has been removed or
   * no longer does: the client reads it again
   */
  @Throws(EnvironmentPolicyApi.PolicyNotInPortfolioException::class, OptimisticLockingException::class)
  fun lockPolicy(environment: DbEnvironment, change: Change) {
    val wanted = environment.policy?.id
    val has = environment.id?.let { currentPolicyId(it) }
    val ids = setOfNotNull(wanted, has)
    val locked = if (ids.isEmpty()) listOf() else
      QDbEnvironmentPolicy().id.`in`(ids).orderBy().id.asc().forUpdate().findList()

    // as it is now that it is locked: how the values of a new environment start comes from it too
    var policy = locked.find { it.id == wanted }

    when (change) {
      Change.NONE -> {
        environment.policy = policy
        return
      }

      Change.POLICY -> if (wanted != null && policy == null) {
        throw EnvironmentPolicyApi.PolicyNotInPortfolioException()
      }

      // decided from the policy as it now is: legacy production may have been turned on or off since it was read
      Change.NOT_PRODUCTION -> if (policy?.isLegacyProduction == true) policy = null

      // the original production policy is what it asked for, even with legacy production turned off
      Change.PRODUCTION -> if (policy == null || (!policy.isLegacyProduction &&
          policy.id != environment.parentApplication.portfolio.productionPolicy?.id)) {
        throw OptimisticLockingException()
      }
    }

    environment.policy = policy
    environment.isProductionEnvironment = policy?.isLegacyProduction == true
  }

  private fun currentPolicyId(environmentId: UUID): UUID? =
    QDbEnvironmentPolicy().environments.id.eq(environmentId).findIds<UUID>().firstOrNull()

  /**
   * Called in the transaction that makes a new environment's values, once the environment is saved: gives the environment
   * its policy as it is now, and locks it, so the values start as it says. A change to it, or to which policy the
   * environment has, committed since the environment was saved is seen here (even while this waited for the lock), and a
   * change to the policy made now waits for the values.
   */
  fun lockForNewValues(environment: DbEnvironment) {
    val id = environment.id ?: return
    val locked = currentPolicyId(id)?.let { QDbEnvironmentPolicy().id.eq(it).forUpdate().findOne() }
    // the change that takes a policy off an environment holds its lock, so once it is locked, which the environment has
    // can be read again
    val now = currentPolicyId(id)

    // only to make its values: the environment isn't saved again here
    environment.policy = when (now) {
      null -> null
      locked?.id -> locked
      // it was given another meanwhile. That one isn't locked too, as that could be out of order
      else -> QDbEnvironmentPolicy().id.eq(now).setPersistenceContextScope(PersistenceContextScope.QUERY).findOne()
    }
  }
}
