package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * matchers.NUMBER of the rollout-strategies spec. Numbers are strict (js_conversions.strict_number) and are
 * compared as doubles, so 2.50 equals 2.5 and 1.0 equals 1. A supplied element that is not a number does
 * not {@link #converts convert} and is dropped; values that are not numbers are ignored. INCLUDES, EXCLUDES,
 * STARTS_WITH, ENDS_WITH and REGEX never match: they have no meaning for a number.
 */
public class NumberArrayMatcher implements StrategyMatcher {
  private static final Pattern STRICT_NUMBER = Pattern.compile("^[+-]?[0-9]+(\\.[0-9]+)?$");

  @Override
  public boolean converts(String suppliedValue) {
    return number(suppliedValue) != null;
  }

  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    Double supplied = number(suppliedValue);

    if (supplied == null || attr.getConditional() == null) {
      return false;
    }

    double n = supplied;

    switch (attr.getConditional()) {
      case EQUALS:
        return values(attr.getValues()).stream().anyMatch(v -> n == v);
      case NOT_EQUALS:
        return values(attr.getValues()).stream().noneMatch(v -> n == v);
      case GREATER:
        return values(attr.getValues()).stream().anyMatch(v -> n > v);
      case GREATER_EQUALS:
        return values(attr.getValues()).stream().anyMatch(v -> n >= v);
      case LESS:
        return values(attr.getValues()).stream().anyMatch(v -> n < v);
      case LESS_EQUALS:
        return values(attr.getValues()).stream().anyMatch(v -> n <= v);
      default:
        return false;
    }
  }

  private static List<Double> values(List<Object> values) {
    if (values == null) {
      return List.of();
    }

    return values.stream().map(NumberArrayMatcher::number).filter(Objects::nonNull).collect(Collectors.toList());
  }

  /**
   * strict_number: a finite number, or a string that is exactly an optional sign, digits and an optional
   * fraction. Anything else (a boolean, "1e3", "0x10", " 3", "12abc") is not a number.
   */
  static Double number(Object value) {
    double d;

    if (value instanceof BigDecimal) {
      d = ((BigDecimal) value).doubleValue();
    } else if (value instanceof BigInteger) {
      d = ((BigInteger) value).doubleValue();
    } else if (value instanceof Number) {
      d = ((Number) value).doubleValue();
    } else if (value instanceof String && STRICT_NUMBER.matcher((String) value).matches()) {
      d = Double.parseDouble((String) value);
    } else {
      return null;
    }

    return Double.isFinite(d) ? d : null;
  }
}
