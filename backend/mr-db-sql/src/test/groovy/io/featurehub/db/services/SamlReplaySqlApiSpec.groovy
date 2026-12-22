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
      api.recordRequest(oldRequest, 'sample', now.minus(Duration.ofMinutes(6)))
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

  def "a request just expired by this server's clock is kept a while, but still can't be answered once expired"() {
    given:
      def justExpired = id('just-expired-request')
      def keptButExpired = id('kept-but-expired-request')
      api.recordRequest(justExpired, 'sample', now.minusSeconds(60))
      api.recordRequest(keptButExpired, 'sample', now.minusSeconds(60))
    when:
      api.recordAssertion(id('juad'), now.plusSeconds(60), now)
    then: "a server whose clock is behind can still answer it"
      requestExists(justExpired)
      api.answerRequest(justExpired, 'sample', now.minusSeconds(90))
    and: "one whose clock is past its expiry can't, though the request is still kept"
      requestExists(keptButExpired)
      !api.answerRequest(keptButExpired, 'sample', now)
  }

  def "a provider's name longer than the column still records and answers its requests"() {
    given:
      def name = 'lingling-kwong-' + ('a' * 200)
      def request = id('long-name')
    when:
      api.recordRequest(request, name, now.plusSeconds(60))
    then:
      !api.answerRequest(request, name.substring(0, 100), now)
      api.answerRequest(request, name, now)
  }

  def "an assertion id longer than the column is still recorded once, and a replay refused"() {
    given:
      def assertion = id('omu-and-co:' + ('x' * 500))
    expect:
      api.recordAssertion(assertion, now.plusSeconds(60), now)
      !api.recordAssertion(assertion, now.plusSeconds(60), now)
      SamlReplaySqlApi.keyOf('short', 100) == 'short'
  }
}
