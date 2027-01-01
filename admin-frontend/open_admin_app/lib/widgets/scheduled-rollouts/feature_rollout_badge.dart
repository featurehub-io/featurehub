import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_banner.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_bloc.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';

/// Marks a feature value in the features table that a live scheduled rollout covers: when it next changes, that it is
/// paused, or that something is wrong. Its tooltip says which one it is, and more.
class FeatureRolloutBadge extends StatelessWidget {
  final ScheduledRollout rollout;
  final String featureValueId;

  const FeatureRolloutBadge({
    super.key,
    required this.rollout,
    required this.featureValueId,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final scheme = Theme.of(context).colorScheme;
    final colours = FHColors.of(context);
    final problems = problemsFor(rollout, featureValueId);
    final next = nextFeatureChange(rollout, featureValueId);
    final (icon, text, back, colour) =
        problems.isNotEmpty ||
            rollout.status == ScheduledRolloutStatus.STEP_BACK_INCOMPLETE
        ? (
            Icons.error_outline,
            l10n.featureRolloutBadgeProblem,
            scheme.errorContainer,
            scheme.onErrorContainer,
          )
        : rollout.status == ScheduledRolloutStatus.PAUSED
        ? (
            Icons.pause_circle_outline,
            l10n.featureRolloutBadgePaused,
            colours.warningContainer,
            colours.onWarningContainer,
          )
        : (
            Icons.schedule,
            next == null
                ? l10n.featureRolloutBadge
                : l10n.featureRolloutBadgeNext(pointText(next.at)),
            scheme.secondaryContainer,
            scheme.onSecondaryContainer,
          );
    return FHTestId(
      'feature-rollout-badge',
      child: Tooltip(
        message: [
          '${rollout.name} · ${rolloutStatusText(l10n, rollout)}',
          if (next != null)
            (rollout.status == ScheduledRolloutStatus.PAUSED
                ? l10n.featureRolloutNextStopped
                : l10n.featureRolloutNext)(
              pointText(next.at),
              [for (final c in next.changes) featureChangeText(l10n, c)]
                  .join(', '),
            ),
          for (final p in problems) problemText(l10n, rollout, p),
        ].join('\n'),
        child: Container(
          padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
          decoration: BoxDecoration(
            color: back,
            borderRadius: FHRadius.extraSmall,
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              Icon(icon, size: 14, color: colour),
              const SizedBox(width: 4),
              Flexible(
                child: Text(
                  text,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(color: colour),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
