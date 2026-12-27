import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:rxdart/rxdart.dart';

final _log = Logger('feature-rollout');

/// What a scheduled rollout does next to one feature value: the time, and each thing it changes then.
typedef NextFeatureChange = ({
  DateTime at,
  List<(ScheduledRolloutTarget, ScheduledRolloutStep)> changes,
});

/// Null if it has nothing left to change in the feature value.
NextFeatureChange? nextFeatureChange(
  ScheduledRollout rollout,
  String featureValueId,
) {
  final covered = rollout.featureValues.firstWhereOrNull(
    (f) => f.featureValueId == featureValueId,
  );
  final from = nextChange(rollout);
  if (covered == null || from == null) return null;
  final left = [
    for (final t in covered.targets)
      if (t.state == ScheduledRolloutTargetState.OK)
        for (final s in t.steps)
          if (!s.at.isBefore(from)) (t, s),
  ];
  final at = left.map((c) => c.$2.at).minOrNull;
  if (at == null) return null;
  return (
    at: at,
    changes: [
      for (final c in left)
        if (c.$2.at.isAtSameMomentAs(at)) c,
    ],
  );
}

/// How far a scheduled rollout has got with a feature value.
typedef _Progress = ({
  bool live,
  DateTime? positionAt,
  bool outstanding,
  DateTime? unlockedAt,
});

/// Keeps up with the live scheduled rollout that covers a feature's value in an environment. There is at most one.
class FeatureRolloutBloc implements Bloc, RolloutActor {
  @override
  final ManagementRepositoryClientBloc mrClient;
  final String environmentId;
  final String featureKey;

  /// told when it has changed the feature value, or may have
  final void Function() onChanged;

  final ScheduledRolloutServiceApi _api;
  final DateTime Function() _now;
  final _rollout = BehaviorSubject<ScheduledRollout?>();
  Timer? _looking;
  int _looks = 0;

  /// by the scheduled rollout's id, and null until it has been looked at
  Map<String, _Progress>? _progress;

  FeatureRolloutBloc(
    this.mrClient, {
    required this.environmentId,
    required this.featureKey,
    required this.onChanged,
    ScheduledRolloutServiceApi? api,
    DateTime Function() now = DateTime.now,
  }) : _api = api ?? ScheduledRolloutServiceApi(mrClient.apiClient),
       _now = now {
    look();
  }

  /// null when none covers it
  Stream<ScheduledRollout?> get rollout => _rollout.stream;
  ScheduledRollout? get current => _rollout.valueOrNull;

  Map<String, _Progress> _progressOf(List<ScheduledRollout> rollouts) => {
    for (final r in rollouts)
      for (final f in r.featureValues)
        if (f.featureKey == featureKey)
          r.id: (
            live: isLive(r),
            positionAt: f.positionAt,
            outstanding: f.outstanding,
            unlockedAt: f.unlockedAt,
          ),
  };

  /// Whether the feature value may have been changed since [before]. One that wasn't there then can have started, and
  /// even ended, since.
  static bool _mayHaveChanged(
    Map<String, _Progress>? before,
    Map<String, _Progress> now,
  ) {
    bool started(_Progress p) => p.positionAt != null || p.unlockedAt != null;
    // the value was read just before the first look, so one that has ended had done so by then
    if (before == null) return now.values.any((p) => p.live && started(p));
    return now.entries.any((e) {
          final was = before[e.key];
          return was == null ? started(e.value) : was != e.value;
        }) ||
        before.entries.any((e) => e.value.live && !now.containsKey(e.key));
  }

  /// Reads it again. An answer that comes after a newer look was started is dropped.
  Future<void> look() async {
    final asked = ++_looks;
    _looking?.cancel();
    bool dropped() => _rollout.isClosed || asked != _looks;
    try {
      final found = await _api.listScheduledRolloutsForFeature(
        environmentId,
        featureKey,
      );
      if (dropped()) return;
      final before = _progress;
      final now = _progress = _progressOf(found.scheduledRollouts);
      _rollout.add(found.scheduledRollouts.firstWhereOrNull(isLive));
      if (_mayHaveChanged(before, now)) onChanged();
    } catch (e, s) {
      if (dropped()) return;
      // the page is still of use without it, so what was known stays
      _log.fine('no scheduled rollouts of $featureKey', e, s);
    }
    final rollout = current;
    _looking = Timer(
      rollout == null ? RolloutViewer.idle : untilNextLook(rollout, _now()),
      look,
    );
  }

  @override
  Future<ScheduledRollout?> readyFor(
    RolloutAction action,
    ScheduledRollout rollout,
  ) async {
    final latest = await _api.getScheduledRollout(rollout.id);
    return actionsFor(latest).contains(action) ? latest : null;
  }

  @override
  Future<void> run(
    RolloutAction action,
    ScheduledRollout rollout, {
    bool catchUp = false,
  }) => runRolloutAction(_api, action, rollout, catchUp: catchUp);

  @override
  Future<void> stepBack(ScheduledRollout rollout, {StepBackTo? to}) =>
      openScheduledRollout(rollout, as: RolloutOpenAs.stepBack);

  @override
  void dispose() {
    _looking?.cancel();
    _rollout.close();
  }
}
