package io.featurehub.edge.strategies;

import io.featurehub.mr.model.RolloutStrategyAttributeConditional;
import io.featurehub.mr.model.RolloutStrategyFieldType;
import io.featurehub.sse.model.FeatureRolloutStrategy;
import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;
import io.featurehub.strategies.matchers.MatcherRepository;
import io.featurehub.strategies.percentage.PercentageCalculator;
import jakarta.inject.Inject;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class ApplyFeature {
  private static final Logger log = LoggerFactory.getLogger(ApplyFeature.class);
  private final PercentageCalculator percentageCalculator;
  private final MatcherRepository matcherRepository;
  private final Clock clock;

  @Inject
  public ApplyFeature(PercentageCalculator percentageCalculator, MatcherRepository matcherRepository) {
    this(percentageCalculator, matcherRepository, Clock.systemUTC());
  }

  /**
   * @param clock the clock used for "now", so tests can fix the time
   */
  public ApplyFeature(PercentageCalculator percentageCalculator, MatcherRepository matcherRepository, Clock clock) {
    this.percentageCalculator = percentageCalculator;
    this.matcherRepository = matcherRepository;
    this.clock = clock;
  }

  public Applied applyFeature(List<FeatureRolloutStrategy> strategies, String key, String featureValueId,
                              ClientContext cac) {
    return applyFeature(strategies, key, featureValueId, cac, clock.instant());
  }

  /**
   * @param now the time to evaluate at: anything clock based ("now") uses this one instant, so a
   *            request's etag and its evaluated values can be worked out from the same moment
   */
  public Applied applyFeature(List<FeatureRolloutStrategy> strategies, String key, String featureValueId,
                              ClientContext cac, Instant now) {
    if (cac != null & strategies != null && !strategies.isEmpty()) {
      Integer percentage = null;
      String percentageKey = null;
      Map<String, Integer> basePercentage = new HashMap<>();
      String defaultPercentageKey = cac.defaultPercentageKey();

      for(FeatureRolloutStrategy rsi : strategies ) {
        // a null percentage is 0, null attributes or percentage attributes are empty
        int rsiPercentage = rsi.getPercentage() == null ? 0 : rsi.getPercentage();
        List<FeatureRolloutStrategyAttribute> attributes = rsi.getAttributes() == null ? List.of() : rsi.getAttributes();
        List<String> percentageAttributes = rsi.getPercentageAttributes() == null ? List.of() : rsi.getPercentageAttributes();

        if (rsiPercentage != 0 && (defaultPercentageKey != null || !percentageAttributes.isEmpty())) {
          // determine what the percentage key is
          String newPercentageKey = determinePercentageKey(cac, percentageAttributes);

          int basePercentageVal = basePercentage.computeIfAbsent(newPercentageKey, (k) -> 0);
          // if we have changed the key or we have never calculated it, calculate it and set the
          // base percentage to null
          if (percentage == null || !newPercentageKey.equals(percentageKey)) {
            percentageKey = newPercentageKey;

            percentage = percentageCalculator.determineClientPercentage(percentageKey,
              featureValueId);
            log.trace("percentage for {} on {} calculated at {}", defaultPercentageKey, key, percentage);
          }

          log.trace("comparing actual {} vs required: {}", percentage, rsiPercentage);
          int useBasePercentage = attributes.isEmpty() ? basePercentageVal : 0;
            // if the percentage is lower than the user's key +
            // id of feature value then apply it
          if (percentage <= (useBasePercentage + rsiPercentage)) {
            if (!attributes.isEmpty()) {
              if (matchAttributes(cac, attributes, now)) {
                return new Applied(true, rsi.getId(), rsi.getValue());
              }
            } else {
              return new Applied(true, rsi.getId(), rsi.getValue());
            }
          }

          // this was only a percentage and had no other attributes
          if (attributes.isEmpty()) {
            basePercentage.put(percentageKey, basePercentage.get(percentageKey) + rsiPercentage);
          }
        }

        if (rsiPercentage == 0 && !attributes.isEmpty()) {
          if (matchAttributes(cac, attributes, now)) {
            return new Applied(true, rsi.getId(), rsi.getValue());
          }
        }
      }
    }

    return Applied.noMatch();
  }

  // This applies the rules as an AND. If at any point it fails it jumps out.
  private boolean matchAttributes(ClientContext cac, List<FeatureRolloutStrategyAttribute> attributes, Instant now) {
    for(FeatureRolloutStrategyAttribute attr : attributes) {
      List<String> suppliedValues = cac.get(attr.getFieldName());

      // a date or date-time the client does not supply (such as "now") is now, in UTC (rollout-strategies
      // spec, algorithm.attributes_match)
      if (suppliedValues == null || suppliedValues.isEmpty()) {
        if (attr.getType() == RolloutStrategyFieldType.DATE) {
          suppliedValues = List.of(DateTimeFormatter.ISO_LOCAL_DATE.format(LocalDate.ofInstant(now, ZoneOffset.UTC)));
        } else if (attr.getType() == RolloutStrategyFieldType.DATETIME) {
          suppliedValues = List.of(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(OffsetDateTime.ofInstant(now, ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS)));
        }
      }

      Object val = attr.getValues();

      // both are null, just check against equals
      if (val == null && suppliedValues == null) {
        if (attr.getConditional() != RolloutStrategyAttributeConditional.EQUALS) {
          return false;
        }

        continue; // skip this one
      }

      // either of them are null, check against not equals as we can't do anything else
      if (val == null || suppliedValues == null) {
        return false;
      }

      // if none of the supplied values match against the associated matcher,
      if (suppliedValues.stream().noneMatch(sv -> matcherRepository.findMatcher(attr).match(sv, attr) )) {
        return false;
      }
    }

    return true;
  }

  /**
   * rollout-strategies spec, algorithm.percentage_key_for: the default key, or each named attribute's
   * value (a list joined with ",") or "<none>" if it has none, joined with "$".
   */
  private String determinePercentageKey(ClientContext cac, List<String> percentageAttributes) {
    if (percentageAttributes.isEmpty()) {
      return cac.defaultPercentageKey();
    }

    return percentageAttributes.stream()
      .map(pa -> {
        List<String> value = cac.get(pa);
        String joined = value == null ? "" : String.join(",", value);
        return joined.isEmpty() ? "<none>" : joined;
      })
      .collect(Collectors.joining("$"));
  }


}
