package io.featurehub.strategies.matchers;

import io.featurehub.mr.model.RolloutStrategyAttributeConditional;
import io.featurehub.strategies.regex.JsRegex;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The STRING conditionals of the rollout-strategies spec (matchers.STRING), which DATE and DATETIME also use
 * once they have prepared their strings. Every conditional but NOT_EQUALS and EXCLUDES is true if ANY value
 * satisfies it; NOT_EQUALS and EXCLUDES are true if NO value does (so they are true when there are none).
 */
final class StringConditionals {
  /**
   * Edge matches on every request, so patterns are translated and compiled once and kept, those that never match as
   * empty. They come from strategies, not from clients, so there are few; the cap only guards against a strategy set
   * that churns.
   */
  static final int PATTERN_CACHE_LIMIT = 1024;
  private static final Map<String, Optional<Pattern>> patternCache = new ConcurrentHashMap<>();

  /**
   * How many characters one match may read, about a tenth of a second. A pattern whose time grows with the square of
   * the value's length can still try values of some thousands of characters.
   */
  static final int MATCH_STEP_LIMIT = 10_000_000;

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
   * matchers.regex: the value is the pattern, a JavaScript one without flags ({@link JsRegex}), and it is searched
   * for, not matched against the whole of the supplied value (String.matches would anchor both ends). A pattern that
   * is invalid, or that Java's engine can't run, never matches. Nor does one that takes more than
   * {@link #MATCH_STEP_LIMIT} steps: the admin app refuses slow patterns, but not ones that were saved before it did.
   */
  static boolean found(String pattern, String supplied) {
    Pattern compiled = cachedPattern(pattern);

    try {
      return compiled != null && compiled.matcher(new LimitedText(supplied)).find();
    } catch (TooManySteps e) {
      return false;
    } catch (StackOverflowError e) {
      return false; // Java's engine recurses for each repetition of a group, so a long value can run it out of stack
    }
  }

  static Pattern cachedPattern(String pattern) {
    Optional<Pattern> compiled = patternCache.get(pattern);

    if (compiled == null) {
      if (patternCache.size() >= PATTERN_CACHE_LIMIT) {
        patternCache.clear();
      }

      compiled = Optional.ofNullable(JsRegex.compile(pattern));
      patternCache.put(pattern, compiled);
    }

    return compiled.orElse(null);
  }

  private static final class TooManySteps extends RuntimeException {
    TooManySteps() {
      super(null, null, false, false);
    }
  }

  /** A match can't be interrupted, but it reads a character at every step, so this ends it after too many. */
  private static final class LimitedText implements CharSequence {
    private final String text;
    private int reads;

    LimitedText(String text) {
      this.text = text;
    }

    @Override
    public int length() {
      return text.length();
    }

    @Override
    public char charAt(int index) {
      if (++reads > MATCH_STEP_LIMIT) {
        throw new TooManySteps();
      }

      return text.charAt(index);
    }

    @Override
    public CharSequence subSequence(int start, int end) {
      return text.substring(start, end);
    }

    @Override
    public String toString() {
      return text;
    }
  }
}
