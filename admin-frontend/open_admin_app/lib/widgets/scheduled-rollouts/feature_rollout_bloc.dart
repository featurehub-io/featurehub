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

  ScheduledRolloutFeatureValue? _covered(ScheduledRollout? rollout) => rollout
      ?.featureValues
      .firstWhereOrNull((f) => f.featureKey == featureKey);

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
      final latest = found.scheduledRollouts.firstWhereOrNull(isLive);
      final before = _covered(current);
      final after = _covered(latest);
      _rollout.add(latest);
      // one that has just ended applied its last point, or locked the feature again
      if (before != null &&
          (after == null ||
              before.positionAt != after.positionAt ||
              before.outstanding != after.outstanding ||
              before.unlockedAt != after.unlockedAt)) {
        onChanged();
      }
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
