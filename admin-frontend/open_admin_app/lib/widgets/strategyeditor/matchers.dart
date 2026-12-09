import 'package:mrapi/api.dart';

/// The conditionals that can never match a value of [type], whatever the
/// values: the rollout strategy specification (featurehub-sdk-docs,
/// specs/rollout-strategies.yaml, matchers) has them always evaluate to false,
/// so a rule using one switches nothing on. The editor never offers them.
bool conditionalNeverMatches(RolloutStrategyFieldType? type,
    RolloutStrategyAttributeConditional? conditional) {
  if (type == null || conditional == null) return false;

  switch (type) {
    case RolloutStrategyFieldType.BOOLEAN:
      return conditional != RolloutStrategyAttributeConditional.EQUALS &&
          conditional != RolloutStrategyAttributeConditional.NOT_EQUALS;
    case RolloutStrategyFieldType.NUMBER:
      return const [
        RolloutStrategyAttributeConditional.INCLUDES,
        RolloutStrategyAttributeConditional.EXCLUDES,
        RolloutStrategyAttributeConditional.STARTS_WITH,
        RolloutStrategyAttributeConditional.ENDS_WITH,
        RolloutStrategyAttributeConditional.REGEX,
      ].contains(conditional);
    case RolloutStrategyFieldType.SEMANTIC_VERSION:
      return const [
        RolloutStrategyAttributeConditional.STARTS_WITH,
        RolloutStrategyAttributeConditional.ENDS_WITH,
        RolloutStrategyAttributeConditional.REGEX,
      ].contains(conditional);
    case RolloutStrategyFieldType.IP_ADDRESS:
      return const [
        RolloutStrategyAttributeConditional.GREATER,
        RolloutStrategyAttributeConditional.GREATER_EQUALS,
        RolloutStrategyAttributeConditional.LESS,
        RolloutStrategyAttributeConditional.LESS_EQUALS,
        RolloutStrategyAttributeConditional.STARTS_WITH,
        RolloutStrategyAttributeConditional.ENDS_WITH,
        RolloutStrategyAttributeConditional.REGEX,
      ].contains(conditional);
    default:
      return false;
  }
}

/// True for an IP_ADDRESS value that is IPv6: the specification never matches
/// IPv6, and MR no longer accepts a new one. An IPv4 address or range never
/// contains a ':'.
bool ipValueIsIpv6(Object? value) => value != null && value.toString().contains(':');

/// True if any rule in [attributes] can never match: its conditional never
/// matches its type, or it is an IP_ADDRESS rule with an IPv6 value. Such a
/// strategy can no longer be updated until the rule is fixed.
bool strategyHasRuleThatNeverMatches(
    List<RolloutStrategyAttribute>? attributes) {
  return (attributes ?? []).any((a) =>
      conditionalNeverMatches(a.type, a.conditional) ||
      (a.type == RolloutStrategyFieldType.IP_ADDRESS &&
          a.values.any(ipValueIsIpv6)));
}

