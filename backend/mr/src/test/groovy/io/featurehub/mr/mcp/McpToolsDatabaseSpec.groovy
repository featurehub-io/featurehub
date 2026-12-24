package io.featurehub.mr.mcp

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.Opts
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.db.messaging.FeatureMessagingPublisher
import io.featurehub.db.model.DbApplication
import io.featurehub.db.model.DbPerson
import io.featurehub.db.model.DbPortfolio
import io.featurehub.db.model.DbFeatureValue
import io.featurehub.db.model.query.QDbOrganization
import io.featurehub.db.publish.CacheSourceFeatureGroupApi
import io.featurehub.db.services.ApplicationSqlApi
import io.featurehub.db.services.ConvertUtils
import io.featurehub.db.services.DbArchiveStrategy
import io.featurehub.db.services.EnvironmentSqlApi
import io.featurehub.db.services.FeatureSqlApi
import io.featurehub.db.services.GroupSqlApi
import io.featurehub.db.services.InternalFeatureSqlApi
import io.featurehub.db.services.OrganizationSqlApi
import io.featurehub.db.services.UpdateFeatureApiImpl
import io.featurehub.db.test.DbSpecification
import io.featurehub.encryption.WebhookEncryptionService
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.api.ApplicationServiceDelegate
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.api.FeatureHistoryServiceDelegate
import io.featurehub.mr.api.PortfolioServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.events.common.CacheSource
import io.featurehub.mr.model.ApplicationGroupRole
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.CreateEnvironment
import io.featurehub.mr.model.CreateFeature
import io.featurehub.mr.model.CreateGroup
import io.featurehub.mr.model.EnvironmentGroupRole
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Group
import io.featurehub.mr.model.Organization
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.model.UpdateGroup
import io.featurehub.mr.resources.EnvironmentFeatureResource
import io.featurehub.mr.resources.FeatureResource
import io.featurehub.mr.utils.ApplicationUtils
import jakarta.ws.rs.core.SecurityContext
import org.apache.commons.lang3.RandomStringUtils

/**
 * The tools rely on the admin API, down to the database, for who may do what. These drive them through the real
 * resources and database services, as a person whose groups give them only some roles.
 */
class McpToolsDatabaseSpec extends DbSpecification {
  ConvertUtils convertUtils
  GroupSqlApi groupSqlApi
  ApplicationSqlApi appApi
  FeatureSqlApi featureSqlApi
  EnvironmentSqlApi environmentSqlApi
  Person superPerson
  UUID superuser
  DbPortfolio portfolio
  UUID appId
  UUID uniId
  UUID productionId
  Person ling
  Group lingsGroup
  AuthManagerService authManager = Mock()
  EnvironmentServiceDelegate environments = Mock()
  SecurityContext security = Mock()
  FeatureHubMcpTools tools

  String ranName() {
    return RandomStringUtils.secure().nextAlphabetic(10)
  }

  def setup() {
    db.currentTransaction().commitAndContinue()
    CacheSource cacheSource = Mock()
    convertUtils = new ConvertUtils(Mock(WebhookEncryptionService))
    def internalFeatureApi = new InternalFeatureSqlApi(convertUtils, cacheSource, Mock(FeatureMessagingPublisher))
    def archiveStrategy = new DbArchiveStrategy(cacheSource)
    groupSqlApi = new GroupSqlApi(db, convertUtils, archiveStrategy)

    def dbSuperPerson = new DbPerson.Builder().email(ranName() + "-irina@featurehub.io").name("Irina").build()
    db.save(dbSuperPerson)
    superuser = dbSuperPerson.id
    superPerson = convertUtils.toPerson(dbSuperPerson, Opts.empty())
    def organizationSqlApi = new OrganizationSqlApi(convertUtils)
    Organization org = convertUtils.hasOrganisation() ? organizationSqlApi.get() :
      organizationSqlApi.save(new Organization().name(ranName()))
    def adminGroup = groupSqlApi.findOrganizationAdminGroup(org.id, Opts.empty()) ?:
      groupSqlApi.createOrgAdminGroup(org.id, ranName(), superPerson)
    groupSqlApi.systemAddPersonsToGroup(adminGroup.id, [superuser], Opts.empty())

    def rsv = Mock(RolloutStrategyValidator)
    rsv.validateStrategies(_, _, _) >> new RolloutStrategyValidator.ValidationFailure()
    rsv.validateStrategies(_, _, _, _, _) >> new RolloutStrategyValidator.ValidationFailure()
    featureSqlApi = new FeatureSqlApi(convertUtils, rsv, Mock(CacheSourceFeatureGroupApi),
      new UpdateFeatureApiImpl(convertUtils, cacheSource, Mock(FeatureMessagingPublisher)))
    appApi = new ApplicationSqlApi(convertUtils, cacheSource, archiveStrategy, internalFeatureApi)
    environmentSqlApi = new EnvironmentSqlApi(db, convertUtils, cacheSource, archiveStrategy, internalFeatureApi,
      Mock(WebhookEncryptionService))

    portfolio = new DbPortfolio.Builder().name("isaan-" + ranName()).whoCreated(dbSuperPerson)
      .organization(new QDbOrganization().findOne()).build()
    db.save(portfolio)
    def app = new DbApplication.Builder().whoCreated(dbSuperPerson).portfolio(portfolio).name("kwong-pastry-" + ranName()).build()
    db.save(app)
    appId = app.id
    db.currentTransaction().commitAndContinue()
    uniId = environmentSqlApi.create(new CreateEnvironment().name("uni").description("x"), appId, superPerson).id
    productionId = environmentSqlApi.create(new CreateEnvironment().name("production").description("x").production(true),
      appId, superPerson).id

    def dbLing = new DbPerson.Builder().email(ranName() + "-ling@featurehub.io").name("Ling").build()
    db.save(dbLing)
    ling = convertUtils.toPerson(dbLing)
    lingsGroup = groupSqlApi.createGroup(portfolio.id, new CreateGroup().name("chago-" + ranName()), superPerson)
    groupSqlApi.addPersonsToGroup(lingsGroup.id, [ling.id.id], superuser, Opts.empty())
    // as the database specs do: the tests run outside the test's transaction, as creating a feature saves its values
    // in a transaction of their own, which has to see the feature
    db.currentTransaction().commit()

    authManager.from(security) >> ling
    environments.getEnvironment(_, _, security) >> { args -> environmentSqlApi.get(args[0], Opts.empty(), superPerson) }
    tools = new FeatureHubMcpTools(Mock(PortfolioServiceDelegate), Mock(ApplicationServiceDelegate), environments,
      new FeatureResource(authManager, appApi, new ApplicationUtils(authManager, appApi), featureSqlApi),
      new EnvironmentFeatureResource(environmentSqlApi, authManager, featureSqlApi), Mock(FeatureHistoryServiceDelegate))
  }

