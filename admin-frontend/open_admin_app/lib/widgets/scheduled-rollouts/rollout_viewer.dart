import 'dart:async';
import 'dart:math';

import 'package:flutter/foundation.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_actions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_copy.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_history.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_links.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_people.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_player.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_table.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_track.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// Shows a scheduled rollout: what is wrong with it, where it is on its timeline, and what each feature serves at each
/// point beside what it serves now. Looking changes nothing. It keeps up with the scheduled rollout while it is open,
/// and is the same page as stepping it back, which is started from here.
class RolloutViewer extends StatefulWidget {
  /// how often to look when nothing is about to happen: someone can still pause it, say
  static const idle = Duration(minutes: 1);

  /// how often to look once a point is due, until it has been applied
  static const due = Duration(seconds: 5);

  /// how often now is moved along the timeline
  static const moves = Duration(seconds: 10);

  final ScheduledRolloutsBloc bloc;
  final RolloutEdit edit;
  final DateTime Function() now;

  const RolloutViewer({
    super.key,
    required this.bloc,
    required this.edit,
    this.now = DateTime.now,
  });

  @override
  State<RolloutViewer> createState() => _RolloutViewerState();
}

const _onTime = {
  ScheduledRolloutStatus.SCHEDULED,
  ScheduledRolloutStatus.RUNNING,
};

bool _movesByItself(ScheduledRollout rollout) =>
    rollout.archivedAt == null && _onTime.contains(rollout.status);

/// one that has stopped where it is, and goes on from there if someone resumes it
bool _resumable(ScheduledRollout rollout) =>
    rollout.archivedAt == null &&
    const {
      ScheduledRolloutStatus.PAUSED,
      ScheduledRolloutStatus.CANCELLED,
    }.contains(rollout.status);

/// how long ago it was last read from the server: in tens of seconds, then in minutes, then in hours
String checkedText(AppLocalizations l10n, Duration ago) => ago.inSeconds < 60
    ? l10n.rolloutChecked(ago.inSeconds ~/ 10 * 10)
    : ago.inMinutes < 60
    ? l10n.rolloutCheckedMinutes(ago.inMinutes)
    : l10n.rolloutCheckedHours(ago.inHours);

/// how long to wait before seeing whether [rollout] has moved on
Duration untilNextLook(ScheduledRollout rollout, DateTime now) {
  final next = nextChange(rollout);
  if (next == null || !_onTime.contains(rollout.status)) {
    return RolloutViewer.idle;
  }
  final wait = next.difference(now) + const Duration(seconds: 1);
  if (wait > RolloutViewer.idle) return RolloutViewer.idle;
  return wait.isNegative ? RolloutViewer.due : wait;
}

/// Where [rollout] is along its [points] at [now], counted in stops: 0 is before it started, and part of a stop is how
/// much of the time to the next point has gone. It doesn't get to a point until that has been applied, and one that
/// was paused on the way stays there.
double placeOf(ScheduledRollout rollout, List<DateTime> points, DateTime now) {
  final position = rollout.positionAt;
  final reached = position == null
      ? 0
      : points.where((p) => !p.isAfter(position)).length;
  final from = position ?? rollout.enabledAt;
  final paused = rollout.status == ScheduledRolloutStatus.PAUSED;
  final at = _movesByItself(rollout)
      ? now
      : paused && rollout.archivedAt == null
      ? rollout.pausedAt
      : null;
  if (reached == points.length || from == null || at == null) {
    return reached.toDouble();
  }
  final next = points[reached];
  // stepped back past points whose time has gone, it isn't on its way to them
  if (!next.isAfter(from) || (paused && !at.isBefore(next))) {
    return reached.toDouble();
  }
  final share =
      at.difference(from).inMilliseconds / next.difference(from).inMilliseconds;
  return reached + share.clamp(0.0, 0.97);
}

/// Something in the table: what it is, how it is now, and how it is at the point being looked at. That is null until it
/// has been worked out, and [known] is whether it says how it was, rather than that nothing does.
typedef _Row = ({
  String feature,
  String what,
  String now,
  String? then,
  bool known,
  bool differs,
});

/// What a strategy, or a feature's default, serves, to compare: two different values can be shown in the same words.
typedef _Serves = ({Object? value, Object? percentage});

class _RolloutViewerState extends State<RolloutViewer> {
  late RolloutEdit _edit = widget.edit;

