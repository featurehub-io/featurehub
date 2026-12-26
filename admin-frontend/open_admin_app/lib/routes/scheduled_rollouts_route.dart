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
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_step_back.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// An environment's scheduled rollouts, or the one being edited or looked at.
class ScheduledRolloutsRoute extends StatelessWidget {
  const ScheduledRolloutsRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ScheduledRolloutsBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView('scheduled-rollouts');
    return StreamBuilder<RolloutOpen?>(
      stream: bloc.editing,
      builder: (context, snapshot) {
        final open = snapshot.data;
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const SizedBox(height: 8.0),
            Row(
              children: [
                if (open != null)
                  FHTestId(
                    'rollout-back',
                    child: IconButton(
                      icon: const Icon(Icons.arrow_back),
                      tooltip: l10n.rolloutBack,
                      onPressed: bloc.close,
                    ),
                  ),
                Flexible(
                  child: FHHeader(
                    title: switch (open) {
                      null => l10n.scheduledRollouts,
                      RolloutStepBack(:final rollout) =>
                        l10n.rolloutStepBackTitle(rollout.name),
                      RolloutEdit(viewing: true, :final draft) => draft.name,
                      RolloutEdit(:final draft) =>
                        draft.existing == null
                            ? l10n.rolloutNew
                            : l10n.rolloutEditTitle,
                    },
                  ),
                ),
              ],
            ),
            const SizedBox(height: 8.0),
            const FHPageDivider(),
            const SizedBox(height: 16.0),
            switch (open) {
              null => _RolloutList(bloc: bloc),
              RolloutStepBack() => RolloutStepBackScreen(
                key: ObjectKey(open),
                bloc: bloc,
                stepBack: open,
              ),
              RolloutEdit(viewing: true) => RolloutViewer(
                key: ObjectKey(open),
                bloc: bloc,
                edit: open,
              ),
              RolloutEdit() => RolloutEditor(
                key: ObjectKey(open),
                bloc: bloc,
                edit: open,
              ),
            },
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
            const SizedBox(height: 8.0),
            Wrap(
              spacing: 24.0,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                _sorting(l10n),
                LabelledCheckbox(
                  testId: 'rollouts-show-archived',
                  label: l10n.rolloutShowArchived,
                  value: bloc.includeArchived,
                  onChanged: bloc.showArchived,
                ),
                FHTestId(
                  'rollouts-refresh',
                  child: IconButton(
                    icon: const Icon(Icons.refresh),
                    tooltip: l10n.refresh,
                    onPressed: bloc.load,
                  ),
                ),
              ],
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

  Widget _sorting(AppLocalizations l10n) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Text(l10n.rolloutSortBy),
      const SizedBox(width: 8.0),
      FHTestId(
        'rollouts-sort',
        child: DropdownButton<RolloutOrder>(
          value: bloc.order,
          items: [
            for (final order in RolloutOrder.values)
              DropdownMenuItem(
                value: order,
                child: Text(switch (order) {
                  RolloutOrder.name => l10n.rolloutSortName,
                  RolloutOrder.status => l10n.rolloutSortStatus,
                  RolloutOrder.updated => l10n.rolloutSortUpdated,
                  RolloutOrder.next => l10n.rolloutSortNext,
                }),
              ),
          ],
          onChanged: (order) {
            if (order != null) bloc.sortBy(order);
          },
        ),
      ),
      FHTestId(
        'rollouts-sort-direction',
        child: IconButton(
          icon: Icon(
            bloc.descending ? Icons.arrow_downward : Icons.arrow_upward,
          ),
          tooltip: bloc.descending
              ? l10n.rolloutSortDescending
              : l10n.rolloutSortAscending,
          onPressed: bloc.reverse,
        ),
      ),
    ],
  );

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