  void lingMay(List<RoleType> inUni, List<ApplicationRoleType> inApplication = []) {
    def group = groupSqlApi.getGroup(lingsGroup.id, Opts.empty(), superPerson)
    groupSqlApi.updateGroup(lingsGroup.id, new UpdateGroup().version(group.version)
      .applicationRoles(inApplication ? [new ApplicationGroupRole().applicationId(appId).roles(inApplication)] : [])
      .environmentRoles(inUni ? [new EnvironmentGroupRole().environmentId(uniId).roles(inUni)] : []),
      null, true, true, superuser, Opts.empty())
  }

  String newBoolean() {
    def key = "ALWAYS_WONDER_" + ranName()
    appApi.createApplicationFeature(appId, new CreateFeature().key(key).name(key).valueType(FeatureValueType.BOOLEAN),
      superPerson, Opts.empty())
    return key
  }

  DbFeatureValue valueIn(UUID environmentId, String key) {
    return db.find(DbFeatureValue).where().eq('environment.id', environmentId).eq('feature.key', key).findOne()
  }

  McpToolResult call(String tool, Map args, String scope) {
    JsonNode node = CacheJsonMapper.mapper.valueToTree(args)
    def context = McpTestSupport.context(scope, McpProductionWrites.ALLOW, security)
    try {
      return tools.registry.find(tool).call(context, node)
    } catch (Exception e) {
      return McpToolErrors.INSTANCE.from(e, tool)
    }
  }

  def "get_feature shows a value only in the environments the person has a role in"() {
    given: "ling may only read in uni"
      lingMay([RoleType.READ])
      def key = newBoolean()
    when:
      def result = call('get_feature', [applicationId: appId.toString(), key: key], McpScopes.READ)
      def byName = result.structured.environments.collectEntries { [(it.environment.name): it] }
    then: "production is listed, as in the admin app, but without its value or any role"
      result.outcome == McpOutcome.OK
      byName.uni.value.value == false
      byName.uni.yourRoles == ['READ']
      byName.production.value == null
      byName.production.yourRoles == []
  }

  def "set_feature_value is refused without CHANGE_VALUE, to someone with #roles, and the value is unchanged"() {
    given: "ling has no CHANGE_VALUE in uni, and the new boolean has been unlocked there"
      lingMay(roles)
      def key = newBoolean()
      def everything = new PersonFeaturePermission.Builder().person(superPerson).roles(RoleType.values() as Set)
        .appRoles(ApplicationRoleType.values() as Set).build()
      def before = featureSqlApi.updateFeatureValueForEnvironment(uniId, key,
        featureSqlApi.getFeatureValueForEnvironment(uniId, key, Opts.empty()).locked(false), everything)
    when:
      def result = call('set_feature_value', [environmentId: uniId.toString(), key: key, version: before.version, value: true],
        McpScopes.FULL)
    then:
      result.outcome == McpOutcome.DENIED
      valueIn(uniId, key).defaultValue == 'false'
    where: "READ is refused for having no role that writes, and LOCK for not being allowed to change the value"
      roles << [[RoleType.READ], [RoleType.READ, RoleType.LOCK]]
  }

  def "someone who may create features creates one with its starting value in every environment, production included"() {
    given: "ling may create features, and has no role in production"
      lingMay([RoleType.READ], [ApplicationRoleType.FEATURE_CREATE])
      def key = "KEEP_SILENT_" + ranName()
    when:
      def result = call('create_feature', [applicationId: appId.toString(), key: key, name: 'Keep silent', type: 'BOOLEAN'],
        McpScopes.FULL)
    then:
      result.outcome == McpOutcome.OK
      def inProduction = valueIn(productionId, key)
      inProduction != null
      inProduction.defaultValue == 'false'
      inProduction.locked
      valueIn(uniId, key) != null
  }
}
