package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbEnvironment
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
 * Each portfolio is done in a transaction of its own; a portfolio that already has its production label is left as it
 * is, so the job can be run again.
 */
open class EnvironmentLabelBackfill @Inject constructor(
  private val conversions: Conversions,
  private val internalPersonApi: InternalPersonApi,
) {
  private val log: Logger = LoggerFactory.getLogger(EnvironmentLabelBackfill::class.java)

  /**
   * @return how many portfolios were given their production label
   */
  fun backfill(): Int {
    if (!conversions.hasOrganisation()) return 0

    val blame = mutableMapOf<UUID, DbPerson?>()

    val portfoliosAndOrganisations = QDbPortfolio().productionLabel.isNull.applications.id.isNotNull.findList()
      .map { it.id to it.organization.id }
      .distinct()

    val done = portfoliosAndOrganisations.count { (portfolioId, orgId) ->
      inOrganisation(orgId) { backfillPortfolio(portfolioId, blame) }
    }

    log.info("gave {} portfolios their production environment label", done)
    return done
  }

  /**
   * Runs [work], the backfill of one portfolio of organisation [orgId], in that organisation: where the labels made
   * record their organisation, it is set for them here.
   */
  protected open fun <T> inOrganisation(orgId: UUID, work: () -> T): T = work()

  @Transactional(type = TxType.REQUIRES_NEW)
  open fun backfillPortfolio(portfolioId: UUID, blame: MutableMap<UUID, DbPerson?>): Boolean {
    val portfolio = QDbPortfolio().id.eq(portfolioId).findOne() ?: return false
    if (portfolio.productionLabel != null) return false

    val orgId = portfolio.organization.id
    val person = blame.getOrPut(orgId) {
      try {
        internalPersonApi.findSuperUserToBlame(orgId)
      } catch (e: Exception) {
        portfolio.whoCreated
      }
    }

    val label = EnvironmentLabels.productionLabel(portfolio, person)

    QDbEnvironment().parentApplication.portfolio.id.eq(portfolioId).productionEnvironment.isTrue.findList()
      .forEach { env ->
        if (env.labels.none { it.id == label.id }) {
          env.labels.add(label)
          env.save()
        }
      }

    return true
  }
}
