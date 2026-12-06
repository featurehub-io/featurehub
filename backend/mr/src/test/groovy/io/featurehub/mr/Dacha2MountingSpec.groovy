package io.featurehub.mr

import io.featurehub.mr.dacha2.MRDacha2ApiFeature
import jakarta.ws.rs.core.FeatureContext
import spock.lang.Specification

/**
 * The dacha2 API hands out whole environments and service accounts (including server-side keys) to anyone with an
 * environment id, so MR's main port must only offer it when keys protect it.
 */
class Dacha2MountingSpec extends Specification {
  List<Object> registered

  def setup() {
    registered = []
  }

  private FeatureContext context() {
    def context = Mock(FeatureContext)
    context.register(_ as Class) >> { args -> registered << args[0]; context }
    context.register(_ as Object) >> { args -> registered << args[0]; context }
    return context
  }

  def "without dacha2 api keys the main port does not mount the dacha2 API"() {
    when:
      new ManagementRepositoryFeature().configure(context())
    then:
      !registered.contains(MRDacha2ApiFeature)
  }

  def "with dacha2 api keys the main port mounts the dacha2 API (which then requires a key)"() {
    given:
      System.setProperty("mr.dacha2.api-keys", "sirilak-key")
    when:
      new ManagementRepositoryFeature().configure(context())
    then:
      registered.count { it == MRDacha2ApiFeature } == 1
    cleanup:
      System.clearProperty("mr.dacha2.api-keys")
  }

  def "a blank dacha2 api keys setting does not mount the dacha2 API on the main port"() {
    given:
      System.setProperty("mr.dacha2.api-keys", " ")
    when:
      new ManagementRepositoryFeature().configure(context())
    then:
      !registered.contains(MRDacha2ApiFeature)
    cleanup:
      System.clearProperty("mr.dacha2.api-keys")
  }
}
