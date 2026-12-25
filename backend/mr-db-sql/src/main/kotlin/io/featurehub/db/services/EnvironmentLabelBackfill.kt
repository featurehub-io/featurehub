package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbEnvironmentLabel
import io.featurehub.db.model.query.QDbPortfolio
import jakarta.inject.Inject
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.util.UUID

/**
 * The after-migration job `environment-production-labels`. Environments now say they are production ones by having a
 * label that is shown as production. This gives every portfolio with applications its built-in production label, in
 * the name of a superuser of the organisation, and gives that label to each environment that was marked production, so
 * the API's `production` field says what it said before for every environment.
 *
 * The label starts new values locked and not retired. Values that exist are not changed.
 *
 * Each portfolio is done in a transaction of its own. What it does is chosen by what is missing (a portfolio with no
 * production label, an environment marked production with no label shown as production), so it can be run again, and
 * a portfolio given its label through the API before the job reached it still has its other production environments
 * labelled. A portfolio that can't be done is logged and left as it was, so the others, and the after-migration jobs
 * after this one, still run. On every later start (see [io.featurehub.db.utils.ComplexUpdateMigrations]) it runs
 * again for environments marked production with no such label only, those left out or marked by an older server
 * during a rolling upgrade. A portfolio with no production label and none of those isn't given one then: it gets it
 * when it first needs it.
 */
open class EnvironmentLabelBackfill @Inject constructor(
  private val conversions: Conversions,
  private val internalPersonApi: InternalPersonApi,
) {
  private val log: Logger = LoggerFactory.getLogger(EnvironmentLabelBackfill::class.java)

  /**
   * @param everyPortfolio true for the job, which also gives each portfolio with applications its production label;
   * false for the run on a later start, which only labels environments marked production with no label shown as
   * production
   * @return how many portfolios were changed
   */
  @JvmOverloads
  fun backfill(everyPortfolio: Boolean = true): Int {
    if (!conversions.hasOrganisation()) return 0

    val blame = mutableMapOf<UUID, DbPerson?>()

    // t0 is the environment
    val unlabelled = QDbEnvironment().productionEnvironment.isTrue
      .raw(
        "not exists (select 1 from fh_env_label_link ll join fh_env_label l on l.id = ll.fk_label_id " +
          "where ll.fk_environment_id = t0.id and l.legacy_prod = ?)", true
      )
      .findList()
      .map { it.parentApplication.portfolio.let { p -> p.id to p.organization.id } }

    val withoutLabel = if (everyPortfolio)
      QDbPortfolio().productionLabel.isNull.applications.id.isNotNull.findList().map { it.id to it.organization.id }
    else listOf()

    var failed = 0
    val done = (withoutLabel + unlabelled).distinct().count { (portfolioId, orgId) ->
      try {
        inOrganisation(orgId) { backfillPortfolio(portfolioId, blame) }
      } catch (e: Exception) {
        // one portfolio that can't be done mustn't stop the rest, nor the after-migration jobs after this one: it is
        // left as it was, and the run on a later start labels its production environments
        log.error("could not give portfolio {} its production environment label: it is left as it was", portfolioId, e)
        failed++
        false
      }
    }

    log.info("gave {} portfolios their production environment label", done)
    if (failed > 0) {
      log.error("{} portfolios could not be given their production environment label (see above)", failed)
    }
    return done
  }

  /**
   * Runs [work], the backfill of one portfolio of organisation [orgId], in that organisation: where the labels made
   * record their organisation, it is set for them here.
   */
  protected open fun <T> inOrganisation(orgId: UUID, work: () -> T): T = work()

  /**
   * Gives the portfolio its production label if it has none, and gives it to each of its environments marked
   * production that has no label shown as production.
   *
   * @return whether anything changed
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  open fun backfillPortfolio(portfolioId: UUID, blame: MutableMap<UUID, DbPerson?>): Boolean {
    val portfolio = QDbPortfolio().id.eq(portfolioId).findOne() ?: return false
    val made = portfolio.productionLabel == null

    val orgId = portfolio.organization.id
    val person = blame.getOrPut(orgId) {
      try {
        internalPersonApi.findSuperUserToBlame(orgId)
      } catch (e: Exception) {
        portfolio.whoCreated
      }
    }

    val label = EnvironmentLabels.productionLabel(portfolio, person)

    // in the order every change to labels locks them (see [EnvironmentLabels]), after productionLabel, which locks them
    // in a transaction of its own. Other servers can be serving meanwhile, so the environments are then read as they are
    // and held until they have the label: one made not a production one at the same time isn't given it
    QDbPortfolio().select(QDbPortfolio.Alias.id).id.eq(portfolioId).forUpdate().findOne()
    QDbEnvironmentLabel().select(QDbEnvironmentLabel.Alias.id).id.eq(label.id).forUpdate().findOne()

    var labelled = 0
    val production = QDbEnvironment().parentApplication.portfolio.id.eq(portfolioId).productionEnvironment.isTrue
      .findIds<UUID>()
    (if (production.isEmpty()) listOf() else
      QDbEnvironment().id.`in`(production).productionEnvironment.isTrue.orderBy().id.asc().forUpdate().findList())
      .forEach { env ->
        if (env.labels.none { it.isLegacyProduction }) {
          env.labels.add(label)
          // a new version, which adding a label alone doesn't make, so an edit that read it before this is a conflict
          env.markAsDirty()
          env.save()
          labelled++
        }
      }

    return made || labelled > 0
  }
}
