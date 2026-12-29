import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';

/// Whether two points do the same to a target, whenever each is.
bool sameChange(ScheduledRolloutStep? a, ScheduledRolloutStep? b) =>
    (a == null) == (b == null) &&
    a?.percentage == b?.percentage &&
    a?.value == b?.value;

/// One of the copy's points once the changes have been pulled, or one that goes.
class PulledPoint {
  /// where it is in the preview
  final int index;
  final ScheduledRolloutPullPointState state;

  /// when it is now, or null if it is new
  final DateTime? was;
  final DateTime at;

  /// when it is in the original, for one that is to come
  final DateTime? upstreamAt;

  /// counted from 1: which it is now, and which it will be. Null if it isn't one
  int? numberWas;
  int? number;

  PulledPoint(
    this.index,
    this.state, {
    required this.was,
    required this.at,
    required this.upstreamAt,
  });

  bool get isApplied => state == ScheduledRolloutPullPointState.APPLIED;
  bool get isRemoved => state == ScheduledRolloutPullPointState.REMOVED;
  bool get isNew => state == ScheduledRolloutPullPointState.NEW_;

  /// whether it still has to be applied, so when it is can be changed
  bool get isToCome => !isApplied && !isRemoved;
}

/// What a target does at a point now, and once the changes have been pulled.
typedef PulledCell = ({
  ScheduledRolloutStep? before,
  ScheduledRolloutStep? after,
});

/// Something the copy changes, or will.
class PulledRow {
  final ScheduledRolloutPullFeatureValue feature;
  final ScheduledRolloutTargetType type;
  final String? name;
  final ScheduledRolloutPullChange change;

  /// by where the point is in the preview
  final Map<int, PulledCell> cells;

  PulledRow(this.feature, this.type, this.name, this.change, this.cells);
}

/// What a copy does once it has the changes made to its original, as [preview] and what they have chosen say.
class PullPlan {
  final ScheduledRolloutPullPreview preview;

  /// what each new strategy is in the copy's environment, by the original's target. Null is to leave it out
  final Map<String, String?> matches;

  /// whether its points are as far apart as the original's are
  final bool spaced;

  /// when they have said a point is, by when it is in the original
  final Map<DateTime, DateTime> times;

  /// in the order they will be
  late final List<PulledPoint> points = _points();
  late final List<PulledRow> rows = _rows();

  PullPlan(
    this.preview, {
    this.matches = const {},
    this.spaced = false,
    this.times = const {},
  });

  Iterable<(ScheduledRolloutPullFeatureValue, ScheduledRolloutPullTarget)>
  get targets => [
    for (final f in preview.featureValues)
      for (final t in f.targets) (f, t),
  ];

  /// the new strategies that have to be matched
  Iterable<(ScheduledRolloutPullFeatureValue, ScheduledRolloutPullTarget)>
  get asked => targets.where((t) => t.$2.needsMatch);

  bool isAnswered(ScheduledRolloutPullTarget t) =>
      matches.containsKey(t.upstreamTargetId);

  /// The other new one in [f] that is matched to the same thing as [target], if there is one: only one of them can be.
  ScheduledRolloutPullTarget? clashOf(
    ScheduledRolloutPullFeatureValue f,
    ScheduledRolloutPullTarget target,
  ) {
    final ref = matches[target.upstreamTargetId];
    if (ref == null) return null;
    return f.targets.firstWhereOrNull(
      (t) =>
          t.needsMatch &&
          t.upstreamTargetId != target.upstreamTargetId &&
          t.type == target.type &&
          matches[t.upstreamTargetId] == ref,
    );
  }

  bool get hasClash => asked.any((t) => clashOf(t.$1, t.$2) != null);

  int get toChoose => asked.where((t) => !isAnswered(t.$2)).length;

  bool _isPulled(ScheduledRolloutPullTarget t) =>
      t.leftOut == null &&
      t.change != ScheduledRolloutPullChange.REMOVED &&
      (!t.needsMatch || matches[t.upstreamTargetId] != null);

