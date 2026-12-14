package io.featurehub.events.pubsub

import spock.lang.Specification

/**
 * A subscription made with no minimum backoff configured (cloudevents.pubsub.min-backoff-delay-seconds) must still
 * be made: it used to fail with a null pointer, so no broadcast subscriber (Dacha2, Edge) could start.
 */
class SubscriptionRequestSpec extends Specification {
  def "the retry policy is set only for a configured minimum backoff within Pub/Sub's range"() {
    when:
      def request = PubSubFactoryService.subscriptionRequest("projects/p/subscriptions/dacha2-ling", "projects/p/topics/orm", backoff)
    then:
      request.name == "projects/p/subscriptions/dacha2-ling"
      request.topic == "projects/p/topics/orm"
      request.ackDeadlineSeconds == 20
      request.hasRetryPolicy() == hasPolicy
      !hasPolicy || request.retryPolicy.minimumBackoff.seconds == backoff
    where:
      backoff || hasPolicy
      null    || false
      -1      || false
      601     || false
      0       || true
      20      || true
      600     || true
  }
}
