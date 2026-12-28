package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.EnvironmentRoles
import io.featurehub.db.api.FeatureGroupApi
import io.featurehub.db.api.RolloutStrategyValidator
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.FeatureGroup
import io.featurehub.mr.model.FeatureGroupCreate
import io.featurehub.mr.model.FeatureGroupUpdate
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.RoleType
import io.featurehub.mr.utils.ApplicationUtils
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class FeatureGroupRefusalSpec extends Specification {
  AuthManagerService authManager = Mock()
  EnvironmentApi environmentApi = Mock()
  FeatureGroupApi featureGroupApi = Mock()
  SecurityContext ctx = Mock()
  UUID appId = UUID.randomUUID()
  UUID envId = UUID.randomUUID()
  Person ling = new Person()
  ApplicationApi applicationApi = Mock()
  FeatureGroupResource resource = new FeatureGroupResource(authManager, new ApplicationUtils(authManager, applicationApi),
    applicationApi, environmentApi, featureGroupApi)

  def setup() {
    authManager.from(ctx) >> ling
    environmentApi.personRoles(ling, envId) >>
      new EnvironmentRoles.Builder().environmentRoles([RoleType.CHANGE_VALUE] as Set).applicationRoles([] as Set).build()
  }

  def "a feature group can #outcome by someone with only #role"() {
    given:
      def groupId = UUID.randomUUID()
      def environment = UUID.randomUUID()
      environmentApi.personRoles(ling, environment) >>
        new EnvironmentRoles.Builder().environmentRoles([RoleType.READ, role] as Set).applicationRoles([] as Set).build()
      featureGroupApi.getGroup(appId, groupId) >> new FeatureGroup().id(groupId).environmentId(environment)
      featureGroupApi.deleteGroup(appId, ling, groupId) >> true
    when:
      def refused = false
      try {
        resource.deleteFeatureGroup(appId, groupId, ctx)
      } catch (ForbiddenException ignored) {
        refused = true
      }
    then:
      refused == (outcome == 'not be changed')
    where:
      role                  || outcome
      RoleType.CHANGE_VALUE || 'be changed'
      RoleType.SET_VALUE    || 'be changed'
      RoleType.RETIRE       || 'not be changed'
  }

  def "a feature group refused for an unsafe regular expression is a 422 that names the rule, when created"() {
    when:
      resource.createFeatureGroup(appId, new FeatureGroupCreate().name('isaan').environmentId(envId), ctx)
    then:
      1 * featureGroupApi.createGroup(appId, ling, _) >> { throw new RolloutStrategyValidator.UnsafeRegexException(['kwong']) }
      def e = thrown(WebApplicationException)
      e.response.status == 422
      e.response.entity.toString().contains('kwong')
  }

  def "and when updated"() {
    given:
      def groupId = UUID.randomUUID()
      featureGroupApi.getGroup(appId, groupId) >> new FeatureGroup().id(groupId).environmentId(envId)
    when:
      resource.updateFeatureGroup(appId, new FeatureGroupUpdate().id(groupId).version(1), ctx)
    then:
      1 * featureGroupApi.updateGroup(appId, ling, _) >> { throw new RolloutStrategyValidator.UnsafeRegexException(['kwong']) }
      def e = thrown(WebApplicationException)
      e.response.status == 422
  }

  def "changing the value of a locked feature in a group is a 409 that names the feature"() {
    given:
      def groupId = UUID.randomUUID()
      featureGroupApi.getGroup(appId, groupId) >> new FeatureGroup().id(groupId).environmentId(envId)
    when:
      resource.updateFeatureGroup(appId, new FeatureGroupUpdate().id(groupId).version(1), ctx)
    then:
      1 * featureGroupApi.updateGroup(appId, ling, _) >> { throw new FeatureGroupApi.LockedFeatures(['chago', 'tofu']) }
      def e = thrown(WebApplicationException)
      e.response.status == 409
      e.response.entity == 'Locked: chago, tofu'
  }
}
