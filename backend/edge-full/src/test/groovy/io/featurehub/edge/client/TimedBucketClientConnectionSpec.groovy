package io.featurehub.edge.client

import io.featurehub.dacha.model.CacheEnvironmentFeature
import io.featurehub.dacha.model.CacheFeature
import io.featurehub.dacha.model.CacheFeatureValue
import io.featurehub.dacha.model.PublishAction
import io.featurehub.dacha.model.PublishFeatureValue
import io.featurehub.edge.FeatureTransformer
import io.featurehub.edge.KeyParts
import io.featurehub.edge.bucket.BucketService
import io.featurehub.edge.features.FeatureRequestResponse
import io.featurehub.edge.features.FeatureRequestSuccess
import io.featurehub.edge.stats.StatRecorder
import io.featurehub.mr.model.FeatureValueType
import io.featurehub.sse.model.FeatureEnvironmentCollection
import io.featurehub.sse.model.FeatureState
import spock.lang.Specification

import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class TimedBucketClientConnectionSpec extends Specification {
  EventOutputHolder output
  KeyParts apiKey
  FeatureTransformer featureTransformer
  StatRecorder statRecorder
  BucketService bucketService

  TimedBucketClientConnection conn

  def setup() {
    output = Mock()
    featureTransformer = Mock()
    statRecorder = Mock()
    bucketService = Mock()

    apiKey = new KeyParts("cache", UUID.randomUUID(), "key")

    conn = new TimedBucketClientConnection(output, apiKey, featureTransformer,
      statRecorder, null, null, null, bucketService)
  }

  // IGNORE: too much parallelism makes this too expensive a check, do in client
  // if we get create featuer (1), update feature (2), retire feature (3), unretire feature (4)
  // and it turns up as 1 2 4 3, then (3) won't be passed down the wire
//  def "an out of order retiring of a feature is ignored"() {
//    given: "i pass the initial set of feature states as a single feature"
//      def state = new FeatureState().id(UUID.randomUUID()).version(1).type(FeatureValueType.BOOLEAN)
//        .value(Boolean.FALSE).key("x").l(false)
//      def coll = new FeatureEnvironmentCollection().id(UUID.randomUUID())
//          .features([state])
//      def publishedFeature = new PublishFeatureValue()
//        .action(PublishAction.CREATE)
//        .environmentId(UUID.randomUUID())
//        .feature(new CacheEnvironmentFeature()
//          .feature(new CacheFeature().id(state.id).valueType(FeatureValueType.BOOLEAN))
//          .value(new CacheFeatureValue().id(UUID.randomUUID())
//            .retired(false)
//            .value(Boolean.TRUE).version(2).locked(false))
//        )
////    and: "i mock out the feature transformer"
////      featureTransformer.transform(_, _) >> new HashMap()
//    when: "i send the initial response"
//      conn.initResponse(new FeatureRequestResponse(coll, FeatureRequestSuccess.SUCCESS, apiKey, "etag", null))
//    then: "i get some data written out"
//      1 * output.write('features', _, 'etag', _)
//    when: 'i send an update to the feature'
//      conn.notifyFeature([publishedFeature])
//    then: "i get an update"
//      1 * output.write('feature', _, null, _)
//    when: 'i get an out of order 4th version'
//      publishedFeature.feature.value.version = 4
//      publishedFeature.action = PublishAction.UPDATE
//      conn.notifyFeature([publishedFeature])
//    then: "i get an update"
//      1 * output.write('feature', _, null, _)
//    when: 'i get the 3rd version, it is ignored'
//      publishedFeature.feature.value.version = 3
//      publishedFeature.action = PublishAction.DELETE
//      publishedFeature.feature.value.retired(true)
//      conn.notifyFeature([publishedFeature])
//    then: "i do NOT get an update"
//      0 * output.write(_, _, _, _)
//  }

  def "closing more than once only closes the output and ejects once"() {
    given: "something listening for the connection being ejected"
      def handler = Mock(EjectHandler)
      conn.registerEjection(handler)
    when: "the bucket timer, a failed write and a client disconnect all close it"
      conn.close(false)
      conn.close(true)
      conn.close(false)
    then:
      1 * output.isClosed() >> false
      1 * output.close()
      1 * handler.eject(conn)
      0 * output.write(_, _, _, _)
  }

  def "a handler registered after the connection closed is ejected straight away"() {
    given: "the client went away while we were waiting on Dacha"
      output.isClosed() >> true
      conn.close(false)
    and:
      def handler = Mock(EjectHandler)
    when: "the streaming source registers to hear about it"
      conn.registerEjection(handler)
    then:
      1 * handler.eject(conn)
  }

  def "a failed write closes the connection and tells the handlers"() {
    given:
      def handler = Mock(EjectHandler)
      conn.registerEjection(handler)
      output.isClosed() >> false
    when:
      conn.writeMessage(io.featurehub.sse.model.SSEResultState.FEATURE, "{\"key\":\"juad\"}")
    then:
      1 * output.write(_, _, _, _) >> { throw new IOException("Broken pipe") }
      1 * output.close()
      1 * handler.eject(conn)
  }

  def "a handler registered while the connection is closing is ejected exactly once"() {
    given: "a handler that registers another while it is being ejected"
      def late = Mock(EjectHandler)
      def first = { c -> conn.registerEjection(late) } as EjectHandler
      conn.registerEjection(first)
    when:
      conn.close(false)
    then:
      1 * late.eject(conn)
  }

  def "updates arriving while the initial features are being sent are all written, after them and once each"() {
    given: "a transformer and an output that record what is written, from any thread"
      def transformer = Stub(FeatureTransformer) {
        transform(_ as CacheEnvironmentFeature, _, _) >> { args -> new FeatureState().key(args[0].feature.key) }
      }
      def threads = 4
      def perThread = 50
      def pool = Executors.newFixedThreadPool(threads)
    expect: "over many connections, each update is written once, and none before the initial features"
      (1..20).every { round ->
        def written = Collections.synchronizedList([])
        // the initial features write does not finish until every worker has sent all of its updates, so every update
        // arrives while the initial features are still going out, every round
        def allUpdatesSent = new CountDownLatch(threads)
        def featuresWaited = new AtomicBoolean(false)
        def out = [
          write: { String name, mediaType, String etag, String data ->
            if (name == 'features') {
              featuresWaited.set(allUpdatesSent.await(10, TimeUnit.SECONDS))
            }
            written << [name, data]
          },
          isClosed: { -> false },
          close: { -> }
        ] as EventOutputHolder
        def c = new TimedBucketClientConnection(out, apiKey, transformer, statRecorder, null, null, null, bucketService)
        def start = new CountDownLatch(1)
        def futures = (1..threads).collect { t ->
          pool.submit({
            assert start.await(10, TimeUnit.SECONDS)
            (1..perThread).each { i -> c.notifyFeature([update("ling-${t}-${i}")]) }
            allUpdatesSent.countDown()
          } as Runnable)
        }
        start.countDown()
        c.initResponse(new FeatureRequestResponse(new FeatureEnvironmentCollection().id(UUID.randomUUID()).features([]),
          FeatureRequestSuccess.SUCCESS, apiKey, "etag", null, false))
        futures*.get(10, TimeUnit.SECONDS)

        def updates = written.findAll { it[0] == 'feature' }
        featuresWaited.get() && written[0][0] == 'features' && updates.size() == threads * perThread &&
          updates.collect { it[1] }.unique().size() == threads * perThread
      }
    cleanup:
      pool?.shutdownNow()
  }

  def "if the initial features cannot be written, the connection is closed and held updates are dropped"() {
    given: "an update that arrives before the initial features"
      output.isClosed() >> false
      conn.notifyFeature([update("kornaphat")])
    and: "initial features that cannot be serialised"
      def broken = new FeatureState().id(UUID.randomUUID()).key("chago").value(new Unserialisable())
    when:
      conn.initResponse(new FeatureRequestResponse(new FeatureEnvironmentCollection().id(UUID.randomUUID()).features([broken]),
        FeatureRequestSuccess.SUCCESS, apiKey, "etag", null, false))
    then: "the connection is closed and nothing is held for it"
      1 * output.close()
      conn.pendingUpdates.isEmpty()
    when: "another update arrives"
      conn.notifyFeature([update("sirilak")])
    then: "it is neither written nor held"
      0 * output.write('feature', _, _, _)
      conn.pendingUpdates.isEmpty()
  }

  static class Unserialisable {
    String getBoom() {
      throw new IllegalStateException("abu chicken kwong")
    }
  }

  static PublishFeatureValue update(String key) {
    return new PublishFeatureValue().action(PublishAction.UPDATE).environmentId(UUID.randomUUID())
      .feature(new CacheEnvironmentFeature()
        .feature(new CacheFeature().id(UUID.randomUUID()).key(key).valueType(FeatureValueType.BOOLEAN))
        .value(new CacheFeatureValue().id(UUID.randomUUID()).key(key).value(true).version(1).locked(false)))
  }
}
