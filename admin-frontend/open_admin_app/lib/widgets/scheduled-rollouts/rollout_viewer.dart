import 'dart:async';

import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_player.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// Shows a scheduled rollout without being able to change it: what is wrong with it, and what each feature serves at
/// each point, from the one it is at. It keeps up with the scheduled rollout while it is open.
class RolloutViewer extends StatefulWidget {
  /// how often to look when nothing is about to happen: someone can still pause it, say
  static const idle = Duration(seconds: 30);

  /// how often to look once a point is due, until it has been applied
  static const due = Duration(seconds: 5);

  final ScheduledRolloutsBloc bloc;
  final RolloutEdit edit;

  const RolloutViewer({super.key, required this.bloc, required this.edit});

  @override
  State<RolloutViewer> createState() => _RolloutViewerState();
}

/// how long to wait before seeing whether [rollout] has moved on
Duration untilNextLook(ScheduledRollout rollout, DateTime now) {
  final next = nextChange(rollout);
  if (next == null ||
      !const {
        ScheduledRolloutStatus.SCHEDULED,
        ScheduledRolloutStatus.RUNNING,
      }.contains(rollout.status)) {
    return RolloutViewer.idle;
  }
  final wait = next.difference(now) + const Duration(seconds: 1);
  if (wait > RolloutViewer.idle) return RolloutViewer.idle;
  return wait.isNegative ? RolloutViewer.due : wait;
}

class _RolloutViewerState extends State<RolloutViewer> {
  late RolloutEdit _edit = widget.edit;
  late List<RolloutFrame> _frames = _framesOf(_edit.draft, null);
  Timer? _looking;
  String? _previewError;
  bool _stale = false;
  int _previews = 0;

  ScheduledRollout get _rollout => _edit.draft.existing!;

  @override
  void initState() {
    super.initState();
    _preview(_edit);
    _lookLater();
  }

  @override
  void dispose() {
    _looking?.cancel();
    super.dispose();
  }

  static List<RolloutFrame> _framesOf(
    RolloutDraft draft,
    ScheduledRolloutPreview? preview,
  ) => framesOf(
    draft.now,
    preview,
    past: draft.pastFrames,
    nowAt: draft.appliedUpTo,
  );

  void _lookLater() {
    _looking?.cancel();
    _looking = Timer(untilNextLook(_rollout, DateTime.now()), _look);
  }

  Future<void> _look() async {
    try {
      final latest = await widget.bloc.latest(_rollout.id);
      if (!mounted) return;
      // a value it covers can change without it changing
      if (_previewError != null ||
          latest.draft.existing!.version != _rollout.version ||
          latest.environment != _edit.environment ||
          !setEquals(latest.groups, _edit.groups)) {
        await _preview(latest);
      }
      if (mounted && _stale) setState(() => _stale = false);
    } catch (_) {
      if (mounted) setState(() => _stale = true);
    }
    if (mounted) _lookLater();
  }

  /// Shows [edit] once what is still to come is known, so that the points don't go and come back.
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
      _edit = edit;
      _frames = _framesOf(edit.draft, preview);
      _previewError = error;
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final error = TextStyle(color: theme.colorScheme.error);
    final draft = _edit.draft;
    final next = nextChange(_rollout);
    final owner = _rollout.owner?.name;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            RolloutStatusIcon(_rollout),
            const SizedBox(width: 8.0),
            FHTestId(
              'rollout-view-status',
              child: Text(
                rolloutStatusText(l10n, _rollout),
                style: theme.textTheme.titleMedium,
              ),
            ),
          ],
        ),
        const SizedBox(height: 8.0),
        if (_rollout.description?.isNotEmpty == true)
          Text(_rollout.description!),
        Text(
          [
            if (next != null) l10n.rolloutNextAt(pointText(next)),
            if (owner != null) l10n.rolloutOwnedBy(owner),
          ].join(' · '),
          style: theme.textTheme.bodySmall,
        ),
        RolloutProblems(_rollout),
        if (_stale) Text(l10n.rolloutRefreshFailed, style: error),
        const SizedBox(height: 24.0),
        Text(l10n.rolloutProgress, style: theme.textTheme.titleLarge),
        Text(l10n.rolloutProgressHelp, style: theme.textTheme.bodySmall),
        const SizedBox(height: 8.0),
        if (_previewError != null) Text(_previewError!, style: error),
        if (draft.now.isNotEmpty)
          RolloutPlayer(
            frames: _frames,
            current: _frames.indexWhere((f) => f.isNow),
            features: {for (final f in draft.featureValues) f.id: f.name},
          ),
      ],
    );
  }
}
