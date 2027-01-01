import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/utils/browser/browser.dart' as browser;
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

/// What is open in place of the list.
sealed class RolloutOpen {}

/// One to step back, the points it can go back to as well as to before the first, and the name of its environment.
class RolloutStepBack extends RolloutOpen {
  final ScheduledRollout rollout;
  final List<ScheduledRolloutPosition> positions;
  final String environment;

  /// where to put the handle, if not at now
  final StepBackTo? to;

  RolloutStepBack(this.rollout, this.positions, this.environment, {this.to});
}

/// A point to step back to. Null is before it started.
typedef StepBackTo = ({DateTime? at});

/// One being edited, or only looked at, and what the environment has that it could change.
class RolloutEdit extends RolloutOpen {
  final RolloutDraft draft;
  final EnvironmentFeaturesResult environment;
  final bool viewing;

  /// what the environment is called
  final String environmentName;

  /// what is in its feature groups, when that had to be asked for
  final GroupMembers groups;

  /// why it couldn't be enabled, once it had been saved
  final Object? notEnabled;

  RolloutEdit(
    this.draft,
    this.environment, {
    this.viewing = false,
    this.environmentName = '',
    this.groups = const {},
    this.notEnabled,
  });
}

/// One to copy, and where it starts out being copied to.
class RolloutCopying extends RolloutOpen {
  final ScheduledRollout source;
  final String toEnvironmentId;

  RolloutCopying(this.source, this.toEnvironmentId);
}

/// A copy, what it was copied from, and what pulling the changes made to that since would do.
class RolloutPulling extends RolloutOpen {
  final ScheduledRollout rollout;
  final ScheduledRolloutLinked original;
  final ScheduledRolloutPullPreview preview;

  RolloutPulling(this.rollout, this.original, this.preview);
}

/// the next whole hour that is at least an hour off, to start from
DateTime nextStart(DateTime now) {
  final soon = now.toUtc().add(const Duration(hours: 1));
  return DateTime.utc(soon.year, soon.month, soon.day, soon.hour + 1);
}

/// What the list can be sorted by.
enum RolloutOrder { name, status, updated, next }

/// when it next changes something, or null if it isn't going to
DateTime? nextChange(ScheduledRollout rollout) =>
    rollout.archivedAt != null ||
        rollout.status == ScheduledRolloutStatus.CANCELLED
    ? null
    : rollout.nextPointAt;

/// A server looks for points that are due every so often, so it can be this long before one is applied.
const applyingTakes = Duration(seconds: 15);

/// when [rollout] will have moved on, or null if time alone doesn't move it
DateTime? movesOnAt(ScheduledRollout rollout) =>
    rollout.archivedAt == null &&
        const {
          ScheduledRolloutStatus.SCHEDULED,
          ScheduledRolloutStatus.RUNNING,
        }.contains(rollout.status)
    ? rollout.nextPointAt?.add(applyingTakes)
    : null;

/// How [rollout] should be by [now], if its points have been applied when they were due. Only the server knows
/// whether they were, so this is for showing, and never for acting on.
ScheduledRollout asOf(ScheduledRollout rollout, DateTime now) {
  final moves = movesOnAt(rollout);
  if (moves == null || moves.isAfter(now)) return rollout;
  final due = now.subtract(applyingTakes);
  final points = rollout.points.sorted((a, b) => a.compareTo(b));
  final next = points.firstWhereOrNull((p) => p.isAfter(due));
  // one with something wrong doesn't complete on its own
  final completed =
      next == null &&
      rollout.problems.isEmpty &&
      !rollout.featureValues.any((f) => f.outstanding);
  return ScheduledRollout.fromJson(jsonDecode(jsonEncode(rollout.toJson())))
    ..status = completed
        ? ScheduledRolloutStatus.COMPLETED
        : ScheduledRolloutStatus.RUNNING
    ..positionAt = points.lastWhereOrNull((p) => !p.isAfter(due))
    ..nextPointAt = next;
}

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
  stepBack,
  cancel,
  archive,
  unarchive,
  takeOwnership,
  takeOver,
}

/// Whether [rollout]'s owner is no longer active: anyone who can see it and has the permissions it needs can take it.
/// Whoever unarchives one becomes its owner, so an archived one isn't taken.
bool ownerIsGone(ScheduledRollout rollout) =>
    rollout.archivedAt == null &&
    rollout.problems.any(
      (p) => p.code == ScheduledRolloutProblemCode.OWNER_ARCHIVED,
    );

