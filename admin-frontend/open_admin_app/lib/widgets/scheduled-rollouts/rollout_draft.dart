import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';

/// 100%, as percentages are stored
const everyone = 1000000;

/// What a point changes a target to. Setting something to null isn't the same as leaving it alone.
class DraftStep {
  final bool setsValue;
  final Object? value;
  final bool setsPercentage;
  final int? percentage;

  const DraftStep({
    this.setsValue = false,
    this.value,
    this.setsPercentage = false,
    this.percentage,
  });

  bool get isEmpty => !setsValue && !setsPercentage;

  factory DraftStep.of(ScheduledRolloutStep step) => DraftStep(
    setsValue: step.value != null,
    value: step.value?.set_,
    setsPercentage: step.percentage != null,
    percentage: step.percentage?.set_,
  );

  ScheduledRolloutStep at(DateTime at) => ScheduledRolloutStep(
    at: at,
    value: setsValue ? ScheduledRolloutValueChange(set_: value) : null,
    percentage: setsPercentage
        ? ScheduledRolloutPercentageChange(set_: percentage)
        : null,
  );
}

/// Which features are in which feature groups: each a group's id and a feature's key.
typedef GroupMembers = Set<(String?, String)>;

/// Something a feature value has that can be changed: its default value, or one of its strategies.
class DraftTarget {
  final String? id;
  final ScheduledRolloutTargetType type;
  final String? ref;
  final String? name;

  /// whether the strategy or group is still there to change
  final bool missing;

  /// what it is changed to, by point (UTC)
  final Map<DateTime, DraftStep> steps;

  DraftTarget(
    this.type,
    this.ref, {
    this.id,
    this.name,
    this.missing = false,
    Map<DateTime, DraftStep>? steps,
  }) : steps = steps ?? {};

  bool get hasPercentage =>
      type != ScheduledRolloutTargetType.FV_DEFAULT &&
      type != ScheduledRolloutTargetType.FG_VALUE;

  /// a shared strategy's own percentage can be overridden, and the override taken away
  bool get percentageIsOverride =>
      type == ScheduledRolloutTargetType.FV_APP_LINK ||
      type == ScheduledRolloutTargetType.FV_PORTFOLIO_LINK;
}

class DraftFeatureValue {
  final String id;
  final String key;
  final String name;

  /// null when the feature isn't in the environment any more (it was archived), so nothing about it can be changed
  final FeatureValueType? type;
  final bool locked;
  final FeatureState now;
  bool unlock;
  bool relockAtEnd;
  final List<DraftTarget> targets;

  DraftFeatureValue({
    required this.id,
    required this.key,
    required this.name,
    required this.type,
    required this.locked,
    required this.now,
    this.unlock = false,
    this.relockAtEnd = false,
    required this.targets,
  });

  /// everything [fv] has that can be changed, with what [existing] already does to it
  factory DraftFeatureValue.from(
    FeatureValue fv,
    Feature feature, [
    ScheduledRolloutFeatureValue? existing,
    GroupMembers groups = const {},
  ]) {
    final now = FeatureState.of(fv);
    DraftTarget target(
      ScheduledRolloutTargetType type,
      String? ref, [
      String? name,
    ]) {
      final had = existing?.targets.firstWhereOrNull(
        (t) => t.type == type && t.strategyRef == ref,
      );
      return DraftTarget(
        type,
        ref,
        id: had?.id,
        name: name,
        steps: _steps(had),
      );
    }

    final targets = [
      target(ScheduledRolloutTargetType.FV_DEFAULT, null),
      for (final s in now.strategies) target(s.type, s.ref, s.name),
    ];
    // a group without a strategy serves nothing, so it isn't among them, but its value can still be changed
    for (final t in existing?.targets ?? const <ScheduledRolloutTarget>[]) {
      if (t.type == ScheduledRolloutTargetType.FG_VALUE &&
          groups.contains((t.strategyRef, feature.key)) &&
          !targets.any((d) => d.type == t.type && d.ref == t.strategyRef)) {
        targets.add(target(t.type, t.strategyRef, t.strategyName));
      }
    }
    return DraftFeatureValue(
      id: fv.id!,
      key: feature.key,
      name: feature.name,
      type: feature.valueType,
      locked: fv.locked,
      now: now,
      unlock: existing?.unlock ?? false,
      relockAtEnd: existing?.relockAtEnd ?? false,
      targets: [
        ...targets,
        // one whose strategy has gone does nothing, but what it did stays until someone takes it out
        for (final t in existing?.targets ?? const <ScheduledRolloutTarget>[])
          if (!targets.any((d) => d.type == t.type && d.ref == t.strategyRef))
            _missing(t),
      ],
    );
  }

