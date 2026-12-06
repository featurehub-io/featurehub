package io.featurehub.events.pubsub

import com.google.cloud.pubsub.v1.AckReplyConsumer
import com.google.protobuf.ByteString
import com.google.pubsub.v1.PubsubMessage
import io.cloudevents.CloudEvent
import spock.lang.Specification

/**
 * There is no dead-letter topic, so a message that fails the same way every time must be acknowledged (and counted),
 * not redelivered for ever. Only the handler can ask for a message again.
 */
class PubSubscriberMessageReceiverSpec extends Specification {
  AckReplyConsumer consumer

  def setup() {
    consumer = Mock(AckReplyConsumer)
  }

  static PubsubMessage cloudEvent() {
    return PubsubMessage.newBuilder()
      .putAttributes("ce-specversion", "1.0")
      .putAttributes("ce-id", "kwong-1")
      .putAttributes("ce-type", "ling-orm")
      .putAttributes("ce-source", "http://omu.example")
      .putAttributes("content-type", "application/json")
      .setData(ByteString.copyFromUtf8('{"tofu": true}'))
      .setMessageId("m-1")
      .build()
  }

  static PubsubMessage notACloudEvent() {
    return PubsubMessage.newBuilder().setData(ByteString.copyFromUtf8("juad")).setMessageId("m-2").build()
  }

  double discarded() { PubSubscriberMessageReceiver.discarded.get() }

  def "a message the handler takes is acknowledged"() {
    given:
      CloudEvent seen = null
      def receiver = new PubSubscriberMessageReceiver({ CloudEvent ce -> seen = ce; true })
    when:
      receiver.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      seen.id == "kwong-1"
  }

  def "the handler can ask for the message again"() {
    given:
      def receiver = new PubSubscriberMessageReceiver(handler)
    when:
      receiver.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.nack()
      0 * consumer.ack()
    where:
      handler << [{ CloudEvent ce -> false }, { CloudEvent ce -> throw new RetryException() }]
  }

  def "a message that is not a CloudEvent is acknowledged and counted, not redelivered"() {
    given:
      def called = false
      def receiver = new PubSubscriberMessageReceiver({ CloudEvent ce -> called = true; true })
      def before = discarded()
    when:
      receiver.receiveMessage(notACloudEvent(), consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      !called
      discarded() == before + 1
  }

  def "a message the handler fails on is acknowledged and counted"() {
    given:
      def receiver = new PubSubscriberMessageReceiver({ CloudEvent ce -> throw new IllegalStateException("chago") })
      def before = discarded()
    when:
      receiver.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      discarded() == before + 1
  }
}