/// whether [rollout] waits for someone to take over from whoever enabled it, who can't make its changes any more
bool enablerIsGone(ScheduledRollout rollout) =>
    rollout.archivedAt == null &&
    rollout.status == ScheduledRolloutStatus.PAUSED &&
    const {
      ScheduledRolloutPauseReason.ENABLER_ARCHIVED,
      ScheduledRolloutPauseReason.NO_PERMISSION,
    }.contains(rollout.pauseReason);

/// What can be asked of [rollout] in the state it is in. The server decides whether this person may.
Set<RolloutAction> actionsFor(ScheduledRollout rollout) => {
  if (ownerIsGone(rollout)) RolloutAction.takeOwnership,
  if (rollout.canEdit) ...{
    if (enablerIsGone(rollout)) RolloutAction.takeOver,
    ..._editorActions(rollout),
  },
};

Set<RolloutAction> _editorActions(ScheduledRollout rollout) {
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
      RolloutAction.stepBack,
      RolloutAction.cancel,
    },
    ScheduledRolloutStatus.PAUSED => {
      RolloutAction.resume,
      if (outstanding) RolloutAction.retry,
      if (rollout.nextPointAt != null) RolloutAction.finishNow,
      RolloutAction.stepBack,
      RolloutAction.cancel,
    },
    ScheduledRolloutStatus.CANCELLED => {
      RolloutAction.resume,
      RolloutAction.stepBack,
      RolloutAction.archive,
    },
    ScheduledRolloutStatus.COMPLETED => const {
      RolloutAction.stepBack,
      RolloutAction.archive,
    },
    ScheduledRolloutStatus.STEP_BACK_INCOMPLETE => const {
      RolloutAction.stepBack,
      RolloutAction.cancel,
    },
    ScheduledRolloutStatus.STEPPING_BACK => const {},
  };
}

/// one that is running could change more while they choose what to undo
bool pausesToStepBack(ScheduledRollout rollout) =>
    rollout.status == ScheduledRolloutStatus.RUNNING;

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

/// whether changes can be pulled to a copy with [status], if only once it has been paused
bool takesChanges(ScheduledRolloutStatus? status) => const {
  ScheduledRolloutStatus.DRAFT,
  ScheduledRolloutStatus.SCHEDULED,
  ScheduledRolloutStatus.RUNNING,
  ScheduledRolloutStatus.PAUSED,
  ScheduledRolloutStatus.CANCELLED,
}.contains(status);

/// whether the one that [copy] was copied from has changes it could pull
bool hasChangesToPull(ScheduledRollout copy) =>
    copy.upstream?.changesToPull == true &&
    copy.archivedAt == null &&
    takesChanges(copy.status);

/// whether a point it hasn't applied has already gone by
bool isOverdue(ScheduledRollout rollout, DateTime now) => rollout.points.any(
  (p) =>
      (rollout.positionAt == null || p.isAfter(rollout.positionAt!)) &&
      !p.isAfter(now),
);

/// Whether [rollout] can still change what it covers: at most one that can covers any feature value. A cancelled one
/// that is stepped back stays cancelled.
bool isLive(ScheduledRollout rollout) =>
    rollout.archivedAt == null &&
    rollout.cancelledAt == null &&
    !const {
      ScheduledRolloutStatus.DRAFT,
      ScheduledRolloutStatus.COMPLETED,
      ScheduledRolloutStatus.CANCELLED,
    }.contains(rollout.status);

/// What [startRolloutAction] needs to do something to a scheduled rollout, from whichever page shows it.
abstract interface class RolloutActor {
  ManagementRepositoryClientBloc get mrClient;

  /// [rollout] as the server has it, or null if [action] can't be done to it any more.
  Future<ScheduledRollout?> readyFor(
    RolloutAction action,
    ScheduledRollout rollout,
  );

  Future<void> run(
    RolloutAction action,
    ScheduledRollout rollout, {
    bool catchUp = false,
  });

  /// Opens the screen that steps it back.
  Future<void> stepBack(ScheduledRollout rollout, {StepBackTo? to});
}

