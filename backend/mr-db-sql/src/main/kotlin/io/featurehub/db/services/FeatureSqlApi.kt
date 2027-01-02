package io.featurehub.db.services

import cd.connect.app.config.ConfigKey
import cd.connect.app.config.DeclaredConfigResolver
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.FillOpts
import io.featurehub.db.api.OptimisticLockingException
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.model.DbAcl
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbApplicationFeature
import io.featurehub.db.model.DbEnvironment
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.query.QDbAcl
import io.featurehub.db.model.query.QDbApplication
import io.featurehub.db.model.query.QDbApplicationFeature
import io.featurehub.db.model.query.QDbEnvironment
import io.featurehub.db.model.query.QDbFeatureValue
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.utils.EnvironmentUtils
import io.featurehub.mr.model.ApplicationFeatureValues
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.EnvironmentFeatureValues
import io.featurehub.mr.model.EnvironmentFeaturesResult
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureEnvironment
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.SortOrder
import io.featurehub.mr.model.ThinGroupRolloutStrategy
import jakarta.inject.Inject
import org.slf4j.LoggerFactory
import java.util.*
import kotlin.math.max

class FeatureSqlApi @Inject constructor(
  private val convertUtils: Conversions,
  private val rolloutStrategyValidator: RolloutStrategyValidator,
  private val featureGroupApi: CacheSourceFeatureGroupApi,
  private val updateFeatureApi: UpdateFeatureApi
) : FeatureApi {

  @ConfigKey("features.max-per-page")
  private var maxPagination: Int? = 10000

  init {
    DeclaredConfigResolver.resolve(this)
  }

  @Throws(
    OptimisticLockingException::class,
    RolloutStrategyValidator.InvalidStrategyCombination::class,
    FeatureApi.NoAppropriateRole::class,
    FeatureApi.LockedException::class
  )

  override fun createFeatureValueForEnvironment(
    eid: UUID,
    key: String,
    featureValue: FeatureValue,
    person: PersonFeaturePermission
  ): FeatureValue? {
    if (!person.hasWriteRole()) {
      val env = QDbEnvironment().select(QDbEnvironment.Alias.id).id.eq(eid).whenArchived.isNull.findOne()
      log.warn("User has no roles for environment {} key {}", eid, key)
      if (env == null) {
        log.error("could not find environment or environment is archived")
      } else {
        log.error(
          "error env {} app {} portfolio {}",
          env.name,
          env.parentApplication.name,
          env.parentApplication.portfolio.name
        )
      }
      throw FeatureApi.NoAppropriateRole()
    }

    val dbFeatureValue = QDbFeatureValue().environment.id.eq(eid).feature.key.eq(key).findOne()

    return if (dbFeatureValue != null) {
      rolloutStrategyValidator.validateStrategies(
        dbFeatureValue.feature.valueType,
        featureValue.rolloutStrategies ?: listOf(),
        featureValue.rolloutStrategyInstances ?: listOf(),
        null,
        dbFeatureValue.rolloutStrategies
      ).hasFailedValidation()

      // this is an update not a create, environment + app-feature key exists
      updateFeatureApi.onlyUpdateFeatureValueForEnvironment(
        featureValue, person, dbFeatureValue,
        changingDefaultValue = true,
        updatingLock = true
      )
    } else {
      // a value missing from data written before every feature had one in every environment: it is made as it would
      // have been, and this is then checked and applied as an update to it
      val valueType = QDbApplicationFeature().select(QDbApplicationFeature.Alias.valueType)
        .key.eq(key).whenArchived.isNull.parentApplication.environments.id.eq(eid).findOne()?.valueType
      rolloutStrategyValidator.validateStrategies(
        valueType,
        featureValue.rolloutStrategies ?: listOf(),
        featureValue.rolloutStrategyInstances ?: listOf(),
        null,
        listOf()
      ).hasFailedValidation()

      updateFeatureApi.updateMissingFeatureValueForEnvironment(eid, key, featureValue, person)
    }
  }

  @Throws(
    OptimisticLockingException::class,
    FeatureApi.NoAppropriateRole::class,
    RolloutStrategyValidator.InvalidStrategyCombination::class,
    FeatureApi.LockedException::class
  )
  override fun updateFeatureValueForEnvironment(
    eid: UUID,
    key: String,
    featureValue: FeatureValue,
    person: PersonFeaturePermission
  ): FeatureValue? {
    return createFeatureValueForEnvironment(eid, key, featureValue, person)
  }

  override fun getFeatureValueForEnvironment(eid: UUID, key: String, opts: Opts): FeatureValue? {
    Conversions.nonNullEnvironmentId(eid)
    val featureValue =
      featureKeyCanBeArchived(key, QDbFeatureValue().environment.id.eq(eid).sharedRolloutStrategies.fetch(), opts).findOne()

    return if (featureValue == null) null else convertUtils.toFeatureValue(
      featureValue,
      Opts.opts(FillOpts.RolloutStrategies)
    )
  }

  fun featureValuesByEnv(eid: UUID, opts: Opts): QDbFeatureValue {
    return QDbFeatureValue().environment.id.eq(eid).let { self ->
      if (opts.contains(FillOpts.Archived))
        self
      else
        self.feature.whenArchived.isNull
    }
  }

  override fun getAllFeatureValuesForEnvironment(
    eid: UUID,
    includeFeatures: Boolean,
    opts: Opts
  ): EnvironmentFeaturesResult {
    val environment =
      QDbEnvironment().select(QDbEnvironment.Alias.id).parentApplication.fetch(QDbApplication.Alias.id).id.eq(eid)
        .findOne() ?: return EnvironmentFeaturesResult()

    val dbValues = featureValuesByEnv(eid, opts).findList()
    val values = dbValues.map { fs: DbFeatureValue? -> convertUtils.toFeatureValue(fs) }
    fillInFeatureGroupStrategies(eid, dbValues.map { it.feature.id }.zip(values).toMap())

    val env = EnvironmentFeaturesResult()
      .featureValues(values)
      .environments(listOf(convertUtils.toEnvironment(QDbEnvironment().id.eq(eid).findOne(), Opts.empty())))

    if (includeFeatures) {
      env.features(
        QDbApplicationFeature().parentApplication.eq(environment.parentApplication).let { self ->
          if (opts.contains(FillOpts.Archived))
            self
          else
            self.whenArchived.isNull
        }.findList().map {
          convertUtils.toApplicationFeature(it, Opts.empty())
        })
    }

    return env
  }

  // we are going to have to put a transaction at this level as we want the whole thing to roll back if there is an issue
  @Throws(
    OptimisticLockingException::class,
    FeatureApi.NoAppropriateRole::class,
    RolloutStrategyValidator.InvalidStrategyCombination::class,
    FeatureApi.LockedException::class
  )
  override fun updateAllFeatureValuesForEnvironment(
    eid: UUID,
    featureValues: List<FeatureValue>,
    requireRoleCheck: PersonFeaturePermission, opts: Opts
  ): List<FeatureValue> {
    // as for a single value: someone who can't change anything is refused outright, whatever they sent. What each
    // change needs is checked as it is made
    if (!requireRoleCheck.hasWriteRole()) {
      log.warn("roles {} are not enough to update the features of environment {}", requireRoleCheck, eid)
      throw FeatureApi.NoAppropriateRole()
    }

    require(
      featureValues.size == featureValues.map { obj: FeatureValue -> obj.key }.toSet().size
    ) { "Invalid update dataset" }

    val existingValues = QDbFeatureValue().environment.id.eq(eid).feature.whenArchived.isNull.findList()
    val validFeatureKeys =
      QDbApplicationFeature().parentApplication.environments.id.eq(eid).findList().associateBy { it.key }
    val newValues = featureValues.associateBy { it.key }.toMutableMap()

    // ensure the strategies are valid from a conceptual perspective
    val failure = RolloutStrategyValidator.ValidationFailure()
    val existingByKey = existingValues.associateBy { it.feature.key }
    for (fv in featureValues) {
      val feat = validFeatureKeys[fv.key] ?: throw FeatureApi.NoSuchFeature()

      rolloutStrategyValidator.validateStrategies(
        feat.valueType,
        fv.rolloutStrategies ?: listOf(), fv.rolloutStrategyInstances ?: listOf(), failure,
        existingByKey[fv.key]?.rolloutStrategies ?: listOf()
      )
    }
    failure.hasFailedValidation()

    for (strategy in existingValues) {
      val fv = newValues.remove(strategy.feature.key)
      if (fv != null) {
        // its existing, so update it
        updateFeatureApi.onlyUpdateFeatureValueForEnvironment(
          fv, requireRoleCheck, strategy,
          changingDefaultValue = true,
          updatingLock = true
        )
      }
    }

    // and any without a value yet (in data from before every feature had one in every environment)
    for (key in newValues.keys) {
      newValues[key]?.let { fv ->
        updateFeatureApi.updateMissingFeatureValueForEnvironment(eid, key, fv, requireRoleCheck)
      }
    }

    return QDbFeatureValue().environment.id.eq(eid).feature.whenArchived.isNull.findList()
      .map { fs: DbFeatureValue -> convertUtils.toFeatureValue(fs)!! }
  }

  internal class EnvironmentsAndFeatureValues(
    // this is envId -> DbFeatureValue
    var envIdToDbFeatureValue: MutableMap<UUID, DbFeatureValue>,
    val feature: DbApplicationFeature,
    var envIdToRolePermissions: Map<UUID, Set<RoleType>>,
    var environments: Map<UUID, DbEnvironment>,
    var appRolesForThisPerson: Set<ApplicationRoleType>
  )

  private fun featureKeyCanBeArchived(key: String, featureQ: QDbApplicationFeature, opts: Opts): QDbApplicationFeature {
    if (opts.contains(FillOpts.Archived)) {
      return featureQ
        .or()
        .and()
        .key.startsWith(convertUtils.addArchiveIndicator(key))
        .whenArchived.isNotNull
        .endAnd()
        .key.eq(key)
        .endOr()
    } else {
      return featureQ.whenArchived.isNull.key.eq(key)
    }
  }

  private fun featureKeyCanBeArchived(key: String, featureQ: QDbFeatureValue, opts: Opts): QDbFeatureValue {
    if (opts.contains(FillOpts.Archived)) {
      return featureQ
        .or()
        .and()
        .feature.key.startsWith(convertUtils.addArchiveIndicator(key))
        .feature.whenArchived.isNotNull
        .endAnd()
        .feature.key.eq(key)
        .endOr()
    } else {
      return featureQ.feature.whenArchived.isNull.feature.key.eq(key)
    }
  }

  private fun featureValuesUserCanAccess(
    appId: UUID,
    key: String,
    person: Person,
    opts: Opts
  ): EnvironmentsAndFeatureValues {
    val featureQ = QDbApplicationFeature()
      .parentApplication.id.eq(appId)
      .parentApplication.whenArchived.isNull

    val feature = featureKeyCanBeArchived(key, featureQ, opts).findOne()

    if (feature == null) {
      log.trace("User {} attempting to update feature that does not exist", person)
      throw FeatureApi.NoSuchFeature()
    }

    val featureValuesResult = mutableMapOf<UUID, DbFeatureValue>()
    val roles = mutableMapOf<UUID, MutableSet<RoleType>>()
    val environments = mutableMapOf<UUID, DbEnvironment>()
    val personAdmin = convertUtils.isPersonApplicationAdmin(person.id!!.id, appId)
    // this can be empty as the feature may not have a value in this environment if it is a non-bool
    val featureValueList = QDbFeatureValue()
      .feature.key.eq(key)
      .feature.parentApplication.id.eq(appId)
      .findList()
    val envIdToDbFeatureValues = featureValueList
      .associateBy { it.environment.id }.toMutableMap()

    val adminRoles = RoleType.entries
    if (!personAdmin) { // is they aren't a portfolio admin, figure out what their permissions are to each environment
      QDbAcl().environment.parentApplication.id.eq(appId).group.whenArchived.isNull
        .group.groupMembers.person.id.eq(person.id!!.id).findList()
        .forEach { fe: DbAcl ->
          log.debug(
            "Found environment `{}`, app `{}`, group `{}`, roles `{}`",
            if (fe.environment == null) "<none>" else fe.environment.name,
            if (fe.application == null) "<none>" else fe.application.name,
            fe.group.name, fe.roles
          )
          val roleTypes = convertUtils.splitEnvironmentRoles(fe.roles)
          if (roleTypes.isNotEmpty()) {
            val envId = fe.environment.id
            if (roles[envId] == null) {
              roles[envId] = mutableSetOf()
            }
            roles[envId]?.addAll(roleTypes)
            environments[envId] = fe.environment
            envIdToDbFeatureValues.remove(envId)?.let { fv ->
              featureValuesResult[envId] = fv
            }
          }
        }
    }

    // they have at least one environment or they are an admin
    if (environments.isNotEmpty() || personAdmin) {
      val emptyRoles = emptyList<RoleType>()
      QDbEnvironment().parentApplication.id.eq(appId).findList().forEach { env: DbEnvironment ->
        if (environments[env.id] == null) {
          environments[env.id] = env
          roles[env.id] = mutableSetOf()
          roles[env.id]?.addAll(if (personAdmin) adminRoles else emptyRoles)
          if (personAdmin) {
            envIdToDbFeatureValues.remove(env.id)?.let { fv ->
              featureValuesResult[env.id] = fv
            }
          }
        }
      }
    }
    // only the roles held in this application: a group can hold roles in others in the portfolio
    val appRoles = QDbAcl().application.id.eq(appId)
      .select(QDbAcl.Alias.roles)
      .roles.isNotNull
      .group.whenArchived.isNull
      .group.groupMembers.person.id.eq(person.id!!.id).findList()
      .flatMap { appAcl: DbAcl -> convertUtils.splitApplicationRoles(appAcl.roles) }.toSet()

    return EnvironmentsAndFeatureValues(featureValuesResult, feature, roles, environments, appRoles)
  }

  override fun getFeatureValuesForApplicationForKeyForPerson(
    appId: UUID,
    key: String,
    person: Person,
    opts: Opts
  ): List<FeatureEnvironment> {
    val result = featureValuesUserCanAccess(appId, key, person, opts)

    return result.environments.keys.map { e ->
      convertUtils.toFeatureEnvironment(
        result.envIdToDbFeatureValue[e], result.envIdToRolePermissions[e]?.toList() ?: listOf(),
        result.environments[e]!!, Opts.opts(FillOpts.ServiceAccounts)
      )
    }
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  @Throws(
    OptimisticLockingException::class,
    FeatureApi.NoAppropriateRole::class,
    RolloutStrategyValidator.InvalidStrategyCombination::class,
    FeatureApi.LockedException::class
  )
  override fun updateAllFeatureValuesByApplicationForKey(
    id: UUID,
    key: String,
    featureValue: List<FeatureValue>,
    from: Person,
    opts: Opts
  ) {
    val result = featureValuesUserCanAccess(id, key, from, opts)
    val failure = RolloutStrategyValidator.ValidationFailure()

    // environment id -> role in that environment
    val environmentToRoleMap = result.envIdToRolePermissions
    for (fv in featureValue) {
      // feature exists but it is the wrong environment?
      val envId = fv.environmentId
      if (envId == null) {
        log.warn("Trying to update for environment `{}` and environment id is invalid.", fv.environmentId)
        throw FeatureApi.NoAppropriateRole()
      }

      val roles = environmentToRoleMap[envId]

      if (roles == null || (roles.size == 1 && roles.contains(RoleType.READ))) {
        log.warn(
          "Trying to update for environment `{}` and environment id has no roles (no permissions).",
          envId
        )
        throw FeatureApi.NoAppropriateRole()
      }

      rolloutStrategyValidator.validateStrategies(
        result.feature.valueType,
        fv.rolloutStrategies ?: listOf(),
        fv.rolloutStrategyInstances ?: listOf(), failure,
        result.envIdToDbFeatureValue[envId]?.rolloutStrategies ?: listOf()
      )
    }

    // ok, they are allowed to update the stuff they are sending, but is it bad? this will throw an InvalidStrategyCombination
    failure.hasFailedValidation()

    // environment -> feature value
    val featureValuesToNull = result.envIdToDbFeatureValue
    for (fv in featureValue) {
      createFeatureValueForEnvironment(
        fv.environmentId!!, key, fv,
        PersonFeaturePermission.Builder()
          .person(from)
          .appRoles(result.appRolesForThisPerson)
          .roles(HashSet(environmentToRoleMap[fv.environmentId!!]!!)).build()
      )

      featureValuesToNull.remove(fv.environmentId) // we processed this environment ok, didn't throw a wobbly
    }

  }

  private fun environmentToFeatureValues(
    acl: DbAcl,
    featureKeys: List<String>,
    opts: Opts
  ): EnvironmentFeatureValues? {
    val roles: List<RoleType> =
      convertUtils.splitEnvironmentRoles(acl.roles)

    // we are never called where the environment is archived
    return if (roles.isEmpty()) {
      null
    } else EnvironmentFeatureValues()
      .environmentId(acl.environment.id)
      .environmentName(acl.environment.name)
      .priorEnvironmentId(if (acl.environment.priorEnvironment == null) null else acl.environment.priorEnvironment.id)
      .roles(roles)
      .features(featuresForEnvironment(acl.environment, featureKeys, opts))
  }

  fun featuresInEnvironment(eId: UUID, featureKeys: List<String>,
                            opts: Opts) : List<FeatureValue> {
    return featuresForEnvironment(QDbEnvironment().id.eq(eId).findOne()!!, featureKeys, opts)
  }

  private fun featuresForEnvironment(
    environment: DbEnvironment,
    featureKeys: List<String>,
    opts: Opts
  ): List<FeatureValue> {
    var featureValueFinder = QDbFeatureValue()
      .environment.id.eq(environment.id)
      .environment.whenArchived.isNull
      .sharedRolloutStrategies.fetch()

      // if we are looking for archived keys, we need to look for ones with the archive prefix as well
    if (opts.contains(FillOpts.Archived)) {
      featureValueFinder = featureValueFinder.or().feature.key.`in`(featureKeys)

      featureKeys.map { convertUtils.addArchiveIndicator(it) }.forEach {
        featureValueFinder = featureValueFinder.and().feature.key.startsWith(it).feature.whenArchived.isNotNull.endAnd()
      }

      featureValueFinder = featureValueFinder.endOr()
    } else {
      featureValueFinder = featureValueFinder.feature.whenArchived.isNull.feature.key.`in`(featureKeys)
    }

    val fvs = featureValueFinder.findList()

    return fvs.map { fs: DbFeatureValue? -> convertUtils.toFeatureValue(fs, Opts.opts(FillOpts.RolloutStrategies))!! }
  }

  /*
   * This is the main call that the "features" page users to get data back
   */
  override fun findAllFeatureAndFeatureValuesForEnvironmentsByApplication(
    appId: UUID,
    current: Person,
    filter: String?,
    maxFeatures: Int?,
    startingPage: Int?,
    featureValueTypes: List<FeatureValueType>?,
    sortOrder: SortOrder?,
    environmentIds: List<UUID>?,
    featureFilter: List<UUID>?, opts: Opts
  ): ApplicationFeatureValues? {
    val dbPerson = convertUtils.byPerson(current)
    val app = convertUtils.byApplication(appId)
    if (app != null && dbPerson != null && app.whenArchived == null && dbPerson.whenArchived == null) {
      // they don't have permission, so deny them.
      if (!convertUtils.isPersonMemberOfPortfolioGroup(app.portfolio.id, dbPerson.id)) {
        return null
      }

      val max = if (maxFeatures != null) max(maxFeatures, 1).coerceAtMost(maxPagination!!) else maxPagination!!
      val page = if (startingPage != null && startingPage >= 0) startingPage else 0
      val sort = sortOrder ?: SortOrder.ASC

      var appFeatureQuery = QDbApplicationFeature()
        .parentApplication.eq(app)

      // only if we don't want archived features
      if (!opts.contains(FillOpts.Archived)) {
        appFeatureQuery = appFeatureQuery.whenArchived.isNull
      }

      if (!featureFilter.isNullOrEmpty()) {
        appFeatureQuery = appFeatureQuery.filters.id.`in`(featureFilter)
      }

      appFeatureQuery = if (sort == SortOrder.ASC) {
        appFeatureQuery.orderBy().key.asc()
      } else {
        appFeatureQuery.orderBy().key.desc()
      }

      filter?.trim()?.let { trimmedFilter ->
        if (!trimmedFilter.isBlank()) {
          appFeatureQuery = appFeatureQuery.or().name.icontains(trimmedFilter).key.icontains(trimmedFilter).endOr()
        }
      }

      if (featureValueTypes?.isNotEmpty() == true) {
        appFeatureQuery = appFeatureQuery.valueType.`in`(featureValueTypes)
      }

      // this does not work with findFutureCount for some reason
      val totalFeatureCount = appFeatureQuery.findCount()

      val limitingAppFeatureQuery = appFeatureQuery.setFirstRow(page * max)
        .setMaxRows(max)

      val features = limitingAppFeatureQuery
        .findList()
        .map { f: DbApplicationFeature? -> convertUtils.toApplicationFeature(f, opts)!! }

      val featureKeys = features.map { f -> f.key }

      // because we need to know what features there are on what pages, we grab the application features we are going
      // to use *first*
      val personAdmin = convertUtils.isPersonApplicationAdmin(dbPerson, app)
      val environmentOrderingMap: MutableMap<UUID, DbEnvironment> = HashMap()

      val envs: MutableMap<UUID?, EnvironmentFeatureValues?> = HashMap()

      val permEnvs = if (!personAdmin) {
        // the requirement is that we only send back environments they have at least READ access to, so
        // this finds the environments their group has access to
        var rawPermsQl = QDbAcl()
          .environment.whenArchived.isNull
          .environment.parentApplication.eq(app)
          .environment.parentApplication.whenArchived.isNull
          .environment.parentApplication.groupRolesAcl.fetch()
          .group.whenArchived.isNull
          .group.groupMembers.person.eq(
            dbPerson
          )
        // it doesn't matter if they don't have access to the envs they are selecting, they still have
        // to have ACLs in them, but it allows us to limit them.
        environmentIds?.let { requestedEnvIdList ->
          if (requestedEnvIdList.isNotEmpty()) {
            rawPermsQl = rawPermsQl.environment.id.`in`(requestedEnvIdList)
          }
        }

        // merge any duplicates, this occurs because the database query can return duplicate lines
        deduplicateEnvironmentFeatureValues(
          rawPermsQl.findList()
            .onEach { acl: DbAcl -> environmentOrderingMap[acl.environment.id] = acl.environment }
            .mapNotNull { acl: DbAcl -> environmentToFeatureValues(acl, featureKeys, opts) }
            .filter { efv ->
              efv.roles.isNotEmpty()
            }, envs)
      } else {
        var qEnvs = QDbEnvironment()
          .whenArchived.isNull
          .parentApplication.eq(app)
          .parentApplication.whenArchived.isNull

        if (!environmentIds.isNullOrEmpty()) {
          qEnvs = qEnvs.id.`in`(environmentIds)
        }

        qEnvs.findList().onEach { env ->
          environmentOrderingMap[env.id] = env
        }.map { env ->
          val efv = EnvironmentFeatureValues()
            .environmentId(env.id)
            .environmentName(env.name)
            .priorEnvironmentId(env.priorEnvironment?.id)
            .roles(RoleType.entries)
            .features(featuresForEnvironment(env, featureKeys, opts))
          envs[env.id] = efv
          efv
        }
      }

      // a role in the application itself lets them read its features, though there are no values they can see
      if (permEnvs.isEmpty() && !personAdmin && !hasApplicationRole(app, dbPerson)) {
        return null
      }

      // we have to get all of them and sort them into order because this person may not have access
      // to all of them, so we will lose the sort order if we try and order them
      // so we get them all, sort them, and then pick them out of the map one by one
      val sortingEnvironments: List<DbEnvironment> =
        ArrayList(QDbEnvironment()
          .select(QDbEnvironment.Alias.id, QDbEnvironment.Alias.priorEnvironment)
          .whenArchived.isNull
          .parentApplication.id.eq(appId)
          .findList())

      EnvironmentUtils.sortEnvironments(sortingEnvironments)

      val finalValues = mutableListOf<EnvironmentFeatureValues>()
      sortingEnvironments.forEach { e: DbEnvironment ->
        envs[e.id]?.let { finalValues.add(it) }
      }

      fillInFeatureGroupData(features, finalValues)

      // this actually returns ALL environments regardless of whether a user has access, it simply returns
      // roles of [] if they don't have access
      return ApplicationFeatureValues()
        .applicationId(appId)
        .features(features)
        .environments(finalValues)
        .maxFeatures(totalFeatureCount)
    }
    return null
  }

  private fun hasApplicationRole(app: DbApplication, person: DbPerson): Boolean =
    QDbAcl()
      .application.eq(app)
      .group.whenArchived.isNull
      .group.groupMembers.person.eq(person)
      .roles.like(ANY_ROLE)
      .exists()

  private fun deduplicateEnvironmentFeatureValues(
    permEnvs: List<EnvironmentFeatureValues>,
    envs: MutableMap<UUID?, EnvironmentFeatureValues?>
  ): List<EnvironmentFeatureValues> {
    permEnvs.forEach { e: EnvironmentFeatureValues ->
      val original = envs[e.environmentId]
      if (original != null) { // merge them
        val originalFeatureValueIds =
          original.features.map { obj: FeatureValue -> obj.id }.toSet()
        e.features.forEach { fv: FeatureValue ->
          if (!originalFeatureValueIds.contains(fv.id)) {
            original.features.add(fv)
          }
        }

        e.roles
          .forEach { rt: RoleType? ->
            if (!original.roles
                .contains(rt)
            ) {
              original.roles.add(rt)
            }
          }
      } else {
        envs[e.environmentId] = e
      }
    }

    return permEnvs
  }

  /**
   * The feature groups' values for these feature values of one environment, by feature id, in the groups' order.
   */
  private fun fillInFeatureGroupStrategies(eid: UUID, byFeatureId: Map<UUID, FeatureValue?>) {
    for (fg in featureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(listOf(eid), byFeatureId.keys.toList())) {
      byFeatureId[fg.featureId]?.addFeatureGroupStrategiesItem(
        ThinGroupRolloutStrategy().name(fg.name).value(fg.value).featureGroupId(fg.featureGroupId)
      )
    }
  }

  private fun fillInFeatureGroupData(features: List<Feature>, values: List<EnvironmentFeatureValues>) {
    val featureKeymap = features.associateBy { it.id }
    val envMap = values.associateBy { it.environmentId }

    // now will get back a bunch of name/value/envId/featureId pairs,
    for (fg in featureGroupApi.collectStrategiesFromEnvironmentsWithFeatures(
      values.map { it.environmentId }.distinct(),
      features.map { it.id!! }.distinct()
    )) {
      val key = featureKeymap[fg.featureId]?.key ?: continue
      val env = envMap[fg.envId] ?: continue

      env.features.find { it.key == key }
        ?.addFeatureGroupStrategiesItem(
          ThinGroupRolloutStrategy().name(fg.name).value(fg.value).featureGroupId(fg.featureGroupId)
        )
    }
  }

  // it is already in a transaction for the job table, so it needs a new one
  @Transactional(type = TxType.REQUIRES_NEW)
  override fun release1_5_11_strategy_update() {
    log.info(
      "1.5.11 requires updating of the internal structure of strategies and the creation of a historical record, there are {} to process",
      QDbFeatureValue().findCount()
    )

    var count = 0

    QDbFeatureValue().findList().forEach { fv ->
      count++

      if (updateFeatureApi.rationaliseStrategyIdsAndAttributeIds(fv.rolloutStrategies)) {
        updateFeatureApi.save(fv)
      }

      if (count % 50 == 0) {
        log.info("upgraded {} feature values", count)
      }
    }

    log.info("feature value upgrade complete")
  }


  override fun duplicateRolloutStrategyInstances(featureValue: FeatureValue): Boolean {
    featureValue.rolloutStrategyInstances?.let { rsInstances ->
      val dupes = mutableMapOf<UUID, UUID>()

      for (rsi in rsInstances) {
        if (dupes.containsKey(rsi.strategyId)) {
          return true
        }

        dupes[rsi.strategyId] = rsi.strategyId
      }
    }

    return false
  }

  companion object {
    private val log = LoggerFactory.getLogger(FeatureSqlApi::class.java)

    const val strategyIdLength = 4
  }
}
