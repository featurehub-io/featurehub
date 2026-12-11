package io.featurehub.strategies.matchers

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute
import io.featurehub.mr.model.RolloutStrategyAttributeConditional
import spock.lang.Specification

class MatcherRegistrySpec extends Specification {
  def "an attribute with no type never matches instead of throwing"() {
    given:
      def attr = new FeatureRolloutStrategyAttribute()
        .conditional(RolloutStrategyAttributeConditional.EQUALS)
        .fieldName("ormkorn")
        .values(["lingling kwong"])
    when:
      def matcher = new MatcherRegistry().findMatcher(attr)
    then:
      !matcher.match("lingling kwong", attr)
  }
}