  /// how things are, and then after each point that is still to come. Null until that is known
  List<RolloutFrame>? _frames;

  /// where the handle is: 0 is before it started
  late int _index = _reached;
  late DateTime _checked = widget.now();
  Timer? _looking;
  Timer? _moving;
  Timer? _playing;
  String? _previewError;
  bool _stale = false;

  /// a point they asked to step back to that it can't be stepped back to
  DateTime? _unreachable;
  int _previews = 0;

  /// what it is linked to, and what it could pull. Null until they are known
  ScheduledRolloutLinks? _links;
  ScheduledRolloutPullPreview? _toPull;
  bool _linksFailed = false;
  int _linkReads = 0;
  int _looks = 0;

  /// how many of those have been answered
  int _looked = 0;

  RolloutDraft get _draft => _edit.draft;
  ScheduledRollout get _rollout => _draft.existing!;
  List<DateTime> get _points => _draft.points;

  /// the stop of the last point applied
  int get _reached => _points.where(_draft.isApplied).length;

  DateTime? _at(int stop) => stop == 0 ? null : _points[stop - 1];

  @override
  void initState() {
    super.initState();
    _preview(_edit);
    _readLinks();
    _lookLater();
    _moving = Timer.periodic(RolloutViewer.moves, (_) => setState(() {}));
  }

  @override
  void dispose() {
    _looking?.cancel();
    _moving?.cancel();
    _playing?.cancel();
    super.dispose();
  }

  void _lookLater() {
    _looking?.cancel();
    _looking = Timer(untilNextLook(_rollout, widget.now()), _look);
  }

  /// An answer that comes after a newer look was started is dropped: it can be from before what that one saw.
  Future<void> _look() async {
    final asked = ++_looks;
    bool dropped() => !mounted || asked != _looks;
    try {
      final latest = await widget.bloc.latest(_rollout.id);
      if (dropped()) return;
      final now = latest.draft.existing!;
      // a value it covers can change without it changing, and so can who its owner is to them
      if (_previewError != null ||
          now.version != _rollout.version ||
          now.upstream != _rollout.upstream ||
          now.canEdit != _rollout.canEdit ||
          now.callerIsAdmin != _rollout.callerIsAdmin ||
          !listEquals(now.problems, _rollout.problems) ||
          latest.environment != _edit.environment ||
          !setEquals(latest.groups, _edit.groups)) {
        await _preview(latest);
      }
      if (dropped()) return;
      _readLinks();
      setState(() {
        _stale = false;
        _checked = widget.now();
        _looked++;
      });
    } catch (_) {
      if (dropped()) return;
      setState(() => _stale = true);
    }
    _lookLater();
  }

  /// Reads what it is linked to, and what differs if there is something to pull and either has changed since. The links
  /// that were read before stay if they can't be read again, but not differences that are from before a change.
  Future<void> _readLinks() async {
    final asked = ++_linkReads;
    bool dropped() => !mounted || asked != _linkReads;
    final rollout = _rollout;
    try {
      final links = await widget.bloc.links(rollout);
      if (dropped()) return;
      final canPull = hasChangesToPull(rollout) && rollout.canEdit;
      final isCurrent =
          _toPull?.version == rollout.version &&
          _toPull?.upstreamRevision == links.upstream?.revision;
      setState(() {
        _links = links;
        _linksFailed = false;
        if (!canPull || !isCurrent) _toPull = null;
      });
      if (!canPull || isCurrent) return;
      final toPull = await widget.bloc.previewPull(rollout);
      if (!dropped()) setState(() => _toPull = toPull);
    } catch (_) {
      if (!dropped()) setState(() => _linksFailed = _links == null);
    }
  }

  /// Shows [edit] once what is still to come is known, so that it doesn't go and come back.
  /// An answer that comes after a newer one was asked for is dropped.
  Future<void> _preview(RolloutEdit edit) async {
    final asked = ++_previews;
    final request = edit.draft.previewRequest;
    ScheduledRolloutPreview? preview;
    String? error;
    try {
      if (request != null) preview = await widget.bloc.preview(request);
    } catch (e) {
      if (!mounted || asked != _previews) return;
      final reasons = refusalReasons(e);
      error = reasons.isEmpty
          ? AppLocalizations.of(context)!.rolloutPreviewFailed
          : reasons.map((r) => r.message).join(' ');
    }
    if (!mounted || asked != _previews) return;
    setState(() {
      final follows = _index == _reached && _playing == null;
      final at = _at(_index);
      _edit = edit;
      _frames = error == null ? framesOf(edit.draft.now, preview) : null;
      _previewError = error;
      if (follows) {
        _index = _reached;
      } else if (at != null) {
        // an edit can take away the point being looked at
        final same = _points.indexOf(at);
        _index = same < 0 ? min(_index, _points.length) : same + 1;
      }
      if (_index == _points.length) _stop();
    });
  }