  factory DraftFeatureValue.gone(ScheduledRolloutFeatureValue existing) =>
      DraftFeatureValue(
        id: existing.featureValueId,
        key: existing.featureKey,
        name: existing.featureKey,
        type: null,
        locked: false,
        now: const FeatureState(null, []),
        unlock: existing.unlock,
        relockAtEnd: existing.relockAtEnd,
        targets: existing.targets.map(_missing).toList(),
      );

  static DraftTarget _missing(ScheduledRolloutTarget t) => DraftTarget(
    t.type,
    t.strategyRef,
    id: t.id,
    name: t.strategyName,
    missing: true,
    steps: _steps(t),
  );

  static Map<DateTime, DraftStep> _steps(ScheduledRolloutTarget? target) => {
    for (final s in target?.steps ?? const <ScheduledRolloutStep>[])
      s.at.toUtc(): DraftStep.of(s),
  };

  /// the same changes, as something new and without what is no longer there
  DraftFeatureValue copied() => DraftFeatureValue(
    id: id,
    key: key,
    name: name,
    type: type,
    locked: locked,
    now: now,
    unlock: unlock,
    relockAtEnd: relockAtEnd,
    targets: [
      for (final t in targets)
        if (!t.missing)
          DraftTarget(t.type, t.ref, name: t.name, steps: {...t.steps}),
    ],
  );

  bool get changes => targets.any((t) => t.steps.isNotEmpty);
}

enum DraftProblem { noName, noFeatures, featureUnchanged, pointEmpty }

/// A scheduled rollout while it is being edited.
class RolloutDraft {
  final String environmentId;
  final ScheduledRollout? existing;
  String name;
  String description;
  final String? timeZone;
  final List<DraftFeatureValue> featureValues;
  final Set<DateTime> _points;

  RolloutDraft._(
    this.environmentId,
    this.existing,
    this.name,
    this.description,
    this.timeZone,
    this.featureValues,
    this._points,
  );

  factory RolloutDraft.create(String environmentId, {String? timeZone}) =>
      RolloutDraft._(environmentId, null, '', '', timeZone, [], {});

  factory RolloutDraft.edit(
    ScheduledRollout rollout,
    EnvironmentFeaturesResult environment, {
    GroupMembers groups = const {},
  }) {
    return RolloutDraft._(
      rollout.environmentId,
      rollout,
      rollout.name,
      rollout.description ?? '',
      rollout.timeZone,
      [
        for (final covered in rollout.featureValues)
          _covered(covered, environment, groups),
      ],
      {for (final p in rollout.points) p.toUtc()},
    );
  }

  /// A new draft that does what [rollout] does. What is no longer there is left out, and goes in [leftOut] with the
  /// name of its feature. If its time has gone, it starts at [start], with its points as far apart as they were.
  factory RolloutDraft.copy(
    ScheduledRollout rollout,
    EnvironmentFeaturesResult environment, {
    required String name,
    required DateTime now,
    required DateTime start,
    required List<(String, DraftTarget?)> leftOut,
    GroupMembers groups = const {},
  }) {
    final features = <DraftFeatureValue>[];
    for (final covered in rollout.featureValues) {
      final f = _covered(covered, environment, groups);
      if (f.type == null) {
        leftOut.add((f.name, null));
        continue;
      }
      leftOut.addAll([
        for (final t in f.targets)
          if (t.missing) (f.name, t),
      ]);
      final copy = f.copied();
      if (copy.changes) features.add(copy);
    }
    final draft = RolloutDraft._(
      rollout.environmentId,
      null,
      name.length > longestName ? name.substring(0, longestName) : name,
      rollout.description ?? '',
      rollout.timeZone,
      features,
      {for (final f in features) ...f.targets.expand((t) => t.steps.keys)},
    );
    final first = draft.points.firstOrNull;
    // it has to be at least a minute off to be enabled
    if (first != null &&
        first.isBefore(now.toUtc().add(const Duration(minutes: 2)))) {
      draft.shift(_minute(start).difference(first));
    }
    return draft;
  }

  static const longestName = 120;

  static DraftFeatureValue _covered(
    ScheduledRolloutFeatureValue covered,
    EnvironmentFeaturesResult environment,
    GroupMembers groups,
  ) {
    final fv = environment.featureValues.firstWhereOrNull(
      (v) => v.id == covered.featureValueId,
    );
    final feature = environment.features.firstWhereOrNull(
      (f) => f.id == covered.featureId,
    );
    return fv == null || feature == null
        ? DraftFeatureValue.gone(covered)
        : DraftFeatureValue.from(fv, feature, covered, groups);
  }

  List<DateTime> get points => _points.sorted((a, b) => a.compareTo(b));

