package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

public interface StrategyMatcher {
  /**
   * Matches ONE supplied element. NOT_EQUALS and EXCLUDES are this element's own: the caller needs every
   * element to match them, and any one element for the other conditionals (rollout-strategies spec,
   * algorithm.attributes_match).
   */
  boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr);

  /**
   * rollout-strategies spec, algorithm.attributes_match: false if the supplied element does not convert to
   * this matcher's type (not a number, version, date-time, boolean or IPv4 address or block), so it is
   * dropped as if the context had not supplied it. {@link #match} is still false for such an element.
   */
  default boolean converts(String suppliedValue) {
    return suppliedValue != null;
  }
}
