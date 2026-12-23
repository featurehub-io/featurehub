package io.featurehub.mr.resources

import io.featurehub.db.api.PersonApi
import io.featurehub.db.api.PersonalAccessTokenApi
import io.featurehub.mr.auth.AuthHolder
import io.featurehub.mr.auth.AuthManagerService
import io.featurehub.mr.auth.SessionToken
import io.featurehub.mr.model.CreatePersonalAccessToken
import io.featurehub.mr.model.Person
import jakarta.ws.rs.WebApplicationException
import jakarta.ws.rs.core.SecurityContext
import spock.lang.Specification
import spock.lang.Unroll

class PersonalAccessTokenResourceSpec extends Specification {
  AuthManagerService authManager
  PersonalAccessTokenApi tokenApi
  PersonalAccessTokenResource resource
  SecurityContext sc
  UUID me = UUID.randomUUID()

  def setup() {
    authManager = Mock()
    tokenApi = Mock()
    sc = Mock()
    sc.getUserPrincipal() >> new AuthHolder(new SessionToken.Builder().person(new Person()).sessionToken('kwong-session').build())
    authManager.who(sc) >> me
    resource = new PersonalAccessTokenResource(authManager, tokenApi, Mock(PersonApi))
  }

  def "a create request with scopes set to null is refused with 400, not a server error"() {
    given:
      def request = new CreatePersonalAccessToken().name('kornaphat ci')
      request.scopes = null
    when:
      resource.createOwnAccessToken(request, sc)
    then:
      def e = thrown(WebApplicationException)
      e.response.status == 400
      e.response.entity.toString().contains('scopes')
      0 * tokenApi.create(*_)
  }

  @Unroll
  def "availability says whether tokens are on (#enabled) and whether the caller is in a group (#inAnyGroup)"() {
    when:
      def availability = resource.getAccessTokenAvailability(sc)
    then:
      1 * tokenApi.isEnabledHere() >> enabled
      1 * tokenApi.isInAnyGroup(me) >> inAnyGroup
      availability.enabled == enabled
      availability.inAnyGroup == inAnyGroup
    where:
      enabled | inAnyGroup
      true    | true
      false   | true
      true    | false
  }
}
