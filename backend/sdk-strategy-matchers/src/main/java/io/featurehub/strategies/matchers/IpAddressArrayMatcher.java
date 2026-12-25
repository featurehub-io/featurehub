package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

import java.util.List;

/**
 * matchers.IP_ADDRESS of the rollout-strategies spec: IPv4 only ({@link Ip4Block}). EQUALS and INCLUDES
 * match if any value's block contains the supplied address (or block); NOT_EQUALS and EXCLUDES if none
 * does. A supplied element that is not an IPv4 address or block (an IPv6 address included) does not
 * {@link #converts convert} and is dropped. For EQUALS and INCLUDES a value that is not an IPv4 address
 * or block (an IPv6 one included) is skipped, so the others can still match, whatever the order. With one
 * among the values, NOT_EQUALS and EXCLUDES never match (matchers.IP_ADDRESS.invalid). Others never match.
 */
public class IpAddressArrayMatcher implements StrategyMatcher {
  /** an IPv4 address or block; an IPv6 or invalid one is dropped */
  @Override
  public boolean converts(String suppliedValue) {
    if (suppliedValue == null) {
      return false;
    }

    try {
      new Ip4Block(suppliedValue);
      return true;
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  @Override
  public boolean match(String suppliedValue, FeatureRolloutStrategyAttribute attr) {
    if (suppliedValue == null || attr.getConditional() == null) {
      return false;
    }

    List<String> values = StringConditionals.values(attr.getValues());

    try {
      switch (attr.getConditional()) {
        case EQUALS:
        case INCLUDES:
          return anyValidContains(values, suppliedValue);
        case NOT_EQUALS:
        case EXCLUDES:
          // an invalid value throws, so they never match
          return !anyContains(values, suppliedValue);
        default:
          return false;
      }
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  /** skips a value that is not an IPv4 address or block; a supplied value that isn't one still never matches */
  private static boolean anyValidContains(List<String> values, String supplied) {
    for (String value : values) {
      final Ip4Block block;

      try {
        block = new Ip4Block(value);
      } catch (IllegalArgumentException e) {
        continue;
      }

      if (block.contains(supplied)) {
        return true;
      }
    }

    return false;
  }

  private static boolean anyContains(List<String> values, String supplied) {
    for (String value : values) {
      if (new Ip4Block(value).contains(supplied)) {
        return true;
      }
    }

    return false;
  }
}
