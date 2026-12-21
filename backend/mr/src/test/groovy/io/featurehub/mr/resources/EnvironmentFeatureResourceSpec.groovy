package io.featurehub.mr.resources

import io.featurehub.db.api.EnvironmentApi
import io.featurehub.db.api.EnvironmentRoles
import io.featurehub.db.api.FeatureApi
import io.featurehub.db.api.PersonFeaturePermission
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.ApplicationRoleType
import io.featurehub.mr.model.FeatureValue
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.model.RoleType
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification

class EnvironmentFeatureResourceSpec extends Specification {
  EnvironmentApi environmentApi = Mock()
  AuthManagerService authManager = Mock()
  FeatureApi featureApi = Mock()
  SecurityContext sc = Mock()
  Person person = new Person().id(new PersonId().id(UUID.randomUUID())).name('lingling kwong')
  UUID envId = UUID.randomUUID()
  EnvironmentFeatureResource resource = new EnvironmentFeatureResource(environmentApi, authManager, featureApi)

  def setup() {
    authManager.from(sc) >> person
  }

  void roles(Set<RoleType> env, Set<ApplicationRoleType> app) {
    environmentApi.personRoles(person, envId) >> new EnvironmentRoles.Builder().environmentRoles(env).applicationRoles(app).build()
  }

  def "a bulk update passes on the person's environment and application roles"() {
    given:
      roles([RoleType.READ, RoleType.LOCK] as Set, [ApplicationRoleType.FEATURE_CREATE] as Set)
      def values = [new FeatureValue().key('kwong_pastry')]
    when:
      def result = resource.updateAllFeaturesForEnvironment(envId, values, sc)
    then:
      1 * featureApi.updateAllFeatureValuesForEnvironment(envId, values, { PersonFeaturePermission p ->
        p.person == person && p.hasLockRole() && p.hasCreateFeatureRole() && !p.hasChangeValueRole()
      }, _) >> values
      result == values
  }

  def "a bulk update refused with #refusal.class.simpleName answers #status"() {
    given:
      roles([] as Set, [] as Set)
      featureApi.updateAllFeatureValuesForEnvironment(*_) >> { throw refusal }
    when:
      resource.updateAllFeaturesForEnvironment(envId, [new FeatureValue().key('kwong_pastry')], sc)
    then:
      def e = thrown(WebApplicationException)
      e.response.status == status
    where:
      refusal                            | status
      new FeatureApi.NoAppropriateRole() | 403
      new FeatureApi.LockedException()   | 409
  }

  def "a bulk update is refused if any value has the same strategy twice, as a single update is"() {
    given:
      roles([RoleType.CHANGE_VALUE] as Set, [] as Set)
      def fine = new FeatureValue().key('kwong_pastry')
      def duplicated = new FeatureValue().key('tofu')
      featureApi.duplicateRolloutStrategyInstances(_) >> { FeatureValue fv -> fv.is(duplicated) }
    when:
      resource.updateAllFeaturesForEnvironment(envId, [fine, duplicated], sc)
    then:
      def e = thrown(WebApplicationException)
      e.response.status == 412
      0 * featureApi.updateAllFeatureValuesForEnvironment(*_)
  }
}
