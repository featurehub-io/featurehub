package io.featurehub.db.services

import io.ebean.DuplicateKeyException
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.dacha.model.PublishAction
import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.FeatureMessagingOperation
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.MultiFeatureValueUpdate
import io.featurehub.db.api.OptimisticLockingException
import jakarta.persistence.OptimisticLockException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.SingleFeatureValueUpdate
import io.featurehub.db.api.SingleNullableFeatureValueUpdate
import io.featurehub.db.messaging.FeatureMessagingParameter
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.*
//import io.featurehub.db.model.RoleType
import io.featurehub.db.model.query.*
import io.featurehub.db.model.query.QDbFeatureFilter
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.*
import io.featurehub.mr.model.RoleType
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.util.*

interface InternalApplicationApi {
  fun findApplicationsUserCanAccess(portfolioId: UUID, personId: UUID): QDbApplication
}

class InternalApplicationSqlApi @Inject constructor(private val conversions: Conversions) : InternalApplicationApi {
  override fun findApplicationsUserCanAccess(
    portfolioId: UUID,
    personId: UUID
  ): QDbApplication {
    val queryApplicationList = QDbApplication().portfolio.id.eq(portfolioId)

    // if they are a portfolio admin, they will get picked up next
    if (conversions.personIsSuperAdmin(personId)) {
      return queryApplicationList
    }

      // we need to ascertain which apps they can actually see based on environments
    return queryApplicationList
      .or()
        .and()
          .environments.groupRolesAcl.group.whenArchived.isNull
          .environments.groupRolesAcl.group.groupMembers.person.id.eq(personId)
        .endAnd()
        .and()
          .groupRolesAcl.group.whenArchived.isNull
          .groupRolesAcl.group.groupMembers.person.id.eq(personId)
        .endAnd()
      .endOr()
  }
}

private object NoopFeatureMessagingPublisher : FeatureMessagingPublisher {
  override fun publish(featureMessagingParameter: FeatureMessagingParameter, orgId: UUID) {}
}