  /// the features it will change that it doesn't yet, and that are locked
  List<ScheduledRolloutPullFeatureValue> get newlyLocked => [
    for (final f in preview.featureValues)
      if (f.locked && !f.covered && f.targets.any(_isPulled)) f,
  ];

  /// when [point] is unless they say otherwise
  DateTime _usual(ScheduledRolloutPullPoint point) =>
      spaced ? point.spacedAt ?? point.at! : point.at!;

  /// whether spacing the points as the original does would move any of them
  bool get canSpace => points.any((p) {
    final point = preview.points[p.index];
    return p.isToCome &&
        point.spacedAt != null &&
        !point.spacedAt!.isAtSameMomentAs(point.at!);
  });

  List<PulledPoint> _points() {
    // a point is only there for what is pulled
    final used = {
      for (final (_, t) in targets)
        if (_isPulled(t))
          for (final s in t.steps)
            if (s.after != null) s.point,
    };
    final found = <PulledPoint>[];
    preview.points.forEachIndexed((i, p) {
      final at = p.at;
      if (at == null) return;
      final isMine = p.state != ScheduledRolloutPullPointState.NEW_;
      final isToCome =
          !isMine || p.state == ScheduledRolloutPullPointState.KEPT;
      if (isToCome && !used.contains(i)) {
        if (isMine) {
          found.add(
            PulledPoint(
              i,
              ScheduledRolloutPullPointState.REMOVED,
              was: at,
              at: at,
              upstreamAt: null,
            ),
          );
        }
        return;
      }
      found.add(
        PulledPoint(
          i,
          p.state,
          was: isMine ? at : null,
          at: isToCome ? times[p.upstreamAt] ?? _usual(p) : at,
          upstreamAt: isToCome ? p.upstreamAt : null,
        ),
      );
    });
    var number = 0;
    for (final p in found.where((p) => p.was != null).sortedBy((p) => p.was!)) {
      p.numberWas = ++number;
    }
    number = 0;
    final sorted = found.sorted((a, b) => a.at.compareTo(b.at));
    for (final p in sorted.where((p) => !p.isRemoved)) {
      p.number = ++number;
    }
    return sorted;
  }

  List<PulledRow> _rows() {
    final rows = <PulledRow>[];
    for (final f in preview.featureValues) {
      final goes = [
        for (final t in f.targets)
          if (t.change == ScheduledRolloutPullChange.REMOVED) t,
      ];
      for (final t in f.targets) {
        if (!_isPulled(t)) continue;
        final ref = t.needsMatch ? matches[t.upstreamTargetId] : t.strategyRef;
        // they may have given the copy the same strategy themselves, and then it is that one that changes
        final own = t.change == ScheduledRolloutPullChange.NEW_
            ? goes.firstWhereOrNull(
                (g) =>
                    g.type == t.type &&
                    g.strategyRef == ref &&
                    g.steps.isNotEmpty,
              )
            : null;
        if (own != null) goes.remove(own);
        final cells = <int, PulledCell>{
          for (final s in own?.steps ?? const <ScheduledRolloutPullStep>[])
            s.point: (before: s.before, after: s.after),
        };
        for (final s in t.steps) {
          final before = s.before ?? cells[s.point]?.before;
          final after = s.after ?? cells[s.point]?.after;
          if (before != null || after != null) {
            cells[s.point] = (before: before, after: after);
          }
        }
        rows.add(
          PulledRow(
            f,
            t.type,
            t.needsMatch
                ? t.candidates.firstWhere((c) => c.strategyRef == ref).name
                : t.strategyName,
            own == null ? t.change : ScheduledRolloutPullChange.KEPT,
            cells,
          ),
        );
      }
      for (final t in goes) {
        final cells = {
          for (final s in t.steps)
            if (s.before != null || s.after != null)
              s.point: (before: s.before, after: s.after),
        };
        if (cells.isEmpty) continue;
        rows.add(PulledRow(f, t.type, t.strategyName, t.change, cells));
      }
    }
    return rows;
  }

  /// whether pulling would leave it doing just what it does
  bool get changesNothing =>
      points.every(
        (p) => p.isApplied || (p.was != null && p.was!.isAtSameMomentAs(p.at)),
      ) &&
      rows.every(
        (r) => r.cells.values.every((c) => sameChange(c.before, c.after)),
      );