/// Asks the server to do [action] to [rollout].
Future<void> runRolloutAction(
  ScheduledRolloutServiceApi api,
  RolloutAction action,
  ScheduledRollout rollout, {
  bool catchUp = false,
}) async {
  final id = rollout.id;
  final version = ScheduledRolloutVersion(version: rollout.version);
  await switch (action) {
    RolloutAction.enable => api.enableScheduledRollout(id, version),
    RolloutAction.disable => api.disableScheduledRollout(id, version),
    RolloutAction.pause => api.pauseScheduledRollout(id),
    RolloutAction.resume => api.resumeScheduledRollout(
      id,
      ResumeScheduledRollout(version: rollout.version, catchUp: catchUp),
    ),
    RolloutAction.retry => api.retryScheduledRollout(id, version),
    RolloutAction.finishNow => api.finishScheduledRolloutNow(id, version),
    // the rest is done from its own screen
    RolloutAction.stepBack => api.pauseScheduledRollout(id),
    RolloutAction.cancel => api.cancelScheduledRollout(id),
    RolloutAction.archive => api.archiveScheduledRollout(id),
    RolloutAction.unarchive => api.unarchiveScheduledRollout(id),
    RolloutAction.takeOwnership => api.takeScheduledRolloutOwnership(id),
    RolloutAction.takeOver => api.takeOverScheduledRolloutEnabler(id),
  };
}

/// How to open a scheduled rollout from another page.
enum RolloutOpenAs { view, edit, stepBack }

/// The one that the page's address asks for, which is in [environmentId].
typedef RolloutAsked = ({String id, String environmentId, RolloutOpenAs as});

const routeScheduledRollouts = '/scheduled-rollouts';

/// Goes to the Scheduled Rollouts page with [rollout] open.
Future<bool> openScheduledRollout(
  ScheduledRollout rollout, {
  RolloutOpenAs as = RolloutOpenAs.view,
}) => ManagementRepositoryClientBloc.router.navigateTo(
  routeScheduledRollouts,
  params: {
    'envid': [rollout.environmentId],
    'id': [rollout.id],
    if (as != RolloutOpenAs.view) 'as': [as.name],
  },
);

/// What the address of the Scheduled Rollouts page asks to have open, if anything.
RolloutAsked? rolloutAsked(Map<String, List<String>> params) {
  final id = params['id']?.firstOrNull;
  final environmentId = params['envid']?.firstOrNull;
  if (id == null || environmentId == null) return null;
  final as = params['as']?.firstOrNull;
  return (
    id: id,
    environmentId: environmentId,
    as:
        RolloutOpenAs.values.firstWhereOrNull((v) => v.name == as) ??
        RolloutOpenAs.view,
  );
}

