package io.featurehub.db.services

import io.ebean.annotation.Transactional
import io.featurehub.db.api.SearchApi
import io.featurehub.db.model.query.QDbAcl
import io.featurehub.db.model.query.QDbApplication
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.query.QDbApplicationRolloutStrategy
import io.featurehub.db.model.query.QDbFeatureGroup
import io.featurehub.db.model.query.QDbGroup
import io.featurehub.db.model.query.QDbPortfolioRolloutStrategy
import io.featurehub.db.model.query.QDbScheduledRollout
import io.featurehub.db.model.query.QDbServiceAccount
import io.featurehub.mr.model.SearchApplication
import io.featurehub.mr.model.SearchFeature
import io.featurehub.mr.model.SearchResultItem
import jakarta.inject.Inject
import java.util.*

/**
 * The search box's queries. The rules for what a person may see are worked out first, as lists of ids from their own
 * groups (which are short), so the search itself is one query with no joins through permissions.
 */
class SearchSqlApi @Inject constructor(private val convertUtils: Conversions) : SearchApi {
  /** what a person may see: null ids mean everything in the organisation (a superuser) */
  private data class Visible(
    val superuser: Boolean,
    /** portfolios they administer: every application in them may be listed */
    val adminPortfolios: Set<UUID>,
    /** applications whose features they may read */
    val readableApplications: Set<UUID>,
    /** applications they may list, beyond those of [adminPortfolios] */
    val listableApplications: Set<UUID>,
    /** portfolios they are in any group of, the admin group included */
    val memberPortfolios: Set<UUID>,
    /** environments where a group of theirs holds a role that is not empty, beyond those of [adminPortfolios] */
    val roleEnvironments: Set<UUID>,
  )

  private fun visibleTo(personId: UUID): Visible? {
    val person = convertUtils.byPerson(personId) ?: return null
    if (person.whenArchived != null) return null

    if (convertUtils.personIsSuperAdmin(person)) {
      return Visible(true, emptySet(), emptySet(), emptySet(), emptySet(), emptySet())
    }

    val adminPortfolios = QDbGroup()
      .whenArchived.isNull
      .adminGroup.isTrue
      .owningPortfolio.isNotNull
      .owningPortfolio.whenArchived.isNull
      .groupMembers.person.id.eq(personId)
      .findList()
      .mapNotNull { it.owningPortfolio?.id }
      .toSet()

    val memberPortfolios = QDbGroup()
      .whenArchived.isNull
      .owningPortfolio.isNotNull
      .owningPortfolio.whenArchived.isNull
      .groupMembers.person.id.eq(personId)
      .findList()
      .mapNotNull { it.owningPortfolio?.id }
      .toSet()

    val readable = mutableSetOf<UUID>()
    val listable = mutableSetOf<UUID>()
    val roleEnvironments = mutableSetOf<UUID>()

    QDbAcl()
      // the environment's row carries its application's id, so the loop below needs no more queries
      .environment.fetch()
      .group.whenArchived.isNull
      .group.groupMembers.person.id.eq(personId)
      .findList()
      .forEach { acl ->
        val app = acl.application
        val env = acl.environment
        if (app != null) {
          // an application role (such as creating features) lets them open the application and read its features, but
          // the permission can be there with no roles in it
          if (!acl.roles.isNullOrBlank()) {
            readable.add(app.id)
            listable.add(app.id)
          }
        } else if (env != null) {
          val appId = env.parentApplication.id
          // any environment permission lists the application; only a role in it lets them read its features
          listable.add(appId)
          if (!acl.roles.isNullOrBlank()) {
            readable.add(appId)
            roleEnvironments.add(env.id)
          }
        }
      }

    return Visible(false, adminPortfolios, readable, listable, memberPortfolios, roleEnvironments)
  }