List<RolloutStrategyAttributeConditional> defineMatchers(
    RolloutStrategyFieldType? attributeType,
    StrategyAttributeWellKnownNames? wellKnown) {
  final equalsOnlyMatchers = <RolloutStrategyAttributeConditional>[
    RolloutStrategyAttributeConditional.EQUALS,
    RolloutStrategyAttributeConditional.NOT_EQUALS,
    RolloutStrategyAttributeConditional.EXCLUDES,
    RolloutStrategyAttributeConditional.INCLUDES
  ];

  final booleanMatchers = <RolloutStrategyAttributeConditional>[
    RolloutStrategyAttributeConditional.EQUALS,
    RolloutStrategyAttributeConditional.NOT_EQUALS,
  ];

  final semanticVersionMatchers = <RolloutStrategyAttributeConditional>[
    RolloutStrategyAttributeConditional.EQUALS,
    RolloutStrategyAttributeConditional.NOT_EQUALS,
    RolloutStrategyAttributeConditional.LESS,
    RolloutStrategyAttributeConditional.LESS_EQUALS,
    RolloutStrategyAttributeConditional.GREATER,
    RolloutStrategyAttributeConditional.GREATER_EQUALS
  ];

  final userkeyMatchers = <RolloutStrategyAttributeConditional>[
    RolloutStrategyAttributeConditional.EQUALS,
    RolloutStrategyAttributeConditional.NOT_EQUALS,
    RolloutStrategyAttributeConditional.ENDS_WITH,
    RolloutStrategyAttributeConditional.STARTS_WITH,
    RolloutStrategyAttributeConditional.REGEX,
    RolloutStrategyAttributeConditional.EXCLUDES,
    RolloutStrategyAttributeConditional.INCLUDES
  ];

  final stringMatchers = <RolloutStrategyAttributeConditional>[
    RolloutStrategyAttributeConditional.EQUALS,
    RolloutStrategyAttributeConditional.NOT_EQUALS,
    RolloutStrategyAttributeConditional.ENDS_WITH,
    RolloutStrategyAttributeConditional.STARTS_WITH,
    RolloutStrategyAttributeConditional.LESS,
    RolloutStrategyAttributeConditional.LESS_EQUALS,
    RolloutStrategyAttributeConditional.GREATER,
    RolloutStrategyAttributeConditional.GREATER_EQUALS,
    RolloutStrategyAttributeConditional.EXCLUDES,
    RolloutStrategyAttributeConditional.INCLUDES,
    RolloutStrategyAttributeConditional.REGEX,
  ];

  final numberMatchers = <RolloutStrategyAttributeConditional>[
    RolloutStrategyAttributeConditional.EQUALS,
    RolloutStrategyAttributeConditional.NOT_EQUALS,
    RolloutStrategyAttributeConditional.LESS,
    RolloutStrategyAttributeConditional.LESS_EQUALS,
    RolloutStrategyAttributeConditional.GREATER,
    RolloutStrategyAttributeConditional.GREATER_EQUALS,
  ];

  final ipAddressMatchers = <RolloutStrategyAttributeConditional>[
    RolloutStrategyAttributeConditional.EQUALS,
    RolloutStrategyAttributeConditional.NOT_EQUALS,
    RolloutStrategyAttributeConditional.EXCLUDES,
    RolloutStrategyAttributeConditional.INCLUDES,
  ];

  // rollout-strategies 2.0.0 normalises a date or date-time to UTC (its
  // ISO-8601 form) and then matches it as a string, so dates are offered every
  // string conditional
  final dateMatchers = stringMatchers;

  if (wellKnown != null) {
    if (wellKnown == StrategyAttributeWellKnownNames.country ||
        wellKnown == StrategyAttributeWellKnownNames.device ||
        wellKnown == StrategyAttributeWellKnownNames.platform) {
      return equalsOnlyMatchers;
    }

    if (wellKnown == StrategyAttributeWellKnownNames.version) {
      return semanticVersionMatchers;
    }

    if (wellKnown == StrategyAttributeWellKnownNames.userkey) {
      return userkeyMatchers;
    }
  } else if (attributeType == RolloutStrategyFieldType.BOOLEAN) {
    return booleanMatchers;
  } else if (attributeType == RolloutStrategyFieldType.STRING) {
    return stringMatchers;
  } else if (attributeType == RolloutStrategyFieldType.DATE ||
      attributeType == RolloutStrategyFieldType.DATETIME) {
    return dateMatchers;
  } else if (attributeType == RolloutStrategyFieldType.NUMBER) {
    return numberMatchers;
  } else if (attributeType == RolloutStrategyFieldType.SEMANTIC_VERSION) {
    return semanticVersionMatchers;
  } else if (attributeType == RolloutStrategyFieldType.IP_ADDRESS) {
    return ipAddressMatchers;
  }

  return equalsOnlyMatchers;
}