/// The scheduled rollouts of the current environment, and the one being edited.
class ScheduledRolloutsBloc
    implements Bloc, ManagementRepositoryAwareBloc, RolloutActor {
  @override
  final ManagementRepositoryClientBloc mrClient;
  final ScheduledRolloutServiceApi _api;
  final EnvironmentFeatureServiceApi _features;
  final FeatureGroupServiceApi _groups;
  final ApplicationServiceApi? _givenApplications;
  late final ApplicationServiceApi _applications =
      _givenApplications ?? ApplicationServiceApi(mrClient.apiClient);

  final _rollouts = BehaviorSubject<List<ScheduledRollout>?>();
  final _editing = BehaviorSubject<RolloutOpen?>.seeded(null);
  late final StreamSubscription<List<Environment>> _environments;
  late final StreamSubscription<String?> _environmentChosen;
  String? _environmentId;

  List<Environment> _known = const [];
  final _shownEnvironments = BehaviorSubject<List<Environment>>();
  int _environmentLists = 0;
  bool _disposed = false;

  /// the current application's environments that the person has a role in, as last told
  List<Environment> get environments => _known;

  /// [environments], each time they change
  Stream<List<Environment>> get environmentsStream => _shownEnvironments.stream;

  /// what each environment is called, by id
  Map<String, String> get _names => {
    for (final e in environments) e.id: e.name,
  };
  bool _includeArchived = false;

  /// null until the current environment's have been loaded
  List<ScheduledRollout>? _found;

  /// why the last load has nothing to show
  (Object, StackTrace)? _failed;
  RolloutOrder _order = RolloutOrder.updated;
  bool _descending = true;
  int _loads = 0;
  int _opens = 0;
  Timer? _moving;
  final DateTime Function() _now;

  /// the ids of the features to start a new one with as soon as there is an environment, and then none
  List<String> _startWith;

  /// what to open once its environment is there, and then null
  RolloutAsked? _asked;

  ScheduledRolloutsBloc(
    this.mrClient, {
    List<String> startWith = const [],
    RolloutAsked? open,
    ScheduledRolloutServiceApi? api,
    EnvironmentFeatureServiceApi? features,
    FeatureGroupServiceApi? groups,
    ApplicationServiceApi? applications,
    DateTime Function() now = DateTime.now,
  }) : _now = now,
       _givenApplications = applications,
       _startWith = startWith,
       _asked = open,
       _api = api ?? ScheduledRolloutServiceApi(mrClient.apiClient),
       _features = features ?? EnvironmentFeatureServiceApi(mrClient.apiClient),
       _groups = groups ?? FeatureGroupServiceApi(mrClient.apiClient) {
    final valley = mrClient.streamValley;
    valley.includeEnvironmentsInApplicationRequest = true;
    // before listening, or the one last chosen would be told to this, and shown instead
    if (open != null) mrClient.setCurrentEnvId(open.environmentId);
    _environments = valley.currentApplicationEnvironmentsStream.listen(
      _environmentsTold,
    );
    _environmentChosen = valley.currentEnvIdStream.listen(
      _environmentChosenElsewhere,
    );
    valley.getCurrentApplicationEnvironments();
  }

  /// null while they are being loaded
  Stream<List<ScheduledRollout>?> get rollouts => _rollouts.stream;
  Stream<RolloutOpen?> get editing => _editing.stream;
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

  /// Shows what was found as it should be by now, and again when the next of them moves on.
  void _show() {
    final found = _found;
    if (found == null) {
      // still loading, or it failed: only how it will be sorted has changed
      return switch (_failed) {
        (final e, final s) => _rollouts.addError(e, s),
        null => _rollouts.add(null),
      };
    }
    final now = _now();
    final shown = [for (final r in found) asOf(r, now)];
    _rollouts.add(sortRollouts(shown, _order, descending: _descending));
    _moving?.cancel();
    final next = shown.map(movesOnAt).nonNulls.minOrNull;
    if (next == null) return;
    final wait = next.difference(now);
    // a browser can't wait for more than 24 days
    const longest = Duration(hours: 1);
    _moving = Timer(wait > longest ? longest : wait, _show);
  }

  /// The application lists every one of its environments, but the person can only see the scheduled rollouts of those
  /// they have a role in, so only those are offered.
  Future<void> _environmentsTold(List<Environment> environments) async {
    final told = ++_environmentLists;
    final visible = await _visibleOf(environments);
    // another application's, or the same one's again, were told meanwhile
    if (told != _environmentLists || _disposed) return;
    _environmentsAre(visible);
  }

  Future<List<Environment>> _visibleOf(List<Environment> environments) async {
    final applicationId = environments.firstOrNull?.applicationId;
    if (applicationId == null) return environments;
    try {
      final permissions = await _applications.applicationPermissions(
        applicationId,
      );
      final seen = {
        for (final e in permissions.environments)
          if (e.roles.isNotEmpty) e.id,
      };
      return [
        for (final e in environments)
          if (seen.contains(e.id)) e,
      ];
    } catch (_) {
      // offering them all is what it did before, and the server still refuses those the person can't see
      return environments;
    }
  }

  void _environmentsAre(List<Environment> environments) {
    _known = environments;
    _shownEnvironments.add(environments);
    final ids = environments.map((e) => e.id).toSet();
    // the environments of the application being left can come first
    final asked = ids.contains(_asked?.environmentId) ? _asked : null;
    if (asked != null) {
      _asked = null;
      selectEnvironment(asked.environmentId);
      _openAsked(asked);
      return;
    }
    if (ids.contains(_environmentId)) return;
    final remembered = mrClient.streamValley.currentEnvId;
    // it belongs to the application being left
    _opens++;
    _editing.add(null);
    _environmentId = ids.contains(remembered)
        ? remembered
        : environments.isEmpty
        ? null
        : environments.first.id;
    load();
    final features = _startWith;
    if (features.isNotEmpty && _environmentId != null) {
      _startWith = const [];
      create(features: features)
          .catchError((Object e, StackTrace s) => mrClient.dialogError(e, s));
    }
  }

  /// The current environment was chosen somewhere else while this is shown, such as by opening a scheduled rollout
  /// found by the search: show that one's.
  void _environmentChosenElsewhere(String? id) {
    if (id == null ||
        id == _environmentId ||
        !environments.any((e) => e.id == id)) {
      return;
    }
    _opens++;
    _editing.add(null);
    _environmentId = id;
    load();
  }

  Future<void> selectEnvironment(String id) {
    _opens++;
    _environmentId = id;
    mrClient.setCurrentEnvId(id);
    return load();
  }

  /// Opens it as it was asked for, or only to look at if that can't be done to it now.
  Future<void> _openAsked(RolloutAsked asked) async {
    try {
      await _open((_) async {
        final rollout = await _api.getScheduledRollout(asked.id);
        return switch (asked.as) {
          RolloutOpenAs.edit when canChange(rollout) => _editOf(rollout.id),
          RolloutOpenAs.stepBack
              when actionsFor(rollout).contains(RolloutAction.stepBack) &&
                  !pausesToStepBack(rollout) =>
            stepBackOf(rollout.id),
          _ => latest(rollout.id),
        };
      });
    } catch (e, s) {
      mrClient.dialogError(e, s);
    }
  }

  Future<void> showArchived(bool show) {
    _includeArchived = show;
    return load();
  }

  Future<void> load() async {
    // a slower answer about another environment must not replace this one's
    final load = ++_loads;
    final environmentId = _environmentId;
    _moving?.cancel();
    _found = environmentId == null ? const [] : null;
    _failed = null;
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
      if (load == _loads && !_rollouts.isClosed) {
        _failed = (e, s);
        _rollouts.addError(e, s);
      }
    }
  }

  /// Starts a new one, that covers the features with the ids in [features].
  Future<void> create({List<String> features = const []}) => _open((
    environmentId,
  ) async {
    final environment = await _featuresOf(environmentId);
    final draft = RolloutDraft.create(
      environmentId,
      timeZone: browser.timeZone ?? 'UTC',
    );
    for (final id in features) {
      final feature = environment.features.firstWhereOrNull((f) => f.id == id);
      final fv = environment.featureValues.firstWhereOrNull(
        (v) => v.key == feature?.key && v.id != null,
      );
      if (feature != null && fv != null) {
        draft.featureValues.add(DraftFeatureValue.from(fv, feature));
      }
    }
    return RolloutEdit(draft, environment);
  });

  // the list may be old, so each of these starts with what it is now

  Future<void> edit(ScheduledRollout rollout) =>
      _open((_) => _editOf(rollout.id));

  Future<RolloutEdit> _editOf(String id) async {
    final latest = await _api.getScheduledRollout(id);
    final environment = await _featuresOf(latest.environmentId);
    final groups = await _groupsOf(latest, environment);
    return RolloutEdit(
      RolloutDraft.edit(latest, environment, groups: groups),
      environment,
      groups: groups,
    );
  }

  /// Starts copying [rollout], whatever state it is in, to [to] or to its own environment.
  Future<void> copy(ScheduledRollout rollout, {String? to}) => _open((_) async {
    final latest = await _api.getScheduledRollout(rollout.id);
    return RolloutCopying(latest, to ?? latest.environmentId);
  });

  /// [rollout] as it is now
  Future<ScheduledRollout> reread(ScheduledRollout rollout) =>
      _api.getScheduledRollout(rollout.id);

  /// What a copy of [rollout] would have there.
  Future<ScheduledRolloutCopyPreview> previewCopy(
    ScheduledRollout rollout,
    String environmentId,
  ) => _api.previewScheduledRolloutCopy(
    rollout.id,
    ScheduledRolloutCopyTo(environmentId: environmentId),
  );

  /// Makes the copy, and shows it where it is.
  Future<void> createCopy(
    ScheduledRollout rollout,
    CopyScheduledRollout copy,
  ) async {
    final asked = _opens;
    final application = mrClient.streamValley.currentAppId;
    final made = await _api.copyScheduledRollout(rollout.id, copy);
    // they may have left it while it was being made
    if (_editing.isClosed) return;
    // nothing is told of another application until its environments have been loaded
    if (asked != _opens || application != mrClient.streamValley.currentAppId) {
      return load();
    }
    if (made.environmentId != _environmentId) {
      selectEnvironment(made.environmentId);
    }
    // it has been made by now, so not being able to show it isn't a reason to make another
    await showOrClose(made);
  }

  Future<ScheduledRolloutLinks> links(ScheduledRollout rollout) =>
      _api.getScheduledRolloutLinks(rollout.id);

  /// What pulling the changes to what [rollout] was copied from would do.
  Future<ScheduledRolloutPullPreview> previewPull(ScheduledRollout rollout) =>
      _api.previewScheduledRolloutPull(rollout.id);

  /// Shows one that another is linked to, in its own environment.
  Future<void> viewLinked(ScheduledRolloutLinked linked) {
    final id = linked.id!;
    if (linked.environmentId != _environmentId) {
      selectEnvironment(linked.environmentId!);
    }
    return _open((_) => latest(id));
  }

  /// Opens what pulling changes to [rollout] would do.
  Future<void> reviewPull(ScheduledRollout rollout) =>
      _open((_) => pullingTo(rollout.id));

  /// [id] and the changes it can pull, or only to look at if it isn't linked to one they can see any more.
  Future<RolloutOpen> pullingTo(String id) async {
    final original = (await _api.getScheduledRolloutLinks(id)).upstream;
    if (original?.id == null) return latest(id);
    // the preview says which version it is of, so it comes last
    final rollout = await _api.getScheduledRollout(id);
    return RolloutPulling(
      rollout,
      original!,
      await _api.previewScheduledRolloutPull(id),
    );
  }

  /// Pulls changes to [rollout], and shows it.
  Future<void> pull(
    ScheduledRollout rollout,
    PullScheduledRollout request,
  ) async {
    final asked = _opens;
    await _api.pullScheduledRollout(rollout.id, request);
    if (_editing.isClosed) return;
    asked == _opens ? await showOrClose(rollout) : load();
  }

  /// Leaves the changes that were made up to [revision] of what [rollout] was copied from.
  Future<void> skipPull(ScheduledRollout rollout, int revision) =>
      _api.skipScheduledRolloutPull(
        rollout.id,
        SkipScheduledRolloutPull(upstreamRevision: revision),
      );

  Future<void> unlink(ScheduledRollout rollout) =>
      _api.unlinkScheduledRollout(rollout.id);

  /// Every scheduled rollout in the application's other environments, by name. An environment they can't see into has
  /// none for them.
  Future<List<ScheduledRollout>> inOtherEnvironments() async {
    final found = await Future.wait([
      for (final e in environments)
        if (e.id != _environmentId)
          _api
              .listScheduledRollouts(e.id, includeArchived: true)
              .then(
                (l) => l.scheduledRollouts,
                onError: (Object error) =>
                    error is ApiException && error.code == 404
                    ? <ScheduledRollout>[]
                    : throw error,
              ),
    ]);
    return sortRollouts(
      found.flattenedToList,
      RolloutOrder.name,
      descending: false,
    );
  }

  /// [rollout] as the server has it, to do [action] to. The list may be behind, or have only worked out where it should
  /// be: if it can't be done any more, the list is loaded again to show why, and this is null.
  @override
  Future<ScheduledRollout?> readyFor(
    RolloutAction action,
    ScheduledRollout rollout,
  ) async {
    final latest = await _api.getScheduledRollout(rollout.id);
    if (actionsFor(latest).contains(action)) return latest;
    if (!_rollouts.isClosed) load();
    return null;
  }

  Future<void> view(ScheduledRollout rollout) =>
      _open((_) => latest(rollout.id));

  /// A scheduled rollout to look at, as it and what it covers are now.
  Future<RolloutEdit> latest(String id) async {
    final rollout = await _api.getScheduledRollout(id);
    final environment = await _featuresOf(rollout.environmentId);
    final groups = await _groupsOf(rollout, environment);
    return RolloutEdit(
      RolloutDraft.edit(rollout, environment, groups: groups),
      environment,
      viewing: true,
      environmentName: _names[rollout.environmentId] ?? '',
      groups: groups,
    );
  }

  Future<EnvironmentFeaturesResult> _featuresOf(String environmentId) =>
      _features.getFeaturesForEnvironment(environmentId, includeFeatures: true);

  /// The members of the environment's groups, if [rollout] changes the value of one that isn't being served: it may
  /// have gone, or it may only have no strategy.
  Future<GroupMembers> _groupsOf(
    ScheduledRollout rollout,
    EnvironmentFeaturesResult environment,
  ) async {
    final served = {
      for (final fv in environment.featureValues)
        for (final s in fv.featureGroupStrategies ?? const [])
          (fv.id, s.featureGroupId),
    };
    final unserved = rollout.featureValues.any(
      (f) => f.targets.any(
        (t) =>
            t.type == ScheduledRolloutTargetType.FG_VALUE &&
            !served.contains((f.featureValueId, t.strategyRef)),
      ),
    );
    if (!unserved) return const {};
    final members = <(String?, String)>{};
    var found = 0;
    // the server gives at most 100 at a time
    for (var page = 0; ; page++) {
      final groups = await _groups.listFeatureGroups(
        rollout.applicationId,
        environmentId: rollout.environmentId,
        max: 100,
        page: page,
      );
      for (final g in groups.featureGroups) {
        members.addAll(g.features.map((f) => (g.id, f.key)));
      }
      found += groups.featureGroups.length;
      if (groups.featureGroups.isEmpty || found >= groups.count) return members;
    }
  }

  /// Opens what [make] makes, unless something else was opened, or this was left, while it was being made.
  Future<void> _open(Future<RolloutOpen> Function(String) make) async {
    final asked = ++_opens;
    try {
      final edit = await make(_environmentId!);
      if (asked == _opens && !_editing.isClosed) _editing.add(edit);
    } catch (_) {
      if (asked == _opens) rethrow;
    }
  }

  void close() {
    _opens++;
    _editing.add(null);
    load();
  }

  Future<ScheduledRolloutPreview> preview(
    ScheduledRolloutPreviewRequest request,
  ) => _api.previewScheduledRollout(request);

  /// Saves [draft], and then enables it if asked to. If that is refused it has still been saved, so what is being
  /// edited becomes the saved one: saving it again must not make another.
  Future<void> save(RolloutDraft draft, {bool enable = false}) async {
    final existing = draft.existing;
    final saved = existing == null
        ? await _api.createScheduledRollout(
            draft.environmentId,
            draft.toCreate(),
          )
        : await _api.updateScheduledRollout(existing.id, draft.toUpdate());
    if (enable) {
      try {
        await _api.enableScheduledRollout(
          saved.id,
          ScheduledRolloutVersion(version: saved.version),
        );
      } catch (e) {
        if (_editingOf(draft) case final edit?) {
          _editing.add(
            RolloutEdit(
              RolloutDraft.edit(saved, edit.environment, groups: edit.groups),
              edit.environment,
              groups: edit.groups,
              notEnabled: e,
            ),
          );
          return;
        }
        // they have left it, so they are told wherever they are now
        mrClient.addSnackbar(
          RolloutNotDone(
            says: (l10n) => l10n.rolloutNamedNotEnabled(saved.name),
            error: e,
          ),
        );
      }
    }
    if (_editing.isClosed) return;
    // they may have left it, and opened another
    _editingOf(draft) == null ? load() : close();
  }

  /// what is being edited, if it is still [draft]
  RolloutEdit? _editingOf(RolloutDraft draft) {
    final edit = _editing.isClosed ? null : _editing.value;
    return edit is RolloutEdit && identical(edit.draft, draft) ? edit : null;
  }

  @override
  Future<void> stepBack(ScheduledRollout rollout, {StepBackTo? to}) =>
      _open((_) => stepBackOf(rollout.id, to: to));

  /// Shows [rollout] to look at, or the list if it can't be read.
  Future<void> showOrClose(ScheduledRollout rollout) async {
    try {
      await view(rollout);
    } catch (e, s) {
      close();
      mrClient.dialogError(e, s);
    }
  }

  /// A scheduled rollout to step back, and where to, as they are now.
  Future<RolloutStepBack> stepBackOf(String id, {StepBackTo? to}) async {
    final rollout = await _api.getScheduledRollout(id);
    final found = await _api.getScheduledRolloutPositions(id);
    return RolloutStepBack(
      rollout,
      found.positions,
      _names[rollout.environmentId] ?? '',
      to: to,
    );
  }

  /// What [id] did at each point, and each time it was stepped back, newest first.
  Future<ScheduledRolloutLog> history(String id) =>
      _api.getScheduledRolloutLog(id);

  /// The points [id] can be stepped back to now. It can always be stepped back to before it started.
  Future<Set<DateTime>> stepBackPositions(String id) async => {
    for (final p in (await _api.getScheduledRolloutPositions(id)).positions)
      p.at.toUtc(),
  };

  Future<ScheduledRolloutStepBackPreview> previewStepBack(
    String id,
    DateTime? toAt,
  ) => _api.previewScheduledRolloutStepBack(
    id,
    ScheduledRolloutStepBackTo(toAt: toAt),
  );

  /// Steps [open] back, and then cancels it if asked to and all of it could be undone. Being refused is only thrown to
  /// someone who still has it open.
  Future<void> runStepBack(
    RolloutStepBack open,
    ScheduledRolloutStepBack request, {
    bool cancel = false,
  }) async {
    final ScheduledRollout(:id, :name) = open.rollout;
    bool isOpen() => !_editing.isClosed && identical(_editing.value, open);
    try {
      final after = await _api.stepBackScheduledRollout(id, request);
      if (cancel && after.status == ScheduledRolloutStatus.PAUSED) {
        try {
          await _api.cancelScheduledRollout(id);
        } catch (e) {
          mrClient.addSnackbar(
            RolloutNotDone(
              says: (l10n) => l10n.rolloutSteppedBackNotCancelled(name),
              error: e,
            ),
          );
        }
      }
    } catch (e) {
      if (isOpen()) rethrow;
      mrClient.addSnackbar(
        RolloutNotDone(
          says: (l10n) => l10n.rolloutNotSteppedBack(name),
          error: e,
        ),
      );
    }
    if (_editing.isClosed) return;
    isOpen() ? await showOrClose(open.rollout) : load();
  }

  @override
  Future<void> run(
    RolloutAction action,
    ScheduledRollout rollout, {
    bool catchUp = false,
  }) async {
    try {
      await runRolloutAction(_api, action, rollout, catchUp: catchUp);
    } finally {
      // refused or not, it may no longer be as the list shows it
      if (!_rollouts.isClosed) load();
    }
  }

  /// Whether they are its owner. Only the owner chooses its editors.
  bool owns(ScheduledRollout rollout) =>
      rollout.owner != null && rollout.owner?.id == mrClient.person.id?.id;

  /// what the environment of [rollout] is called
  String environmentOf(ScheduledRollout rollout) =>
      _names[rollout.environmentId] ?? '';

  bool mayTransfer(ScheduledRollout rollout) =>
      rollout.archivedAt == null &&
      (owns(rollout) || rollout.callerIsAdmin == true);

  Future<List<AnemicPerson>> editorsOf(ScheduledRollout rollout) async =>
      (await _api.getScheduledRolloutEditors(rollout.id)).editors;

  Future<void> setEditors(ScheduledRollout rollout, List<String> ids) =>
      _api.setScheduledRolloutEditors(
        rollout.id,
        UpdateScheduledRolloutEditors(editors: ids),
      );

  /// What the person should know before they are made its owner.
  Future<ScheduledRolloutOwnerCheck> checkOwner(
    ScheduledRollout rollout,
    String personId,
  ) => _api.checkScheduledRolloutOwner(
    rollout.id,
    ScheduledRolloutOwner(personId: personId),
  );

  Future<void> transfer(ScheduledRollout rollout, String personId) async {
    try {
      await _api.transferScheduledRollout(
        rollout.id,
        ScheduledRolloutOwner(personId: personId),
      );
    } finally {
      if (!_rollouts.isClosed) load();
    }
  }

  /// The people who can be chosen for [rollout] whose name or email has [text] in it, other than those with the ids in
  /// [without]. The server says who they are.
  Future<List<({String id, String name, String email})>> findPeople(
    ScheduledRollout rollout,
    String text, {
    Iterable<String> without = const [],
  }) async => [
    for (final p in (await _api.findScheduledRolloutPeople(
      rollout.id,
      filter: text,
      without: [...without],
    )).people)
      (id: p.id, name: p.name, email: p.email ?? ''),
  ];

  @override
  void dispose() {
    _disposed = true;
    _moving?.cancel();
    _environments.cancel();
    _environmentChosen.cancel();
    _rollouts.close();
    _editing.close();
    _shownEnvironments.close();
  }
}
