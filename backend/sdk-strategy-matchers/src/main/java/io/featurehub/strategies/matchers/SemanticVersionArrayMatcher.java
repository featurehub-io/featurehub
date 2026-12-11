package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * matchers.SEMANTIC_VERSION of the rollout-strategies spec. A supplied element that is not a version
 * ({@link SemanticVersion#parse}) does not {@link #converts convert} and is dropped. EQUALS,
 * NOT_EQUALS and the orderings compare it with the values that are versions, by SemVer precedence;
 * INCLUDES and EXCLUDES test it against the values that are ranges ({@link SemanticVersionRange}). Values
 * that are neither are ignored. STARTS_WITH, ENDS_WITH and REGEX never match.
 * <p>
 * "1.2" is 1.2.0 as a version but 1.2.x as a range: EQUALS ["1.2"] matches only 1.2.0, while
 * INCLUDES ["1.2"] matches every 1.2 release.
 */
public class SemanticVersionArrayMatcher implements StrategyMatcher {
  /**
   * Parsing a range takes a dozen regex passes and Edge matches on every request, so parsed ranges are
   * kept. They come from strategies, not from clients, so there are few; the cap only guards against a
   * strategy set that churns.
   */
  static final int RANGE_CACHE_LIMIT = 1024;
  private static final Map<String, Optional<SemanticVersionRange>> rangeCache = new ConcurrentHashMap<>();

  @Override
  public boolean converts(String suppliedValue) {
    return SemanticVersion.parse(suppliedValue) != null;
  }

  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    SemanticVersion supplied = SemanticVersion.parse(suppliedValue);

    if (supplied == null || attr.getConditional() == null) {
      return false;
    }

    switch (attr.getConditional()) {
      case EQUALS:
        return versions(attr).stream().anyMatch(v -> supplied.compareTo(v) == 0);
      case NOT_EQUALS:
        return versions(attr).stream().noneMatch(v -> supplied.compareTo(v) == 0);
      case GREATER:
        return versions(attr).stream().anyMatch(v -> supplied.compareTo(v) > 0);
      case GREATER_EQUALS:
        return versions(attr).stream().anyMatch(v -> supplied.compareTo(v) >= 0);
      case LESS:
        return versions(attr).stream().anyMatch(v -> supplied.compareTo(v) < 0);
      case LESS_EQUALS:
        return versions(attr).stream().anyMatch(v -> supplied.compareTo(v) <= 0);
      case INCLUDES:
        return ranges(attr).stream().anyMatch(r -> r.test(supplied));
      case EXCLUDES:
        return ranges(attr).stream().noneMatch(r -> r.test(supplied));
      default:
        return false;
    }
  }

  private static List<SemanticVersion> versions(FeatureRolloutStrategyAttribute attr) {
    return parsed(attr, SemanticVersion::parse);
  }

  private static List<SemanticVersionRange> ranges(FeatureRolloutStrategyAttribute attr) {
    return parsed(attr, SemanticVersionArrayMatcher::cachedRange);
  }

  static SemanticVersionRange cachedRange(String range) {
    if (range == null) {
      return null;
    }

    Optional<SemanticVersionRange> parsed = rangeCache.get(range);

    if (parsed == null) {
      if (rangeCache.size() >= RANGE_CACHE_LIMIT) {
        rangeCache.clear();
      }

      parsed = Optional.ofNullable(SemanticVersionRange.parse(range));
      rangeCache.put(range, parsed);
    }

    return parsed.orElse(null);
  }

  private static <T> List<T> parsed(FeatureRolloutStrategyAttribute attr, Function<String, T> parser) {
    return StringConditionals.values(attr.getValues()).stream()
      .map(parser)
      .filter(Objects::nonNull)
      .collect(Collectors.toList());
  }
}
