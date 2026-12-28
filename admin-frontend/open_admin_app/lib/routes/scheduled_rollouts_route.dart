import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_actions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_copy.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_editor.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_links.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_pull.dart';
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
                      RolloutStepBack(:final rollout) => rollout.name,
                      RolloutCopying() => l10n.rolloutCopyTitle,
                      RolloutPulling(:final original) => l10n.rolloutPullTitle(
                        original.environmentName ?? '',
                      ),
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
              RolloutCopying() => RolloutCopyScreen(
                key: ObjectKey(open),
                bloc: bloc,
                copying: open,
              ),
              RolloutPulling() => RolloutPullScreen(
                key: ObjectKey(open),
                bloc: bloc,
                pulling: open,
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
                // the list isn't loaded again when an environment is added or goes
                if (bloc.environmentId != null)
                  StreamBuilder<List<Environment>>(
                    stream: valley.currentApplicationEnvironmentsStream,
                    builder: (context, environments) =>
                        (environments.data ?? bloc.environments).length < 2
                        ? const SizedBox()
                        : FHTestId(
                            'rollout-copy-from',
                            child: OutlinedButton.icon(
                              icon: const Icon(Icons.copy),
                              label: Text(l10n.rolloutCopyFromAnother),
                              onPressed: () => bloc.mrClient.addOverlay(
                                (_) => RolloutPickDialog(bloc: bloc),
                              ),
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
        child: FHDropdownButton<RolloutOrder>(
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
        child: FHDropdownButton<String>(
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
    final next = nextChange(rollout);
    final owner = rollout.owner?.name;
    final buttons = [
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
            .copy(rollout)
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
                onSelected: (a) => startRolloutAction(bloc, rollout, a),
                itemBuilder: (_) => [
                  for (final a in actions)
                    PopupMenuItem(
                      value: a,
                      child: Text(actionText(l10n, rollout, a)),
                    ),
                ],
              ),
      ),
    ];
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16.0),
        child: LayoutBuilder(
          builder: (context, size) {
            final narrow = size.maxWidth < 480.0;
            return Row(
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
                        rollout.featureValues
                            .map((f) => f.featureKey)
                            .join(', '),
                        style: theme.textTheme.bodySmall,
                      ),
                      FHTestId(
                        'rollout-status-${rollout.name}',
                        child: Text(
                          [
                            rolloutStatusText(l10n, rollout),
                            if (next != null)
                              l10n.rolloutNextAt(pointText(next)),
                            l10n.rolloutUpdatedAt(
                              pointText(rollout.whenUpdated),
                            ),
                            if (owner != null) l10n.rolloutOwnedBy(owner),
                          ].join(' · '),
                          style: theme.textTheme.bodySmall,
                        ),
                      ),
                      if (rollout.upstream != null)
                        Padding(
                          padding: const EdgeInsets.only(top: 6.0),
                          child: Wrap(
                            spacing: 8.0,
                            runSpacing: 4.0,
                            children: [
                              RolloutCopiedFrom(rollout),
                              if (hasChangesToPull(rollout))
                                const RolloutPullTag(changes: true),
                            ],
                          ),
                        ),
                      RolloutProblems(rollout),
                      // beside it they would leave no room for the words
                      if (narrow) Row(children: buttons),
                    ],
                  ),
                ),
                if (!narrow) ...buttons,
              ],
            );
          },
        ),
      ),
    );
  }
}
