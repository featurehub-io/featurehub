package io.featurehub.web.security.saml

import spock.lang.Specification

import java.time.Instant

class InMemorySamlRequestStoreSpec extends Specification {
  InMemorySamlRequestStore store = new InMemorySamlRequestStore()
  Instant now = Instant.now()

  def "a request is answered once, for its own IdP, before it expires"() {
    given:
      store.recordRequest("ling", "sample", now.plusSeconds(60))
      store.recordRequest("orm", "sample", now.plusSeconds(60))
    expect:
      !store.answerRequest("ling", "other", now)
      store.answerRequest("ling", "sample", now)
      !store.answerRequest("ling", "sample", now)
      !store.answerRequest("orm", "sample", now.plusSeconds(61))
      !store.answerRequest("never-sent", "sample", now)
  }

  def "an assertion is accepted once"() {
    expect:
      store.recordAssertion("sample:kwong", now.plusSeconds(60), now)
      !store.recordAssertion("sample:kwong", now.plusSeconds(60), now)
      store.recordAssertion("other:kwong", now.plusSeconds(60), now)
  }
}
