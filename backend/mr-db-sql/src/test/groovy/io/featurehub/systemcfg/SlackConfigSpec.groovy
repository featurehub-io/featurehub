package io.featurehub.systemcfg

import io.featurehub.db.services.InternalSystemConfigApi
import io.featurehub.events.CloudEventDynamicPublisherRegistry
import io.featurehub.messaging.service.FeatureMessagingPublisherConfiguration
import spock.lang.Specification

class SlackConfigSpec extends Specification {
  def "there are no headers for the external delivery service until someone adds one"() {
    given:
      def config = new SlackConfig(Mock(FeatureMessagingPublisherConfiguration),
        Mock(CloudEventDynamicPublisherRegistry), Mock(InternalSystemConfigApi))
    expect:
      config.knownConfig.find { it.key == 'slack.delivery.headers' }.defaultValue == [:]
  }
}
