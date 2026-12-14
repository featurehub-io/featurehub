package io.featurehub.edge.rest

import io.featurehub.edge.stats.StatRecorder
import io.featurehub.sse.model.FeatureStateUpdate
import jakarta.ws.rs.BadRequestException
import jakarta.ws.rs.container.AsyncResponse
import spock.lang.Specification

class EventStreamResourceUpdateSpec extends Specification {
  StatRecorder statRecorder
  FeatureUpdate featureUpdate
  EventStreamResource resource
  AsyncResponse response

  def setup() {
    statRecorder = Mock()
    featureUpdate = Mock()
    response = Mock()
    resource = new EventStreamResource(statRecorder, Mock(FeatureSse), Mock(FeatureGet), featureUpdate)
  }

  def "an encoded update with a malformed environment id is a bad request"() {
    when:
      resource.updateEncoded(response, 'isaan+ling*orm', 'kwong_pastry', new FeatureStateUpdate().value(true))
    then:
      thrown(BadRequestException)
      0 * featureUpdate._
  }

  def "an update with no body is a bad request: #route"() {
    given:
      def envId = UUID.randomUUID()
    when:
      call(resource, response, envId)
    then:
      thrown(BadRequestException)
      0 * featureUpdate._
    where:
      route        | call
      'named'      | { EventStreamResource r, AsyncResponse resp, UUID id -> r.update(resp, 'default', id, 'ling*orm', 'kwong_pastry', null) }
      'unnamed'    | { EventStreamResource r, AsyncResponse resp, UUID id -> r.update(resp, id, 'ling*orm', 'kwong_pastry', null) }
      'encoded'    | { EventStreamResource r, AsyncResponse resp, UUID id -> r.updateEncoded(resp, "${id}+ling*orm".toString(), 'kwong_pastry', null) }
  }

  def "an encoded update is passed on with the stat recorder"() {
    given:
      def envId = UUID.randomUUID()
      def update = new FeatureStateUpdate().value(true)
    when:
      resource.updateEncoded(response, "${envId}+ling*orm".toString(), 'kwong_pastry', update)
    then:
      1 * featureUpdate.updateFeature(response, null, envId, 'ling*orm', 'kwong_pastry', update, statRecorder)
  }
}
