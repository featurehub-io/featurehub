import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/utils/browser/browser.dart' as browser;
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:rxdart/rxdart.dart';

/// One being edited, or only looked at, and what the environment has that it could change.
class RolloutEdit {
  final RolloutDraft draft;
  final EnvironmentFeaturesResult environment;
  final bool viewing;

  RolloutEdit(this.draft, this.environment, {this.viewing = false});
}

/// What the list can be sorted by.
enum RolloutOrder { name, status, updated, next }

/// when it next changes something, or null if it isn't going to
DateTime? nextChange(ScheduledRollout rollout) =>
    rollout.archivedAt != null ||
        rollout.status == ScheduledRolloutStatus.CANCELLED
    ? null
    : rollout.nextPointAt;

/// what needs attention, or is happening, comes first
int _statusOrder(ScheduledRollout rollout) => rollout.archivedAt != null
    ? 8
    : switch (rollout.status) {
        ScheduledRolloutStatus.STEP_BACK_INCOMPLETE => 0,
        ScheduledRolloutStatus.STEPPING_BACK => 1,
        ScheduledRolloutStatus.RUNNING => 2,
        ScheduledRolloutStatus.PAUSED => 3,
        ScheduledRolloutStatus.SCHEDULED => 4,
        ScheduledRolloutStatus.DRAFT => 5,
        ScheduledRolloutStatus.COMPLETED => 6,
        ScheduledRolloutStatus.CANCELLED => 7,
      };

/// Those that are the same are in order of name, and those with no next change are last whichever way round it is.
List<ScheduledRollout> sortRollouts(
  List<ScheduledRollout> rollouts,
  RolloutOrder order, {
  required bool descending,
}) {
  int byName(ScheduledRollout a, ScheduledRollout b) =>
      compareNatural(a.name.toLowerCase(), b.name.toLowerCase());
  return rollouts.sorted((a, b) {
    final nextA = nextChange(a);
    final nextB = nextChange(b);
    if (order == RolloutOrder.next && (nextA == null || nextB == null)) {
      return nextA == nextB
          ? byName(a, b)
          : nextA == null
          ? 1
          : -1;
    }
    final compared = switch (order) {
      RolloutOrder.name => byName(a, b),
      RolloutOrder.status => _statusOrder(a).compareTo(_statusOrder(b)),
      RolloutOrder.updated => a.whenUpdated.compareTo(b.whenUpdated),
      RolloutOrder.next => nextA!.compareTo(nextB!),
    };
    if (compared == 0) return byName(a, b);
    return descending ? -compared : compared;
  });
}

enum RolloutAction {
  enable,
  disable,
  pause,
  resume,
  retry,
  finishNow,
  cancel,
  archive,
  unarchive,
}

/// What can be asked of [rollout] in the state it is in. The server decides whether this person may.
Set<RolloutAction> actionsFor(ScheduledRollout rollout) {
  if (!rollout.canEdit) return const {};
  if (rollout.archivedAt != null) return const {RolloutAction.unarchive};
  final outstanding = rollout.featureValues.any((f) => f.outstanding);
  return switch (rollout.status) {
    ScheduledRolloutStatus.DRAFT => const {RolloutAction.enable},
    ScheduledRolloutStatus.SCHEDULED => {
      RolloutAction.disable,
      RolloutAction.cancel,
    },
    ScheduledRolloutStatus.RUNNING => {
      RolloutAction.pause,
      if (outstanding) RolloutAction.retry,
      RolloutAction.cancel,
    },
    ScheduledRolloutStatus.PAUSED => {
      RolloutAction.resume,
      if (outstanding) RolloutAction.retry,
      if (rollout.nextPointAt != null) RolloutAction.finishNow,
      RolloutAction.cancel,
    },
    ScheduledRolloutStatus.CANCELLED => {
      RolloutAction.resume,
      RolloutAction.archive,
    },
    ScheduledRolloutStatus.COMPLETED => {RolloutAction.archive},
    ScheduledRolloutStatus.STEP_BACK_INCOMPLETE => const {RolloutAction.cancel},
    ScheduledRolloutStatus.STEPPING_BACK => const {},
  };
}

/// a running one has to be paused first, and a completed or archived one is history
bool canChange(ScheduledRollout rollout) =>
    rollout.canEdit &&
    rollout.archivedAt == null &&
    const {
      ScheduledRolloutStatus.DRAFT,
      ScheduledRolloutStatus.SCHEDULED,
      ScheduledRolloutStatus.PAUSED,
      ScheduledRolloutStatus.CANCELLED,
    }.contains(rollout.status);

/// whether a point it hasn't applied has already gone by
bool isOverdue(ScheduledRollout rollout, DateTime now) => rollout.points.any(
  (p) =>
      (rollout.positionAt == null || p.isAfter(rollout.positionAt!)) &&
      !p.isAfter(now),
);

/// The scheduled rollouts of the current environment, and the one being edited.
class ScheduledRolloutsBloc implements Bloc, ManagementRepositoryAwareBloc {
  @override
  final ManagementRepositoryClientBloc mrClient;
  final ScheduledRolloutServiceApi _api;
  final EnvironmentFeatureServiceApi _features;

  final _rollouts = BehaviorSubject<List<ScheduledRollout>?>();
  final _editing = BehaviorSubject<RolloutEdit?>.seeded(null);
  late final StreamSubscription<List<Environment>> _environments;
  String? _environmentId;
  bool _includeArchived = false;
  List<ScheduledRollout> _found = const [];
  RolloutOrder _order = RolloutOrder.updated;
  bool _descending = true;
  int _loads = 0;

