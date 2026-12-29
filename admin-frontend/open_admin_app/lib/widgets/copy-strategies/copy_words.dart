import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_strategies_bloc.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/strategyeditor/transform_strategy_conditions.dart';

/// "QA, Staging and Production"
String listed(AppLocalizations l10n, List<String> names) => names.length < 2
    ? names.join()
    : l10n.copyListAnd(
        names.sublist(0, names.length - 1).join(l10n.copyListSeparator),
        names.last,
      );

String valueWords(
  AppLocalizations l10n,
  FeatureValueType type,
  Object? value,
) => FeatureValuePill.textOf(
  l10n,
  type,
  value is num ? editableText(value) : value,
);

/// a value, and the percentage who get it if it isn't everyone it is for
String valueAt(
  AppLocalizations l10n,
  FeatureValueType type,
  Object? value,
  int? percentage,
) {
  final words = valueWords(l10n, type, value);
  return percentage == null
      ? words
      : l10n.copyValueAt(words, percentText(percentage));
}

/// how many of a rule's values are named in [strategyInShort]
const _valuesInShort = 2;

/// What a strategy gives and who to, on one line: "ON at 20% · Country equals thailand". Without a [type] there is
/// no one value to say, as with a feature group.
String strategyInShort(
  AppLocalizations l10n,
  SourceStrategy strategy,
  FeatureValueType? type,
) {
  final percentage = strategy.percentage;
  return [
    if (type != null)
      valueAt(l10n, type, strategy.value, percentage)
    else if (percentage != null)
      '${percentText(percentage)}%',
    for (final a in strategy.attributes) ruleInShort(l10n, a),
  ].join(' · ');
}

/// one rule of a strategy, such as "Country equals thailand"
String ruleInShort(AppLocalizations l10n, RolloutStrategyAttribute rule) {
  final known = StrategyAttributeWellKnownNamesExtension.fromJson(
    rule.fieldName,
  );
  final name = switch (known) {
    StrategyAttributeWellKnownNames.userkey => l10n.tooltipUserKey,
    StrategyAttributeWellKnownNames.country => l10n.tooltipCountry,
    StrategyAttributeWellKnownNames.platform => l10n.tooltipPlatform,
    StrategyAttributeWellKnownNames.device => l10n.tooltipDevice,
    StrategyAttributeWellKnownNames.version => l10n.tooltipVersion,
    _ => rule.fieldName,
  };
  // conditions aren't translated anywhere, as they are the SDKs' own words
  final condition = transformStrategyAttributeConditionalValueToString(
    rule.conditional,
    known,
  );
  final values = rule.values
      .map(
        (v) => known == StrategyAttributeWellKnownNames.country
            ? '$v'.replaceAll('_', ' ')
            : '$v',
      )
      .toList();
  final more = values.length - _valuesInShort;
  return [
    name,
    condition,
    values.take(_valuesInShort).join(l10n.copyListSeparator),
    if (more > 0) '+$more',
  ].join(' ');
}

/// A kind of strategy without the word "strategy", as everything on the page is one.
String kindInShort(AppLocalizations l10n, StrategyTooltipKind kind) =>
    switch (kind) {
      StrategyTooltipKind.custom => l10n.strategyKindCustom,
      StrategyTooltipKind.application => l10n.strategyKindApplication,
      StrategyTooltipKind.portfolio => l10n.strategyKindPortfolio,
      StrategyTooltipKind.group => l10n.copyKindGroup,
    };

/// what a kind of strategy is, for those who don't know
String aboutKind(AppLocalizations l10n, StrategyTooltipKind kind) =>
    switch (kind) {
      StrategyTooltipKind.custom => l10n.copyAboutFeatureStrategy,
      StrategyTooltipKind.application => l10n.copyAboutApplicationStrategy,
      StrategyTooltipKind.portfolio => l10n.copyAboutPortfolioStrategy,
      StrategyTooltipKind.group => l10n.copyAboutGroupStrategy,
    };

