package io.featurehub.mr.mcp

import com.fasterxml.jackson.databind.JsonNode
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.EnvironmentRoles
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.McpProductionWrites
import io.featurehub.db.api.McpScopes
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.jersey.config.CacheJsonMapper
import io.featurehub.mr.api.ApplicationServiceDelegate
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.api.FeatureHistoryServiceDelegate
import io.featurehub.mr.api.FeatureServiceDelegate
import io.featurehub.mr.api.PortfolioServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Feature
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.resources.EnvironmentFeatureResource
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

/**
 * The tools rely on the admin API's own resources for who may do what. These go through the real resource for a
 * feature's values, with the person's roles in the environment, so a resource that stopped checking would show here.
 */
class McpToolsRolesSpec extends Specification {
  EnvironmentApi environmentApi = Mock()
  AuthManagerService authManager = Mock()
  FeatureApi featureApi = Mock()
  EnvironmentServiceDelegate environments = Mock()
  FeatureServiceDelegate features = Mock()
  SecurityContext security = Mock()
  Person person = new Person().id(new PersonId().id(UUID.randomUUID())).name('orm kornaphat')
  UUID appId = UUID.randomUUID()
  UUID envId = UUID.randomUUID()
  FeatureHubMcpTools tools

  def setup() {
    tools = new FeatureHubMcpTools(Mock(PortfolioServiceDelegate), Mock(ApplicationServiceDelegate), environments, features,
      new EnvironmentFeatureResource(environmentApi, authManager, featureApi), Mock(FeatureHistoryServiceDelegate))
    authManager.from(security) >> person
    environments.getEnvironment(envId, _, security) >> new Environment().id(envId).applicationId(appId).name('uni')
    features.getFeatureByKey(appId, 'KEEP_SILENT', _, security) >>
      new Feature().id(UUID.randomUUID()).key('KEEP_SILENT').name('Keep silent').valueType(FeatureValueType.BOOLEAN).version(1)
  }

  void rolesInEnvironment(Set<RoleType> roles) {
    environmentApi.personRoles(person, envId) >> new EnvironmentRoles.Builder().environmentRoles(roles).applicationRoles([] as Set).build()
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

  def "someone with no role in the environment can't read a value there"() {
    given:
      rolesInEnvironment([] as Set)
    when:
      def result = call('get_feature_value', [environmentId: envId.toString(), key: 'KEEP_SILENT'], McpScopes.READ)
    then:
      0 * featureApi.getFeatureValueForEnvironment(*_)
      result.outcome == McpOutcome.DENIED
  }

  def "someone who may only read in the environment can't change a value there"() {
    given:
      rolesInEnvironment([RoleType.READ] as Set)
      featureApi.getFeatureValueForEnvironment(envId, 'KEEP_SILENT', _) >>
        new FeatureValue().key('KEEP_SILENT').environmentId(envId).valueBoolean(false).locked(false).version(3)
    when:
      def result = call('set_feature_value', [environmentId: envId.toString(), key: 'KEEP_SILENT', version: 3, value: true],
        McpScopes.FULL)
    then: "the save is asked for with only the read role, which the database layer refuses"
      1 * featureApi.updateFeatureValueForEnvironment(envId, 'KEEP_SILENT', _, { PersonFeaturePermission p ->
        p.person == person && !p.hasChangeValueRole()
      }) >> { throw new FeatureApi.NoAppropriateRole() }
      result.outcome == McpOutcome.DENIED
  }
}
