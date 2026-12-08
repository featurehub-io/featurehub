package io.featurehub.strategies.matchers;

import io.featurehub.mr.model.RolloutStrategyAttributeConditional;
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

/**
 * matchers.BOOLEAN of the rollout-strategies spec: EQUALS and NOT_EQUALS compare with the FIRST value (the
 * rest are ignored); with no values, and for every other conditional, it never matches.
 */
public class BooleanArrayMatcher implements StrategyMatcher {
  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    if (attr.getValues() == null || attr.getValues().isEmpty()) {
      return false;
    }

    boolean supplied = "true".equals(suppliedValue);
    boolean value = toBool(attr.getValues().get(0));

    if (attr.getConditional() == RolloutStrategyAttributeConditional.EQUALS) {
      return supplied == value;
    }

    if (attr.getConditional() == RolloutStrategyAttributeConditional.NOT_EQUALS) {
      return supplied != value;
    }

    return false;
  }

  /** to_bool: a boolean as it is; anything else is true only if it is written exactly "true" */
  private static boolean toBool(Object value) {
    return value instanceof Boolean ? (Boolean) value : "true".equals(JsValues.toString(value));
  }
}
