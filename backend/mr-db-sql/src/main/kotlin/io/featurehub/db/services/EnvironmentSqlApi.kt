package io.featurehub.db.services

import io.ebean.Database
import io.ebean.PersistenceContextScope
import io.ebean.annotation.Transactional
import io.ebean.annotation.TxType
import io.featurehub.dacha.model.PublishAction
import io.featurehub.db.api.*
import io.featurehub.db.model.*
import io.featurehub.db.model.query.*
import io.featurehub.db.utils.EnvironmentUtils
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.*
import io.featurehub.mr.model.RoleType
import jakarta.inject.Inject
import jakarta.persistence.OptimisticLockException
import jakarta.inject.Singleton
import org.slf4j.LoggerFactory
import java.time.Instant
import java.util.*

@Singleton
class EnvironmentSqlApi @Inject constructor(
  private val database: Database,
  private val convertUtils: Conversions,
  private val cacheSource: CacheSource,
  private val archiveStrategy: ArchiveStrategy,
  private val internalFeatureApi: InternalFeatureApi,
  private val webhookEncryptionService: WebhookEncryptionService
) : EnvironmentApi {

  override fun portfolioEnvironmentBelongsTo(eId: UUID): UUID? {
    return QDbEnvironment()
      .select(QDbEnvironment.Alias.parentApplication.portfolio.id)
      .id.eq(eId).findOne()?.parentApplication?.portfolio?.id
  }

  /**
   * What roles does this person have in this environment?
   */
  override fun personRoles(current: Person, eid: UUID): EnvironmentRoles? {

    val environment = convertUtils.byEnvironment(eid, Opts.opts(FillOpts.Applications))
    val p = convertUtils.byPerson(current)
    val roles: MutableSet<RoleType> = HashSet()
    val appRoles: MutableSet<ApplicationRoleType> = HashSet()

    if (environment != null && p != null) {
      // is this person a portfolio admin? if so, they have all access to all environments in the portfolio
      if (convertUtils.isPersonEnvironmentAdmin(current, eid)) {
        return EnvironmentRoles.Builder()
          .applicationRoles(mutableSetOf(ApplicationRoleType.FEATURE_CREATE, ApplicationRoleType.FEATURE_EDIT_AND_DELETE))
          .environmentRoles(HashSet(listOf(*RoleType.values()))).build()
      }

      QDbAcl().environment.eq(environment).group.whenArchived.isNull.group.groupMembers.person.eq(p).findList().forEach { fe: DbAcl ->
        val splitRoles = convertUtils.splitEnvironmentRoles(fe.roles)
        roles.addAll(splitRoles)
        // as roles can have roles that are no READ and it makes no sense not to contain READ.
        if (roles.isNotEmpty() && !roles.contains(RoleType.READ)) {
          roles.add(RoleType.READ)
        }
      }

      QDbAcl().application.eq(environment.parentApplication).group.whenArchived.isNull.group.groupMembers.person.eq(p).findList()
        .forEach { fe: DbAcl ->
          appRoles.addAll(convertUtils.splitApplicationRoles(fe.roles))
        }
    }

    return EnvironmentRoles.Builder().applicationRoles(appRoles).environmentRoles(roles).build()
  }

  override fun delete(id: UUID?): Boolean {
    Conversions.nonNullEnvironmentId(id)
    val env = convertUtils.byEnvironment(id)
    if (env != null) {
      archiveStrategy.archiveEnvironment(env)

      QDbEnvironment().parentApplication.id.eq(env.parentApplication.id).priorEnvironment.id.eq(id).whenArchived.isNull.findList()
        .forEach { e ->
          e.priorEnvironment = env.priorEnvironment
          e.save()
        }
    }
    return env != null
  }

  /**
   * Only the environments of portfolios the person is in a group of. The groups are matched in a subquery, as joining to
   * them makes the query a `select distinct`, which Oracle refuses for one that reads a CLOB (the environment's infos).
   */
  private fun QDbEnvironment.inPortfoliosOf(personId: UUID): QDbEnvironment =
    parentApplication.portfolio.id.`in`(
      QDbGroup().select(QDbGroup.Alias.owningPortfolio.id).whenArchived.isNull.groupMembers.person.id.eq(personId).query()
    )

  override fun get(id: UUID, opts: Opts?, current: Person?): Environment? {
    Conversions.nonNullEnvironmentId(id)
    Conversions.nonNullPerson(current)
    val currentPerson = convertUtils.byPerson(current)
    if (currentPerson != null) {
      var env = QDbEnvironment().id.eq(id)
      if (convertUtils.personIsNotSuperAdmin(currentPerson)) {
        env = env.inPortfoliosOf(currentPerson.id)
      }
      if (opts!!.contains(FillOpts.ServiceAccounts)) {
        env = env.serviceAccountEnvironments.fetch()
      }
      if (opts.contains(FillOpts.Features)) {
        env = env.environmentFeatures.fetch()
      }
      return env.findOneOrEmpty().map { e: DbEnvironment? ->
        convertUtils.toEnvironment(e, opts)
      }
        .orElse(null)
    }
    return null
  }

  @Throws(OptimisticLockingException::class)
  override fun update(application: UUID, env: UpdateEnvironmentV2, opts: Opts, updatedBy: Person?): Environment? {
    val environment =
      QDbEnvironment().parentApplication.id.eq(application).id.eq(env.id).whenArchived.isNull.findOne() ?: return null

    // the save checks the version it reads here, so only this catches a change made since the client read it: one
    // that, say, sends the policy it saw would otherwise put back one someone has changed since
    if (environment.version != env.version) {
      throw OptimisticLockingException()
    }

    if (env.name != null) {
      dupeEnvironmentNameCheck(env.name!!, environment)
    }

    // as with the other fields, leaving it out keeps the environment where it is in the order: the ordering
    // endpoint moves environments
    if (env.priorEnvironmentId != null) {
      circularPriorEnvironmentCheck(env.priorEnvironmentId, environment)
    }

    if (env.description != null) {
      environment.description = env.description
    }

    val policyChange = applyPolicy(environment, env.policyId, env.removePolicy, env.production, updatedBy)

    if (env.environmentInfo != null) {
      environment.userEnvironmentInfo =
        env.environmentInfo?.filter { !it.key.startsWith("mgmt.") }?.toMap()  // prevent mgmt prefixes being used
    }

    env.webhookEnvironmentInfo?.let { webhookEnvironmentInfo ->
      updateWebhookEnvironmentInfo(webhookEnvironmentInfo, environment)
    }

    update(environment, policyChange)

    return convertUtils.toEnvironment(environment, opts)
  }

  @Throws(
    OptimisticLockingException::class,
    EnvironmentApi.DuplicateEnvironmentException::class,
    EnvironmentApi.InvalidEnvironmentChangeException::class
  )
  override fun update(envId: UUID, env: Environment, opts: Opts, updatedBy: Person?): Environment? {
    val environment = convertUtils.byEnvironment(envId) ?: return null

    if (environment.version != env.version) {
      throw OptimisticLockingException()
    }

    dupeEnvironmentNameCheck(env.name, environment)
    circularPriorEnvironmentCheck(env.priorEnvironmentId, environment)
    environment.description = env.description
    // clients of this (deprecated) update send back the environment they read, policy and all, so its policy is
    // ignored: production works as it always has. The other updates set the policy.
    update(environment, applyPolicy(environment, null, false, env.production, updatedBy))

    return convertUtils.toEnvironment(environment, opts)
  }

  override fun updateEnvironment(eid: UUID, env: UpdateEnvironment, opts: Opts, updatedBy: Person?): Environment? {
    val environment = convertUtils.byEnvironment(eid) ?: return null

    if (environment.version != env.version) {
      log.trace(
        "attempting to update old environment, current {}, update coming in is {}",
        environment.version,
        env.version
      )
      throw OptimisticLockingException()
    }

    if (env.name != null) {
      dupeEnvironmentNameCheck(env.name!!, environment)
    }

    // as with the other fields, leaving it out keeps the environment where it is in the order: the ordering
    // endpoint moves environments
    if (env.priorEnvironmentId != null) {
      circularPriorEnvironmentCheck(env.priorEnvironmentId, environment)
    }

    if (env.description != null) {
      environment.description = env.description
    }

    val policyChange = applyPolicy(environment, env.policyId, env.removePolicy, env.production, updatedBy)

    if (env.environmentInfo != null) {
      environment.userEnvironmentInfo =
        env.environmentInfo?.filter { !it.key.startsWith("mgmt.") }?.toMap()  // prevent mgmt prefixes being used
    }

    env.webhookEnvironmentInfo?.let { webhookEnvironmentInfo ->
      updateWebhookEnvironmentInfo(webhookEnvironmentInfo, environment)
    }

    update(environment, policyChange)

    return convertUtils.toEnvironment(environment, opts)
  }

  /**
   * A policy sent is the environment's, and the rest is then ignored. Otherwise `removePolicy` takes off the one it has,
   * and `production` is ignored. Otherwise `production` true gives it the portfolio's original production policy unless
   * its policy already makes it a production one, and false takes off a policy that does.
   *
   * @return which of them was sent, for saving the environment
   */
  @Throws(EnvironmentPolicyApi.PolicyNotInPortfolioException::class)
  private fun applyPolicy(
    environment: DbEnvironment, policyId: UUID?, removePolicy: Boolean?, production: Boolean?, updatedBy: Person?
  ): EnvironmentPolicies.Change {
    val portfolio = environment.parentApplication.portfolio

    if (policyId != null || removePolicy == true) {
      EnvironmentPolicies.setPolicy(environment, portfolio, policyId)
      return EnvironmentPolicies.Change.POLICY
    }

    if (production != null) {
      EnvironmentPolicies.setProduction(environment, portfolio, production, convertUtils.byPerson(updatedBy))
      return if (production) EnvironmentPolicies.Change.PRODUCTION else EnvironmentPolicies.Change.NOT_PRODUCTION
    }

    return EnvironmentPolicies.Change.NONE
  }

  private fun updateWebhookEnvironmentInfo(webhookEnvironmentInfo: Map<String,String>, environment: DbEnvironment) {
    val dbWebhookEnvironmentInfo = environment.webhookEnvironmentInfo ?: mutableMapOf()

    // a secret sent back as the placeholder hasn't changed, so keep what is stored rather than the placeholder
    val updatedWebhookEnvironmentInfo = (dbWebhookEnvironmentInfo +
      webhookEncryptionService.keepUnchangedSecrets(dbWebhookEnvironmentInfo, webhookEnvironmentInfo)).toMutableMap()
    val deleted = webhookEnvironmentInfo.filter { it.key.endsWith(".deleted") }
      .map { it.key.removeSuffix(".deleted") } // only the last one, as a header's own name can contain it

    deleted.forEach { deletedKey ->
      updatedWebhookEnvironmentInfo.remove(deletedKey)
      updatedWebhookEnvironmentInfo.remove("$deletedKey.deleted")
      updatedWebhookEnvironmentInfo.remove("$deletedKey.salt")
      updatedWebhookEnvironmentInfo.remove("$deletedKey.encrypted")
    }

    environment.webhookEnvironmentInfo = webhookEncryptionService.encrypt(updatedWebhookEnvironmentInfo.filter { !it.key.startsWith("mgmt.") }
      .toMap())
  }

  override fun getEnvironmentsUserCanAccess(appId: UUID, person: UUID): List<UUID>? {
    if (convertUtils.personIsSuperAdmin(person) || convertUtils.isPersonApplicationAdmin(person, appId)) return listOf()

    // a deleted group is only archived, and keeps its members and permissions, so it must be skipped
    val envs = QDbEnvironment()
      .select(QDbEnvironment.Alias.id)
      .parentApplication.id.eq(appId)
      .groupRolesAcl.group.whenArchived.isNull
      .groupRolesAcl.group.groupMembers.person.id.eq(person)
      .findList()

    return if (envs.isEmpty()) null else envs.map { it.id }
  }


  override fun migrateWebhookEnvInfo() {
    log.info("Migrating webhook environment info...")
    QDbEnvironment().findList().forEach { env ->
      if (env.userEnvironmentInfo != null) {
        val webhookInfo = env.userEnvironmentInfo
          .filter { it.key.startsWith("webhook.") && !it.key.contains(".headers") }
          .toMap()

        val webhookHeadersInfo = env.userEnvironmentInfo
          .filter { it.key.startsWith("webhook.") && it.key.contains(".headers") }
          .toMap()

        val webhookHeadersSplitMap = mutableMapOf<String, String>()
        webhookHeadersInfo.forEach { (key, value) ->
          val prefix = key.substringBeforeLast(".headers")
          val headers = value.split(",").map { it.trim() }.filter { it.isNotEmpty() }
          headers.forEach {
            val keyValuePair = it.split("=")
            if (keyValuePair.size == 2 && keyValuePair[1].trim().isNotEmpty()) {
              webhookHeadersSplitMap["$prefix.headers.${keyValuePair[0]}"] = keyValuePair[1]
            }
          }
        }

        env.webhookEnvironmentInfo = webhookInfo + webhookHeadersSplitMap.toMap()

        env.userEnvironmentInfo = env.userEnvironmentInfo
          .filter { !it.key.startsWith("webhook.") }.toMap()

        env.save()
      }
    }
    log.info("Finished migrating webhook environment info.")
  }

  override fun encryptStoredWebhookSecrets() {
    var updated = 0
    QDbEnvironment().findList().forEach { env ->
      val stored = env.webhookEnvironmentInfo ?: return@forEach
      val encrypted = webhookEncryptionService.encrypt(stored)

      if (encrypted != stored) {
        env.webhookEnvironmentInfo = encrypted
        env.save()
        updated++
      }
    }
    log.info("Encrypted the stored webhook secrets of {} environment(s)", updated)
  }

  private fun circularPriorEnvironmentCheck(priorEnvironmentId: UUID?, environment: DbEnvironment) {
    // find anything that pointed to this environment and set it to what we used to point to
    val newPriorEnvironment = if (priorEnvironmentId == null) null else convertUtils.byEnvironment(
      priorEnvironmentId
    )

    // a named prior environment must be another live environment of the same application, as when creating one. The
    // one it already has is accepted as it is: a full update sends it back unchanged, and an edit of something else
    // (such as the description) must not be refused because of old data
    if (priorEnvironmentId != null && priorEnvironmentId != environment.priorEnvironment?.id &&
      (newPriorEnvironment == null || newPriorEnvironment.id == environment.id ||
        newPriorEnvironment.whenArchived != null ||
        newPriorEnvironment.parentApplication.id != environment.parentApplication.id)) {
      throw EnvironmentApi.InvalidEnvironmentChangeException()
    }

    if (newPriorEnvironment == null) {
      environment.priorEnvironment = null
    } else {
      // our purpose here is to make sure that if the newPriorEnvironment's tree as we walk up points to US (ennvironment)
      // then we have to point it to our old prior environment.
      val currentEnvOldPrior = environment.priorEnvironment
      environment.priorEnvironment = newPriorEnvironment
      var walk = newPriorEnvironment
      // so we walk up the NEW parent environment seeing if it points to us, and if so, point it to our old parent
      // make it null
      // otherwise walk up the tree until we can't walk anymore. Find any environments that
      // used to point to
      while (walk != null && walk.priorEnvironment != null) {
        val oldPrior = walk.priorEnvironment
        if (walk.priorEnvironment.id == environment.id) {
          walk.priorEnvironment = currentEnvOldPrior
          database.update(walk)
        }
        walk = oldPrior
      }
    }
  }

  @Throws(EnvironmentApi.DuplicateEnvironmentException::class)
  private fun dupeEnvironmentNameCheck(name: String, dbEnv: DbEnvironment) {
    val envName = name.trim { it <= ' ' }
    if (dbEnv.name != envName) {
      val dupe = QDbEnvironment().and().name.eq(
        envName
      ).parentApplication.eq(dbEnv.parentApplication).endAnd().findOne()
      if (dupe != null && dupe.id != dbEnv.id) {
        throw EnvironmentApi.DuplicateEnvironmentException()
      }
    }
    dbEnv.name = envName
  }

  // we assume
  // - person who created is a portfolio or superuser admin
  // - env has been validated for content
  @Throws(EnvironmentApi.DuplicateEnvironmentException::class, EnvironmentApi.InvalidEnvironmentChangeException::class)
  override fun create(env: CreateEnvironment, appId: UUID, whoCreated: Person): Environment? {
    val application = convertUtils.byApplication(appId) ?: return null
    val dbPerson = convertUtils.byPerson(whoCreated) ?: return null

    if (QDbEnvironment().and().name.eq(env.name).whenArchived.isNull.parentApplication.eq(application)
        .endAnd().exists()
    ) {
      throw EnvironmentApi.DuplicateEnvironmentException()
    }
    var priorEnvironment = convertUtils.byEnvironment(env.priorEnvironmentId)
    if ((priorEnvironment != null) && (priorEnvironment.parentApplication.id != application.id)) {
      throw EnvironmentApi.InvalidEnvironmentChangeException()
    }
    // so we don't have an environment so lets order them and put this one before the 1st one
    if (priorEnvironment == null) {
      val environments = QDbEnvironment().parentApplication.eq(application).whenArchived.isNull.findList()
      if (environments.isNotEmpty()) {
        promotionSortedEnvironments(environments)
        priorEnvironment = environments[environments.size - 1]
      }
    }
    val newEnv = DbEnvironment.Builder()
      .description(env.description)
      .name(env.name)
      .priorEnvironment(priorEnvironment)
      .userEnvironmentInfo(env.environmentInfo?.filter { !it.key.startsWith("mgmt.") }
        ?.toMap())  // prevent mgmt prefixes being used
      .parentApplication(application)
      .build()

    // its policy first, as that decides how its features' values start
    val policyChange = if (env.policyId != null) {
      EnvironmentPolicies.setPolicy(newEnv, application.portfolio, env.policyId)
      EnvironmentPolicies.Change.POLICY
    } else if (env.production == true) {
      EnvironmentPolicies.setProduction(newEnv, application.portfolio, true, dbPerson)
      EnvironmentPolicies.Change.PRODUCTION
    } else {
      EnvironmentPolicies.Change.NONE
    }

    saveNewEnvironment(newEnv, policyChange)
    var created = newEnv
    try {
      createFeatureValuesForThisEnvironment(newEnv, dbPerson)
    } finally {
      // it may have been changed since it was saved (given a policy, say), which this one doesn't have all of
      created = asStored(newEnv)
      // once, with all of its values: a message for each feature would be thousands in a large application. It is
      // saved whether or not they could be made, so it is published either way
      cacheSource.updateEnvironment(created, PublishAction.UPDATE)
    }
    return convertUtils.toEnvironment(created, Opts.empty())
  }

  /** the environment read again, never the copy a surrounding transaction already has */
  private fun asStored(env: DbEnvironment): DbEnvironment =
    QDbEnvironment().id.eq(env.id).setPersistenceContextScope(PersistenceContextScope.QUERY).findOne() ?: env

  /**
   * Every feature of the application, whatever its type, starts with a value in a new environment. Each gets a history
   * entry, but no webhook. They are published with the environment, by the caller.
   */
  @Transactional(type = TxType.REQUIRES_NEW)
  private fun createFeatureValuesForThisEnvironment(
    createdEnvironment: DbEnvironment,
    whoCreated: DbPerson
  ): List<DbFeatureValue> {
    // the environment was committed, and its policy let go, before this: a change to it since is seen here
    EnvironmentPolicies.lockForNewValues(createdEnvironment)

    return internalFeatureApi.createMissingFeatureValues(
      QDbApplicationFeature().whenArchived.isNull.parentApplication.eq(createdEnvironment.parentApplication).findList(),
      createdEnvironment, whoCreated)
  }

  private fun promotionSortedEnvironments(environments: List<DbEnvironment>?) {
    EnvironmentUtils.sortEnvironments(environments)
  }

  // committed before its values are made, so a feature created meanwhile sees it, and is given a value in it
  @Transactional(type = TxType.REQUIRES_NEW)
  @Throws(EnvironmentPolicyApi.PolicyNotInPortfolioException::class)
  private fun saveNewEnvironment(env: DbEnvironment, policyChange: EnvironmentPolicies.Change) {
    EnvironmentPolicies.lockPolicy(env, policyChange)
    env.save()
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  @Throws(OptimisticLockingException::class, EnvironmentPolicyApi.PolicyNotInPortfolioException::class)
  private fun update(env: DbEnvironment, policyChange: EnvironmentPolicies.Change): DbEnvironment {
    // in this transaction, so a policy changed at the same time and this save take turns
    EnvironmentPolicies.lockPolicy(env, policyChange)
    env.markAsDirty()
    try {
      env.save()
    } catch (e: OptimisticLockException) {
      // saved since it was read, by someone else or by a change to its policy
      log.debug("environment {} was changed by someone else before it was saved", env.id, e)
      throw OptimisticLockingException()
    }
    cacheSource.updateEnvironment(env, PublishAction.UPDATE)
    return env
  }

  override fun search(
    appId: UUID?,
    filter: String?,
    order: EnvironmentSortOrder?,
    opts: Opts?,
    current: Person?
  ): List<Environment> {
    Conversions.nonNullApplicationId(appId)

    val application = convertUtils.byApplication(appId)

    if (application != null) {
      val currentPerson = convertUtils.byPerson(current)
      if (currentPerson != null) {
        var eq = QDbEnvironment().parentApplication.eq(application)
        if (filter != null) {
          eq = eq.name.ilike("%$filter%")
        }
        eq = fetchEnvironmentOpts(opts, eq)
        if (EnvironmentSortOrder.ASC == order) {
          eq = eq.order().name.asc()
        } else if (EnvironmentSortOrder.DESC == order) {
          eq = eq.order().name.desc()
        }
        if (!opts!!.contains(FillOpts.Archived)) {
          eq = eq.whenArchived.isNull
        }
        if (convertUtils.personIsNotSuperAdmin(currentPerson)) {
          eq = eq.inPortfoliosOf(currentPerson.id)
        }

        val environmentList = eq.findList().toMutableList()

        if (order == null || order == EnvironmentSortOrder.PRIORITY) {
          EnvironmentUtils.sortEnvironments(environmentList)
        }

        return environmentList.map { e: DbEnvironment? -> convertUtils.toEnvironment(e, opts)!! }
      }
    }

    return listOf()
  }

  override fun findPortfolio(envId: UUID?): Portfolio? {
    return if (envId != null) {
      convertUtils.toPortfolio(
        QDbPortfolio().applications.environments.id.eq(envId).findOne(), Opts.empty()
      )
    } else null
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  override fun unpublishEnvironments(appId: UUID, environments: List<UUID>?): Int {
    var envQ = QDbEnvironment().parentApplication.id.eq(appId)

    if (environments != null && environments.isNotEmpty()) {
      envQ = envQ.id.`in`(environments)
    }

    envQ.select(QDbEnvironment.Alias.id).findList().forEach { env ->
      cacheSource.deleteEnvironment(env.id)
    }

    return envQ.asUpdate().set("whenUnpublished", Instant.now()).update()
  }

  private fun fetchEnvironmentOpts(opts: Opts?, eq: QDbEnvironment): QDbEnvironment {
    var query = eq
    if (opts!!.contains(FillOpts.Acls)) {
      query = query.groupRolesAcl.fetch()
    }
    return query
  }

  override fun setOrdering(app: Application, environments: List<Environment>): List<Environment>? {
    val envFinder = QDbEnvironment().parentApplication.id.eq(app.id).whenArchived.isNull
    val envs = envFinder.findList().associateBy { it.id }

    for (e in environments) {
      val dbEnv = envs[e.id]
      if (dbEnv == null) {
        log.error("Environment {} not found", e.id)
        return null
      }
      if (dbEnv.version != e.version) {
        log.error("Environment version should be {} and is {}", dbEnv.version, e.version)
        return null
      }
      if (e.priorEnvironmentId != null && envs[e.priorEnvironmentId] == null) {
        log.error("Attempted to set a prior environment id you didn't pass")
        return null
      }
    }
    if (environments.size > 1) {
      val destinations = environments.associateBy { it.id }
      for (e in environments) {
        // create a slot for each environment
        val spot: MutableMap<UUID, Int> = environments.map { env -> env.id to 0 }.toMap() as MutableMap<UUID, Int>

        // set our one to "visited"
        spot[e.id] = 1
        // now walk backwards until we either hit the end or see "visited"
        var currentId = e.priorEnvironmentId
        while (currentId != null && spot[currentId] == 0) {
          spot[currentId] = 1
          currentId = destinations[currentId]!!.priorEnvironmentId
        }
        if (currentId != null) {
          log.error("circular environment in {}", currentId)
          return null
        }
      }

      // ok they all seem to be ok
      updatePriorEnvironmentIds(envs, environments)
    }

    val emptyOpts = Opts.opts()
    return envFinder.findList().map { e: DbEnvironment -> convertUtils.toEnvironment(e, emptyOpts)!! }
  }

  @Transactional(type = TxType.REQUIRES_NEW)
  private fun updatePriorEnvironmentIds(envs: Map<UUID?, DbEnvironment?>, environments: List<Environment>) {
    for (e in environments) {
      val env = envs[e.id]
      val prior = if (e.priorEnvironmentId == null) null else envs[e.priorEnvironmentId]
      env!!.priorEnvironment = prior
      database.save(env)
    }
  }

  fun getEnvironment(appId: UUID, envName: String): Environment? {
    return QDbEnvironment().parentApplication.id.eq(appId).name.ieq(envName).findOne()
      ?.let { convertUtils.toEnvironment(it, Opts.empty()) }
  }

  companion object {
    private val log = LoggerFactory.getLogger(EnvironmentSqlApi::class.java)
  }
}
