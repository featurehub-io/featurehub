import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// Starts [action] on [rollout], if it can still be done: most of them say what they do first. [onTried] is called
/// when it may have changed.
Future<void> startRolloutAction(
  RolloutActor bloc,
  ScheduledRollout rollout,
  RolloutAction action, {
  StepBackTo? stepBackTo,
  VoidCallback? onTried,
}) async {
  try {
    final latest = await bloc.readyFor(action, rollout);
    if (latest == null) return onTried?.call();
    if (action == RolloutAction.stepBack && !pausesToStepBack(latest)) {
      return await bloc.stepBack(latest, to: stepBackTo);
    }
    bloc.mrClient.addOverlay(
      (_) => RolloutActionDialog(
        bloc: bloc,
        rollout: latest,
        action: action,
        stepBackTo: stepBackTo,
        onTried: onTried,
      ),
    );
  } catch (e, s) {
    bloc.mrClient.dialogError(e, s);
  }
}

/// what [action] is called: stepping back only pauses one that is running
String actionText(
  AppLocalizations l10n,
  ScheduledRollout rollout,
  RolloutAction action,
) => action == RolloutAction.stepBack && !pausesToStepBack(rollout)
    ? l10n.rolloutStepBack
    : _words(l10n, rollout, action).$1;

(String, String) _words(
  AppLocalizations l10n,
  ScheduledRollout rollout,
  RolloutAction action,
) => switch (action) {
  RolloutAction.enable => (l10n.rolloutEnable, l10n.rolloutEnableHelp),
  RolloutAction.disable => (l10n.rolloutDisable, l10n.rolloutDisableHelp),
  RolloutAction.pause => (l10n.rolloutPause, l10n.rolloutPauseHelp),
  RolloutAction.resume => (
    l10n.rolloutResume,
    l10n.rolloutResumeHelp(_enabler(l10n, rollout)),
  ),
  RolloutAction.retry => (l10n.rolloutRetry, l10n.rolloutRetryHelp),
  RolloutAction.finishNow => (
    l10n.rolloutFinishNow,
    l10n.rolloutFinishNowHelp(_enabler(l10n, rollout)),
  ),
  RolloutAction.stepBack => (
    l10n.rolloutPauseStepBack,
    l10n.rolloutPauseStepBackHelp,
  ),
  RolloutAction.cancel => (l10n.rolloutCancel, l10n.rolloutCancelHelp),
  RolloutAction.archive => (l10n.rolloutArchive, l10n.rolloutArchiveHelp),
  RolloutAction.unarchive => (l10n.rolloutUnarchive, l10n.rolloutUnarchiveHelp),
  RolloutAction.takeOwnership => (
    l10n.rolloutTakeOwnership,
    l10n.rolloutTakeOwnershipHelp(rollout.owner?.name ?? l10n.rolloutItsOwner),
  ),
  RolloutAction.takeOver => (
    l10n.rolloutTakeOver,
    l10n.rolloutTakeOverHelp(_enabler(l10n, rollout)),
  ),
};

String _enabler(AppLocalizations l10n, ScheduledRollout rollout) =>
    rollout.enabler?.name ?? l10n.rolloutItsEnabler;

/// Says what an action does before doing it, and every reason the server gives for refusing it.
class RolloutActionDialog extends StatefulWidget {
  final RolloutActor bloc;
  final ScheduledRollout rollout;
  final RolloutAction action;

  /// where to put the handle, if this is to step it back
  final StepBackTo? stepBackTo;

  /// called once it has been tried, whether or not it was refused
  final VoidCallback? onTried;
  final DateTime Function() now;

  const RolloutActionDialog({
    super.key,
    required this.bloc,
    required this.rollout,
    required this.action,
    this.stepBackTo,
    this.onTried,
    this.now = DateTime.now,
  });

  @override
  State<RolloutActionDialog> createState() => _RolloutActionDialogState();
}

class _RolloutActionDialogState extends State<RolloutActionDialog> {
  bool _running = false;

  /// why it was refused: null if it wasn't, and empty if the server didn't say
  List<String>? _refused;

  /// whether what is on screen says that it will catch up
  bool _saysOverdue = false;

  bool get _overdue =>
      widget.action == RolloutAction.resume &&
      isOverdue(widget.rollout, widget.now());

  /// its past points have been undone, so catching up would only do them all again
  bool get _steppedBack =>
      widget.rollout.pauseReason == ScheduledRolloutPauseReason.STEPPED_BACK;

  /// it has been paused by now, so not being able to open it isn't a reason to ask again here
  Future<void> _stepBack() async {
    final bloc = widget.bloc;
    try {
      await bloc.stepBack(widget.rollout, to: widget.stepBackTo);
    } catch (e, s) {
      bloc.mrClient.dialogError(e, s);
    }
  }

  Future<void> _run() async {
    if (_running) return;
    final catchUp = _overdue;
    // a point has passed since they read what this does: it now does something else, so they have to be told first
    if (catchUp != _saysOverdue) return setState(() {});
    setState(() {
      _running = true;
      _refused = null;
    });
    try {
      await widget.bloc.run(widget.action, widget.rollout, catchUp: catchUp);
      // closed meanwhile, it isn't the one that is showing
      if (!mounted) return;
      widget.bloc.mrClient.removeOverlay();
      if (widget.action == RolloutAction.stepBack) _stepBack();
    } catch (e) {
      if (!mounted) return;
      final reasons = refusalReasons(e);
      setState(() {
        _running = false;
        _refused = [for (final r in reasons) r.message];
      });
    } finally {
      widget.onTried?.call();
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final (title, help) = _words(l10n, widget.rollout, widget.action);
    final overdue = _saysOverdue = _overdue;
    final blocked = overdue && _steppedBack;
    return FHAlertDialog(
      title: Text('$title: ${widget.rollout.name}'),
      content: SizedBox(
        width: 480,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 12.0,
          children: [
            Text(
              blocked
                  ? l10n.rolloutResumeSteppedBack
                  : overdue
                  ? l10n.rolloutResumeOverdue
                  : help,
            ),
            if (_refused case final reasons?)
              FHNotice(
                kind: FHNoticeKind.error,
                title: l10n.rolloutActionRefused,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    if (reasons.isEmpty) Text(l10n.rolloutActionFailed),
                    for (final r in reasons) Text(r),
                  ],
                ),
              ),
          ],
        ),
      ),
      actions: [
        FHFlatButtonTransparent(
          title: widget.action == RolloutAction.cancel
              ? l10n.rolloutKeep
              : l10n.close,
          keepCase: true,
          onPressed: widget.bloc.mrClient.removeOverlay,
        ),
        FHTestId(
          'rollout-action-ok',
          child: FilledButton(
            onPressed: _running || blocked ? null : _run,
            child: Text(title),
          ),
        ),
      ],
    );
  }
}
