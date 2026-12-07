package io.featurehub.events.kafka

import io.cloudevents.CloudEvent
import org.apache.kafka.clients.consumer.ConsumerRecords
import org.apache.kafka.clients.consumer.MockConsumer
import org.apache.kafka.clients.consumer.OffsetResetStrategy
import org.apache.kafka.common.KafkaException
import spock.lang.Specification
import spock.lang.Timeout
import spock.util.concurrent.PollingConditions

import java.time.Duration
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * One failed poll (a broker blip) makes a Kafka consumer unhealthy, so the server stops being ready. It must become
 * healthy again once polling works, not stay unhealthy for ever, and failing polls must not spin.
 */
@Timeout(30)
class KafkaConsumerHealthSpec extends Specification {
  static final String GROUP = "dacha2-ling"

  KafkaFactoryImpl factory
  MockConsumer<String, CloudEvent> consumer
  def conditions = new PollingConditions(timeout: 10, delay: 0.05)
  AtomicBoolean brokerAway = new AtomicBoolean(false)
  // when set, every other poll fails
  AtomicBoolean flaky = new AtomicBoolean(false)
  AtomicInteger polls = new AtomicInteger()
  KafkaFactoryImpl.ConsumerTracker tracker
  // the tracker's health as each poll starts
  Queue<Boolean> healthAtPoll = new ConcurrentLinkedQueue<>()

  def setup() {
    System.setProperty("cloudevents.kafka.bootstrap.servers", "localhost:9092")
    System.setProperty("cloudevents.kafka.consumer.poll.timeout.ms", "50")
    factory = new KafkaFactoryImpl()
    consumer = new MockConsumer<String, CloudEvent>(OffsetResetStrategy.LATEST) {
      @Override
      ConsumerRecords<String, CloudEvent> poll(Duration timeout) {
        int n = polls.incrementAndGet()
        if (tracker != null) {
          healthAtPoll.add(tracker.healthy)
        }
        if (brokerAway.get() || (flaky.get() && n % 2 == 0)) {
          throw new KafkaException("broker kwong is away")
        }
        // MockConsumer returns at once; wait as a real consumer would, without holding the mock's lock
        Thread.sleep(Math.max(timeout.toMillis(), 5L))
        return super.poll(timeout)
      }
    }
  }

  def cleanup() {
    tracker?.close()
    System.clearProperty("cloudevents.kafka.bootstrap.servers")
    System.clearProperty("cloudevents.kafka.consumer.poll.timeout.ms")
  }

  KafkaFactoryImpl.ConsumerTracker track(String topic, long firstPauseMs = 20, long maxPauseMs = 100) {
    tracker = new KafkaFactoryImpl.ConsumerTracker(factory, GROUP, topic, { CloudEvent ce -> }, consumer, firstPauseMs, maxPauseMs)
    return tracker
  }

  static Thread pollThread(String topic) {
    return Thread.getAllStackTraces().keySet().find { it.name == "kafka-consumer-$GROUP-$topic".toString() }
  }

  def "a consumer that fails a poll is unhealthy until polls succeed"() {
    given: "a consumer polling a topic"
      track("featurehub-orm")
    expect:
      tracker.healthy
    when: "polls start failing"
      brokerAway.set(true)
    then: "it becomes unhealthy, and stays so while they fail"
      conditions.eventually {
        assert !tracker.healthy
      }
    when: "polls work again"
      brokerAway.set(false)
    then: "it is healthy again"
      conditions.eventually {
        assert tracker.healthy
      }
  }

  def "polls that fail and succeed by turns don't make it healthy again"() {
    given:
      track("featurehub-chago")
    when: "every other poll fails"
      flaky.set(true)
    then: "it becomes unhealthy"
      conditions.eventually {
        assert !tracker.healthy
      }
    when: "the polls keep alternating"
      int after = polls.get()
      conditions.eventually {
        assert polls.get() > after + 20
      }
      healthAtPoll.clear()
      conditions.eventually {
        assert polls.get() > after + 40
      }
    then: "it never reported healthy in between"
      !healthAtPoll.isEmpty()
      healthAtPoll.every { !it }
      !tracker.healthy
  }

  def "with a poll timeout of 0, failing polls still pause"() {
    given:
      System.setProperty("cloudevents.kafka.consumer.poll.timeout.ms", "0")
      factory = new KafkaFactoryImpl()
      brokerAway.set(true)
    when: "polls fail straight away for a second, with a first pause of 200ms"
      track("featurehub-tofu", 200, 400)
      Thread.sleep(1000)
    then: "it polled a handful of times, not in a tight loop"
      polls.get() <= 5
  }

  def "an interrupt while pausing doesn't stop the consumer"() {
    given:
      track("featurehub-fiona", 500, 500)
      brokerAway.set(true)
      conditions.eventually {
        assert !tracker.healthy
      }
    when: "the polling thread is interrupted, and the broker comes back"
      pollThread("featurehub-fiona").interrupt()
      brokerAway.set(false)
    then: "it keeps polling and is healthy again"
      conditions.eventually {
        assert tracker.healthy
      }
      pollThread("featurehub-fiona")?.alive
  }

  def "closing ends a pause straight away"() {
    given: "a consumer pausing for 30 seconds after a failed poll"
      brokerAway.set(true)
      track("featurehub-uni", 30_000, 30_000)
      conditions.eventually {
        assert !tracker.healthy
        assert polls.get() >= 1
      }
      def thread = pollThread("featurehub-uni")
    when:
      tracker.close()
    then: "the polling thread stops well before the pause would end"
      new PollingConditions(timeout: 2).eventually {
        assert !thread.alive
      }
      polls.get() == 1
  }
}
