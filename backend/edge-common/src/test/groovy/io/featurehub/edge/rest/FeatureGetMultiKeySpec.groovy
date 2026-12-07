package io.featurehub.edge.rest

import io.featurehub.dacha.api.DachaClientServiceRegistry
import io.featurehub.dacha.model.DachaKeyDetailsResponse
import io.featurehub.edge.FeatureTransformer
import io.featurehub.edge.KeyParts
import io.featurehub.edge.features.DachaFeatureRequestSubmitter
import io.featurehub.edge.features.DachaRequestOrchestrator
import io.featurehub.edge.features.EdgeConcurrentRequestPool
import io.featurehub.edge.features.FeatureRequestCompleteNotifier
import io.featurehub.edge.features.FeatureRequestResponse
import io.featurehub.edge.features.FeatureRequestSuccess
import io.featurehub.edge.features.FeatureRequester
import io.featurehub.sse.model.FeatureEnvironmentCollection
import io.featurehub.sse.model.FeatureState
import jakarta.ws.rs.container.AsyncResponse
import jakarta.ws.rs.core.Response
import org.glassfish.hk2.api.IterableProvider
import org.jetbrains.annotations.NotNull
import spock.lang.Specification
import spock.lang.Timeout

/**
 * An SDK may poll several API keys in one GET. Once it holds the etag for all of them, an unchanged poll must be a 304:
 * a 200 is a full set to an SDK, and an unchanged environment carries no features, so a 200 would remove them all.
 */
@Timeout(30)
class FeatureGetMultiKeySpec extends Specification {
  UUID lingEnv = UUID.randomUUID()
  UUID ormEnv = UUID.randomUUID()
  // client evaluated keys, so the etag is Dacha's own
  String lingKey = "${lingEnv}/ling*kwong".toString()
  String ormKey = "${ormEnv}/orm*kornaphat".toString()
  Map<UUID, String> dachaEtags
  FeatureGetProcessor processor
  AnswersInReverse dacha

  /** stands in for Dacha: every key's request is answered once all have been asked, in reverse order */
  class AnswersInReverse {
    List<Closure> pending = []
    int expected

    FeatureRequester requester(KeyParts key) {
      def outer = this
      return new FeatureRequester() {
        DachaKeyDetailsResponse getDetails() { new DachaKeyDetailsResponse().etag(dachaEtags[key.environmentId]).features([]) }
        Exception getFailure() { null }
        KeyParts getKey() { key }

        void add(FeatureRequestCompleteNotifier notifier) {
          def me = this
          outer.pending << { notifier.complete(me) }
          if (outer.pending.size() == outer.expected) {
            outer.pending.reverse().each { it.call() }
            outer.pending.clear()
          }
        }
      }
    }
  }

  def setup() {
    dachaEtags = [(lingEnv): "chago", (ormEnv): "fiona"]
    def transformer = Mock(FeatureTransformer)
    transformer.transform(_, _, _, _) >> [new FeatureState().key("tofu")]
    dacha = new AnswersInReverse()
    DachaFeatureRequestSubmitter orchestrator = new DachaRequestOrchestrator(transformer,
      Mock(DachaClientServiceRegistry), Mock(EdgeConcurrentRequestPool)) {
      @Override
      protected FeatureRequester createInflightRequest(@NotNull KeyParts key) {
        return dacha.requester(key)
      }
    }
    def wrappers = Mock(IterableProvider)
    wrappers.iterator() >> { [].iterator() }
    processor = new FeatureGetProcessor(orchestrator, wrappers)
  }

  Response poll(String ifNoneMatch, List<String> keys = [lingKey, ormKey]) {
    if (dacha != null) dacha.expected = keys.size()
    def asyncResponse = Mock(AsyncResponse)
    Response resumed = null
    asyncResponse.resume(_ as Response) >> { args -> resumed = args[0]; true }
    processor.processGet(asyncResponse, null, keys, null, ifNoneMatch, null, 2)
    return resumed
  }

  def "an unchanged poll for two keys is a 304, however Dacha ordered its answers"() {
    when: "the first poll has no etag"
      def first = poll(null)
    then: "both environments come back, in key order, with an etag that lists their tags in key order"
      first.status == 200
      (first.entity as List<FeatureEnvironmentCollection>)*.id == [lingEnv, ormEnv]
      (first.entity as List<FeatureEnvironmentCollection>).every { it.features*.key == ["tofu"] }
      first.getHeaderString("etag") == '"chago;fiona"'
    when: "the SDK polls again with that etag and nothing has changed"
      def second = poll(first.getHeaderString("etag"))
    then: "it is told nothing changed, and keeps its features"
      second.status == 304
      !second.hasEntity()
      second.getHeaderString("etag") == '"chago;fiona"'
    when: "it polls again with the same etag"
      def third = poll(first.getHeaderString("etag"))
    then:
      third.status == 304
  }

  def "when one of two environments changes, the poll returns both environments' features"() {
    given:
      def etag = poll(null).getHeaderString("etag")
    when: "orm's environment changes"
      dachaEtags[ormEnv] = "juad"
      def next = poll(etag)
    then:
      next.status == 200
      (next.entity as List<FeatureEnvironmentCollection>)*.id == [lingEnv, ormEnv]
      (next.entity as List<FeatureEnvironmentCollection>).every { it.features*.key == ["tofu"] }
      next.getHeaderString("etag") == '"chago;juad"'
  }

  def "an unchanged poll for one key is still a 304"() {
    given:
      def etag = poll(null, [lingKey])
    expect:
      etag.getHeaderString("etag") == '"chago"'
      poll('"chago"', [lingKey]).status == 304
  }

  def "if the cache gives back nothing at all, the SDK is told to try again"() {
    given:
      def submitter = Mock(DachaFeatureRequestSubmitter)
      submitter.request(_, _, _) >> []
      def wrappers = Mock(IterableProvider)
      wrappers.iterator() >> { [].iterator() }
      processor = new FeatureGetProcessor(submitter, wrappers)
    expect:
      poll('"chago;fiona"').status == 503
  }

  def "a mix of unchanged and missing environments is not a 304"() {
    given:
      def submitter = Mock(DachaFeatureRequestSubmitter)
      submitter.request(_, _, _) >> [
        new FeatureRequestResponse(new FeatureEnvironmentCollection().id(lingEnv), FeatureRequestSuccess.NO_CHANGE,
          new KeyParts("default", lingEnv, "ling*kwong"), "", [:], false),
        new FeatureRequestResponse(new FeatureEnvironmentCollection().id(ormEnv), FeatureRequestSuccess.NO_SUCH_KEY_IN_CACHE,
          new KeyParts("default", ormEnv, "orm*kornaphat"), "", [:], false)]
      def wrappers = Mock(IterableProvider)
      wrappers.iterator() >> { [].iterator() }
      processor = new FeatureGetProcessor(submitter, wrappers)
    expect:
      poll('"chago;fiona"').status != 304
  }
}