  /// what has been applied is history, and can't be changed
  bool isApplied(DateTime at) {
    final position = existing?.positionAt?.toUtc();
    return position != null && !at.isAfter(position);
  }

  static DateTime _minute(DateTime at) {
    final utc = at.toUtc();
    return DateTime.utc(utc.year, utc.month, utc.day, utc.hour, utc.minute);
  }

  /// @return whether there wasn't one then already
  bool addPoint(DateTime at) {
    final point = _minute(at);
    return !isApplied(point) && _points.add(point);
  }

  bool canMoveTo(DateTime from, DateTime to) {
    final point = _minute(to);
    return point == from || (!isApplied(point) && !_points.contains(point));
  }

  void movePoint(DateTime from, DateTime to) {
    if (isApplied(from) || !canMoveTo(from, to)) return;
    _move({from: _minute(to)});
  }

  void removePoint(DateTime at) {
    if (isApplied(at)) return;
    _points.remove(at);
    for (final t in _targets) {
      t.steps.remove(at);
    }
  }

  /// moves every point not yet applied by the same amount, so a ramp keeps its shape
  bool shift(Duration by) {
    final moving = _points.where((p) => !isApplied(p)).toList();
    if (moving.any((p) => isApplied(p.add(by)))) return false;
    _move({for (final p in moving) p: _minute(p.add(by))});
    return true;
  }

  void _move(Map<DateTime, DateTime> moves) {
    DateTime moved(DateTime at) => moves[at] ?? at;
    final points = _points.map(moved).toSet();
    _points
      ..clear()
      ..addAll(points);
    for (final t in _targets) {
      final steps = {for (final e in t.steps.entries) moved(e.key): e.value};
      t.steps
        ..clear()
        ..addAll(steps);
    }
  }

  Iterable<DraftTarget> get _targets => featureValues.expand((f) => f.targets);

  /// Takes out a strategy or group that has gone, with what it was to do. The server refuses to keep one that went
  /// while the rollout wasn't running.
  void removeTarget(DraftFeatureValue featureValue, DraftTarget target) {
    if (target.missing) featureValue.targets.remove(target);
  }

  void setStep(DraftTarget target, DateTime at, DraftStep step) {
    if (isApplied(at)) return;
    if (step.isEmpty) {
      target.steps.remove(at);
    } else {
      _points.add(at);
      target.steps[at] = step;
    }
  }

  /// Spreads a change of percentage evenly over [count] points, the first at [start] and the last reaching [to]
  /// exactly. What those points set the value to is kept.
  void fillRamp(
    DraftTarget target, {
    required int from,
    required int to,
    required DateTime start,
    required Duration every,
    required int count,
  }) {
    for (var i = 0; i < count; i++) {
      final at = _minute(start.add(every * i));
      final had = target.steps[at];
      setStep(
        target,
        at,
        DraftStep(
          setsValue: had?.setsValue ?? false,
          value: had?.value,
          setsPercentage: true,
          percentage: count == 1
              ? to
              : from + ((to - from) * i / (count - 1)).round(),
        ),
      );
    }
  }

  /// What stops it being saved as it looks: the server would drop an empty point, and refuse an unchanged feature.
  /// A point already applied can be left empty by taking out the feature it changed, which the server allows, and it
  /// can't be removed, so it doesn't count.
  Set<DraftProblem> get problems => {
    if (name.trim().isEmpty) DraftProblem.noName,
    if (featureValues.isEmpty) DraftProblem.noFeatures,
    if (featureValues.any((f) => !f.changes)) DraftProblem.featureUnchanged,
    if (_points.any(
      (p) => !isApplied(p) && !_targets.any((t) => t.steps.containsKey(p)),
    ))
      DraftProblem.pointEmpty,
  };

  FeatureStates get now => {
    for (final f in featureValues.where((f) => f.type != null)) f.id: f.now,
  };

  /// What the points applied by [at] were to do, or before any of them if it is null. Nothing keeps what a value was
  /// before the first change made to it, so until then it is [NotKnown]. One that hasn't been changed so far is as it is
  /// now.
  FeatureStates scheduledBy(DateTime? at) {
    final applied = points.where(isApplied).toList();
    return {
      for (final f in featureValues.where((f) => f.type != null))
        f.id: _stateAt(f, at, applied),
    };
  }

  /// What the points up to [at] were to set, whether they have been applied or not: after a step back, a point it went
  /// past and stepped back from is no longer applied, but what it set can still be there.
  FeatureStates plannedBy(DateTime at) {
    final upTo = points.where((p) => !p.isAfter(at)).toList();
    return {
      for (final f in featureValues.where((f) => f.type != null))
        f.id: _stateAt(f, at, upTo),
    };
  }

