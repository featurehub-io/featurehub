package io.featurehub.mr.resources

import io.featurehub.db.api.ApplicationApi
import io.featurehub.db.api.EnvironmentApi
import io.featurehub.mr.api.EnvironmentServiceDelegate
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.model.Environment
import io.featurehub.mr.model.Person
import io.featurehub.mr.model.PersonId
import io.featurehub.mr.utils.ApplicationUtils
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.ForbiddenException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Shared
import spock.lang.Specification

/**
 * The (deprecated) environment update changes the environment in the path, so that is the one the caller must be
 * allowed to change. A body naming another environment must not authorise the change.
 */
class EnvironmentResourceUpdateSpec extends Specification {
  AuthManagerService authManager
  EnvironmentApi environmentApi
  EnvironmentResource resource
  SecurityContext ctx
  Person orm = new Person().id(new PersonId().id(UUID.randomUUID())).name("orm kornaphat")
  @Shared UUID ownEnv = UUID.randomUUID()     // in a portfolio orm administers
  @Shared UUID otherEnv = UUID.randomUUID()   // in one orm doesn't

  def setup() {
    authManager = Mock()
    environmentApi = Mock()
    ctx = Mock()
    authManager.from(ctx) >> orm
    authManager.isOrgAdmin(orm) >> false
    authManager.isPortfolioAdminOfEnvironment(ownEnv, orm) >> true
    authManager.isPortfolioAdminOfEnvironment(otherEnv, orm) >> false
    def applicationApi = Mock(ApplicationApi)
    resource = new EnvironmentResource(authManager, environmentApi, applicationApi, new ApplicationUtils(authManager, applicationApi))
  }

  def "a body naming an environment they administer does not let them change another one"() {
    when:
      resource.updateEnvironment(otherEnv, new Environment().id(ownEnv).name("isaan").version(1),
        new EnvironmentServiceDelegate.UpdateEnvironmentHolder(), ctx)
    then:
      thrown(BadRequestException)
      0 * environmentApi.update(*_)
  }

  def "they cannot change an environment they don't administer"() {
    when:
      resource.updateEnvironment(otherEnv, new Environment().id(body).name("isaan").version(1),
        new EnvironmentServiceDelegate.UpdateEnvironmentHolder(), ctx)
    then:
      thrown(ForbiddenException)
      0 * environmentApi.update(*_)
    where:
      body << [otherEnv, null]
  }

  def "they can change an environment they administer"() {
    given:
      def env = new Environment().id(body).name("isaan").version(1)
    when:
      def result = resource.updateEnvironment(ownEnv, env, new EnvironmentServiceDelegate.UpdateEnvironmentHolder(), ctx)
    then:
      1 * environmentApi.update(ownEnv, env, _, orm) >> env
      result == env
    where:
      body << [ownEnv, null]
  }
}
