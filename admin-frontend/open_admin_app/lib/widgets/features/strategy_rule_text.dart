import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_utils.dart';

/// A percentage as people write it: 50 rather than 50.0.
String plainPercentage(int percentage) =>
    percentageText(percentage).replaceFirst(RegExp(r'\.0$'), '');

/// The percentage a strategy is limited to, or null if there is none: with rules, 0 is everyone who matches them.
int? limitingPercentage(
  int? percentage,
  List<RolloutStrategyAttribute>? attributes,
) => percentage == 0 && attributes?.isNotEmpty == true ? null : percentage;

/// Who a strategy is for, in plain words: "Country is Thailand, 50% of people". A rule with more than [maxValues] values
/// says how many it leaves out. One that is for nobody in particular says so if [noRules].
String strategyRuleText(
  AppLocalizations l10n, {
  int? percentage,
  List<RolloutStrategyAttribute>? attributes,
  int maxValues = 5,
  bool noRules = true,
}) {
  final rules = (attributes ?? []).map((a) => _rule(l10n, a, maxValues));
  final limit = limitingPercentage(percentage, attributes);
  final share = limit == null
      ? null
      : l10n.rulePercentage(plainPercentage(limit));
  if (rules.isEmpty) {
    return share ?? (noRules ? l10n.tooltipNoRules : '');
  }

  final all = rules.reduce(l10n.ruleAnd);
  final text = share == null ? all : l10n.ruleWithPercentage(all, share);
  return text[0].toUpperCase() + text.substring(1);
}

String _rule(
  AppLocalizations l10n,
  RolloutStrategyAttribute rule,
  int maxValues,
) {
  final field = StrategyAttributeWellKnownNames.values.firstWhereOrNull(
    (n) => n.name == rule.fieldName,
  );
  final values = [
    for (final v in rule.values)
      field == StrategyAttributeWellKnownNames.country &&
              rule.conditional != RolloutStrategyAttributeConditional.REGEX
          ? _country(v.toString())
          : v.toString(),
  ];
  final shown = [
    ...values.take(maxValues),
    if (values.length > maxValues)
      l10n.ruleMoreValues(values.length - maxValues),
  ];

  return l10n
      .ruleCondition(
        switch (field) {
          // inside a sentence
          StrategyAttributeWellKnownNames.userkey =>
            l10n.tooltipUserKey.toLowerCase(),
          StrategyAttributeWellKnownNames.country =>
            l10n.tooltipCountry.toLowerCase(),
          StrategyAttributeWellKnownNames.platform =>
            l10n.tooltipPlatform.toLowerCase(),
          StrategyAttributeWellKnownNames.device =>
            l10n.tooltipDevice.toLowerCase(),
          StrategyAttributeWellKnownNames.version =>
            l10n.tooltipVersion.toLowerCase(),
          _ => rule.fieldName,
        },
        switch (rule.conditional) {
          RolloutStrategyAttributeConditional.EQUALS => l10n.ruleIs,
          RolloutStrategyAttributeConditional.NOT_EQUALS => l10n.ruleIsNot,
          RolloutStrategyAttributeConditional.ENDS_WITH => l10n.ruleEndsWith,
          RolloutStrategyAttributeConditional.STARTS_WITH =>
            l10n.ruleStartsWith,
          RolloutStrategyAttributeConditional.GREATER => l10n.ruleMoreThan,
          RolloutStrategyAttributeConditional.GREATER_EQUALS =>
            l10n.ruleAtLeast,
          RolloutStrategyAttributeConditional.LESS => l10n.ruleLessThan,
          RolloutStrategyAttributeConditional.LESS_EQUALS => l10n.ruleAtMost,
          RolloutStrategyAttributeConditional.INCLUDES => l10n.ruleContains,
          RolloutStrategyAttributeConditional.EXCLUDES =>
            l10n.ruleDoesNotContain,
          RolloutStrategyAttributeConditional.REGEX => l10n.ruleMatches,
        },
        shown.length < 2
            ? shown.join()
            : l10n.ruleOr(
                shown.take(shown.length - 1).join(', '),
                shown.last,
              ),
      )
      .trim();
}

/// new_zealand is New Zealand. What isn't a country, such as a regular expression, stays as it is.
String _country(String value) =>
    StrategyAttributeCountryName.values.any((c) => c.name == value)
    ? value
          .split('_')
          .map((w) => w.isEmpty ? w : w[0].toUpperCase() + w.substring(1))
          .join(' ')
    : value;
