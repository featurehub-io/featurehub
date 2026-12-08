package io.featurehub.edge.rest

import io.featurehub.sse.model.FeatureStateUpdate
import jakarta.ws.rs.BadRequestException
import spock.lang.Specification

class FeatureUpdateRequestSpec extends Specification {
  def "a valid environment id is parsed"() {
    given:
      def id = UUID.randomUUID()
    expect:
      FeatureUpdateRequest.INSTANCE.environmentId(id.toString()) == id
  }

  def "an environment id of '#id' is a bad request"() {
    when:
      FeatureUpdateRequest.INSTANCE.environmentId(id)
    then:
      thrown(BadRequestException)
    where:
      id << [null, '', 'kwong-pastry', '12345']
  }

  def "an encoded sdk url is split into environment id and api key, with / or +"() {
    given:
      def id = UUID.randomUUID()
    expect:
      FeatureUpdateRequest.INSTANCE.sdkUrl("${id}${sep}ling*orm".toString()) == new kotlin.Pair(id, 'ling*orm')
    where:
      sep << ['/', '+']
  }

  def "an sdk url of '#url' is a bad request"() {
    when:
      FeatureUpdateRequest.INSTANCE.sdkUrl(url)
    then:
      thrown(BadRequestException)
    where:
      url << [null, '', 'ormkorn', 'not-a-uuid/ling*orm', "${UUID.randomUUID()}/".toString(), "${UUID.randomUUID()}/a/b".toString()]
  }

  def "a missing body is a bad request"() {
    when:
      FeatureUpdateRequest.INSTANCE.body(null)
    then:
      thrown(BadRequestException)
  }

  def "a body is passed through"() {
    given:
      def update = new FeatureStateUpdate().value('char-siu')
    expect:
      FeatureUpdateRequest.INSTANCE.body(update).is(update)
  }
}