  /// whether the server has locked again what it was to lock at the end
  bool get _ended =>
      existing?.archivedAt != null ||
      const {
        ScheduledRolloutStatus.COMPLETED,
        ScheduledRolloutStatus.CANCELLED,
      }.contains(existing?.status);

  /// Whether [f] is locked at a point, or before the first if [at] is null. It is unlocked at the start, and can be
  /// locked at the end. Null if that isn't known: nothing says whether it was locked before it was unlocked.
  bool? lockedAt(DraftFeatureValue f, DateTime? at) {
    final covered = existing?.featureValues.firstWhereOrNull(
      (v) => v.featureValueId == f.id,
    );
    final started = existing?.positionAt != null;
    // once it has been locked at the end, nothing says that it was unlocked, and someone can have unlocked it since
    final unlocked =
        covered?.unlockedAt != null ||
        (started && f.unlock && f.relockAtEnd && (f.locked || _ended));
    if (at == null) return started && unlocked ? null : f.locked;
    if (!f.unlock || (started && !unlocked)) return f.locked;
    if (at == points.last && f.relockAtEnd) return true;
    // someone else can have locked it since
    return started && !isApplied(at) && f.locked;
  }

  FeatureState _stateAt(
    DraftFeatureValue f,
    DateTime? at,
    List<DateTime> applied,
  ) {
    // the last thing it was set to by then, and whether that is known
    (Object?, bool) was(
      ScheduledRolloutTargetType type,
      String? ref,
      Object? now,
      (bool, Object?) Function(DraftStep) sets,
    ) {
      final steps =
          f.targets
              .firstWhereOrNull((t) => t.type == type && t.ref == ref)
              ?.steps ??
          const <DateTime, DraftStep>{};
      final changes = [
        for (final p in applied)
          if (steps[p] case final step? when sets(step).$1) (p, sets(step).$2),
      ];
      if (changes.isEmpty) return (now, true);
      final last = at == null
          ? null
          : changes.lastWhereOrNull((c) => !c.$1.isAfter(at));
      return last == null ? (null, false) : (last.$2, true);
    }

    (bool, Object?) value(DraftStep s) => (s.setsValue, s.value);
    (bool, Object?) percentage(DraftStep s) => (s.setsPercentage, s.percentage);
    Object? shown((Object?, bool) was) => was.$2 ? was.$1 : const NotKnown();

    return FeatureState(
      shown(
        was(ScheduledRolloutTargetType.FV_DEFAULT, null, f.now.value, value),
      ),
      [
        for (final s in f.now.strategies)
          if (was(s.type, s.ref, s.percentage, percentage) case final p)
            StrategyState(
              s.type,
              s.ref,
              name: s.name,
              percentage: p.$1 as int?,
              percentageKnown: p.$2,
              value: shown(was(s.type, s.ref, s.value, value)),
            ),
      ],
    );
  }

  List<ScheduledRolloutFeatureValueConfig> _config(
    bool Function(DraftFeatureValue) include, {
    bool missing = true,
    bool applied = true,
  }) => [
    for (final f in featureValues.where((f) => f.changes && include(f)))
      ScheduledRolloutFeatureValueConfig(
        featureValueId: f.id,
        unlock: f.unlock,
        relockAtEnd: f.unlock && f.relockAtEnd,
        targets: [
          for (final t in f.targets)
            if (missing || !t.missing)
              if (t.steps.keys
                      .where((at) => applied || !isApplied(at))
                      .sorted((a, b) => a.compareTo(b))
                  case final at when at.isNotEmpty)
                ScheduledRolloutTargetConfig(
                  id: t.id,
                  type: t.type,
                  strategyRef: t.ref,
                  steps: [for (final a in at) t.steps[a]!.at(a)],
                ),
        ],
      ),
  ];

  /// Only what can be previewed, as it will happen from now. The server refuses to preview something that is gone, and
  /// plays every point it is sent on top of the values as they are now, so the points already applied are left out.
  ScheduledRolloutPreviewRequest? get previewRequest {
    final config = _config(
      (f) => f.type != null,
      missing: false,
      applied: false,
    ).where((f) => f.targets.isNotEmpty).toList();
    return config.isEmpty
        ? null
        : ScheduledRolloutPreviewRequest(
            environmentId: environmentId,
            featureValues: config,
          );
  }

  CreateScheduledRollout toCreate() => CreateScheduledRollout(
    name: name.trim(),
    description: description.trim(),
    timeZone: timeZone,
    featureValues: _config((_) => true),
  );

  UpdateScheduledRollout toUpdate() => UpdateScheduledRollout(
    version: existing!.version,
    name: name.trim(),
    description: description.trim(),
    timeZone: timeZone,
    featureValues: _config((_) => true),
  );
}
