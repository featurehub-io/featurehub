import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/common/application_drop_down.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_editor.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// An environment's scheduled rollouts, or the one being edited.
class ScheduledRolloutsRoute extends StatelessWidget {
  const ScheduledRolloutsRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ScheduledRolloutsBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView('scheduled-rollouts');
    return StreamBuilder<RolloutEdit?>(
      stream: bloc.editing,
      builder: (context, snapshot) {
        final edit = snapshot.data;
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const SizedBox(height: 8.0),
            FHHeader(
              title: edit == null
                  ? l10n.scheduledRollouts
                  : edit.draft.existing == null
                  ? l10n.rolloutNew
                  : l10n.rolloutEditTitle,
            ),
            const SizedBox(height: 8.0),
            const FHPageDivider(),
            const SizedBox(height: 16.0),
            if (edit == null)
              _RolloutList(bloc: bloc)
            else
              RolloutEditor(key: ObjectKey(edit), bloc: bloc, edit: edit),
          ],
        );
      },
    );
  }
}

class _RolloutList extends StatelessWidget {
  final ScheduledRolloutsBloc bloc;

  const _RolloutList({required this.bloc});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final valley = bloc.mrClient.streamValley;
    return StreamBuilder<List<ScheduledRollout>?>(
      stream: bloc.rollouts,
      builder: (context, snapshot) {
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(l10n.rolloutIntro),
            const SizedBox(height: 16.0),
            Wrap(
              spacing: 16.0,
              runSpacing: 16.0,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                StreamBuilder<List<Application>>(
                  stream: valley.currentPortfolioApplicationsStream,
                  builder: (context, apps) => ApplicationDropDown(
                    applications: apps.data ?? const [],
                    bloc: bloc,
                  ),
                ),
                StreamBuilder<List<Environment>>(
                  stream: valley.currentApplicationEnvironmentsStream,
                  builder: (context, environments) =>
                      _environments(l10n, environments.data ?? []),
                ),
                if (bloc.environmentId != null)
                  FHTestId(
                    'rollout-new',
                    child: FilledButton.icon(
                      icon: const Icon(Icons.add),
                      label: Text(l10n.rolloutNew),
                      onPressed: () => bloc.create().catchError(
                        (Object e, StackTrace s) =>
                            bloc.mrClient.dialogError(e, s),
                      ),
                    ),
                  ),
              ],
            ),
            LabelledCheckbox(
              testId: 'rollouts-show-archived',
              label: l10n.rolloutShowArchived,
              value: bloc.includeArchived,
              onChanged: bloc.showArchived,
            ),
            const SizedBox(height: 8.0),
            if (snapshot.hasError)
              FHLoadingError(error: snapshot.error, onRetry: bloc.load)
            else if (snapshot.data == null)
              const FHLoadingIndicator()
            else if (snapshot.data!.isEmpty)
              Text(l10n.rolloutNone)
            else
              for (final r in snapshot.data!)
                _RolloutRow(key: ValueKey(r.id), bloc: bloc, rollout: r),
          ],
        );
      },
    );
  }

  Widget _environments(AppLocalizations l10n, List<Environment> environments) {
    if (environments.isEmpty) return Text(l10n.noEnvironmentsAvailable);
    return SizedBox(
      width: 220,
      child: FHTestId(
        'environment-selector',
        child: DropdownButton<String>(
          isExpanded: true,
          hint: Text(l10n.selectEnvironment),
          value: environments
              .firstWhereOrNull((e) => e.id == bloc.environmentId)
              ?.id,
          items: [
            for (final e in environments)
              DropdownMenuItem(value: e.id, child: Text(e.name)),
          ],
          onChanged: (id) {
            if (id != null) bloc.selectEnvironment(id);
          },
        ),
      ),
    );
  }
}

class _RolloutRow extends StatelessWidget {
  final ScheduledRolloutsBloc bloc;
  final ScheduledRollout rollout;

