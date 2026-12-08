package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

/**
 * matchers.STRING of the rollout-strategies spec.
 */
public class StringArrayMatcher implements StrategyMatcher {
  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    return StringConditionals.match(suppliedValue, StringConditionals.values(attr.getValues()), attr.getConditional());
  }
}
