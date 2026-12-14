package io.featurehub.events.pubsub

import com.google.cloud.pubsub.v1.AckReplyConsumer
import com.google.protobuf.ByteString
import com.google.pubsub.v1.PubsubMessage
import io.cloudevents.CloudEvent
import spock.lang.Specification

import java.util.concurrent.RejectedExecutionException

import static io.featurehub.events.pubsub.PubSubscriberMessageReceiver.*

/**
 * Every message is acknowledged or nacked exactly once. There is no dead-letter topic, so a message that fails the
 * same way every time is acknowledged (and counted as discarded), not redelivered for ever. Only the handler can ask
 * for a message again.
 */
class PubSubscriberMessageReceiverSpec extends Specification {
  static final String SUB = "kwong-pastry"

  AckReplyConsumer consumer = Mock(AckReplyConsumer)

  static PubsubMessage cloudEvent(String data = '{"tofu": true}', String specVersion = "1.0") {
    return PubsubMessage.newBuilder()
      .putAttributes("ce-specversion", specVersion)
      .putAttributes("ce-id", "kwong-1")
      .putAttributes("ce-type", "ling-orm")
      .putAttributes("ce-source", "http://omu.example")
      .putAttributes("content-type", "application/json")
      .setData(ByteString.copyFromUtf8(data))
      .setMessageId("m-1")
      .build()
  }

  static PubsubMessage noAttributes(String data = "juad") {
    return PubsubMessage.newBuilder().setData(ByteString.copyFromUtf8(data)).setMessageId("m-2").build()
  }

  static double discarded(String reason) { PubSubscriberMessageReceiver.discarded.labels(reason, SUB).get() }

  static double nacked(String reason) { nackedMessages.labels(reason, SUB).get() }

  static List<String> discardReasons() { [REASON_DECODE_FAILED, REASON_NOT_CLOUD_EVENT, REASON_HANDLER_FAILED] }

  static List<String> nackReasons() { [REASON_DECLINED, REASON_RETRY, REASON_REJECTED, REASON_ERROR] }

  // every counter's value, so a test can say which ones moved
  static Map<String, Double> counters() {
    discardReasons().collectEntries { ["discarded:$it".toString(), discarded(it)] } +
      nackReasons().collectEntries { ["nacked:$it".toString(), nacked(it)] }
  }

  static Map<String, Double> moved(Map<String, Double> before) {
    counters().findAll { k, v -> v != before[k] }.collectEntries { k, v -> [k, v - before[k]] }
  }

  static Map<String, Double> once(String counter, String reason) {
    return [(counter + ":" + reason): 1d]
  }

  PubSubscriberMessageReceiver receiver(Closure<Boolean> handler) {
    return new PubSubscriberMessageReceiver({ CloudEvent ce -> handler(ce) }, SUB)
  }

  def "a message the handler takes is acknowledged, and nothing is counted"() {
    given:
      CloudEvent seen = null
      def receiver = receiver { CloudEvent ce -> seen = ce; true }
      def before = counters()
    when:
      receiver.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      seen.id == "kwong-1"
      moved(before) == [:]
  }

  def "the handler can ask for the message again, and the nack is counted with its reason"() {
    given:
      def before = counters()
    when:
      receiver(handler).receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.nack()
      0 * consumer.ack()
      moved(before) == once("nacked", reason)
    where:
      handler << [
        { CloudEvent ce -> false },
        { CloudEvent ce -> throw new RetryException() },
        { CloudEvent ce -> throw new RejectedExecutionException("orm") }]
      reason << [REASON_DECLINED, REASON_RETRY, REASON_REJECTED]
  }

  def "a message that cannot be decoded is discarded without reaching the handler"() {
    given:
      def called = false
      def receiver = receiver { CloudEvent ce -> called = true; true }
      def before = counters()
    when:
      receiver.receiveMessage(message, consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      !called
      moved(before) == once("discarded", REASON_DECODE_FAILED)
    where: "it has no CloudEvent attributes at all, or claims a spec version that doesn't exist"
      message << [noAttributes(), cloudEvent('{"tofu": true}', "9.9")]
  }

  def "a message the reader finds no CloudEvent in is discarded as not a CloudEvent"() {
    given:
      def called = false
      def receiver = new PubSubscriberMessageReceiver({ CloudEvent ce -> called = true; true }, SUB, { PubsubMessage m -> null })
      def before = counters()
    when:
      receiver.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      !called
      moved(before) == once("discarded", REASON_NOT_CLOUD_EVENT)
  }

  def "a message the handler fails on is discarded: acknowledged once and counted"() {
    given:
      def before = counters()
    when:
      receiver { CloudEvent ce -> throw new IllegalStateException("chago") }.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      moved(before) == once("discarded", REASON_HANDLER_FAILED)
  }

  def "an Error from the handler nacks the message and is rethrown"() {
    given:
      def before = counters()
    when:
      receiver { CloudEvent ce -> throw new AssertionError("sirilak") }.receiveMessage(cloudEvent(), consumer)
    then:
      def e = thrown(AssertionError)
      e.message == "sirilak"
      1 * consumer.nack()
      0 * consumer.ack()
      moved(before) == once("nacked", REASON_ERROR)
  }

  def "if acknowledging fails, the message is not acknowledged again or counted as discarded"() {
    given:
      def before = counters()
    when:
      receiver { CloudEvent ce -> true }.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.ack() >> { throw new IllegalStateException("fiona") }
      0 * consumer.nack()
      noExceptionThrown()
      moved(before) == [:]
  }

  def "if nacking fails, the message is not nacked again or acknowledged"() {
    when:
      receiver { CloudEvent ce -> false }.receiveMessage(cloudEvent(), consumer)
    then:
      1 * consumer.nack() >> { throw new IllegalStateException("uni") }
      0 * consumer.ack()
      noExceptionThrown()
  }

  def "an empty payload is still a CloudEvent: the handler decides what to do with it"() {
    given:
      CloudEvent seen = null
      def receiver = receiver { CloudEvent ce -> seen = ce; true }
    when:
      receiver.receiveMessage(cloudEvent(""), consumer)
    then:
      1 * consumer.ack()
      seen.id == "kwong-1"
      !seen.data || seen.data.toBytes().length == 0
  }

  def "an empty message with no attributes cannot be decoded, and is discarded"() {
    given:
      def before = counters()
    when:
      receiver { CloudEvent ce -> true }.receiveMessage(noAttributes(""), consumer)
    then:
      1 * consumer.ack()
      0 * consumer.nack()
      moved(before) == once("discarded", REASON_DECODE_FAILED)
  }
}
