package io.featurehub.mr.auth

import io.featurehub.mr.model.CreatedPersonalAccessToken
import io.featurehub.mr.model.CreatedScimToken
import io.featurehub.mr.model.ScimToken
import jakarta.ws.rs.container.ContainerRequestContext
import jakarta.ws.rs.container.ContainerResponseContext
import jakarta.ws.rs.core.MultivaluedHashMap
import spock.lang.Specification

class TokenValueNoStoreFilterSpec extends Specification {
  def "a response with a token's value is never stored: #entity.class.simpleName"() {
    given:
      def headers = new MultivaluedHashMap<String, Object>()
      def response = Stub(ContainerResponseContext) {
        getEntity() >> entity
        getHeaders() >> headers
      }
    when:
      new TokenValueNoStoreFilter().filter(Stub(ContainerRequestContext), response)
    then:
      headers.getFirst('Cache-Control') == expected
    where:
      entity                                                       || expected
      new CreatedPersonalAccessToken().token('fhp_kwong')          || 'no-store'
      new CreatedScimToken().token('fhs_orm')                      || 'no-store'
      new ScimToken().name('isaan')                                || null
  }
}
