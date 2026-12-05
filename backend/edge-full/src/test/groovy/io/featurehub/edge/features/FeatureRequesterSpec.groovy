package io.featurehub.edge.features

import io.featurehub.dacha.api.DachaApiKeyService
import io.featurehub.dacha.api.DachaClientServiceRegistry
import io.featurehub.edge.FeatureTransformer
import io.featurehub.edge.KeyParts
import io.featurehub.edge.strategies.ClientContext
import io.featurehub.sse.model.FeatureEnvironmentCollection
import org.jetbrains.annotations.NotNull
import spock.lang.Specification

import java.util.concurrent.CompletableFuture

class FeatureRequesterSpec extends Specification {
  int inflightRequestCounter = 0
  FeatureRequester inflightRequest

  def setup() {
    inflightRequestCounter = 0
    inflightRequest = Mock(FeatureRequester)
  }

  def "when i pass no keys, i get no responses"() {
    given: "i have an orchestrator"
      def orch = new DachaRequestOrchestrator(Mock(FeatureTransformer), Mock(DachaClientServiceRegistry), Mock(EdgeConcurrentRequestPool))
    and: "i have no etags"
      def etags = new EtagStructureHolder([:], "", false)
    when: "i pass in no keys"
      def result = orch.request([], new ClientContext(false), etags)
    then:
      result.isEmpty()
  }

  def "when i pass 3 keys, i get 3 environments back"() {
    given: "I have 3 environments"
       def envs = [new FeatureEnvironmentCollection().id(UUID.randomUUID()), new FeatureEnvironmentCollection().id(UUID.randomUUID()), new FeatureEnvironmentCollection().id(UUID.randomUUID())]
    and: "a mock notifier"
      def notifier = Mock(FeatureRequestCompleteNotifier)
    and: "a mock dacha registry"
      def dacha = Mock(DachaClientServiceRegistry)
    and: "a mocked inflight request"
    and: "i have an overridden orchestrator"
      def orch = new DachaRequestOrchestrator(Mock(FeatureTransformer), dacha, Mock(EdgeConcurrentRequestPool)) {
        @Override
        protected FeatureRequester createInflightRequest(@NotNull KeyParts key) {
          dacha.getApiKeyService(key.cacheName)
          inflightRequestCounter ++
          return inflightRequest
        }

        @Override
        protected FeatureRequestCompleteNotifier getRequestCollector(@NotNull List<? extends FeatureRequester> getters,
                                                                     @NotNull ClientContext context,
                                                                     @NotNull CompletableFuture<List<FeatureRequestResponse>> future,
                                                                     @NotNull EtagStructureHolder etags) {
          future.complete(envs.collect({ it -> new FeatureRequestResponse(it, FeatureRequestSuccess.SUCCESS,
            new KeyParts("", it.getId(), "none"), "1234", [:], true)}))
          return notifier
        }
      }
    and: "I have a fake etags"
      def etags = new EtagStructureHolder([:], "", true)
    when:
      def result = orch.request([new KeyParts("default", UUID.randomUUID(), "x"),
                    new KeyParts("fred", UUID.randomUUID(), "x"),
                    new KeyParts("mary", UUID.randomUUID(), "x")], new ClientContext(false), etags)
    then:
      1 * dacha.getApiKeyService("default") >> Mock(DachaApiKeyService)
      1 * dacha.getApiKeyService("fred") >> Mock(DachaApiKeyService)
      1 * dacha.getApiKeyService("mary") >> Mock(DachaApiKeyService)
      3 == inflightRequestCounter
      3 * inflightRequest.add(notifier)
      result.collect({ it.environment }) == envs

  }

  def "if Dacha never answers, the caller gives up and is told Dacha is not ready rather than waiting forever"() {
    given: "a short maximum wait"
      System.setProperty("edge.dacha.max-wait-ms", "50")
    and: "an orchestrator whose requests never complete"
      def orch = new DachaRequestOrchestrator(Mock(FeatureTransformer), Mock(DachaClientServiceRegistry), Mock(EdgeConcurrentRequestPool)) {
        @Override
        protected FeatureRequester createInflightRequest(@NotNull KeyParts key) {
          return inflightRequest
        }
      }
    and: "two keys"
      def keys = [new KeyParts("default", UUID.randomUUID(), "chago"), new KeyParts("default", UUID.randomUUID(), "fiona")]
    when:
      def result = orch.request(keys, new ClientContext(false), new EtagStructureHolder([:], "", false))
    then: "there is one not-ready answer per key"
      result.collect { it.success } == [FeatureRequestSuccess.DACHA_NOT_READY, FeatureRequestSuccess.DACHA_NOT_READY]
      result.collect { it.key } == keys
      result.collect { it.environment.id } == keys.collect { it.environmentId }
    cleanup:
      System.clearProperty("edge.dacha.max-wait-ms")
  }

  def "a requester that timed out is forgotten so the next caller starts a fresh request"() {
    given: "a short maximum wait"
      System.setProperty("edge.dacha.max-wait-ms", "50")
    and: "an orchestrator whose requests never complete, counting the requesters it makes"
      def requesters = [Mock(FeatureRequester), Mock(FeatureRequester), Mock(FeatureRequester)]
      def made = []
      def orch = new DachaRequestOrchestrator(Mock(FeatureTransformer), Mock(DachaClientServiceRegistry), Mock(EdgeConcurrentRequestPool)) {
        @Override
        protected FeatureRequester createInflightRequest(@NotNull KeyParts key) {
          def requester = requesters[made.size()]
          made << requester
          return requester
        }
      }
      def keys = [new KeyParts("default", UUID.randomUUID(), "always-wonder")]
      def context = new ClientContext(false)
      def etags = new EtagStructureHolder([:], "", false)
    when: "two callers in turn both time out"
      orch.request(keys, context, etags)
      orch.request(keys, context, etags)
    then: "each got its own requester rather than the second waiting on the stuck one"
      made.size() == 2
    when: "the second requester is current again"
      def getMapField = DachaRequestOrchestrator.getDeclaredField("getMap")
      getMapField.accessible = true
      ((Map<KeyParts, FeatureRequester>) getMapField.get(orch)).put(keys[0], made[1])
    and: "the first, stuck requester finally completes"
      made[0].getKey() >> keys[0]
      orch.requestForKeyComplete(made[0])
    and: "a third caller arrives"
      orch.request(keys, context, etags)
    then: "the late completion did not remove the second requester"
      made.size() == 2
    cleanup:
      System.clearProperty("edge.dacha.max-wait-ms")
  }
}
