package io.featurehub.strategies.matchers;

import io.featurehub.mr.model.RolloutStrategyAttributeConditional;
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

import java.util.Objects;

/**
 * matchers.BOOLEAN of the rollout-strategies spec: a boolean is a boolean, or "true" / "false" in any case.
 * A supplied element that is anything else does not {@link #converts convert} and is dropped; values that
 * are anything else are ignored. EQUALS and NOT_EQUALS compare with the FIRST boolean value (the rest are
 * ignored); with no boolean values, and for every other conditional, it never matches.
 */
public class BooleanArrayMatcher implements StrategyMatcher {
  @Override
  public boolean converts(String suppliedValue) {
    return toBool(suppliedValue) != null;
  }

  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    Boolean supplied = toBool(suppliedValue);

    if (supplied == null || attr.getValues() == null) {
      return false;
    }

    Boolean value = attr.getValues().stream()
      .map(BooleanArrayMatcher::toBool)
      .filter(Objects::nonNull)
      .findFirst()
      .orElse(null);

    if (value == null) {
      return false;
    }

    if (attr.getConditional() == RolloutStrategyAttributeConditional.EQUALS) {
      return supplied.equals(value);
    }

    if (attr.getConditional() == RolloutStrategyAttributeConditional.NOT_EQUALS) {
      return !supplied.equals(value);
    }

    return false;
  }

  /** to_bool: a boolean as it is, or "true" / "false" in any case; anything else is not a boolean (null) */
  static Boolean toBool(Object value) {
    if (value instanceof Boolean) {
      return (Boolean) value;
    }

    if (value instanceof String) {
      if ("true".equalsIgnoreCase((String) value)) {
        return Boolean.TRUE;
      }

      if ("false".equalsIgnoreCase((String) value)) {
        return Boolean.FALSE;
      }
    }

    return null;
  }
}
