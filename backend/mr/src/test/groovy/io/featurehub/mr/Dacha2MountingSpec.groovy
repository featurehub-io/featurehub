package io.featurehub.mr

import io.featurehub.mr.dacha2.MRDacha2ApiFeature
import jakarta.ws.rs.core.FeatureContext
import spock.lang.Specification

/**
 * MR's Dacha2 API hands out whole environments and service accounts (including server-side keys) to anyone with an
 * environment id. Standalone MR mounts it itself (only with keys on the main port); the shared feature never does, so
 * party-server, whose Dacha2 is in-process, never serves it.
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

  def "the shared MR feature never mounts MR's Dacha2 API, with or without keys"() {
    given: "party-server and party-server-ish use this feature too, and must not serve the API on any port"
      if (keys != null) System.setProperty("mr.dacha2.api-keys", keys)
    when:
      new ManagementRepositoryFeature().configure(context())
    then:
      !registered.contains(MRDacha2ApiFeature)
    cleanup:
      System.clearProperty("mr.dacha2.api-keys")
    where:
      keys << [null, "", " ", "sirilak-key"]
  }
}
