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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * One failed poll (a broker blip) makes a Kafka consumer unhealthy, so the server stops being ready. It must become
 * healthy again once polling works, not stay unhealthy for ever.
 */
@Timeout(30)
class KafkaConsumerHealthSpec extends Specification {
  KafkaFactoryImpl factory
  MockConsumer<String, CloudEvent> consumer
  def conditions = new PollingConditions(timeout: 10, delay: 0.05)
  AtomicBoolean brokerAway = new AtomicBoolean(false)

  def setup() {
    System.setProperty("cloudevents.kafka.bootstrap.servers", "localhost:9092")
    System.setProperty("cloudevents.kafka.consumer.poll.timeout.ms", "50")
    factory = new KafkaFactoryImpl()
    // polls fail for as long as the broker is "away"
    consumer = new MockConsumer<String, CloudEvent>(OffsetResetStrategy.LATEST) {
      @Override
      synchronized ConsumerRecords<String, CloudEvent> poll(Duration timeout) {
        if (brokerAway.get()) {
          throw new KafkaException("broker kwong is away")
        }
        return super.poll(timeout)
      }
    }
  }

  def cleanup() {
    System.clearProperty("cloudevents.kafka.bootstrap.servers")
    System.clearProperty("cloudevents.kafka.consumer.poll.timeout.ms")
  }

  def "a consumer that fails a poll is unhealthy until a poll succeeds"() {
    given: "a consumer polling a topic"
      def tracker = new KafkaFactoryImpl.ConsumerTracker(factory, "dacha2-ling", "featurehub-orm", { CloudEvent ce -> }, consumer)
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
    cleanup:
      tracker?.close()
  }
}
