package io.featurehub.db.services

import io.ebean.Database
import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PortfolioApi
import io.featurehub.db.model.DbGroup
import io.featurehub.db.model.DbOrganization
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbApplication
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbPortfolio
import io.featurehub.db.model.query.QPortfolioApplicationsAgg
import io.featurehub.db.model.query.QPortfolioGroupsAgg
import io.featurehub.mr.model.CreatePortfolio
import io.featurehub.mr.model.Portfolio
import io.featurehub.mr.model.SortOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.*

@Singleton
class PortfolioSqlApi @Inject constructor(
  private val database: Database, private val convertUtils: Conversions, private val archiveStrategy: ArchiveStrategy
) : PortfolioApi {
  fun getPortfolio(name: String): Portfolio? {
    return QDbPortfolio().name.ieq(name).findOne()?.let { p -> convertUtils.toPortfolio(p, Opts.empty()) }
  }

  @Transactional(readOnly = true)
  override fun findPortfolios(
    filter: String?, ordering: SortOrder?, opts: Opts, currentPerson: UUID
  ): List<Portfolio> {
    val personDoingFind = convertUtils.byPerson(currentPerson) ?: return mutableListOf()

    val personIsNotSuperAdmin = convertUtils.personIsNotSuperAdmin(personDoingFind)
    val visible = { visiblePortfolios(filter, opts, personDoingFind.id, personIsNotSuperAdmin) }
    var pFinder = visible()

    if (ordering != null) {
      if (ordering == SortOrder.ASC) {
        pFinder = pFinder.orderBy().name.asc()
      } else if (ordering == SortOrder.DESC) {
        pFinder = pFinder.orderBy().name.desc()
      }
    }
    pFinder = finder(pFinder, opts)

    val portfolios = pFinder.findList()
      .map { p -> convertUtils.toPortfolio(p, opts, personDoingFind.id, personIsNotSuperAdmin)!! }

    if (opts.contains(FillOpts.PortfolioCounts) && portfolios.isNotEmpty()) {
      val applications = applicationCounts(visible(), if (personIsNotSuperAdmin) personDoingFind.id else null)
      val groups = groupCounts(visible())
      portfolios.forEach {
        it.applicationCount = applications[it.id] ?: 0
        it.groupCount = groups[it.id] ?: 0
      }
    }

    return portfolios
  }

  /** The portfolios this person can see that match the filter, without anything fetched with them. */
  private fun visiblePortfolios(filter: String?, opts: Opts, personId: UUID, personIsNotSuperAdmin: Boolean): QDbPortfolio {
    var pFinder = QDbPortfolio().organization.eq(
      convertUtils.dbOrganization()
    )

    if (filter != null && filter.trim { it <= ' ' }.isNotEmpty()) {
      pFinder = pFinder.name.ilike('%'.toString() + filter.trim { it <= ' ' } + '%')
    }
    if (personIsNotSuperAdmin) {
      pFinder = pFinder.groups.whenArchived.isNull.groups.groupMembers.person.id.eq(personId)
    }
    if (!opts.contains(FillOpts.Archived)) {
      pFinder = pFinder.whenArchived.isNull
    }

    return pFinder
  }

  /**
   * How many applications each of the portfolios has. Those with none are not in it.
   *
   * @param onlySeenBy count only what this person can see, as [Conversions.toPortfolio] lists. Null is a superuser, who
   * sees them all.
   */
  private fun applicationCounts(portfolios: QDbPortfolio, onlySeenBy: UUID?): Map<UUID, Int> {
    var counts = QPortfolioApplicationsAgg()
      .select(QPortfolioApplicationsAgg.Alias.portfolioId, QPortfolioApplicationsAgg.Alias.counter)
      .portfolioId.isIn(portfolios.select(QDbPortfolio.Alias.id).query())
      .whenArchived.isNull

    onlySeenBy?.let { personId ->
      counts = counts.or()
        .portfolioId.isIn(
          QDbGroup().select(QDbGroup.Alias.owningPortfolio.id).adminGroup.isTrue.groupMembers.person.id.eq(personId).query()
        )
        .applicationId.isIn(QDbApplication().select(QDbApplication.Alias.id).givenTo(personId).query())
        .endOr()
    }

    return counts.findList().associate { it.portfolioId to it.counter }
  }

  /** How many groups each of the portfolios has. Those with none are not in it. */
  private fun groupCounts(portfolios: QDbPortfolio): Map<UUID, Int> =
    QPortfolioGroupsAgg()
      .select(QPortfolioGroupsAgg.Alias.portfolioId, QPortfolioGroupsAgg.Alias.counter)
      .portfolioId.isIn(portfolios.select(QDbPortfolio.Alias.id).query())
      .whenArchived.isNull
      .findList().associate { it.portfolioId to it.counter }

  private fun finder(finder: QDbPortfolio, opts: Opts): QDbPortfolio {
    var pFinder = finder

    if (opts.contains(FillOpts.Groups)) {
      pFinder = pFinder.groups.fetch()
    }
    if (opts.contains(FillOpts.Portfolios)) {
      pFinder = pFinder.whoCreated.fetch()
    }
    if (opts.contains(FillOpts.Applications)) {
      pFinder = pFinder.applications.fetch()
    }
    if (!opts.contains(FillOpts.Archived)) {
      pFinder = pFinder.whenArchived.isNull
    }

    return pFinder
  }

  @Throws(PortfolioApi.DuplicatePortfolioException::class)
  override fun createPortfolio(portfolio: CreatePortfolio, opts: Opts, createdBy: UUID?): Portfolio? {
    val org = convertUtils.dbOrganization()
    val person = convertUtils.byPerson(createdBy)
    if (createdBy != null && person == null) {
      log.error( "Created by person is an invalid argument (does not exist)")
      return null
    }
    duplicateCheck(portfolio.name, null, org)
    val dbPortfolio = DbPortfolio.Builder()
      .name(convertUtils.limitLength(portfolio.name, 200))
      .description(convertUtils.limitLength(portfolio.description, 255))
      .organization(org)
      .whoCreated(person)
      .build()
    insertPortfolio(dbPortfolio)
    return convertUtils.toPortfolio(dbPortfolio, opts)!!
  }

  @Transactional
  @Throws(PortfolioApi.DuplicatePortfolioException::class)
  private fun insertPortfolio(portfolio: DbPortfolio) {
    // before the insert locks whoever is making it: see ScimSwitches for the order
    ScimSwitches.lock(portfolio.organization.id)
    updatePortfolio(portfolio)
    EnvironmentPolicies.makeFirstPolicies(portfolio, portfolio.whoCreated)
  }

  @Transactional
  @Throws(PortfolioApi.DuplicatePortfolioException::class)
  private fun updatePortfolio(portfolio: DbPortfolio) {
    try {
      database.save(portfolio)
    } catch (dke: DuplicateKeyException) {
      throw PortfolioApi.DuplicatePortfolioException()
    }
  }

  @Transactional(readOnly = true)
  override fun getPortfolio(id: UUID, opts: Opts, currentPerson: UUID): Portfolio? {
    val personDoingFind = convertUtils.byPerson(currentPerson) ?: return null
    var finder = finder(QDbPortfolio().id.eq(id), opts)
    val personIsNotSuperAdmin = convertUtils.personIsNotSuperAdmin(personDoingFind)
    if (personIsNotSuperAdmin) {
      finder = finder.groups.whenArchived.isNull.groups.groupMembers.person.id.eq(personDoingFind.id)
    }

    return finder.findOne()?.let { portf ->
      convertUtils.toPortfolio(portf, opts, currentPerson, personIsNotSuperAdmin)
    }
  }

  @Throws(PortfolioApi.DuplicatePortfolioException::class, OptimisticLockingException::class)
  override fun updatePortfolio(portfolio: Portfolio, opts: Opts): Portfolio? {
    val portf = convertUtils.byPortfolio(portfolio.id)

    if (portf != null) {
      if (portfolio.version != portf.version) {
        throw OptimisticLockingException()
      }
      duplicateCheck(portfolio.name, portf, portf.organization)
      portf.name = portfolio.name
      portf.description = portfolio.description

      // this is actually a possible leak for duplicate portfolio names, we will get an exception
      // here.
      updatePortfolio(portf)

      // rename the group
      QDbGroup().adminGroup
        .eq(true)
        .and().owningPortfolio
        .eq(portf)
        .endAnd()
        .findOne()?.let { group ->
          group.name = portfolio.name
          updateGroup(group)
        }

      return convertUtils.toPortfolio(portf, opts)!!
    }

    return null
  }

  @Throws(PortfolioApi.DuplicatePortfolioException::class)
  private fun duplicateCheck(newName: String, portf: DbPortfolio?, organization: DbOrganization) {
    // if you are changing your name to its existing name, thats fine.  optimisation step
    if (portf != null && portf.name.equals(newName, ignoreCase = true)) {
      return
    }
    // check for name duplicates
    val nameCheck = QDbPortfolio().whenArchived
      .isNull.organization
      .eq(organization).name
      .ieq(newName)
      .findOne()

    if (nameCheck != null && (portf == null || nameCheck.id != portf.id)) {
      throw PortfolioApi.DuplicatePortfolioException()
    }
  }

  @Transactional
  private fun updateGroup(group: DbGroup) {
    database.save(group)
  }

  @Transactional
  override fun deletePortfolio(id: UUID) {
    QDbPortfolio().id.eq(id).findOne()?.let {
      archiveStrategy.archivePortfolio(it)
    }
  }

  companion object {
    private val log = LoggerFactory.getLogger(PortfolioSqlApi::class.java)
  }
}
