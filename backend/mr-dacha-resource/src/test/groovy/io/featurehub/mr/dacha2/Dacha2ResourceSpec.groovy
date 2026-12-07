package io.featurehub.mr.dacha2

import io.featurehub.dacha.model.CacheServiceAccount
import io.featurehub.dacha.model.PublishEnvironment
import io.featurehub.mr.dacha2.rest.Dacha2Resource
import io.featurehub.mr.events.dacha2.CacheApi
import jakarta.ws.rs.ForbiddenException
import spock.lang.Specification

class Dacha2ResourceSpec extends Specification {
  CacheApi cacheApi
  UUID envId

  def setup() {
    cacheApi = Mock()
    envId = UUID.randomUUID()
    cacheApi.getEnvironment(envId) >> new PublishEnvironment()
    cacheApi.getServiceAccount("lingling-client-key") >> new CacheServiceAccount()
  }

  def "with keys configured, leaving the key out is refused rather than skipping the check"() {
    given:
      def resource = new Dacha2Resource(cacheApi, ["orm-key", "kwong-key"])
    when:
      resource.getEnvironment(envId, null)
    then:
      thrown(ForbiddenException)
    when:
      resource.getServiceAccount("lingling-client-key", null)
    then:
      thrown(ForbiddenException)
  }

  def "with keys configured, a wrong key is refused"() {
    given:
      def resource = new Dacha2Resource(cacheApi, ["orm-key", "kwong-key"])
    when:
      resource.getEnvironment(envId, key)
    then:
      thrown(ForbiddenException)
    where:
      key << ["", "orm-ke", "orm-key2", "ORM-KEY"]
  }

  def "with keys configured, any one of the keys is accepted"() {
    given:
      def resource = new Dacha2Resource(cacheApi, ["orm-key", "kwong-key"])
    expect:
      resource.getEnvironment(envId, key).env != null
      resource.getServiceAccount("lingling-client-key", key).serviceAccount != null
    where:
      key << ["orm-key", "kwong-key"]
  }

  def "without keys (only ever mounted on the internal port) no key is needed"() {
    given:
      def resource = new Dacha2Resource(cacheApi, [])
    expect:
      resource.getEnvironment(envId, null).env != null
      resource.getServiceAccount("lingling-client-key", "anything").serviceAccount != null
  }

  def "blank keys given to the resource directly don't count, and keys are trimmed"() {
    given:
      def resource = new Dacha2Resource(cacheApi, ["", "  ", " orm-key "])
    when: "an empty key is supplied"
      resource.getEnvironment(envId, "")
    then:
      thrown(ForbiddenException)
    expect: "the padded key matches once trimmed"
      resource.getEnvironment(envId, "orm-key").env != null
  }

  def "only blank keys given to the resource directly leave it unprotected, like no keys"() {
    given:
      def resource = new Dacha2Resource(cacheApi, ["", " "])
    expect:
      resource.getEnvironment(envId, null).env != null
  }

  def "blank api key settings do not count as keys, so the API is not moved to the public port unprotected"() {
    given:
      System.setProperty("mr.dacha2.api-keys", value)
    expect:
      MRDacha2ApiFeature.configuredApiKeys() == expected
      MRDacha2ApiFeature.dacha2ApiKeysExist() == !expected.isEmpty()
    cleanup:
      System.clearProperty("mr.dacha2.api-keys")
    where:
      value                  | expected
      ""                     | []
      " , ,"                 | []
      "orm-key"              | ["orm-key"]
      " orm-key , kwong-key" | ["orm-key", "kwong-key"]
  }

  def "with no api key setting at all there are no keys"() {
    expect:
      MRDacha2ApiFeature.configuredApiKeys() == []
      !MRDacha2ApiFeature.dacha2ApiKeysExist()
  }
}