  ScheduledRolloutsBloc(
    this.mrClient, {
    ScheduledRolloutServiceApi? api,
    EnvironmentFeatureServiceApi? features,
  }) : _api = api ?? ScheduledRolloutServiceApi(mrClient.apiClient),
       _features =
           features ?? EnvironmentFeatureServiceApi(mrClient.apiClient) {
    final valley = mrClient.streamValley;
    valley.includeEnvironmentsInApplicationRequest = true;
    _environments = valley.currentApplicationEnvironmentsStream.listen(
      _environmentsAre,
    );
    valley.getCurrentApplicationEnvironments();
  }

  /// null while they are being loaded
  Stream<List<ScheduledRollout>?> get rollouts => _rollouts.stream;
  Stream<RolloutEdit?> get editing => _editing.stream;
  String? get environmentId => _environmentId;
  bool get includeArchived => _includeArchived;
  RolloutOrder get order => _order;
  bool get descending => _descending;

  /// starts the way round that is most use: the latest update, but the nearest change
  void sortBy(RolloutOrder order) {
    _order = order;
    _descending = order == RolloutOrder.updated;
    _show();
  }

  void reverse() {
    _descending = !_descending;
    _show();
  }

  void _show() =>
      _rollouts.add(sortRollouts(_found, _order, descending: _descending));

  void _environmentsAre(List<Environment> environments) {
    final ids = environments.map((e) => e.id).toSet();
    if (ids.contains(_environmentId)) return;
    final remembered = mrClient.streamValley.currentEnvId;
    // it belongs to the application being left
    _editing.add(null);
    _environmentId = ids.contains(remembered)
        ? remembered
        : environments.isEmpty
        ? null
        : environments.first.id;
    load();
  }

  Future<void> selectEnvironment(String id) {
    _environmentId = id;
    mrClient.setCurrentEnvId(id);
    return load();
  }

  Future<void> showArchived(bool show) {
    _includeArchived = show;
    return load();
  }

  Future<void> load() async {
    // a slower answer about another environment must not replace this one's
    final load = ++_loads;
    final environmentId = _environmentId;
    if (environmentId == null) return _rollouts.add(const []);
    _rollouts.add(null);
    try {
      final found = await _api.listScheduledRollouts(
        environmentId,
        includeArchived: _includeArchived,
      );
      if (load == _loads && !_rollouts.isClosed) {
        _found = found.scheduledRollouts;
        _show();
      }
    } catch (e, s) {
      if (load == _loads && !_rollouts.isClosed) _rollouts.addError(e, s);
    }
  }

  Future<void> create() => _open(
    (_) => RolloutDraft.create(
      _environmentId!,
      timeZone: browser.timeZone ?? 'UTC',
    ),
  );

  Future<void> edit(ScheduledRollout rollout) async {
    // the list may be old
    final latest = await _api.getScheduledRollout(rollout.id);
    await _open((environment) => RolloutDraft.edit(latest, environment));
  }

  Future<void> view(ScheduledRollout rollout) async {
    final environmentId = _environmentId;
    final viewed = await latest(rollout.id);
    if (_environmentId == environmentId && !_editing.isClosed) {
      _editing.add(viewed);
    }
  }

  /// A scheduled rollout to look at, as it is now. Null if it is still at [version].
  Future<RolloutEdit?> latest(String id, {int? version}) async {
    final rollout = await _api.getScheduledRollout(id);
    if (rollout.version == version) return null;
    final environment = await _features.getFeaturesForEnvironment(
      rollout.environmentId,
      includeFeatures: true,
    );
    return RolloutEdit(
      RolloutDraft.edit(rollout, environment),
      environment,
      viewing: true,
    );
  }

  Future<void> _open(
    RolloutDraft Function(EnvironmentFeaturesResult) draft,
  ) async {
    final environmentId = _environmentId!;
    final environment = await _features.getFeaturesForEnvironment(
      environmentId,
      includeFeatures: true,
    );
    if (_environmentId == environmentId && !_editing.isClosed) {
      _editing.add(RolloutEdit(draft(environment), environment));
    }
  }

  void close() {
    _editing.add(null);
    load();
  }

  Future<ScheduledRolloutPreview> preview(
    ScheduledRolloutPreviewRequest request,
  ) => _api.previewScheduledRollout(request);

  Future<void> save(RolloutDraft draft) async {
    final existing = draft.existing;
    if (existing == null) {
      await _api.createScheduledRollout(draft.environmentId, draft.toCreate());
    } else {
      await _api.updateScheduledRollout(existing.id, draft.toUpdate());
    }
    if (!_editing.isClosed) close();
  }

  Future<void> run(
    RolloutAction action,
    ScheduledRollout rollout, {
    bool catchUp = false,
  }) async {
    final id = rollout.id;
    final version = ScheduledRolloutVersion(version: rollout.version);
    try {
      await switch (action) {
        RolloutAction.enable => _api.enableScheduledRollout(id, version),
        RolloutAction.disable => _api.disableScheduledRollout(id, version),
        RolloutAction.pause => _api.pauseScheduledRollout(id),
        RolloutAction.resume => _api.resumeScheduledRollout(
          id,
          ResumeScheduledRollout(version: rollout.version, catchUp: catchUp),
        ),
        RolloutAction.retry => _api.retryScheduledRollout(id, version),
        RolloutAction.finishNow => _api.finishScheduledRolloutNow(id, version),
        RolloutAction.cancel => _api.cancelScheduledRollout(id),
        RolloutAction.archive => _api.archiveScheduledRollout(id),
        RolloutAction.unarchive => _api.unarchiveScheduledRollout(id),
      };
    } finally {
      // refused or not, it may no longer be as the list shows it
      if (!_rollouts.isClosed) load();
    }
  }

  @override
  void dispose() {
    _environments.cancel();
    _rollouts.close();
    _editing.close();
  }
}
