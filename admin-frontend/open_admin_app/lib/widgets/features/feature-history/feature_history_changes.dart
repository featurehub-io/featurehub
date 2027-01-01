import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/strategy_rule_text.dart';

// a longer value isn't written out in a line saying it was changed
const _longest = 60;

/// Which kind of strategy one in a feature value's history is. The history has them all in one list, without their
/// kind, but the server starts the id of each kind but a feature's own with a character that ids have nowhere else.
StrategyTooltipKind historyStrategyKind(RolloutStrategy strategy) =>
    switch (strategy.id?.isNotEmpty == true ? strategy.id![0] : '') {
      '@' => StrategyTooltipKind.application,
      '^' => StrategyTooltipKind.portfolio,
      '!' => StrategyTooltipKind.group,
      _ => StrategyTooltipKind.custom,
    };

/// The strategies of an entry in the order they were checked, which isn't the order the history has them in.
List<RolloutStrategy> historyStrategies(FeatureHistoryValue entry) => [
  for (final kind in StrategyTooltipKind.values)
    ...entry.rolloutStrategies.where((s) => historyStrategyKind(s) == kind),
];

/// What [entry] changed, in plain words. The history only has the whole value as it was after each change, so this
/// compares it with the one [before], which is null for the oldest there is.
List<String> historyChanges(
  AppLocalizations l10n,
  FeatureValueType featureType,
  FeatureHistoryValue? before,
  FeatureHistoryValue entry,
) {
  final type = entry.type ?? featureType;
  final strategies = historyStrategies(entry);

  if (before == null) {
    final value = _short(l10n, type, entry.value) ?? type.name!;
    return [
      // a feature can be older than its history
      entry.version == 1
          ? l10n.changeCreated(value)
          : l10n.changeFirstRecorded(value),
      if (entry.locked) l10n.changeLocked,
      if (entry.retired) l10n.changeRetired,
      for (final s in strategies) _added(l10n, type, s),
    ];
  }

  final typeBefore = before.type ?? featureType;
  final strategiesBefore = historyStrategies(before);
  // entries as old as those without a key don't have the strategies of feature groups either, so one that is only in
  // the entry after them can have been there all along
  final groupsKnown = before.key != null;
  final changes = [
    if (before.key != null && entry.key != null && before.key != entry.key)
      l10n.changeKey(before.key!, entry.key!),
    if (typeBefore != type) l10n.changeType(typeBefore.name!, type.name!),
    if (before.locked != entry.locked)
      entry.locked ? l10n.changeLocked : l10n.changeUnlocked,
    if (before.retired != entry.retired)
      entry.retired ? l10n.changeRetired : l10n.changeNotRetired,
    if (!_sameValue(before.value, entry.value))
      _change(
        _short(l10n, typeBefore, before.value),
        _short(l10n, type, entry.value),
        l10n.changeDefault,
        l10n.changeDefaultLong,
      ),
    for (final s in strategiesBefore)
      if (_find(strategies, s) == null) l10n.changeRemoved(s.name),
    for (final s in strategies)
      ...switch (_find(strategiesBefore, s)) {
        null =>
          historyStrategyKind(s) == StrategyTooltipKind.group && !groupsKnown
              ? const <String>[]
              : [_added(l10n, type, s)],
        final old => _strategyChanges(l10n, typeBefore, type, old, s),
      },
    if (_reordered(strategiesBefore, strategies)) l10n.changeOrder,
  ];
  if (changes.isNotEmpty) return changes;

  // editing a shared strategy makes an entry in everything that uses it, with what the strategy is now in all of them
  final shared = strategies.map(historyStrategyKind).any((k) =>
      k == StrategyTooltipKind.application ||
      k == StrategyTooltipKind.portfolio);
  return [shared ? l10n.changeMaybeShared : l10n.changeNone];
}

String _added(AppLocalizations l10n, FeatureValueType type, RolloutStrategy s) {
  final value = _short(l10n, type, s.value) ?? type.name!;
  final percentage = limitingPercentage(s.percentage, s.attributes);
  return percentage == null
      ? l10n.changeAdded(s.name, value)
      : l10n.changeAddedAt(s.name, '${plainPercentage(percentage)}%', value);
}

List<String> _strategyChanges(
  AppLocalizations l10n,
  FeatureValueType typeBefore,
  FeatureValueType type,
  RolloutStrategy before,
  RolloutStrategy after,
) {
  // every entry has the name and rules a shared strategy had when it was read, not when it was saved, so a difference
  // is not from this change
  final shared = switch (historyStrategyKind(after)) {
    StrategyTooltipKind.application || StrategyTooltipKind.portfolio => true,
    _ => false,
  };
  int? limit(RolloutStrategy s) =>
      limitingPercentage(s.percentage, (shared ? after : s).attributes);
  String percentage(RolloutStrategy s) => switch (limit(s)) {
    null => l10n.changeNoPercentage,
    final p => '${plainPercentage(p)}%',
  };

  return [
    if (!shared && before.name != after.name)
      l10n.changeRenamed(before.name, after.name),
    if (limit(before) != limit(after))
      l10n.changeStrategy(after.name, percentage(before), percentage(after)),
    if (!_sameValue(before.value, after.value))
      _change(
        _short(l10n, typeBefore, before.value),
        _short(l10n, type, after.value),
        (a, b) => l10n.changeStrategy(after.name, a, b),
        l10n.changeStrategyValueLong(after.name),
      ),
    if (!shared && !_sameRules(before, after))
      l10n.changeStrategyRules(after.name),
  ];
}

RolloutStrategy? _find(List<RolloutStrategy> strategies, RolloutStrategy one) =>
    strategies.firstWhereOrNull(
      (s) => one.id == null ? s.name == one.name : s.id == one.id,
    );

/// whether those that are in both have changed places. Only those of one kind can.
bool _reordered(List<RolloutStrategy> before, List<RolloutStrategy> after) {
  final kept = [
    for (final s in before)
      if (_find(after, s) != null) s.id ?? s.name,
  ];
  final now = [
    for (final s in after)
      if (_find(before, s) != null) s.id ?? s.name,
  ];
  return !const ListEquality<String>().equals(kept, now);
}

String _change(
  String? before,
  String? after,
  String Function(String, String) fromTo,
  String changed,
) => before == null || after == null || before == after
    ? changed
    : fromTo(before, after);

bool _sameValue(dynamic a, dynamic b) =>
    // no value is not the same as empty text
    a == null || b == null || a is num && b is num
    ? a == b
    : a.toString() == b.toString();

/// a value on one line, or null if it is too long for that
String? _short(AppLocalizations l10n, FeatureValueType type, dynamic value) {
  // text left in a flag when the feature's type was changed
  if (type == FeatureValueType.BOOLEAN && value is String) return value;
  final text = FeatureValuePill.textOf(l10n, type, value);
  return text.length > _longest ? null : text;
}

bool _sameRules(RolloutStrategy a, RolloutStrategy b) {
  List<Object?> rules(RolloutStrategy s) => [
    for (final r in s.attributes ?? <RolloutStrategyAttribute>[])
      [r.fieldName, r.conditional, r.type, r.values],
    s.percentageAttributes ?? const [],
  ];
  return const DeepCollectionEquality().equals(rules(a), rules(b));
}