  Future<void> _start(RolloutAction action) async {
    try {
      final latest = await bloc.readyFor(action, rollout);
      if (latest == null) return;
      if (action == RolloutAction.stepBack && !pausesToStepBack(latest)) {
        return await bloc.stepBack(latest);
      }
      bloc.mrClient.addOverlay(
        (_) => RolloutActionDialog(bloc: bloc, rollout: latest, action: action),
      );
    } catch (e, s) {
      bloc.mrClient.dialogError(e, s);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final actions = actionsFor(rollout);
    final next = nextChange(rollout);
    final owner = rollout.owner?.name;
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16.0),
        child: Row(
          children: [
            RolloutStatusIcon(rollout),
            const SizedBox(width: 16.0),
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
                  FHTestId(
                    'rollout-status-${rollout.name}',
                    child: Text(
                      [
                        rolloutStatusText(l10n, rollout),
                        if (next != null) l10n.rolloutNextAt(pointText(next)),
                        l10n.rolloutUpdatedAt(pointText(rollout.whenUpdated)),
                        if (owner != null) l10n.rolloutOwnedBy(owner),
                      ].join(' · '),
                      style: theme.textTheme.bodySmall,
                    ),
                  ),
                  RolloutProblems(rollout),
                ],
              ),
            ),
            IconButton(
              icon: const Icon(Icons.visibility_outlined),
              tooltip: l10n.rolloutView(rollout.name),
              onPressed: () => bloc
                  .view(rollout)
                  .catchError(
                    (Object e, StackTrace s) => bloc.mrClient.dialogError(e, s),
                  ),
            ),
            IconButton(
              icon: const Icon(Icons.copy),
              tooltip: l10n.rolloutCopyAction(rollout.name),
              onPressed: () => bloc
                  .copy(rollout, l10n.rolloutCopyName(rollout.name))
                  .catchError(
                    (Object e, StackTrace s) => bloc.mrClient.dialogError(e, s),
                  ),
            ),
            // each keeps its place whether or not it can be used, so that they line up from row to row
            SizedBox(
              width: 48.0,
              child: !canChange(rollout)
                  ? null
                  : IconButton(
                      icon: const Icon(Icons.edit),
                      tooltip: l10n.rolloutEditAction(rollout.name),
                      onPressed: () => bloc
                          .edit(rollout)
                          .catchError(
                            (Object e, StackTrace s) =>
                                bloc.mrClient.dialogError(e, s),
                          ),
                    ),
            ),
            SizedBox(
              width: 48.0,
              child: actions.isEmpty
                  ? null
                  : PopupMenuButton<RolloutAction>(
                      tooltip: l10n.rolloutActionsFor(rollout.name),
                      onSelected: _start,
                      itemBuilder: (_) => [
                        for (final a in actions)
                          PopupMenuItem(
                            value: a,
                            child: Text(
                              a == RolloutAction.stepBack &&
                                      !pausesToStepBack(rollout)
                                  ? l10n.rolloutStepBack
                                  : _words(l10n, a).$1,
                            ),
                          ),
                      ],
                    ),
            ),
          ],
        ),
      ),
    );
  }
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
  RolloutAction.stepBack => (
    l10n.rolloutPauseStepBack,
    l10n.rolloutPauseStepBackHelp,
  ),
  RolloutAction.cancel => (l10n.rolloutCancel, l10n.rolloutCancelHelp),
  RolloutAction.archive => (l10n.rolloutArchive, l10n.rolloutArchiveHelp),
  RolloutAction.unarchive => (l10n.rolloutUnarchive, l10n.rolloutUnarchiveHelp),
};

/// Says what an action does before doing it, and every reason the server gives for refusing it.
class RolloutActionDialog extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final ScheduledRollout rollout;
  final RolloutAction action;
  final DateTime Function() now;

  const RolloutActionDialog({
    super.key,
    required this.bloc,
    required this.rollout,
    required this.action,
    this.now = DateTime.now,
  });

  @override
  State<RolloutActionDialog> createState() => _RolloutActionDialogState();
}

class _RolloutActionDialogState extends State<RolloutActionDialog> {
  bool _running = false;
  List<String> _errors = const [];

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
      await bloc.stepBack(widget.rollout);
    } catch (e, s) {
      bloc.mrClient.dialogError(e, s);
    }
  }

  Future<void> _run() async {
    if (_running) return;
    final catchUp = _overdue;
    // a point has passed since they read what this does: it now does something else, so they have to be told first
    if (catchUp != _saysOverdue) return setState(() {});
    setState(() => _running = true);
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
    final overdue = _saysOverdue = _overdue;
    final blocked = overdue && _steppedBack;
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
                  : overdue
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
