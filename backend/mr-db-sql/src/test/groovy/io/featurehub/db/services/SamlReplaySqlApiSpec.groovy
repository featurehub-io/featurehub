package io.featurehub.db.services

import groovy.transform.CompileStatic
import io.ebean.DB
import io.featurehub.db.model.query.QDbSamlAssertion
import io.featurehub.db.model.query.QDbSamlRequest
import spock.lang.Specification

import java.time.Duration
import java.time.Instant

class SamlReplaySqlApiSpec extends Specification {
  SamlReplaySqlApi api = new SamlReplaySqlApi()
  Instant now = Instant.now()

  String id(String name) {
    return "FEATUREHUB-$name-${UUID.randomUUID()}".toString()
  }

  @CompileStatic
  static boolean requestExists(String id) {
    return new QDbSamlRequest().requestId.eq(id).exists()
  }

  @CompileStatic
  static boolean assertionExists(String id) {
    return new QDbSamlAssertion().assertionId.eq(id).exists()
  }

  def "a request is answered once, for its own IdP, before it expires"() {
    given:
      def ling = id('ling')
      def orm = id('orm')
      api.recordRequest(ling, 'sample', now.plusSeconds(60))
      api.recordRequest(orm, 'sample', now.plusSeconds(60))
    expect:
      !api.answerRequest(ling, 'other-idp', now)
      api.answerRequest(ling, 'sample', now)
      !api.answerRequest(ling, 'sample', now)
      !api.answerRequest(orm, 'sample', now.plusSeconds(61))
      !api.answerRequest(id('never-sent'), 'sample', now)
  }

  def "an assertion is accepted once, and the second attempt doesn't spoil anything else"() {
    given:
      def kwong = id('kwong')
    expect:
      api.recordAssertion(kwong, now.plusSeconds(60), now)
      !api.recordAssertion(kwong, now.plusSeconds(60), now)
      api.recordAssertion(id('kornaphat'), now.plusSeconds(60), now)
  }

  def "expired requests and assertions are removed as new ones are recorded"() {
    given:
      def oldRequest = id('old-request')
      def oldAssertion = id('old-assertion')
      api.recordRequest(oldRequest, 'sample', now.minusSeconds(60))
      api.recordAssertion(oldAssertion, now.minus(Duration.ofMinutes(6)), now.minus(Duration.ofMinutes(7)))
    when:
      api.recordAssertion(id('new'), now.plusSeconds(60), now)
    then:
      !requestExists(oldRequest)
      !assertionExists(oldAssertion)
  }

  def "an assertion just expired by this server's clock is kept a while, for a server whose clock is behind"() {
    given:
      def justExpired = id('just-expired')
      api.recordAssertion(justExpired, now.minusSeconds(60), now.minusSeconds(120))
    when:
      api.recordAssertion(id('next'), now.plusSeconds(60), now)
    then:
      assertionExists(justExpired)
      !api.recordAssertion(justExpired, now.plusSeconds(60), now)
  }

  def "removing expired rows failing doesn't stop an assertion being recorded"() {
    given:
      def chago = id('chago')
    when: "the requests can't be cleaned up"
      DB.sqlUpdate('ALTER TABLE fh_saml_request RENAME TO fh_saml_request_away').execute()
      def recorded = api.recordAssertion(chago, now.plusSeconds(60), now)
    then:
      recorded
      assertionExists(chago)
    cleanup:
      DB.sqlUpdate('ALTER TABLE fh_saml_request_away RENAME TO fh_saml_request').execute()
  }
}
