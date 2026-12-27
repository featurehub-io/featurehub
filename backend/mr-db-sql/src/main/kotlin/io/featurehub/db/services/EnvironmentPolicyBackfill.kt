package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbEnvironmentPolicy
import io.featurehub.db.model.query.QDbPortfolio
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * The after-migration job `environment-policies`. It gives every portfolio, with applications or not, the three policies a
 * new one starts with (dev, test and production), in the name of a superuser of the organisation, and gives the
 * production one to each environment marked production, so the API's `production` field says what it said before for
 * every environment. No other environment is given a policy, and no value that exists is changed.
 *
 * Each portfolio is done in a transaction of its own. What it does is chosen by what is missing (a portfolio without its
 * original production policy, or an environment marked production whose policy doesn't make it one), so it can be run
 * again, and is, on every later start (see [io.featurehub.db.utils.ComplexUpdateMigrations]), for portfolios it couldn't
 * do and for what an older server made or marked during a rolling upgrade or after a rollback. A portfolio that can't be
 * done is logged and left as it was, so the others, and the after-migration jobs after this one, still run.
 *
 * Whoever sets or clears an environment's policy also sets whether it is marked production, so running it again never
 * replaces what they chose.
 */
open class EnvironmentPolicyBackfill @Inject constructor(
  private val conversions: Conversions,
  private val internalPersonApi: InternalPersonApi,
) {
  private val log: Logger = LoggerFactory.getLogger(EnvironmentPolicyBackfill::class.java)

  /**
   * @return how many portfolios were changed
   */
  fun backfill(): Int {
    if (!conversions.hasOrganisation()) return 0

    val blame = mutableMapOf<UUID, DbPerson?>()

    // t0 is the environment
    val unmarked = QDbEnvironment().productionEnvironment.isTrue
      .raw("not exists (select 1 from fh_env_policy p where p.id = t0.fk_env_policy_id and p.legacy_prod = ?)", true)
      .findList()
      .map { it.parentApplication.portfolio.let { p -> p.id to p.organization.id } }

    val withoutPolicies = QDbPortfolio().productionPolicy.isNull.findList().map { it.id to it.organization.id }

    var failed = 0
    val done = (withoutPolicies + unmarked).distinct().count { (portfolioId, orgId) ->
      try {
        inOrganisation(orgId) { backfillPortfolio(portfolioId, blame) }
      } catch (e: Exception) {
        // one portfolio that can't be done mustn't stop the rest, nor the after-migration jobs after this one: it is
        // left as it was, and the run on a later start does it
        log.error("could not give portfolio {} its environment policies: it is left as it was", portfolioId, e)
        failed++
        false
      }
    }

    log.info("gave {} portfolios their environment policies", done)
    if (failed > 0) {
      log.error("{} portfolios could not be given their environment policies (see above)", failed)
    }
    return done
  }

  /**
   * Runs [work], the backfill of one portfolio of organisation [orgId], in that organisation: where the policies made
   * record their organisation, it is set for them here.
   */
  protected open fun <T> inOrganisation(orgId: UUID, work: () -> T): T = work()

  /**
   * Gives the portfolio its first policies if it has none, and gives the production one to each of its environments
   * marked production whose policy doesn't make it one.
   *
   * @return whether anything changed
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  open fun backfillPortfolio(portfolioId: UUID, blame: MutableMap<UUID, DbPerson?>): Boolean {
    // locked in the order every change to policies locks them (see [EnvironmentPolicies]), as other servers can be
    // serving meanwhile
    val portfolio = QDbPortfolio().id.eq(portfolioId).forUpdate().findOne() ?: return false
    val made = portfolio.productionPolicy == null

    val orgId = portfolio.organization.id
    val person = blame.getOrPut(orgId) {
      try {
        internalPersonApi.findSuperUserToBlame(orgId)
      } catch (e: Exception) {
        portfolio.whoCreated
      }
    }

    val production = portfolio.productionPolicy?.let {
      QDbEnvironmentPolicy().id.eq(it.id).forUpdate().findOne()
    } ?: EnvironmentPolicies.makeFirstPolicies(portfolio, person)

    // read as they are once they are locked, and held until they have the policy: one made not a production one at the
    // same time isn't given it
    var given = 0
    val marked = QDbEnvironment().parentApplication.portfolio.id.eq(portfolioId).productionEnvironment.isTrue
      .findIds<UUID>()
    (if (marked.isEmpty()) listOf() else
      QDbEnvironment().id.`in`(marked).productionEnvironment.isTrue.orderBy().id.asc().forUpdate().findList())
      .forEach { env ->
        if (env.policy?.isLegacyProduction != true) {
          env.policy = production
          // false if someone has turned legacy production off for it
          env.isProductionEnvironment = production.isLegacyProduction
          env.save()
          given++
        }
      }

    return made || given > 0
  }
}