  void _stop() {
    _playing?.cancel();
    _playing = null;
  }

  void _show(int index) => setState(() {
    _stop();
    _index = index;
  });

  void _playOrPause() => setState(() {
    if (_playing != null) return _stop();
    if (_index == _points.length) _index = 0;
    _playing = Timer.periodic(RolloutPlayer.pace, (_) {
      setState(() {
        if (_index < _points.length) _index++;
        if (_index == _points.length) _stop();
      });
    });
  });

  void _start(RolloutAction action, {StepBackTo? to}) => startRolloutAction(
    widget.bloc,
    _rollout,
    action,
    stepBackTo: to,
    onTried: _look,
  );

  /// Steps back to the point being looked at, once the server says it can be: otherwise one that is running would be
  /// paused, and the step back would open at now, for nothing.
  Future<void> _stepBackHere() async {
    final at = _at(_index);
    if (at != null) {
      final Set<DateTime> positions;
      try {
        positions = await widget.bloc.stepBackPositions(_rollout.id);
      } catch (e, s) {
        widget.bloc.mrClient.dialogError(e, s);
        return;
      }
      if (!mounted) return;
      if (!positions.contains(at.toUtc())) {
        setState(() => _unreachable = at);
        return;
      }
    }
    _start(RolloutAction.stepBack, to: (at: at));
  }

  Future<void> _open(Future<void> Function() open) async {
    try {
      await open();
    } catch (e, s) {
      widget.bloc.mrClient.dialogError(e, s);
    }
  }

  void _transfer() => widget.bloc.mrClient.addOverlay(
    (_) => RolloutTransferDialog(
      bloc: widget.bloc,
      rollout: _rollout,
      onTried: _look,
    ),
  );

  void _editors() => widget.bloc.mrClient.addOverlay(
    (_) => RolloutEditorsDialog(
      bloc: widget.bloc,
      rollout: _rollout,
      // an archived one is history
      canChange: _rollout.archivedAt == null && widget.bloc.owns(_rollout),
    ),
  );

