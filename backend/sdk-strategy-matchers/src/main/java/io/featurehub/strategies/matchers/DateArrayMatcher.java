package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

/**
 * matchers.DATE of the rollout-strategies spec: the supplied date or date-time becomes its UTC date,
 * "YYYY-MM-DD", and is then compared with the values as STRING compares (so GREATER is lexicographic,
 * which for ISO dates is also chronological). The values are used as they are.
 */
public class DateArrayMatcher implements StrategyMatcher {
  @Override
  public boolean converts(String suppliedValue) {
    return SuppliedDateTime.parse(suppliedValue) != null;
  }

  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    String supplied = SuppliedDateTime.formatDate(SuppliedDateTime.parse(suppliedValue));

    return supplied != null &&
      StringConditionals.match(supplied, StringConditionals.values(attr.getValues()), attr.getConditional());
  }
}