@Singleton
class ApplicationSqlApi @JvmOverloads @Inject constructor(
  private val convertUtils: Conversions,
  private val cacheSource: CacheSource,
  private val archiveStrategy: ArchiveStrategy,
  private val internalFeatureSqlApi: InternalFeatureApi,
  private val featureMessagePublisher: FeatureMessagingPublisher = NoopFeatureMessagingPublisher
) : ApplicationApi {
  override fun getApplicationSummary(appId: UUID): ApplicationSummary? {
    return if (!QDbApplication().id.eq(appId).exists()) {
      null
    } else ApplicationSummary()
      // deleting an environment, group or service account only archives it and leaves its permission rows, so
      // permissions only count while both sides are still live
      .groupsHavePermission(
        QDbAcl().environment.parentApplication.id.eq(appId)
          .environment.whenArchived.isNull()
          .group.whenArchived.isNull()
          .roles.isNotNull().roles.notEqualTo("").exists()
      )
      .environmentCount(
        QDbEnvironment().parentApplication.id.eq(appId).whenArchived.isNull().findCount()
      )
      .featureCount(
        QDbApplicationFeature().parentApplication.id.eq(appId).whenArchived.isNull()
          .findCount()
      )
      .serviceAccountsHavePermission(
        QDbServiceAccountEnvironment().environment.parentApplication.id.eq(appId)
          .environment.whenArchived.isNull()
          .serviceAccount.whenArchived.isNull()
          .permissions.isNotNull().permissions.notEqualTo("").exists()
      )
  }

  @Throws(ApplicationApi.DuplicateApplicationException::class)
  override fun createApplication(portfolioId: UUID, application: CreateApplication, current: Person): Application? {
    val portfolio = convertUtils.byPortfolio(portfolioId) ?: return null
    val updater = convertUtils.byPerson(current) ?: return null

    return if (!QDbApplication()
        .and().name
        .iequalTo(application.name).whenArchived
        .isNull().portfolio
        .eq(portfolio)
        .endAnd()
        .exists()
    ) {
      val aApp = DbApplication.Builder()
        .name(application.name)
        .description(application.description)
        .portfolio(portfolio)
        .whoCreated(updater)
        .build()

      // update the portfolio group to ensure it has permissions to add features to this new
      // application
      val adminGroup = QDbGroup().owningPortfolio
        .eq(aApp.portfolio).whenArchived
        .isNull().adminGroup
        .isTrue()
        .findOne()
      adminGroup?.groupRolesAcl?.add(
        DbAcl.Builder()
          .application(aApp)
          .roles(
            GroupSqlApi.appRolesToString(
              listOf(
                ApplicationRoleType.FEATURE_CREATE,
                ApplicationRoleType.FEATURE_EDIT_AND_DELETE
              )
            )
          )
          .build()
      )
      addApplicationFeatureCreationRoleToPortfolioAdminGroup(aApp, adminGroup)
      convertUtils.toApplication(aApp, Opts.empty())
    } else {
      throw ApplicationApi.DuplicateApplicationException()
    }
  }

  @Transactional
  private fun addApplicationFeatureCreationRoleToPortfolioAdminGroup(
    aApp: DbApplication, adminGroup: DbGroup?
  ) {
    aApp.save()
    adminGroup?.save()
  }

  @Transactional
  private fun saveApp(app: DbApplication) {
    app.save()
  }

  override fun findApplications(
    portfolioId: UUID,
    filter: String?,
    order: SortOrder?,
    opts: Opts,
    current: Person,
    loadAll: Boolean
  ): List<Application> {
    var queryApplicationList = QDbApplication().portfolio.id.eq(portfolioId)
    if (filter != null) {
      queryApplicationList = queryApplicationList.name.ilike("%$filter%")
    }
    if (!opts.contains(FillOpts.Archived)) {
      queryApplicationList = queryApplicationList.whenArchived.isNull()
    }
    queryApplicationList = fetchApplicationOpts(opts, queryApplicationList)
    if (SortOrder.ASC == order) {
      queryApplicationList = queryApplicationList.orderBy().name.asc()
    } else if (SortOrder.DESC == order) {
      queryApplicationList = queryApplicationList.orderBy().name.desc()
    }
    if (!loadAll) {
      Conversions.nonNullPerson(current)
      // we need to ascertain which apps they can actually see based on environments
      queryApplicationList = queryApplicationList
        .environments.groupRolesAcl.group.whenArchived.isNull
        .environments.groupRolesAcl.group.groupMembers.person.id.eq(current.id!!.id)
    }
    return queryApplicationList.findList()
      .map { app -> convertUtils.toApplication(app, opts)!! }
  }

  private fun fetchApplicationOpts(opts: Opts, finder: QDbApplication): QDbApplication {
    var eq = finder
    if (opts.contains(FillOpts.Environments)) {
      eq = eq.environments.fetch()
    }
    if (opts.contains(FillOpts.Features)) {
      eq = eq.features.fetch()
    }
    if (!opts.contains(FillOpts.Archived)) {
      eq = eq.whenArchived.isNull()
    }
    return eq
  }

  override fun deleteApplication(portfolioId: UUID, applicationId: UUID): Boolean {
    val portfolio = convertUtils.byPortfolio(portfolioId) ?: return false
    val app = convertUtils.byApplication(applicationId) ?: return false
    if (app.portfolio.id == portfolio.id) {
      archiveStrategy.archiveApplication(app)
      return true
    }
    return false
  }

  fun getApplication(portfolioId: UUID, name: String): Application? {
    val app = QDbApplication().name.ieq(name).portfolio.id.eq(portfolioId).findOne()
    return if (app != null) {
      convertUtils.toApplication(app, Opts.empty())
    } else null
  }

  override fun getApplication(appId: UUID, opts: Opts): Application {
    return convertUtils.toApplication(
      fetchApplicationOpts(opts, QDbApplication().id.eq(appId)).findOne(), opts
    )!!
  }


  override fun updateApplicationOnPortfolio(portfolioId: UUID, application: Application, opts: Opts): Application? {
    val app = fetchApplicationOpts(opts, QDbApplication().id.eq(application.id).portfolio.id.eq(portfolioId)).findOne() ?: return null
    return updateApplication(application, app, opts)
  }

  @Throws(ApplicationApi.DuplicateApplicationException::class, OptimisticLockingException::class)
  override fun updateApplication(appId: UUID, application: Application, opts: Opts): Application? {
    val app = fetchApplicationOpts(opts, QDbApplication().id.eq(appId)).findOne() ?: return null

    return updateApplication(application, app, opts)
  }

  private fun updateApplication(application: Application, app: DbApplication, opts: Opts): Application? {
    if (application.version != app.version) {
      throw OptimisticLockingException()
    }

    if (app.name != application.name) {
      if (QDbApplication().portfolio
          .eq(app.portfolio).name
          .eq(application.name).whenArchived
          .isNull()
          .exists()
      ) {
        throw ApplicationApi.DuplicateApplicationException()
      }
    }

    app.name = application.name
    app.description = application.description

    saveApp(app)

    return convertUtils.toApplication(app, opts)
  }

  @Throws(ApplicationApi.DuplicateFeatureException::class)
  fun createApplicationLevelFeature(
    applicationId: UUID, feature: CreateFeature, person: Person,
    opts: Opts
  ): DbApplicationFeature? {
    val app = convertUtils.byApplication(applicationId)
    if (app != null) {
      if (QDbApplicationFeature().key.eq(feature.key).parentApplication.eq(app).exists()) {
        throw ApplicationApi.DuplicateFeatureException()
      }
      val appFeature = DbApplicationFeature.Builder()
        .name(feature.name)
        .key(feature.key)
        .parentApplication(app)
        .alias(feature.alias)
        .link(feature.link)
        .secret(feature.secret == true)
        .valueType(feature.valueType)
        .metaData(feature.metaData)
        .description(feature.description)
        .build()

      val resolvedFilters = resolveFilters(feature.featureFilter, app.portfolio.id)
      if (resolvedFilters.isNotEmpty()) {
        appFeature.filters = resolvedFilters
      }

      saveApplicationFeature(appFeature)

      bumpVersionOfAllEnvironmentsWithFeatureChanged(applicationId)

      // every feature, whatever its type, starts with a value in each of the application's environments
      createDefaultFeatureValuesForAllEnvironments(appFeature, app, person)
      return appFeature
    }
    return null
  }

  private fun bumpVersionOfAllEnvironmentsWithFeatureChanged(applicationId: UUID) {
    QDbEnvironment().parentApplication.id.eq(applicationId).asUpdate().setRaw("version = version + 1").update()
  }

  @Throws(ApplicationApi.DuplicateFeatureException::class)
  override fun createApplicationFeature(
    appId: UUID, createFeature: CreateFeature, person: Person,
    opts: Opts
  ): List<Feature> {
    val feat = createApplicationLevelFeature(appId, createFeature, person, opts)
    return if (feat != null) {
      getAppFeatures(feat.parentApplication, opts)
    } else ArrayList()
  }

  private fun createDefaultFeatureValuesForAllEnvironments(
    appFeature: DbApplicationFeature, app: DbApplication, person: Person
  ) {
    val appEnvironments = QDbEnvironment().whenArchived.isNull().parentApplication.eq(app).findList()
    val newValues = saveAllFeatures(appFeature, appEnvironments, convertUtils.byPerson(person)!!)
    newValues.forEach { publishFeatureValueCreatedMessage(it) }
    cacheSource.publishFeatureChange(appFeature, PublishAction.CREATE)
  }

  // this creates the values and their first history records, in the transaction the feature is saved in if there is one
  @Transactional
  private fun saveAllFeatures(
    appFeature: DbApplicationFeature, environments: List<DbEnvironment>, whoCreated: DbPerson
  ): List<DbFeatureValue> = internalFeatureSqlApi.createMissingFeatureValues(appFeature, environments, whoCreated)

  /**
   * The value a feature starts with in an environment, made as the feature is created or restored, never goes
   * through the normal feature-value update path, so it fires its "created" webhook here: otherwise the first webhook
   * anyone sees for a new feature is whatever edit happens to configure it, reported as UPDATE.
   */
  private fun publishFeatureValueCreatedMessage(fv: DbFeatureValue) {
    try {
      featureMessagePublisher.publish(
        FeatureMessagingParameter(
          fv,
          // not strictly a change, but it tells the other end exactly how the value starts
          SingleFeatureValueUpdate(hasChanged = true, updated = fv.isLocked, previous = fv.isLocked),
          SingleNullableFeatureValueUpdate(true, fv.defaultValue, null),
          SingleFeatureValueUpdate(hasChanged = fv.retired, updated = fv.retired, previous = false),
          MultiFeatureValueUpdate(), MultiFeatureValueUpdate(), MultiFeatureValueUpdate(),
          SingleNullableFeatureValueUpdate(true, fv.version, null),
          operation = FeatureMessagingOperation.CREATE
        ), convertUtils.organizationId()
      )
    } catch (e: Exception) {
      log.error(
        "failed to publish feature-value-created messaging update for feature {} (id {} in app {})",
        fv.feature.key, fv.feature.id, fv.feature.parentApplication.id, e
      )
    }
  }

  private fun getAppFeatures(app: DbApplication, opts: Opts): List<Feature> {
    val includeArchived = opts.contains(FillOpts.Archived)
    return app.features
      .filter { af: DbApplicationFeature -> includeArchived || af.whenArchived == null }
      .map { af: DbApplicationFeature? -> convertUtils.toApplicationFeature(af, opts)!! }
  }

  override fun updateApplicationFeature(appId: UUID, feature: Feature, unarchiveFeature: Boolean, person: Person, opts: Opts): List<Feature>? {
    val app = convertUtils.byApplication(appId) ?: return ArrayList()

    // we can only change the key by specifying the id of the feature
    if (feature.id != null) {
      val appFeature = QDbApplicationFeature()
        .id.eq(feature.id)
        .parentApplication.eq(app)
        .findOne() ?: return null

      // we pass the existing appFeature.key as updateAppFeature checks for key change with the feature object
      return updateAppFeature(app, appFeature.key, feature, appFeature, unarchiveFeature, person, opts)
    }

    return updateApplicationFeature(appId, feature.key, feature, unarchiveFeature, person, opts)
  }

  @Throws(ApplicationApi.DuplicateFeatureException::class, OptimisticLockingException::class)
  override fun updateApplicationFeature(appId: UUID, key: String, feature: Feature, unarchiveFeature: Boolean, person: Person, opts: Opts): List<Feature>? {
    val app = convertUtils.byApplication(appId) ?: return ArrayList()

    val appFeature = QDbApplicationFeature()
      .key.eq(key)
      .parentApplication.eq(app)
      .findOne() ?: return null

    return updateAppFeature(app, key, feature, appFeature, unarchiveFeature, person, opts)
  }

  private fun updateAppFeature(app: DbApplication, key: String?, feature: Feature, appFeature: DbApplicationFeature, unarchiveFeature: Boolean, person: Person, opts: Opts ): List<Feature>? {
    // a change of key or type gives the values new versions in their name, so someone we can't find changes nothing
    val updatedBy = convertUtils.byPerson(person) ?: return null

    if (appFeature.version != feature.version) {
      throw OptimisticLockingException()
    }
    if (key != feature.key) { // we are changing the key?
      if (QDbApplicationFeature()
        .key.eq(feature.key)
        .parentApplication.eq(app)
        .exists()) {
        throw ApplicationApi.DuplicateFeatureException()
      }
    }

    // we re-write the key when we archive a flag, so if they update it, they can end up setting the flag name
    // back to what it originally was. If that is the case, they can use the UI to rename the old
    // key by themselves
    val changed = feature.key != appFeature.key || feature.valueType != appFeature.valueType || (unarchiveFeature && feature.whenArchived != null)
    // an archived feature's key has the archive suffix added, so unarchiving it under its original key is not a change
    // of key
    val previousKey = if (appFeature.whenArchived != null && unarchiveFeature)
      appFeature.key.split(Conversions.archiveSuffix)[0] else appFeature.key
    val previousValueType = appFeature.valueType
    appFeature.name = feature.name
    appFeature.alias = feature.alias
    appFeature.key = feature.key
    if (feature.link != null) {
      appFeature.link = feature.link
    }
    appFeature.valueType = feature.valueType
    appFeature.isSecret = feature.secret != null && feature.secret!!
    if (feature.metaData != null) {
      appFeature.metaData = feature.metaData
    }
    if (feature.description != null) {
      appFeature.description = feature.description
    }
    // an environment made while the feature was archived has no value for it, so one is made as it is restored
    val restoring = appFeature.whenArchived != null && unarchiveFeature
    if (restoring) {
      // key has already changed
      appFeature.whenArchived = null
    }
    // update filter associations — replace entirely with whatever is specified (empty list clears them)
    var forceUpdateFeature = false
    feature.featureFilter?.let { updatedFilters ->
      // remove any filters that should no longer be there
      forceUpdateFeature = appFeature.filters.removeIf { f -> !updatedFilters.contains(f.id) }

      val remainingIds = appFeature.filters.map { it.id }

      updatedFilters.removeAll(remainingIds)

      // only filters of the application's own portfolio can be attached, as when the feature is created
      val filtersToAdd = resolveFilters(updatedFilters, app.portfolio.id)
      if (filtersToAdd.isNotEmpty()) {
        forceUpdateFeature = true
        appFeature.filters.addAll(filtersToAdd)
      }
    }

    if (changed) {
      bumpVersionOfAllEnvironmentsWithFeatureChanged(app.id)
    }

    // SDKs and webhooks only see the version of a feature's value, so when the key or type changes, every value of the
    // feature gets a new version (and so a history record and a webhook) as well. An archived feature has nothing
    // published to change.
    val keyUpdate = SingleNullableFeatureValueUpdate(previousKey != appFeature.key, appFeature.key, previousKey)
    val valueTypeUpdate =
      SingleNullableFeatureValueUpdate(previousValueType != appFeature.valueType, appFeature.valueType, previousValueType)
    val whoChanged = if ((keyUpdate.hasChanged || valueTypeUpdate.hasChanged) && appFeature.whenArchived == null)
      updatedBy else null

    val (updatedValues, createdValues) = try {
      updateApplicationFeature(appFeature, forceUpdateFeature, whoChanged, if (restoring) updatedBy else null)
    } catch (e: DuplicateKeyException) {
      throw ApplicationApi.DuplicateFeatureException()
    } catch (e: OptimisticLockException) {
      // someone saved one of its values while they were being given new versions: nothing is changed (the transaction
      // has rolled back), and the change can be tried again
      throw OptimisticLockingException()
    }

    updatedValues.forEach { (fv, previousVersion) ->
      publishFeatureKeyOrTypeChangedMessage(fv, previousVersion, keyUpdate, valueTypeUpdate)
    }
    createdValues.forEach { publishFeatureValueCreatedMessage(it) }

    return getAppFeatures(app, opts)
  }

  /**
   * Updates the feature and, if a person is given (because its key or type changed), gives each of its values in an
   * environment that isn't archived a new version, attributed to them. They are saved in the same transaction as
   * the feature, so what is published to Edge once it commits carries the new versions.
   *
   * @return each value given a new version, with the version it had before
   */
  @Transactional
  private fun updateApplicationFeature(
    appFeature: DbApplicationFeature,
    forceUpdate: Boolean,
    valuesChangedBy: DbPerson?,
    restoredBy: DbPerson?
  ): Pair<List<Pair<DbFeatureValue, Long>>, List<DbFeatureValue>> {
    val changedVersion = appFeature.version
    if (forceUpdate) {
      appFeature.markAsDirty() // force a version update
    }
    appFeature.update()

    val updatedValues = valuesChangedBy?.let { person ->
      QDbFeatureValue()
        .feature.id.eq(appFeature.id)
        .environment.whenArchived.isNull
        .findList()
        .map { fv ->
          val previousVersion = fv.version
          fv.whoUpdated = person
          internalFeatureSqlApi.saveFeatureValue(fv, true)
          fv to previousVersion
        }
    } ?: listOf()

    // made after the values above are given new versions, so a value made here gets only its first one
    val createdValues = restoredBy?.let { person ->
      internalFeatureSqlApi.createMissingFeatureValues(appFeature,
        QDbEnvironment().parentApplication.id.eq(appFeature.parentApplication.id).whenArchived.isNull.findList(), person)
    } ?: listOf()

    if (appFeature.version != changedVersion) {
      cacheSource.publishFeatureChange(appFeature, PublishAction.UPDATE)
    }

    return updatedValues to createdValues
  }

  private fun publishFeatureKeyOrTypeChangedMessage(
    fv: DbFeatureValue,
    previousVersion: Long,
    keyUpdate: SingleNullableFeatureValueUpdate<String>,
    valueTypeUpdate: SingleNullableFeatureValueUpdate<FeatureValueType>
  ) {
    try {
      featureMessagePublisher.publish(
        FeatureMessagingParameter(
          fv,
          SingleFeatureValueUpdate(hasChanged = false, updated = false, previous = false),
          SingleNullableFeatureValueUpdate(false, null, null),
          SingleFeatureValueUpdate(hasChanged = false, updated = false, previous = false),
          MultiFeatureValueUpdate(), MultiFeatureValueUpdate(), MultiFeatureValueUpdate(),
          SingleNullableFeatureValueUpdate(true, fv.version, previousVersion),
          operation = FeatureMessagingOperation.UPDATE,
          keyUpdate = keyUpdate,
          valueTypeUpdate = valueTypeUpdate
        ), convertUtils.organizationId()
      )
    } catch (e: Exception) {
      log.error(
        "failed to publish the key or type change of feature {} (id {}) for value {}",
        fv.feature.key, fv.feature.id, fv.id, e
      )
    }
  }

  @Transactional
  private fun saveApplicationFeature(f: DbApplicationFeature) {
    f.save()
  }

  private fun resolveFilters(filterIds: List<java.util.UUID>?, portfolioId: java.util.UUID): List<DbFeatureFilter> {
    if (filterIds.isNullOrEmpty()) return emptyList()
    return QDbFeatureFilter().id.`in`(filterIds).portfolio.id.eq(portfolioId).findList()
  }

  override fun getApplicationFeatures(appId: UUID, opts: Opts): List<Feature> {
    val app = convertUtils.byApplication(appId)
    return app?.let { getAppFeatures(it, opts) } ?: ArrayList()
  }

  internal class AppFeature(val app: DbApplication?, val appFeature: DbApplicationFeature?) {
    val isValid: Boolean
      get() = app != null && appFeature != null
  }

  private fun findAppFeature(appId: UUID, applicationFeatureKeyName: String, opts: Opts): AppFeature? {
    val app = convertUtils.byApplication(appId)
    if (app != null) {
      var qAppFeature = QDbApplicationFeature()
        .parentApplication.eq(app)

      if (opts.contains(FillOpts.Archived)) {
        qAppFeature = qAppFeature.or().key.eq(applicationFeatureKeyName).and().key.startsWith(applicationFeatureKeyName + Conversions.archiveSuffix).whenArchived.isNotNull.endAnd().endOr()
      } else {
        qAppFeature = qAppFeature.key.eq(applicationFeatureKeyName)
      }

      if (opts.contains(FillOpts.ServiceAccountFilters) || opts.contains(FillOpts.FeatureFilters)) {
        qAppFeature = qAppFeature.filters.fetch()
      }

      val appFeature = qAppFeature.findOne()
      if (appFeature == null) {
        val id = Conversions.checkUuid(applicationFeatureKeyName)
        if (id != null) {
          return AppFeature(
            app, QDbApplicationFeature().id.eq(id).parentApplication.eq(app).findOne()
          )
        }
      } else {
        return AppFeature(app, appFeature)
      }
    }
    return null
  }

  override fun deleteApplicationFeature(appId: UUID, key: String): List<Feature>? {
    val appFeature = findAppFeature(appId, key, Opts.empty()) ?: return null
    if (!appFeature.isValid) {
      return null
    }

    // make sure it isn't already deleted
    if (appFeature.appFeature!!.whenArchived == null) {
      bumpVersionOfAllEnvironmentsWithFeatureChanged(appId)

      archiveStrategy.archiveApplicationFeature(appFeature.appFeature)
    }

    return getAppFeatures(appFeature.app!!, Opts.empty())
  }

  override fun getApplicationFeatureByKey(appId: UUID, key: String, opts: Opts): Feature? {
    val af = findAppFeature(appId, key, opts) ?: return null
    return if (af.isValid) convertUtils.toApplicationFeature(af.appFeature, opts)!! else null
  }

  private val editorRoles = setOf(ApplicationRoleType.FEATURE_EDIT, ApplicationRoleType.FEATURE_EDIT_AND_DELETE)
  private val creatorRoles = setOf(
    ApplicationRoleType.FEATURE_EDIT, ApplicationRoleType.FEATURE_CREATE,
    ApplicationRoleType.FEATURE_EDIT_AND_DELETE
  )

  // finds all the groups attached to this application  that have application roles
  // and filters them by the feature edit role, and adds them to the outgoing set.
  override fun findFeatureEditors(appId: UUID): Set<UUID> {
    Conversions.nonNullApplicationId(appId)
    return findFeaturePermissionsByType(appId, editorRoles)
  }

  override fun findFeatureCreators(appId: UUID): Set<UUID> {
    Conversions.nonNullApplicationId(appId)
    return findFeaturePermissionsByType(appId, creatorRoles)
  }

  override fun personIsFeatureEditor(appId: UUID, personId: UUID): Boolean {
    return personHoldsOneOfApplicationRoles(appId, personId, editorRoles)
  }

  override fun findApplicationPermissions(appId: UUID, personId: UUID): ApplicationPermissions {
    // superusers get everything
    if (convertUtils.personIsSuperAdmin(personId) || convertUtils.isPersonApplicationAdmin(personId, appId) ) {
      val allRoles = RoleType.entries

      return ApplicationPermissions()
        .applicationRoles(ApplicationRoleType.entries)
        .environments(QDbEnvironment()
          .select(QDbEnvironment.Alias.name, QDbEnvironment.Alias.id)
          .whenArchived.isNull
          .parentApplication.id.eq(appId).findList().map { env -> EnvironmentPermission().id(env.id).name(env.name).roles(
            allRoles) })
    }

    val appPerms = mutableSetOf<ApplicationRoleType>()
      QDbAcl()
      .select(QDbAcl.Alias.roles)
      .application.id.eq(appId)
      .group.whenArchived.isNull
      .group.groupMembers.person.id.eq(personId)
      .findList().map { acl -> convertUtils.splitApplicationRoles(acl.roles) }.forEach { appPerms.addAll(it) }

    val environments = mutableListOf<EnvironmentPermission>()

    environmentPermissions(appId, personId)
      .select(QDbAcl.Alias.environment.id, QDbAcl.Alias.environment.name, QDbAcl.Alias.roles)
      .findList().forEach { acl ->
      val roles = convertUtils.splitEnvironmentRoles(acl.roles.trim())
      if (roles.isNotEmpty()) {
        if (!roles.contains(RoleType.READ)) {
          roles.add(RoleType.READ)
        }
        environments.add(EnvironmentPermission().id(acl.environment.id).name(acl.environment.name).roles(roles))
      }
    }

    return ApplicationPermissions().applicationRoles(appPerms.toList()).environments(environments)
  }

  // they are a creator if they have any of the creator roles
  override fun personIsFeatureCreatorInPortfolio(
    portfolioId: UUID,
    personId: UUID
  ): Boolean {
    return personHoldsOneOfApplicationRolesInPortfolio(portfolioId, personId, creatorRoles)
  }

  // they are a reader if they have any application level role at all
  override fun personIsFeatureReaderInPortfolio(portfolioId: UUID, personId: UUID): Boolean {
    return personHoldsOneOfApplicationRolesInPortfolio(portfolioId, personId, emptySet())
  }

  private fun personHoldsOneOfApplicationRolesInPortfolio(
    portfolioId: UUID,
    personId: UUID, roles: Set<ApplicationRoleType>
  ): Boolean {
    val query = QDbAcl()
      .select(QDbAcl.Alias.roles)
      .or()
      .application.portfolio.id.eq(portfolioId)
      .environment.parentApplication.portfolio.id.eq(portfolioId)
      .endOr()
      .group.whenArchived.isNull
      .group.groupMembers.person.id.eq(personId)

    if (roles.isNotEmpty()) {
      return query
        .findList().any { acl ->
          convertUtils.splitApplicationRoles(acl.roles).any { o -> roles.contains(o) }
        }
    }

    return query.findCount() > 0;
  }

  override fun personIsFeatureCreator(appId: UUID, personId: UUID): Boolean {
    return personHoldsOneOfApplicationRoles(appId, personId, creatorRoles)
  }

  private fun personHoldsOneOfApplicationRoles(
    appId: UUID,
    personId: UUID, roles: Set<ApplicationRoleType>
  ): Boolean {
    return QDbAcl()
      .select(QDbAcl.Alias.roles).application.id.eq(appId)
      .group.whenArchived.isNull
      .group.groupMembers.person.id.eq(personId)
      .findList().any { acl ->
        convertUtils.splitApplicationRoles(acl.roles).any { o -> roles.contains(o) }
      }
  }

  private fun findFeaturePermissionsByType(appId: UUID, roles: Set<ApplicationRoleType>): Set<UUID> {
    log.trace("searching for permissions for app id {}, roles {}", appId, roles)
    // find which groups have those roles
    val groups = QDbAcl()
      .select(QDbAcl.Alias.group.id, QDbAcl.Alias.roles).application.id.eq(appId).group.whenArchived.isNull()
      .findList().filter { acl ->
        convertUtils.splitApplicationRoles(acl.roles).any { o -> roles.contains(o) }
      }
      .map { acl: DbAcl -> acl.group.id }

    // find which people are in those groups
    if (groups.isNotEmpty()) {
      val collect = QDbPerson()
        .select(QDbPerson.Alias.id).groupMembers.group.id.`in`(groups).findList()
        .map { obj: DbPerson -> obj.id }
        .toSet()
      log.trace("and out with {}", collect)
      return collect
    }
    return HashSet()
  }

  override fun personApplicationRoles(appId: UUID, personId: UUID): Set<ApplicationRoleType> {
    // if they are a super user or portfolio admin, they have all roles
    if (convertUtils.personIsSuperAdmin(personId) || convertUtils.isPersonApplicationAdmin(personId, appId)) {
      return ApplicationRoleType.entries.toSet()
    }

    val roles = mutableSetOf<ApplicationRoleType>()

    QDbAcl()
      .application.id.eq(appId)
      .group.whenArchived.isNull()
      .group.groupMembers.person.id.eq(personId).findList().forEach { acl ->
        roles.addAll(convertUtils.splitApplicationRoles(acl.roles))
      }

    return roles
  }

  override fun findFeatureReaders(appId: UUID): Set<UUID> {
    Conversions.nonNullApplicationId(appId)
    val featureReaders: MutableSet<UUID> = HashSet()
    QDbAcl()
      .or().environment.parentApplication.id.eq(appId).application.id.eq(appId)
      .endOr().group.whenArchived.isNull().group.groupMembers.person.fetch()
      .findList()
      .forEach { acl ->
        if (acl.application != null || acl.roles.trim { it <= ' ' }.isNotEmpty()) {
          acl.group
            .groupMembers
            .forEach { p: DbGroupMember -> featureReaders.add(p.person.id) }
        }
      }

    // we don't need to add superusers because they are automatically added to each portfolio group
    return featureReaders
  }

  fun environmentPermissions(applicationId: UUID, personId: UUID): QDbAcl {
    return QDbAcl()
      .or()
        .environment.parentApplication.id.eq(applicationId)
        .application.id.eq(applicationId)
      .endOr()
      .group.whenArchived.isNull()
      .group.groupMembers.person.id.eq(personId)
  }

  override fun personIsFeatureReader(appId: UUID, personId: UUID): Boolean {
    val person = convertUtils.byPerson(personId)
    if (convertUtils.personIsSuperAdmin(person)) {
      return true
    }
    if (person != null) {
      for (acl in environmentPermissions(appId, personId).findList()) {
        if (acl.application != null) {
          return true
        }
        if (acl.roles.trim { it <= ' ' }.isNotEmpty()) {
          return true
        }
      }
    }
    return false
  }

  companion object {
    private val log = LoggerFactory.getLogger(ApplicationSqlApi::class.java)
  }
}
