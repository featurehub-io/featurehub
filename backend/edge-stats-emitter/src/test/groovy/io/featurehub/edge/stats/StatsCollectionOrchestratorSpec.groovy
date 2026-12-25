package io.featurehub.edge.stats

import io.featurehub.edge.KeyParts
import io.featurehub.sse.stats.model.EdgeApiKeyType
import io.featurehub.sse.stats.model.EdgeHitResultType
import io.featurehub.sse.stats.model.EdgeHitSourceType
import io.featurehub.sse.stats.model.EdgeStatsBundle
import spock.lang.Specification

class StatsCollectionOrchestratorSpec extends Specification {
  def "if the stats collection is empty, no publishing will happen"() {
    given: "i have a publisher"
      def pub = Mock(StatPublisher)
      def orch = new StatsCollectionOrchestrator(pub)
    when:
      orch.squashAndPublish([:])
    then:
      0 * pub.publish(_, _)
  }

  // we have to have this outside otherwise Spock is checking the equals methods as individual checks and fails on 1st miss
  private static def find(EdgeStatsBundle bundle, EdgeHitResultType result, EdgeHitSourceType source) {
    return bundle.apiKeys[0].counters.find({it.resultType == result
      && it.hitType == source}) != null
  }

  def "when the threshold is one and we have two items in the bundle, it will publish twice"() {
    given: "i have overridden the max apis per publish property and set it to 1"
      System.setProperty('edge.stats.max-apis-per-publish', '1')
    and:
      def pub = Mock(StatPublisher)
      def orch = new StatsCollectionOrchestrator(pub)
    and:
      def k1 = new KeyParts("cache1", UUID.randomUUID(), "2")
      def col1 = new StatKeyEventCollection(k1)
      col1.add(EdgeHitResultType.FORBIDDEN, EdgeHitSourceType.EVENTSOURCE)
    and:
      def k2 = new KeyParts("cache1", UUID.randomUUID(), "b")
      def col2 = new StatKeyEventCollection(k2)
      col2.add(EdgeHitResultType.FAILED_TO_PROCESS_REQUEST, EdgeHitSourceType.EVENTSOURCE)
    when:
      def result = orch.squashAndPublish([(k1): col1, (k2): col2])
    then:
      2 * pub.publish('cache1', { EdgeStatsBundle bundle ->
        bundle.apiKeys.size() == 1
      })
      result
  }

  def "a service account's client-evaluated and server-evaluated keys are reported separately for the same environment"() {
    given: "one service account's two keys for one environment"
      def pub = Mock(StatPublisher)
      def orch = new StatsCollectionOrchestrator(pub)
      def environmentId = UUID.randomUUID()
      def serviceAccountId = UUID.randomUUID()
      def clientKey = new KeyParts("cache1", environmentId, "kwong-pastry*isaan")
      clientKey.serviceKeyId = serviceAccountId
      def serverKey = new KeyParts("cache1", environmentId, "kwong-pastry-isaan")
      serverKey.serviceKeyId = serviceAccountId
    and: "two hits on the client-evaluated key and one on the server-evaluated key"
      def handler = new StatEventHandler(orch)
      [clientKey, clientKey, serverKey].each {
        handler.onEvent(Stat.@Companion.create(it, EdgeHitResultType.SUCCESS, EdgeHitSourceType.POLL), 1, false)
      }
    and:
      EdgeStatsBundle published = null
    when:
      orch.squashAndPublish(handler.ejectData())
    then: "one bundle has an entry for each key, with its own count"
      1 * pub.publish('cache1', _) >> { String cacheName, EdgeStatsBundle bundle -> published = bundle }
      published.apiKeys.size() == 2
      published.apiKeys.every { it.environmentId == environmentId && it.serviceKeyId == serviceAccountId.toString() }
      published.apiKeys.collectEntries { [it.keyType, it.counters*.count] } ==
        [(EdgeApiKeyType.CLIENT): [2L], (EdgeApiKeyType.SERVER): [1L]]
  }

  def "a failed publish is caught and doesn't bubble up"() {
    given: "i have a mocked publisher and an orchestrator"
    and:
      def pub = Mock(StatPublisher)
      def orch = new StatsCollectionOrchestrator(pub)
      pub.publish(_ as String,_ as EdgeStatsBundle) >> { String cn, EdgeStatsBundle bundle -> throw new RuntimeException("bad") }
    and:
      def k1 = new KeyParts("cache1", UUID.randomUUID(), "2")
      def col1 = new StatKeyEventCollection(k1)
      col1.add(EdgeHitResultType.FORBIDDEN, EdgeHitSourceType.EVENTSOURCE)
    when:
      def result = orch.squashAndPublish([(k1):col1])
    then:
      !result
  }

  def cleanup() {
    System.clearProperty('edge.stats.max-apis-per-publish')
  }
}
