package io.featurehub.strategies.matchers;

import java.math.BigDecimal;

/**
 * Conversions the rollout-strategies spec borrows from JavaScript (js_conversions).
 */
public final class JsValues {
  private JsValues() {}

  /**
   * js_to_string: a value as JavaScript's String() writes it. A whole-number float has no fraction
   * (1.0 is "1"), NaN is "NaN" and the infinities "Infinity" and "-Infinity".
   */
  public static String toString(Object value) {
    if (value == null) {
      return null;
    }

    if (value instanceof Double || value instanceof Float) {
      double d = ((Number) value).doubleValue();

      if (Double.isNaN(d)) {
        return "NaN";
      }

      if (Double.isInfinite(d)) {
        return d > 0 ? "Infinity" : "-Infinity";
      }

      if (d == Math.rint(d) && Math.abs(d) < 1e21) {
        return BigDecimal.valueOf(d).toBigInteger().toString();
      }

      return Double.toString(d);
    }

    if (value instanceof BigDecimal) {
      return toString(((BigDecimal) value).doubleValue());
    }

    return value.toString();
  }
}