  @Transactional(readOnly = true)
  override fun findAll(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.All {
    // what the person may see is the same for every kind, so it is worked out once (it takes several queries)
    val visible = visibleTo(personId)
    return SearchApi.All(
      features = featuresIn(visible, text, portfolioId, max),
      applications = applicationsIn(visible, text, portfolioId, max),
      serviceAccounts = serviceAccountsIn(visible, text, portfolioId, max),
      applicationStrategies = applicationStrategiesIn(visible, text, portfolioId, max),
      portfolioStrategies = portfolioStrategiesIn(visible, text, portfolioId, max),
      featureGroups = featureGroupsIn(visible, text, portfolioId, max),
      scheduledRollouts = scheduledRolloutsIn(visible, text, portfolioId, max),
    )
  }

  @Transactional(readOnly = true)
  override fun findFeatures(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchFeature> =
    featuresIn(visibleTo(personId), text, portfolioId, max)

  private fun featuresIn(visible: Visible?, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchFeature> {
    if (visible == null) return SearchApi.Found(emptyList(), false)
    if (!visible.superuser && visible.readableApplications.isEmpty()) return SearchApi.Found(emptyList(), false)

    var query = QDbApplicationFeature()
      .parentApplication.fetch()
      .parentApplication.portfolio.fetch()
      .whenArchived.isNull
      .parentApplication.whenArchived.isNull
      .parentApplication.portfolio.whenArchived.isNull
      .parentApplication.portfolio.organization.id.eq(convertUtils.organizationId())
      .or()
        .key.icontains(text)
        .name.icontains(text)
      .endOr()

    if (portfolioId != null) query = query.parentApplication.portfolio.id.eq(portfolioId)
    if (!visible.superuser) query = query.parentApplication.id.`in`(visible.readableApplications)

    val found = query
      .orderBy().key.asc()
      .setMaxRows(max + 1)
      .findList()

    return SearchApi.Found(found.take(max).map { f ->
      val app = f.parentApplication
      SearchFeature()
        .id(f.id)
        .key(f.key)
        .name(f.name ?: f.key)
        .valueType(f.valueType)
        .applicationId(app.id)
        .applicationName(app.name)
        .portfolioId(app.portfolio.id)
        .portfolioName(app.portfolio.name ?: "")
    }, found.size > max)
  }

  @Transactional(readOnly = true)
  override fun findApplications(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchApplication> =
    applicationsIn(visibleTo(personId), text, portfolioId, max)

  private fun applicationsIn(visible: Visible?, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchApplication> {
    if (visible == null) return SearchApi.Found(emptyList(), false)
    if (!visible.superuser && visible.adminPortfolios.isEmpty() && visible.listableApplications.isEmpty()) {
      return SearchApi.Found(emptyList(), false)
    }

    var query = QDbApplication()
      .portfolio.fetch()
      .whenArchived.isNull
      .portfolio.whenArchived.isNull
      .portfolio.organization.id.eq(convertUtils.organizationId())
      .name.icontains(text)

    if (portfolioId != null) query = query.portfolio.id.eq(portfolioId)

    if (!visible.superuser) {
      query = when {
        visible.adminPortfolios.isEmpty() -> query.id.`in`(visible.listableApplications)
        visible.listableApplications.isEmpty() -> query.portfolio.id.`in`(visible.adminPortfolios)
        else -> query.or()
          .portfolio.id.`in`(visible.adminPortfolios)
          .id.`in`(visible.listableApplications)
          .endOr()
      }
    }

    val found = query
      .orderBy().name.asc()
      .setMaxRows(max + 1)
      .findList()

    return SearchApi.Found(found.take(max).map { app ->
      SearchApplication()
        .id(app.id)
        .name(app.name)
        .description(app.description)
        .portfolioId(app.portfolio.id)
        .portfolioName(app.portfolio.name ?: "")
    }, found.size > max)
  }

  private fun none() = SearchApi.Found<SearchResultItem>(emptyList(), false)

  private fun item(id: UUID, name: String, portfolio: DbPortfolio, app: DbApplication? = null, env: DbEnvironment? = null) =
    SearchResultItem()
      .id(id)
      .name(name)
      .portfolioId(portfolio.id)
      .portfolioName(portfolio.name ?: "")
      .also { item ->
        app?.let { item.applicationId(it.id).applicationName(it.name) }
        env?.let { item.environmentId(it.id).environmentName(it.name) }
      }

  private fun <T> found(list: List<T>, max: Int, map: (T) -> SearchResultItem) =
    SearchApi.Found(list.take(max).map(map), list.size > max)

  @Transactional(readOnly = true)
  override fun findServiceAccounts(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> =
    serviceAccountsIn(visibleTo(personId), text, portfolioId, max)

  private fun serviceAccountsIn(visible: Visible?, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> {
    if (visible == null) return none()
    if (!visible.superuser && visible.memberPortfolios.isEmpty()) return none()

    var query = QDbServiceAccount()
      .portfolio.fetch()
      .whenArchived.isNull
      .portfolio.whenArchived.isNull
      .portfolio.organization.id.eq(convertUtils.organizationId())
      .name.icontains(text)
    if (portfolioId != null) query = query.portfolio.id.eq(portfolioId)
    if (!visible.superuser) query = query.portfolio.id.`in`(visible.memberPortfolios)

    return found(query.orderBy().name.asc().setMaxRows(max + 1).findList(), max) { item(it.id, it.name, it.portfolio) }
  }

  @Transactional(readOnly = true)
  override fun findPortfolioStrategies(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> =
    portfolioStrategiesIn(visibleTo(personId), text, portfolioId, max)

  private fun portfolioStrategiesIn(visible: Visible?, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> {
    if (visible == null) return none()
    if (!visible.superuser && visible.memberPortfolios.isEmpty()) return none()

    var query = QDbPortfolioRolloutStrategy()
      .portfolio.fetch()
      .whenArchived.isNull
      .portfolio.whenArchived.isNull
      .portfolio.organization.id.eq(convertUtils.organizationId())
      .name.icontains(text)
    if (portfolioId != null) query = query.portfolio.id.eq(portfolioId)
    if (!visible.superuser) query = query.portfolio.id.`in`(visible.memberPortfolios)

    return found(query.orderBy().name.asc().setMaxRows(max + 1).findList(), max) { item(it.id, it.name, it.portfolio) }
  }

  @Transactional(readOnly = true)
  override fun findApplicationStrategies(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> =
    applicationStrategiesIn(visibleTo(personId), text, portfolioId, max)

  private fun applicationStrategiesIn(visible: Visible?, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> {
    if (visible == null) return none()
    if (!visible.superuser && visible.adminPortfolios.isEmpty() && visible.readableApplications.isEmpty()) return none()

    var query = QDbApplicationRolloutStrategy()
      .application.fetch()
      .application.portfolio.fetch()
      .whenArchived.isNull
      .application.whenArchived.isNull
      .application.portfolio.whenArchived.isNull
      .application.portfolio.organization.id.eq(convertUtils.organizationId())
      .name.icontains(text)
    if (portfolioId != null) query = query.application.portfolio.id.eq(portfolioId)

    if (!visible.superuser) {
      query = when {
        visible.adminPortfolios.isEmpty() -> query.application.id.`in`(visible.readableApplications)
        visible.readableApplications.isEmpty() -> query.application.portfolio.id.`in`(visible.adminPortfolios)
        else -> query.or()
          .application.portfolio.id.`in`(visible.adminPortfolios)
          .application.id.`in`(visible.readableApplications)
          .endOr()
      }
    }

    return found(query.orderBy().name.asc().setMaxRows(max + 1).findList(), max) {
      item(it.id, it.name, it.application.portfolio, it.application)
    }
  }

  @Transactional(readOnly = true)
  override fun findFeatureGroups(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> =
    featureGroupsIn(visibleTo(personId), text, portfolioId, max)

  private fun featureGroupsIn(visible: Visible?, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> {
    if (visible == null) return none()
    if (!visible.superuser && visible.adminPortfolios.isEmpty() && visible.roleEnvironments.isEmpty()) return none()

    var query = QDbFeatureGroup()
      .environment.fetch()
      .environment.parentApplication.fetch()
      .environment.parentApplication.portfolio.fetch()
      .whenArchived.isNull
      .environment.whenArchived.isNull
      .environment.parentApplication.whenArchived.isNull
      .environment.parentApplication.portfolio.whenArchived.isNull
      .environment.parentApplication.portfolio.organization.id.eq(convertUtils.organizationId())
      .name.icontains(text)
    if (portfolioId != null) query = query.environment.parentApplication.portfolio.id.eq(portfolioId)

    if (!visible.superuser) {
      query = when {
        visible.adminPortfolios.isEmpty() -> query.environment.id.`in`(visible.roleEnvironments)
        visible.roleEnvironments.isEmpty() -> query.environment.parentApplication.portfolio.id.`in`(visible.adminPortfolios)
        else -> query.or()
          .environment.parentApplication.portfolio.id.`in`(visible.adminPortfolios)
          .environment.id.`in`(visible.roleEnvironments)
          .endOr()
      }
    }

    return found(query.orderBy().name.asc().setMaxRows(max + 1).findList(), max) {
      val app = it.environment.parentApplication
      item(it.id, it.name, app.portfolio, app, it.environment)
    }
  }

  @Transactional(readOnly = true)
  override fun findScheduledRollouts(personId: UUID, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> =
    scheduledRolloutsIn(visibleTo(personId), text, portfolioId, max)

  private fun scheduledRolloutsIn(visible: Visible?, text: String, portfolioId: UUID?, max: Int): SearchApi.Found<SearchResultItem> {
    if (visible == null) return none()
    if (!visible.superuser && visible.adminPortfolios.isEmpty() && visible.roleEnvironments.isEmpty()) return none()

    var query = QDbScheduledRollout()
      .environment.fetch()
      .environment.parentApplication.fetch()
      .environment.parentApplication.portfolio.fetch()
      .archivedAt.isNull
      .organizationId.eq(convertUtils.organizationId())
      .environment.whenArchived.isNull
      .environment.parentApplication.whenArchived.isNull
      .environment.parentApplication.portfolio.whenArchived.isNull
      .name.icontains(text)
    if (portfolioId != null) query = query.environment.parentApplication.portfolio.id.eq(portfolioId)

    if (!visible.superuser) {
      query = when {
        visible.adminPortfolios.isEmpty() -> query.environment.id.`in`(visible.roleEnvironments)
        visible.roleEnvironments.isEmpty() -> query.environment.parentApplication.portfolio.id.`in`(visible.adminPortfolios)
        else -> query.or()
          .environment.parentApplication.portfolio.id.`in`(visible.adminPortfolios)
          .environment.id.`in`(visible.roleEnvironments)
          .endOr()
      }
    }

    return found(query.orderBy().name.asc().setMaxRows(max + 1).findList(), max) {
      val app = it.environment.parentApplication
      item(it.id, it.name, app.portfolio, app, it.environment)
    }
  }
}
