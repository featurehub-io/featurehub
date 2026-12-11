package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

import java.time.Instant;
import java.util.List;
import java.util.stream.Collectors;

/**
 * matchers.DATETIME of the rollout-strategies spec: the supplied date-time becomes
 * "YYYY-MM-DDTHH:MM:SSZ" in UTC (fractional seconds dropped), as does each value that is an ISO-8601 date
 * or date-time (other values are used as they are), and they are then compared as STRING compares.
 */
public class DateTimeArrayMatcher implements StrategyMatcher {
  @Override
  public boolean converts(String suppliedValue) {
    return SuppliedDateTime.parse(suppliedValue) != null;
  }

  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    String supplied = SuppliedDateTime.formatDateTime(SuppliedDateTime.parse(suppliedValue));

    if (supplied == null) {
      return false;
    }

    List<String> values = StringConditionals.values(attr.getValues()).stream()
      .map(v -> {
        Instant instant = SuppliedDateTime.parse(v);
        return instant == null ? v : SuppliedDateTime.formatDateTime(instant);
      })
      .collect(Collectors.toList());

    return StringConditionals.match(supplied, values, attr.getConditional());
  }
}
