package io.featurehub.edge.bucket

import cd.connect.app.config.ThreadLocalConfigurationSource
import io.featurehub.edge.client.ClientConnection
import spock.lang.Specification
import spock.util.concurrent.PollingConditions

import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class EventOutputBucketServiceSpec extends Specification {
  def cleanup() {
    ThreadLocalConfigurationSource.clearContext()
  }

  def "a dacha communication time that is longer than the maximum number of slots should fail to create service"() {
    given: "i have set the dacha timeout"
      ThreadLocalConfigurationSource.createContext([
        "edge.dacha.response-timeout": "100000",
        "maxSlots": "20"
        ]
      )
    when: "i create the event output bucket service"
      new EventOutputBucketService()
    then:
        thrown(RuntimeException)
  }

  def timerStarted

  def "when we create the bucket service it starts the timer"() {
    given: "a var"
      timerStarted = false
    when: "created"
      new EventOutputBucketService() {
        @Override
        protected void startTimer() {
          timerStarted = true
        }
      }
   then:
       timerStarted
  }

  def "a step that throws does not stop the rest of the tick: heartbeats and dacha kickouts still run"() {
    given: "heartbeats are on and the kickout always fails"
      ThreadLocalConfigurationSource.createContext(["edge.sse.heartbeat-period": "5"])
      def heartbeats = new AtomicInteger()
      def dachaKickouts = new AtomicInteger()
      def service = new EventOutputBucketService() {
        @Override
        protected void startTimer() {}

        @Override
        void kickout() {
          throw new IllegalStateException("kwong")
        }

        @Override
        void heartbeatRemainingConnections() {
          heartbeats.incrementAndGet()
        }

        @Override
        void delaySlotKickout() {
          dachaKickouts.incrementAndGet()
        }
      }
    when:
      service.tick()
      service.tick()
    then:
      heartbeats.get() == 2
      dachaKickouts.get() == 2
    cleanup:
      service?.shutdown()
  }

  def "the timer keeps ticking after a tick throws, and stops when the service shuts down"() {
    given: "a service whose kickout always fails"
      def ticks = new AtomicInteger()
      def service = new EventOutputBucketService() {
        @Override
        void kickout() {
          throw new IllegalStateException("kwong")
        }

        @Override
        void delaySlotKickout() {
          ticks.incrementAndGet()
        }
      }
    expect: "it ticks again after the first failure"
      new PollingConditions(timeout: 5).eventually {
        assert ticks.get() >= 2
      }
    when:
      service.shutdown()
    then:
      service.secondTimer.awaitTermination(5, TimeUnit.SECONDS)
      service.bucketWorkers.awaitTermination(5, TimeUnit.SECONDS)
  }

  def "dacha slots wrap around, and each waiting connection is closed once"() {
    given: "three delay slots"
      ThreadLocalConfigurationSource.createContext(["edge.dacha.delay-slots": "3"])
      def service = new EventOutputBucketService() {
        @Override
        protected void startTimer() {}
      }
      service.bucketWorkers = directExecutor()
      def conns = (1..12).collect { Mock(ClientConnection) }
    when: "they land in random slots and every slot comes round once"
      conns.each { service.dachaIsUnavailable(it) }
      3.times { service.delaySlotKickout() }
    then: "every one is closed, and the counter is back at the top"
      conns.each { 1 * it.close() }
      service.delaySlotTimer == 2
    when: "every slot comes round again"
      3.times { service.delaySlotKickout() }
    then:
      conns.each { 0 * it.close() }
      service.delaySlotTimer == 2
  }

  def "a connection is never added to a bucket the timer has already expired"() {
    given: "a bucket that has been expired but, unusually, is still in the map"
      def service = new EventOutputBucketService() {
        @Override
        protected void startTimer() {}
      }
      service.bucketWorkers = directExecutor()
      def stale = new TimedBucket(TimerBucketPurpose.DROP_CONNECTIONS, service.dropConnectionTimer, service.bucketWorkers)
      stale.expireConnections()
      service.discardTimerBuckets.put(service.dropConnectionTimer, stale)
      def conn = Mock(ClientConnection) {
        connectionId() >> UUID.randomUUID()
        registerEjection(_) >> UUID.randomUUID()
      }
    when:
      service.putInBucket(conn)
    then: "it goes into a new bucket for the same slot, which will expire it"
      def bucket = service.discardTimerBuckets.get(service.dropConnectionTimer)
      !bucket.is(stale)
      bucket.numConnections() == 1
    cleanup:
      service?.shutdown()
  }

  def "connections waiting on dacha are all closed, even when one of them fails to close"() {
    given: "one delay slot, so every connection lands in it"
      ThreadLocalConfigurationSource.createContext(["edge.dacha.delay-slots": "1"])
      def service = new EventOutputBucketService() {
        @Override
        protected void startTimer() {}
      }
      service.bucketWorkers = directExecutor()
      def failing = Mock(io.featurehub.edge.client.ClientConnection)
      def others = (1..5).collect { Mock(io.featurehub.edge.client.ClientConnection) }
    when:
      service.dachaIsUnavailable(failing)
      others.each { service.dachaIsUnavailable(it) }
      service.delaySlotKickout()
    then:
      1 * failing.close() >> { throw new IllegalStateException("orm") }
      others.each { 1 * it.close() }
    when: "the slot comes round again"
      service.delaySlotKickout()
    then: "they are not closed twice"
      0 * failing.close()
      others.each { 0 * it.close() }
  }

  // runs closes and heartbeats on the calling thread, so the specs can check them straight away
  static ExecutorService directExecutor() {
    return new AbstractExecutorService() {
      boolean down = false
      void execute(Runnable r) { r.run() }
      void shutdown() { down = true }
      List<Runnable> shutdownNow() { down = true; return [] }
      boolean isShutdown() { down }
      boolean isTerminated() { down }
      boolean awaitTermination(long t, TimeUnit u) { true }
    }
  }
}
