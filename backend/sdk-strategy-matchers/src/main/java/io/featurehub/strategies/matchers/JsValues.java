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

      return numberToString(d);
    }

    if (value instanceof BigDecimal) {
      return toString(((BigDecimal) value).doubleValue());
    }

    return value.toString();
  }

  /**
   * ECMAScript Number::toString for a finite number that is not a whole one below 1e21: the shortest
   * digits that round-trip, plainly between 1e-7 and 1e21 (0.0001), else in exponent form (1e-7, 1.5e+21).
   */
  private static String numberToString(double d) {
    String sign = d < 0 ? "-" : "";
    BigDecimal bd = new BigDecimal(Double.toString(Math.abs(d))).stripTrailingZeros();
    String digits = bd.unscaledValue().toString();
    int k = digits.length();
    int n = k - bd.scale(); // the value is 0.digits x 10^n

    if (k <= n && n <= 21) {
      return sign + digits + "0".repeat(n - k);
    }

    if (0 < n && n <= 21) {
      return sign + digits.substring(0, n) + "." + digits.substring(n);
    }

    if (-6 < n && n <= 0) {
      return sign + "0." + "0".repeat(-n) + digits;
    }

    int e = n - 1;
    String mantissa = k == 1 ? digits : digits.charAt(0) + "." + digits.substring(1);
    return sign + mantissa + "e" + (e < 0 ? "-" : "+") + Math.abs(e);
  }
}
