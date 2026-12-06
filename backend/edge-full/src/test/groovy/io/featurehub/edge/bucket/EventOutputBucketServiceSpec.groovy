package io.featurehub.edge.bucket

import cd.connect.app.config.ThreadLocalConfigurationSource
import spock.lang.Specification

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

  def "a tick that throws does not stop the timer: kickouts carry on"() {
    given: "a service whose kickout always fails"
      def ticks = new java.util.concurrent.atomic.AtomicInteger()
      new EventOutputBucketService() {
        @Override
        void kickout() {
          throw new IllegalStateException("kwong")
        }

        @Override
        void delaySlotKickout() {
          ticks.incrementAndGet()
        }
      }
    expect: "the later steps of each tick still run, tick after tick"
      new spock.util.concurrent.PollingConditions(timeout: 5).eventually {
        assert ticks.get() >= 2
      }
  }

  def "connections waiting on dacha are all closed, even when one of them fails to close"() {
    given: "one delay slot, so every connection lands in it"
      ThreadLocalConfigurationSource.createContext(["edge.dacha.delay-slots": "1"])
      def service = new EventOutputBucketService() {
        @Override
        protected void startTimer() {}
      }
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
}
