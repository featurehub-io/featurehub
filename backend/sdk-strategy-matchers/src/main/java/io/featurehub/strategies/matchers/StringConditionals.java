package io.featurehub.strategies.matchers;

import io.featurehub.mr.model.RolloutStrategyAttributeConditional;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import java.util.stream.Collectors;

/**
 * The STRING conditionals of the rollout-strategies spec (matchers.STRING), which DATE and DATETIME also use
 * once they have prepared their strings. Every conditional but NOT_EQUALS and EXCLUDES is true if ANY value
 * satisfies it; NOT_EQUALS and EXCLUDES are true if NO value does (so they are true when there are none).
 */
final class StringConditionals {
  private StringConditionals() {}

  /**
   * @return the attribute's values as strings (js_to_string), nulls dropped
   */
  static List<String> values(List<Object> values) {
    if (values == null) {
      return List.of();
    }

    return values.stream().filter(Objects::nonNull).map(JsValues::toString).collect(Collectors.toList());
  }

  static boolean match(String supplied, List<String> values, RolloutStrategyAttributeConditional conditional) {
    if (supplied == null || conditional == null) {
      return false;
    }

    switch (conditional) {
      case EQUALS:
        return values.stream().anyMatch(supplied::equals);
      case NOT_EQUALS:
        return values.stream().noneMatch(supplied::equals);
      case STARTS_WITH:
        return values.stream().anyMatch(supplied::startsWith);
      case ENDS_WITH:
        return values.stream().anyMatch(supplied::endsWith);
      case INCLUDES:
        return values.stream().anyMatch(supplied::contains);
      case EXCLUDES:
        return values.stream().noneMatch(supplied::contains);
      // String.compareTo orders by UTF-16 code unit, as JavaScript does
      case GREATER:
        return values.stream().anyMatch(v -> supplied.compareTo(v) > 0);
      case GREATER_EQUALS:
        return values.stream().anyMatch(v -> supplied.compareTo(v) >= 0);
      case LESS:
        return values.stream().anyMatch(v -> supplied.compareTo(v) < 0);
      case LESS_EQUALS:
        return values.stream().anyMatch(v -> supplied.compareTo(v) <= 0);
      case REGEX:
        return values.stream().anyMatch(v -> found(v, supplied));
    }

    return false;
  }

  /**
   * matchers.regex: the value is the pattern and it is searched for, not matched against the whole of the
   * supplied value (String.matches would anchor both ends). An invalid pattern never matches.
   */
  static boolean found(String pattern, String supplied) {
    try {
      return Pattern.compile(pattern).matcher(supplied).find();
    } catch (PatternSyntaxException e) {
      return false;
    }
  }
}
