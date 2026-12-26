import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';

/// Stands for a value a point has not got to yet, when what it was before isn't known any more.
class NotYet {
  const NotYet();
}

/// What a strategy serves at one moment.
class StrategyState {
  final ScheduledRolloutTargetType type;
  final String ref;
  final String? name;

  /// 0 to 1000000. For an application or portfolio strategy it is the override: null leaves the strategy's own.
  final int? percentage;
  final Object? value;

  /// false when what it was then isn't known any more
  final bool percentageKnown;

  const StrategyState(
    this.type,
    this.ref, {
    this.name,
    this.percentage,
    this.value,
    this.percentageKnown = true,
  });

  bool sameAs(StrategyState? other) =>
      other != null &&
      other.percentage == percentage &&
      other.percentageKnown == percentageKnown &&
      other.value == value;
}

/// What a feature serves in the environment at one moment: its default value, and its strategies in order.
class FeatureState {
  final Object? value;
  final List<StrategyState> strategies;

  const FeatureState(this.value, this.strategies);

  /// as it is in the environment now
  factory FeatureState.of(FeatureValue fv) => FeatureState(fv.value, [
    for (final s in fv.rolloutStrategies ?? const <RolloutStrategy>[])
      StrategyState(
        ScheduledRolloutTargetType.FV_INLINE,
        s.id ?? '',
        name: s.name,
        percentage: s.percentage,
        value: s.value,
      ),
    for (final s
        in fv.rolloutStrategyInstances ?? const <RolloutStrategyInstance>[])
      StrategyState(
        ScheduledRolloutTargetType.FV_APP_LINK,
        s.strategyId,
        name: s.name,
        percentage: s.percentageOverride,
        value: s.value,
      ),
    for (final s
        in fv.portfolioStrategyInstances ?? const <RolloutStrategyInstance>[])
      StrategyState(
        ScheduledRolloutTargetType.FV_PORTFOLIO_LINK,
        s.strategyId,
        name: s.name,
        percentage: s.percentageOverride,
        value: s.value,
      ),
    for (final s
        in fv.featureGroupStrategies ?? const <ThinGroupRolloutStrategy>[])
      if (s.featureGroupId != null)
        StrategyState(
          ScheduledRolloutTargetType.FG_VALUE,
          s.featureGroupId!,
          name: s.name,
          value: s.value,
        ),
  ]);

  factory FeatureState.after(ScheduledRolloutPreviewPoint point) =>
      FeatureState(point.value, [
        for (final s in point.strategies)
          StrategyState(
            s.type,
            s.strategyRef,
            name: s.name,
            percentage: s.percentage,
            value: s.value,
          ),
      ]);

  StrategyState? strategy(ScheduledRolloutTargetType type, String ref) =>
      strategies.firstWhereOrNull((s) => s.type == type && s.ref == ref);
}

/// Everything the scheduled rollout covers, from one point until the next.
class RolloutFrame {
  /// the point it starts at, or null for how things are now
  final DateTime? at;

  /// by feature value id
  final Map<String, FeatureState> states;
  final FeatureStates previous;
  final List<String> problems;

  /// whether it is how things are now
  final bool isNow;

  const RolloutFrame(
    this.at,
    this.states,
    this.previous,
    this.problems, {
    this.isNow = false,
  });

  bool valueChanged(String featureValueId) =>
      previous[featureValueId] != null &&
      previous[featureValueId]!.value != states[featureValueId]?.value;

  bool strategyChanged(String featureValueId, StrategyState strategy) =>
      previous[featureValueId] != null &&
      !strategy.sameAs(
        previous[featureValueId]!.strategy(strategy.type, strategy.ref),
      );
}

typedef FeatureStates = Map<String, FeatureState>;

/// How things are [now], and then after each point, in order. A point that leaves a feature alone shows it as the
/// point before did. For a scheduled rollout that has started, [past] is what comes before, and [nowAt] the point it
/// is at.
List<RolloutFrame> framesOf(
  FeatureStates now,
  ScheduledRolloutPreview? preview, {
  List<RolloutFrame> past = const [],
  DateTime? nowAt,
}) {
  final frames = [
    ...past,
    RolloutFrame(
      nowAt,
      now,
      past.lastOrNull?.states ?? const {},
      const [],
      isNow: true,
    ),
  ];
  if (preview == null) return frames;

  final after = <DateTime, Map<String, ScheduledRolloutPreviewPoint>>{};
  for (final fv in preview.featureValues) {
    for (final point in fv.points) {
      (after[point.at.toUtc()] ??= {})[fv.featureValueId] = point;
    }
  }

  for (final at in after.keys.sorted((a, b) => a.compareTo(b))) {
    final changed = after[at]!;
    final before = frames.last.states;
    frames.add(
      RolloutFrame(
        at,
        {
          ...before,
          for (final e in changed.entries) e.key: FeatureState.after(e.value),
        },
        before,
        [for (final p in changed.values) ...p.problems.map((r) => r.message)],
      ),
    );
  }
  return frames;
}
