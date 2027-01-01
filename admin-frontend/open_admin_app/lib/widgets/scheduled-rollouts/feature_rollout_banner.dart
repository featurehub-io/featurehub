import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_bloc.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_actions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// What [change] sets, such as "Strategy isaan to 50%".
String featureChangeText(
  AppLocalizations l10n,
  (ScheduledRolloutTarget, ScheduledRolloutStep) change,
) {
  final (target, step) = change;
  final value = step.value;
  final percentage = step.percentage;
  return l10n.rolloutChangeTo(
    targetWords(l10n, target.type, target.strategyName),
    [
      if (value != null) valueText(l10n, value.set_),
      if (percentage != null)
        percentage.set_ == null
            ? l10n.rolloutOwnPercentage
            : percentText(percentage.set_!),
    ].join(' · '),
  );
}

/// Says that a scheduled rollout is changing the feature value on the page, what it does next, and what is wrong with
/// it, with what can be done about it. Nothing is shown when none is.
class FeatureRolloutBanner extends StatelessWidget {
  final FeatureRolloutBloc bloc;
  final String featureValueId;

  /// whether it has changed the value since the page was opened, and the page still has the old one as they have
  /// changed something themselves
  final bool changedSince;

  /// shows the value as it is now, without what they have changed
  final VoidCallback onReload;

  const FeatureRolloutBanner({
    super.key,
    required this.bloc,
    required this.featureValueId,
    this.changedSince = false,
    required this.onReload,
  });

  @override
  Widget build(BuildContext context) => StreamBuilder<ScheduledRollout?>(
    stream: bloc.rollout,
    initialData: bloc.current,
    builder: (context, snapshot) {
      final rollout = snapshot.data;
      return rollout == null ? _ended(context) : _banner(context, rollout);
    },
  );

  /// it can have made its last change
  Widget _ended(BuildContext context) => changedSince
      ? _panel(context, true, [_changed(AppLocalizations.of(context)!)])
      : const SizedBox.shrink();

  Widget _changed(AppLocalizations l10n) => Wrap(
    spacing: 8.0,
    crossAxisAlignment: WrapCrossAlignment.center,
    children: [
      Semantics(
        liveRegion: true,
        child: Text(
          l10n.featureRolloutChangedSince,
          style: const TextStyle(fontWeight: FontWeight.bold),
        ),
      ),
      FHTestId(
        'feature-rollout-reload',
        child: TextButton(
          onPressed: onReload,
          child: Text(l10n.featureRolloutReload),
        ),
      ),
    ],
  );

  Widget _panel(BuildContext context, bool attention, List<Widget> children) {
    final colours = Theme.of(context).colorScheme;
    final colour = attention ? FHColors.of(context).warning : colours.primary;
    return Container(
      width: double.infinity,
      margin: const EdgeInsets.fromLTRB(4.0, 0, 4.0, 12.0),
      padding: const EdgeInsets.all(12.0),
      decoration: BoxDecoration(
        color: colour.withValues(alpha: 0.10),
        border: Border.all(color: colour.withValues(alpha: 0.5)),
        borderRadius: FHRadius.small,
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: children,
      ),
    );
  }

  Widget _banner(BuildContext context, ScheduledRollout rollout) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final problems = problemsFor(rollout, featureValueId);
    final next = nextFeatureChange(rollout, featureValueId);
    final by = rollout.enabler?.name;
    final stopped = !const {
      ScheduledRolloutStatus.SCHEDULED,
      ScheduledRolloutStatus.RUNNING,
    }.contains(rollout.status);
    return Semantics(
      identifier: 'feature-rollout-banner',
      container: true,
      explicitChildNodes: true,
      child: _panel(context, stopped || problems.isNotEmpty, [
        Wrap(
          spacing: 12.0,
          runSpacing: 8.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            RolloutStatusIcon(rollout),
            Text(
              l10n.featureRolloutTitle(rollout.name),
              style: theme.textTheme.titleMedium,
            ),
            FHTestId(
              'feature-rollout-status',
              child: Text(
                [
                  rolloutStatusText(l10n, rollout),
                  if (by != null) l10n.featureRolloutEnabledBy(by),
                ].join(' · '),
              ),
            ),
          ],
        ),
        const SizedBox(height: 4.0),
        FHTestId(
          'feature-rollout-next',
          child: Text(
            next == null
                ? l10n.featureRolloutNothingLeft
                : (stopped
                      ? l10n.featureRolloutNextStopped
                      : l10n.featureRolloutNext)(
                    pointText(next.at),
                    [for (final c in next.changes) featureChangeText(l10n, c)]
                        .join(', '),
                  ),
          ),
        ),
        if (next != null)
          Text(l10n.featureRolloutOverwrites, style: theme.textTheme.bodySmall),
        RolloutProblems(rollout, problems: problems),
        if (changedSince)
          Padding(
            padding: const EdgeInsets.only(top: 4.0),
            child: _changed(l10n),
          ),
        const SizedBox(height: 8.0),
        _actions(l10n, rollout),
      ]),
    );
  }

  Widget _actions(AppLocalizations l10n, ScheduledRollout rollout) {
    final actions = actionsFor(rollout);
    // what someone is most likely to want is a button, and the rest are in the menu
    final first = actions
        .where(
          const {
            RolloutAction.takeOwnership,
            RolloutAction.takeOver,
            RolloutAction.pause,
            RolloutAction.resume,
            RolloutAction.retry,
          }.contains,
        )
        .toSet();
    final rest = actions.difference(first);
    void start(RolloutAction action) =>
        startRolloutAction(bloc, rollout, action, onTried: bloc.look);
    return Wrap(
      spacing: 8.0,
      runSpacing: 8.0,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        FHTestId(
          'feature-rollout-open',
          child: OutlinedButton(
            onPressed: () => openScheduledRollout(rollout),
            child: Text(l10n.featureRolloutOpen),
          ),
        ),
        for (final a in first)
          FHTestId(
            'feature-rollout-${a.name}',
            child: OutlinedButton(
              onPressed: () => start(a),
              child: Text(actionText(l10n, rollout, a)),
            ),
          ),
        if (canChange(rollout) || rest.isNotEmpty)
          FHTestId(
            'feature-rollout-more',
            child: PopupMenuButton<VoidCallback>(
              tooltip: l10n.rolloutActionsFor(rollout.name),
              onSelected: (run) => run(),
              itemBuilder: (_) => [
                if (canChange(rollout))
                  PopupMenuItem(
                    value: () =>
                        openScheduledRollout(rollout, as: RolloutOpenAs.edit),
                    child: Text(l10n.edit),
                  ),
                for (final a in rest)
                  PopupMenuItem(
                    value: () => start(a),
                    child: Text(actionText(l10n, rollout, a)),
                  ),
              ],
            ),
          ),
      ],
    );
  }
}