  const _RolloutRow({super.key, required this.bloc, required this.rollout});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final actions = actionsFor(rollout);
    final next = rollout.nextPointAt;
    final owner = rollout.owner?.name;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16.0),
        child: Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(rollout.name, style: theme.textTheme.titleMedium),
                  if (rollout.description?.isNotEmpty == true)
                    Text(rollout.description!),
                  const SizedBox(height: 4.0),
                  Text(
                    rollout.featureValues.map((f) => f.featureKey).join(', '),
                    style: theme.textTheme.bodySmall,
                  ),
                  Text(
                    [
                      if (next != null && rollout.archivedAt == null)
                        l10n.rolloutNextAt(pointText(next)),
                      if (owner != null) l10n.rolloutOwnedBy(owner),
                    ].join(' · '),
                    style: theme.textTheme.bodySmall,
                  ),
                  if (rollout.problems.isNotEmpty)
                    Row(
                      children: [
                        Icon(
                          Icons.error_outline,
                          size: 16.0,
                          color: theme.colorScheme.error,
                        ),
                        const SizedBox(width: 4.0),
                        Text(
                          l10n.rolloutProblems(rollout.problems.length),
                          style: TextStyle(color: theme.colorScheme.error),
                        ),
                      ],
                    ),
                ],
              ),
            ),
            FHTestId(
              'rollout-status-${rollout.name}',
              child: _Status(
                rollout.archivedAt == null
                    ? statusText(l10n, rollout.status)
                    : l10n.rolloutStatusArchived,
              ),
            ),
            if (canChange(rollout))
              IconButton(
                icon: const Icon(Icons.edit),
                tooltip: l10n.rolloutEditAction(rollout.name),
                onPressed: () => bloc
                    .edit(rollout)
                    .catchError(
                      (Object e, StackTrace s) =>
                          bloc.mrClient.dialogError(e, s),
                    ),
              ),
            if (actions.isNotEmpty)
              PopupMenuButton<RolloutAction>(
                tooltip: l10n.rolloutActionsFor(rollout.name),
                onSelected: (action) => bloc.mrClient.addOverlay(
                  (_) => RolloutActionDialog(
                    bloc: bloc,
                    rollout: rollout,
                    action: action,
                  ),
                ),
                itemBuilder: (_) => [
                  for (final a in actions)
                    PopupMenuItem(value: a, child: Text(_words(l10n, a).$1)),
                ],
              ),
          ],
        ),
      ),
    );
  }
}

/// not a Chip: a screen reader calls one a checkbox
class _Status extends StatelessWidget {
  final String status;

  const _Status(this.status);

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 12.0, vertical: 6.0),
    decoration: BoxDecoration(
      border: Border.all(color: Theme.of(context).colorScheme.outline),
      borderRadius: BorderRadius.circular(8.0),
    ),
    child: Text(status),
  );
}

(String, String) _words(
  AppLocalizations l10n,
  RolloutAction action,
) => switch (action) {
  RolloutAction.enable => (l10n.rolloutEnable, l10n.rolloutEnableHelp),
  RolloutAction.disable => (l10n.rolloutDisable, l10n.rolloutDisableHelp),
  RolloutAction.pause => (l10n.rolloutPause, l10n.rolloutPauseHelp),
  RolloutAction.resume => (l10n.rolloutResume, l10n.rolloutResumeHelp),
  RolloutAction.retry => (l10n.rolloutRetry, l10n.rolloutRetryHelp),
  RolloutAction.finishNow => (l10n.rolloutFinishNow, l10n.rolloutFinishNowHelp),
  RolloutAction.cancel => (l10n.rolloutCancel, l10n.rolloutCancelHelp),
  RolloutAction.archive => (l10n.rolloutArchive, l10n.rolloutArchiveHelp),
  RolloutAction.unarchive => (l10n.rolloutUnarchive, l10n.rolloutUnarchiveHelp),
};

/// Says what an action does before doing it, and every reason the server gives for refusing it.
class RolloutActionDialog extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final ScheduledRollout rollout;
  final RolloutAction action;

  const RolloutActionDialog({
    super.key,
    required this.bloc,
    required this.rollout,
    required this.action,
  });

  @override
  State<RolloutActionDialog> createState() => _RolloutActionDialogState();
}

class _RolloutActionDialogState extends State<RolloutActionDialog> {
  bool _running = false;
  List<String> _errors = const [];

  bool get _overdue =>
      widget.action == RolloutAction.resume &&
      isOverdue(widget.rollout, DateTime.now());

  /// its past points have been undone, so catching up would only do them all again
  bool get _steppedBack =>
      widget.rollout.pauseReason == ScheduledRolloutPauseReason.STEPPED_BACK;

  Future<void> _run() async {
    if (_running) return;
    setState(() => _running = true);
    try {
      await widget.bloc.run(widget.action, widget.rollout, catchUp: _overdue);
      widget.bloc.mrClient.removeOverlay();
    } catch (e) {
      if (!mounted) return;
      final reasons = refusalReasons(e);
      setState(() {
        _running = false;
        _errors = reasons.isEmpty
            ? [AppLocalizations.of(context)!.rolloutActionFailed]
            : [for (final r in reasons) r.message];
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final (title, help) = _words(l10n, widget.action);
    final blocked = _overdue && _steppedBack;
    return FHAlertDialog(
      title: Text('$title: ${widget.rollout.name}'),
      content: SizedBox(
        width: 480,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(
              blocked
                  ? l10n.rolloutResumeSteppedBack
                  : _overdue
                  ? l10n.rolloutResumeOverdue
                  : help,
            ),
            for (final e in _errors)
              Padding(
                padding: const EdgeInsets.only(top: 8.0),
                child: Text(
                  e,
                  style: TextStyle(color: Theme.of(context).colorScheme.error),
                ),
              ),
          ],
        ),
      ),
      actions: [
        FHFlatButtonTransparent(
          title: l10n.close,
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