  /// whether there is anything for it to do once they have been pulled
  bool get hasPoints => points.any((p) => !p.isRemoved);

  /// whether [point] can be at [at]: after what has been applied, and not when another is
  bool canBeAt(PulledPoint point, DateTime at) => points.every(
    (p) =>
        p.isRemoved ||
        p.index == point.index ||
        (p.isApplied ? p.at.isBefore(at) : !p.at.isAtSameMomentAs(at)),
  );

  /// whether [point] can be when it is. A match can bring in one at a time they chose for another
  bool fits(PulledPoint point) => !point.isToCome || canBeAt(point, point.at);

  /// whether [point] is before one that has been applied
  bool isTooEarly(PulledPoint point) =>
      point.isToCome &&
      points.any((p) => p.isApplied && p.at.isAfter(point.at));

  /// [pause] is to pause it first, which the server does with the pull
  PullScheduledRollout request(
    Map<String, bool> unlock, {
    bool pause = false,
  }) => PullScheduledRollout(
    pause: pause ? true : null,
    version: preview.version,
    previewedAt: preview.previewedAt,
    upstreamRevision: preview.upstreamRevision,
    matches: [
      for (final (_, t) in asked)
        if (isAnswered(t))
          ScheduledRolloutMatch(
            targetId: t.upstreamTargetId!,
            strategyRef: matches[t.upstreamTargetId],
          ),
    ],
    times: [
      for (final p in points)
        if (p.isToCome && !p.at.isAtSameMomentAs(preview.points[p.index].at!))
          ScheduledRolloutPullTime(upstreamAt: p.upstreamAt!, at: p.at.toUtc()),
    ],
    unlock: [
      for (final f in newlyLocked)
        if (unlock[f.featureValueId] case final relock?)
          ScheduledRolloutPullUnlock(
            featureValueId: f.featureValueId!,
            relockAtEnd: relock,
          ),
    ],
  );
}

/// How the original differs from its copy, such as "2 percentages, 1 new point and 1 new strategy", or nothing.
String differsWords(
  AppLocalizations l10n,
  ScheduledRolloutPullPreview preview,
) {
  // as it would be if every new strategy were pulled
  final plan = PullPlan(
    preview,
    matches: {
      for (final f in preview.featureValues)
        for (final t in f.targets)
          if (t.needsMatch) t.upstreamTargetId!: t.candidates.first.strategyRef,
    },
  );
  final state = {for (final p in plan.points) p.index: p};
  var percentages = 0, values = 0, added = 0, removed = 0;
  for (final r in plan.rows) {
    final isStrategy = r.type != ScheduledRolloutTargetType.FV_DEFAULT;
    if (isStrategy && r.change == ScheduledRolloutPullChange.NEW_) {
      added++;
      continue;
    }
    if (isStrategy && r.change == ScheduledRolloutPullChange.REMOVED) {
      // one that has done all it was going to doesn't change
      if (r.cells.values.any((c) => c.after == null)) removed++;
      continue;
    }
    r.cells.forEach((i, c) {
      final point = state[i];
      if (point == null || point.isNew || point.isRemoved) return;
      if (sameChange(c.before, c.after)) return;
      c.before?.value == c.after?.value ? percentages++ : values++;
    });
  }
  final newPoints = plan.points.where((p) => p.isNew).length;
  final fewerPoints = plan.points.where((p) => p.isRemoved).length;
  final said = [
    if (percentages > 0) l10n.rolloutPullPercentages(percentages),
    if (values > 0) l10n.rolloutPullValues(values),
    if (newPoints > 0) l10n.rolloutPullNewPoints(newPoints),
    if (added > 0) l10n.rolloutPullNewTargets(added),
    if (fewerPoints > 0) l10n.rolloutPullFewerPoints(fewerPoints),
    if (removed > 0) l10n.rolloutPullFewerTargets(removed),
  ];
  if (said.isEmpty && plan.canSpace) said.add(l10n.rolloutPullOtherTimes);
  return listed(l10n, said);
}
