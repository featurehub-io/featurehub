package io.featurehub.mr.auth

import io.featurehub.lifecycle.JaxRsContainerRequestMap
import jakarta.ws.rs.container.ContainerRequestContext
import spock.lang.Specification

class BaggageSourceAuthSpec extends Specification {
  def "a caller can't send the user or token baggage the server sets, even when an operator lists them as valid"() {
    given: "x-fh-pat and x-fh-uid listed as valid baggage, as an operator might"
      def map = new JaxRsContainerRequestMap(['x-fh-reqid', 'x-fh-uid', 'x-fh-pat', 'cucumberscenarioid'],
        [new BaggageSourceAuth()])
      ContainerRequestContext request = Stub() {
        getSecurityContext() >> null
        getHeaderString('baggage') >> 'x-fh-pat=ormkorn-token,x-fh-uid=lingling,x-fh-reqid=kwong,cucumberScenarioId=chago'
      }
    expect: "an unauthenticated request keeps only the keys the server doesn't own"
      map.get(request, 'baggage') == 'x-fh-reqid=kwong,cucumberScenarioId=chago'
  }

  def "the SCIM token baggage the server sets can't be sent by a caller either"() {
    given:
      def map = new JaxRsContainerRequestMap(['x-fh-reqid', 'x-fh-scim'], [new BaggageSourceAuth()])
      ContainerRequestContext request = Stub() {
        getSecurityContext() >> null
        getHeaderString('baggage') >> 'x-fh-scim=always-wonder,x-fh-reqid=kwong'
      }
    expect:
      map.get(request, 'baggage') == 'x-fh-reqid=kwong'
  }

  def "a request by an identity provider's SCIM token, which acts for no person, has no user baggage"() {
    given:
      def holder = new AuthHolder(new SessionToken.Builder().build())
      ContainerRequestContext request = Stub() {
        getSecurityContext() >> holder
      }
    expect:
      new BaggageSourceAuth().sourceBaggage(request) == []
  }
}