String problemWords(AppLocalizations l10n, CellProblem problem) =>
    switch (problem) {
      CellProblem.notANumber => l10n.rolloutNotANumber,
      CellProblem.notJson => l10n.rolloutNotJson,
      CellProblem.notAPercentage => l10n.rolloutNotAPercentage,
      CellProblem.over100 => l10n.copyOver100,
    };

/// what copying a strategy means for the people in [environment]
String noteOn(AppLocalizations l10n, CopyCell cell, String environment) {
  final value = valueWords(l10n, cell.type, cell.value);
  final had = cell.existing;
  if (cell.leftOut == LeftOut.unchanged) {
    return l10n.copyNoteUnchanged(environment);
  }
  if (cell.retired) return l10n.copyNoteRetired(environment);
  if (had != null) {
    return l10n.copyNoteWas(
      valueAt(l10n, cell.type, had.value, had.percentage),
    );
  }
  if (cell.nobody) return l10n.copyNoteNobody;
  if (cell.sameAsEveryoneElse) {
    return switch (cell.checkedBefore) {
      final later? => l10n.copyNoteCheckedBefore(later, value),
      null => l10n.copyNoteSame,
    };
  }
  if (cell.noLimit) {
    return l10n.copyNoteNoLimit(
      value,
      valueWords(l10n, cell.type, cell.everyoneElse),
    );
  }
  final percentage = cell.percentage;
  final some = percentage != null && percentage < 1000000;
  return switch ((cell.source.targeted, some)) {
    (true, true) => l10n.copyNoteSomeMatching(percentText(percentage!), value),
    (true, false) => l10n.copyNoteMatching(value),
    (false, true) => l10n.copyNoteSome(percentText(percentage!), value),
    (false, false) => l10n.copyNoteEveryone(value),
  };
}

/// why something isn't copied to [environment]
String leftOutWords(AppLocalizations l10n, LeftOut why, String environment) =>
    switch (why) {
      LeftOut.locked => l10n.copyLeftLocked(environment),
      LeftOut.clash => l10n.copyLeftClash(environment),
      LeftOut.kept => l10n.copyLeftKept(environment),
      LeftOut.skipped => l10n.copyLeftSkipped,
      LeftOut.unchanged => l10n.copyLeftUnchanged(environment),
      LeftOut.noValue => l10n.copyLeftNoValue(environment),
      LeftOut.groupIncomplete => l10n.copyLeftGroupIncomplete,
      LeftOut.groupLeft => l10n.copyLeftGroupLeft,
      LeftOut.groupLocked => l10n.copyLeftGroupLocked(environment),
    };

bool isLock(LeftOut why) => why == LeftOut.locked || why == LeftOut.groupLocked;

/// each reason an environment wasn't copied to
List<String> failureWords(
  AppLocalizations l10n,
  CopyOutcome outcome,
  CopyData data,
) {
  if (outcome.uncertain) return [l10n.copyUncertainWhy];
  if (outcome.reasons.isEmpty) return [l10n.copyFailedUnknown];
  return {
    for (final r in outcome.reasons)
      switch ((r.code, _about(r, data))) {
        (CopyStrategiesRefusalCode.CHANGED, final name?) =>
          l10n.copyFailedChanged(name),
        (CopyStrategiesRefusalCode.LOCKED, final name?) =>
          l10n.copyFailedLocked(name),
        (CopyStrategiesRefusalCode.MISSING, final name?) =>
          l10n.copyFailedMissing(name),
        (CopyStrategiesRefusalCode.CHANGED, null) =>
          l10n.copyFailedChangedSomething,
        _ => r.message,
      },
  }.toList();
}

String? _about(CopyStrategiesRefusalReason reason, CopyData data) {
  if (reason.featureId case final id?) return data.feature(id)?.name;
  for (final g in data.groups) {
    if (g.id == reason.featureGroupId) return g.name;
  }
  return null;
}