  String _name(AppLocalizations l10n, int stop) =>
      stop == 0 ? l10n.rolloutBeforeStart : l10n.rolloutPointNumber(stop);

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final error = TextStyle(color: theme.colorScheme.error);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        _header(l10n, theme),
        if (_rollout.description?.isNotEmpty == true)
          Text(_rollout.description!),
        if (hasChangesToPull(_rollout))
          Padding(
            padding: const EdgeInsets.only(top: 16.0),
            child: RolloutPullBanner(
              bloc: widget.bloc,
              rollout: _rollout,
              original: _links?.upstream,
              preview: _toPull,
              onTried: _look,
            ),
          ),
        _attention(l10n, theme),
        if (_stale)
          Padding(
            padding: const EdgeInsets.only(top: 8.0),
            child: Text(l10n.rolloutRefreshFailed, style: error),
          ),
        const SizedBox(height: 16.0),
        if (_points.isNotEmpty) ...[
          RolloutPanel(child: _timeline(l10n, theme)),
          const SizedBox(height: 16.0),
        ],
        if (_previewError != null)
          Padding(
            padding: const EdgeInsets.only(bottom: 8.0),
            child: Text(_previewError!, style: error),
          ),
        if (_draft.now.isNotEmpty) RolloutPanel(child: _table(l10n, theme)),
        if (_index < _reached &&
            actionsFor(_rollout).contains(RolloutAction.stepBack)) ...[
          const SizedBox(height: 16.0),
          _stepBack(l10n),
        ],
        if (_links case final links?
            when links.upstream != null || links.copies.isNotEmpty) ...[
          const SizedBox(height: 16.0),
          RolloutLinksPanel(
            bloc: widget.bloc,
            rollout: _rollout,
            links: links,
            onTried: _look,
          ),
        ],
        if (_linksFailed)
          Padding(
            padding: const EdgeInsets.only(top: 16.0),
            child: Text(l10n.rolloutLinkedFailed, style: error),
          ),
        // a draft has done nothing
        if (_rollout.status != ScheduledRolloutStatus.DRAFT) ...[
          const SizedBox(height: 16.0),
          RolloutHistory(
            rollout: _rollout,
            read: () => widget.bloc.history(_rollout.id),
            looks: _looked,
          ),
        ],
      ],
    );
  }

  Widget _header(AppLocalizations l10n, ThemeData theme) {
    final next = nextChange(_rollout);
    final owner = _rollout.owner?.name;
    final actions = actionsFor(_rollout);
    // what someone is most likely to want is a button, and the rest are in the menu
    final first = actions.where(
      const {
        RolloutAction.takeOwnership,
        RolloutAction.takeOver,
        RolloutAction.enable,
        RolloutAction.pause,
        RolloutAction.resume,
      }.contains,
    );
    final bloc = widget.bloc;
    return Wrap(
      spacing: 16.0,
      runSpacing: 8.0,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        RolloutStatusIcon(_rollout),
        FHTestId(
          'rollout-view-status',
          child: Text(
            rolloutStatusText(l10n, _rollout),
            style: theme.textTheme.titleMedium,
          ),
        ),
        Text(_edit.environmentName, style: theme.textTheme.bodyMedium),
        Text(
          [
            if (next != null) l10n.rolloutNextAt(pointText(next)),
            if (owner != null) l10n.rolloutOwnedBy(owner),
          ].join(' · '),
          style: theme.textTheme.bodySmall,
        ),
        if (_rollout.upstream != null) RolloutCopiedFrom(_rollout),
        for (final a in first)
          FHTestId(
            'rollout-view-${a.name}',
            child: OutlinedButton(
              onPressed: () => _start(a),
              child: Text(actionText(l10n, _rollout, a)),
            ),
          ),
        if (canChange(_rollout))
          FHTestId(
            'rollout-view-edit',
            child: OutlinedButton(
              onPressed: () => _open(() => bloc.edit(_rollout)),
              child: Text(l10n.edit),
            ),
          ),
        FHTestId(
          'rollout-view-more',
          child: PopupMenuButton<VoidCallback>(
            tooltip: l10n.rolloutActionsFor(_rollout.name),
            onSelected: (run) => run(),
            itemBuilder: (_) => [
              for (final a in actions.difference(first.toSet()))
                PopupMenuItem(
                  value: () => _start(a),
                  child: Text(actionText(l10n, _rollout, a)),
                ),
              PopupMenuItem(
                value: () => _open(() => bloc.copy(_rollout)),
                child: Text(l10n.rolloutCopy),
              ),
              PopupMenuItem(value: _editors, child: Text(l10n.rolloutEditors)),
              if (bloc.mayTransfer(_rollout))
                PopupMenuItem(
                  value: _transfer,
                  child: Text(l10n.rolloutTransfer),
                ),
            ],
          ),
        ),
      ],
    );
  }

  /// everything wrong with it, and what it set that is no longer how it set it
  Widget _attention(AppLocalizations l10n, ThemeData theme) {
    final since = _changedSince(l10n);
    if (_rollout.problems.isEmpty && since.isEmpty) return const SizedBox();
    final amber = FHColors.of(context).warning;
    return Container(
      width: double.infinity,
      margin: const EdgeInsets.only(top: 16.0),
      padding: const EdgeInsets.all(12.0),
      decoration: BoxDecoration(
        color: amber.withValues(alpha: 0.10),
        border: Border.all(color: amber.withValues(alpha: 0.5)),
        borderRadius: FHRadius.small,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          RolloutProblems(_rollout),
          for (final s in since)
            Padding(padding: const EdgeInsets.only(top: 4.0), child: Text(s)),
        ],
      ),
    );
  }

  /// What something else has changed since this set it, and whether this will change it again. A change that this has
  /// still to make, or undo, isn't one of them.
  List<String> _changedSince(AppLocalizations l10n) {
    if (_reached == 0 ||
        const {
          ScheduledRolloutStatus.STEPPING_BACK,
          ScheduledRolloutStatus.STEP_BACK_INCOMPLETE,
        }.contains(_rollout.status)) {
      return const [];
    }
    final outstanding = {
      for (final f in _rollout.featureValues)
        if (f.outstanding) f.featureValueId,
    };
    final set = _draft.scheduledBy(_at(_reached));
    final now = widget.now();
    // the points it was stepped back from. One that was paused, or cancelled, before a point never reached it, so
    // something else set a value that is as that point sets it. Cancelling one that was stepped back keeps the reason
    final passed = [
      if (_rollout.pauseReason == ScheduledRolloutPauseReason.STEPPED_BACK)
        for (final p in _points)
          if (!_draft.isApplied(p) && !p.isAfter(now)) p,
    ];
    final said = <String>[];
    for (final f in _draft.featureValues) {
      if (f.type == null || outstanding.contains(f.id)) continue;
      for (final t in f.targets) {
        final was = _serves(set[f.id]!, t.type, t.ref);
        final is_ = _serves(f.now, t.type, t.ref);
        if (was == null || is_ == null) continue;
        // a point changes only what it says of the value and the percentage, so each is looked at by itself, and what
        // is changed again at the same point is said together
        final again = <int, List<String>>{};
        void look(
          Object? Function(_Serves) of,
          bool Function(DraftStep) sets,
          String Function(Object?) words,
        ) {
          if (of(was) == of(is_)) return;
          // what a step back left as it was (locked, archived or someone's change kept) is still as one of those set
          // it, and that isn't something else changing it
          final left = passed.any(
            (p) =>
                (t.steps[p] != null && sets(t.steps[p]!)) &&
                of(_serves(_draft.plannedBy(p)[f.id]!, t.type, t.ref)!) ==
                    of(is_),
          );
          if (left) return;
          final next = _points.indexWhere(
            (p) =>
                !_draft.isApplied(p) && t.steps[p] != null && sets(t.steps[p]!),
          );
          again.putIfAbsent(next, () => []).add(words(of(was)));
        }

        look(
          (s) => s.percentage,
          (s) => s.setsPercentage,
          (p) => _percentage(l10n, t.type, p) ?? l10n.rolloutNoValue,
        );
        look((s) => s.value, (s) => s.setsValue, (v) => valueText(l10n, v));
        again.forEach(
          (next, was) => said.add(
            [
              l10n.rolloutChangedSince(
                f.key,
                targetWords(l10n, t.type, t.name),
                was.join(' · '),
              ),
              switch (next) {
                -1 => l10n.rolloutChangedSinceStays,
                final i when _movesByItself(_rollout) =>
                  l10n.rolloutChangedSinceAgain(_name(l10n, i + 1)),
                // it only gets there if someone resumes it
                final i when _resumable(_rollout) =>
                  l10n.rolloutChangedSinceAgainIfResumed(_name(l10n, i + 1)),
                _ => l10n.rolloutChangedSinceStopped,
              },
            ].join(' '),
          ),
        );
      }
    }
    return said;
  }

  Widget _timeline(AppLocalizations l10n, ThemeData theme) {
    // the slider can ask about these once there are others
    final points = _points;
    final reached = _reached;
    final now = widget.now();
    final next = reached < points.length ? points[reached] : null;
    final ago = now.difference(_checked);
    String says(int i) {
      final stop = i == 0
          ? l10n.rolloutBeforeStart
          : l10n.rolloutPointOf(i, points.length, pointText(points[i - 1]));
      return i == reached ? l10n.rolloutPointIsNow(stop) : stop;
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 16.0,
          runSpacing: 8.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            FHTestId(
              'rollout-view-play',
              child: IconButton(
                icon: Icon(_playing == null ? Icons.play_arrow : Icons.pause),
                tooltip: _playing == null
                    ? l10n.rolloutPlay
                    : l10n.rolloutPausePlaying,
                onPressed: _playOrPause,
              ),
            ),
            Text(l10n.rolloutViewDrag, style: theme.textTheme.bodySmall),
            Text(checkedText(l10n, ago), style: theme.textTheme.bodySmall),
            FHTestId(
              'rollout-view-now',
              child: OutlinedButton(
                onPressed: _index == reached ? null : () => _show(reached),
                child: Text(l10n.rolloutBackToNow),
              ),
            ),
          ],
        ),
        const SizedBox(height: 8.0),
        TweenAnimationBuilder<double>(
          tween: Tween(end: placeOf(_rollout, points, now)),
          duration: MediaQuery.disableAnimationsOf(context)
              ? Duration.zero
              : const Duration(seconds: 2),
          curve: Curves.easeInOut,
          builder: (_, place, _) => RolloutTrack(
            testId: 'rollout-view-at',
            index: _index,
            now: min(place, points.length.toDouble()),
            nowMoves: true,
            nowLabel: _movesByItself(_rollout)
                ? l10n.rolloutNowIs(DateFormat.Hm().format(now.toLocal()))
                : l10n.rolloutNow,
            says: says,
            onChanged: _show,
            stops: [
              for (var i = 0; i <= points.length; i++)
                RolloutStop(
                  _name(l10n, i),
                  at: i == 0 ? null : pointText(points[i - 1]),
                  note: i == 0
                      ? null
                      : i <= reached
                      ? l10n.rolloutApplied
                      : i == reached + 1 && _movesByItself(_rollout)
                      ? _until(l10n, next!.difference(now))
                      : l10n.rolloutNotReached,
                ),
            ],
          ),
        ),
      ],
    );
  }

  String _until(AppLocalizations l10n, Duration wait) => wait.isNegative
      ? l10n.rolloutDueNow
      : wait.inDays >= 2
      ? l10n.rolloutInDays(wait.inDays)
      : wait.inHours >= 2
      ? l10n.rolloutInHours(wait.inHours)
      : l10n.rolloutInMinutes(max(1, wait.inMinutes));

  /// what is served at the stop being looked at, or null if that isn't known yet
  FeatureStates? get _then {
    if (_index <= _reached) {
      return _reached == 0 ? _draft.now : _draft.scheduledBy(_at(_index));
    }
    final at = _at(_index)!;
    return _frames?.lastWhere((f) => f.at == null || !f.at!.isAfter(at)).states;
  }

  /// what [_served] puts into words
  _Serves? _serves(
    FeatureState state,
    ScheduledRolloutTargetType type,
    String? ref,
  ) {
    if (type == ScheduledRolloutTargetType.FV_DEFAULT) {
      return (value: state.value, percentage: null);
    }
    final s = state.strategy(type, ref ?? '');
    return s == null
        ? null
        : (
            value: s.value,
            percentage: s.percentageKnown ? s.percentage : const NotKnown(),
          );
  }

  /// [percentage] in words, or null if there is none to say
  String? _percentage(
    AppLocalizations l10n,
    ScheduledRolloutTargetType type,
    Object? percentage,
  ) => switch (percentage) {
    NotKnown() => l10n.rolloutNotKnown,
    final int p => percentText(p),
    _
        when type == ScheduledRolloutTargetType.FV_APP_LINK ||
            type == ScheduledRolloutTargetType.FV_PORTFOLIO_LINK =>
      l10n.rolloutOwnPercentage,
    _ => null,
  };

  /// What one of a feature's strategies serves in [state], and to how many, or else its default value. Null if it has
  /// no such strategy.
  String? _served(
    AppLocalizations l10n,
    FeatureState state,
    ScheduledRolloutTargetType type,
    String? ref,
  ) {
    final s = _serves(state, type, ref);
    if (s == null) return null;
    return {
      ?_percentage(l10n, type, s.percentage),
      valueText(l10n, s.value),
    }.join(' · ');
  }

  bool _isKnown(
    FeatureState? state,
    ScheduledRolloutTargetType type,
    String? ref,
  ) {
    if (type == ScheduledRolloutTargetType.FV_DEFAULT) {
      return state?.value is! NotKnown;
    }
    final s = state?.strategy(type, ref ?? '');
    return s == null || (s.percentageKnown && s.value is! NotKnown);
  }

  List<_Row> _rows(AppLocalizations l10n) {
    final then = _then;
    final at = _at(_index);
    String lock(bool locked) =>
        locked ? l10n.rolloutLocked : l10n.rolloutUnlocked;
    return [
      for (final f in _draft.featureValues)
        if (f.type != null) ...[
          for (final (type, ref, name) in [
            for (final s in f.now.strategies) (s.type, s.ref, s.name),
            (ScheduledRolloutTargetType.FV_DEFAULT, null, null),
          ])
            (
              feature: f.key,
              what: targetWords(l10n, type, name),
              now: _served(l10n, f.now, type, ref) ?? '',
              then: switch (then?[f.id]) {
                null => null,
                final state => _served(l10n, state, type, ref) ?? '',
              },
              known: _isKnown(then?[f.id], type, ref),
              differs: switch (then?[f.id]) {
                null => false,
                final state =>
                  _serves(state, type, ref) != _serves(f.now, type, ref),
              },
            ),
          (
            feature: f.key,
            what: l10n.rolloutStepBackLock,
            now: lock(f.locked),
            then: then == null
                ? null
                : switch (_draft.lockedAt(f, at)) {
                    null => l10n.rolloutNotKnown,
                    final locked => lock(locked),
                  },
            known: _draft.lockedAt(f, at) != null,
            differs: _draft.lockedAt(f, at) != f.locked,
          ),
        ],
    ];
  }

  Widget _table(AppLocalizations l10n, ThemeData theme) {
    final environment = _edit.environmentName;
    final rows = _rows(l10n);
    final colours = theme.colorScheme;
    final at = _at(_index);
    final problems = [
      for (final f in _frames ?? const <RolloutFrame>[])
        if (at != null && f.at == at) ...f.problems,
    ];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: 16.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(
              _index > _reached
                  ? l10n.rolloutWillServe(_name(l10n, _index), environment)
                  : _reached == 0
                  ? l10n.rolloutServesNow(environment)
                  : _index == 0
                  ? l10n.rolloutServedBefore(environment)
                  : l10n.rolloutWasToServe(_name(l10n, _index), environment),
              style: theme.textTheme.titleMedium,
            ),
            Text(l10n.rolloutDiffersHelp, style: theme.textTheme.bodySmall),
          ],
        ),
        for (final p in problems)
          Padding(
            padding: const EdgeInsets.only(top: 4.0),
            child: Text(p, style: TextStyle(color: colours.error)),
          ),
        const SizedBox(height: 8.0),
        RolloutTable(
          widths: const [2, 2, 3, 3],
          headings: [
            l10n.rolloutColumnFeature,
            l10n.rolloutColumnWhat,
            l10n.rolloutNow,
            _index == 0
                ? l10n.rolloutBeforeStart
                : l10n.rolloutColumnAt(_name(l10n, _index)),
          ],
          rows: [
            for (final r in rows)
              TableRow(
                children: [
                  RolloutCell(Text(r.feature)),
                  RolloutCell(Text(r.what)),
                  RolloutCell(Text(r.now)),
                  RolloutCell(
                    Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: _thenOf(l10n, theme, r),
                    ),
                  ),
                ],
              ),
          ],
        ),
      ],
    );
  }

  Widget _thenOf(AppLocalizations l10n, ThemeData theme, _Row row) {
    final then = row.then;
    if (then == null) {
      return Text(_previewError == null ? '…' : l10n.rolloutNotKnown);
    }
    if (!row.differs || !row.known) return Text(then);
    final colours = theme.colorScheme;
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8.0, vertical: 2.0),
      decoration: BoxDecoration(
        color: colours.primaryContainer,
        borderRadius: FHRadius.extraSmall,
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Flexible(
            child: Text(
              then,
              style: TextStyle(
                color: colours.onPrimaryContainer,
                fontWeight: FontWeight.bold,
              ),
            ),
          ),
          const SizedBox(width: 8.0),
          // not by colour alone
          Icon(
            Icons.change_circle_outlined,
            size: 16.0,
            semanticLabel: l10n.rolloutDiffers,
            color: colours.onPrimaryContainer,
          ),
        ],
      ),
    );
  }

  Widget _stepBack(AppLocalizations l10n) => RolloutPanel(
    child: Wrap(
      spacing: 16.0,
      runSpacing: 8.0,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        Text(
          pausesToStepBack(_rollout)
              ? l10n.rolloutViewStepBackPauses
              : l10n.rolloutViewStepBackHelp,
        ),
        FHTestId(
          'rollout-view-step-back',
          child: FilledButton(
            onPressed: _stepBackHere,
            child: Text(l10n.rolloutStepBackToHere),
          ),
        ),
        if (_unreachable != null && _unreachable == _at(_index))
          Text(
            l10n.rolloutViewCannotStepBackTo(_name(l10n, _index)),
            style: TextStyle(color: Theme.of(context).colorScheme.error),
          ),
      ],
    ),
  );
}
