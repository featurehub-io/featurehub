package io.featurehub.strategies.matchers;

import io.featurehub.sse.model.FeatureRolloutStrategyAttribute;

import java.util.List;

/**
 * matchers.IP_ADDRESS of the rollout-strategies spec: IPv4 only ({@link Ip4Block}). EQUALS and INCLUDES
 * match if any value's block contains the supplied address (or block); NOT_EQUALS and EXCLUDES if none
 * does. The values are tried in order, and an invalid address or block, or an IPv6 address, met before a
 * match makes the attribute not match, whatever the conditional. Others never match.
 */
public class IpAddressArrayMatcher implements StrategyMatcher {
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
          return anyContains(values, suppliedValue);
        case NOT_EQUALS:
        case EXCLUDES:
          return !anyContains(values, suppliedValue);
        default:
          return false;
      }
    } catch (IllegalArgumentException e) {
      return false;
    }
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
