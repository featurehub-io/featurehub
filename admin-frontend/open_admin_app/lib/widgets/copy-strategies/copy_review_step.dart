import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_strategies_bloc.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_widgets.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';

/// What each environment will be given, whether anyone there will notice, and what isn't being copied to it.
class CopyReviewStep extends StatelessWidget {
  final CopyDraft draft;

  const CopyReviewStep({super.key, required this.draft});

  @override
  Widget build(BuildContext context) => SideBySide(
    atLeast: 340.0,
    children: [
      for (final t in draft.targets) _environment(context, draft.review(t)),
    ],
  );

  Widget _environment(BuildContext context, CopyReview review) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final name = review.environment.name;
    return EnvironmentCard(
      environment: review.environment,
      children: [
        FHTestId('copy-review-$name', child: _Effect(review)),
        for (final (feature, cells) in review.copied) ...[
          const Divider(height: 24.0),
          Text(feature.name, style: theme.textTheme.titleSmall),
          for (final c in cells)
            Padding(
              padding: const EdgeInsets.only(top: FHSpace.small),
              child: Wrap(
                spacing: FHSpace.small,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  StrategyKindChip(c.source.kind),
                  Text(c.source.name),
                  Text(
                    c.problem != null
                        ? problemWords(l10n, c.problem!)
                        : c.nobody
                        ? l10n.copyToNobody(valueWords(l10n, c.type, c.value))
                        : c.noLimit
                        ? l10n.copyToAllMatching(
                            valueWords(l10n, c.type, c.value),
                          )
                        : valueAt(l10n, c.type, c.value, c.percentage),
                    maxLines: 3,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      color: c.problem != null ? theme.colorScheme.error : null,
                      fontWeight: c.changesWhatPeopleSee
                          ? FontWeight.bold
                          : null,
                    ),
                  ),
                ],
              ),
            ),
          const SizedBox(height: FHSpace.extraSmall),
          Text(
            l10n.copyEveryoneElseGets(
              valueWords(
                l10n,
                feature.valueType,
                draft.defaultIn(feature, review.environment),
              ),
            ),
            maxLines: 2,
            overflow: TextOverflow.ellipsis,
            style: theme.textTheme.bodySmall,
          ),
        ],
        if (review.notCopied.isNotEmpty) ...[
          const Divider(height: 32.0),
          Text(l10n.copyNotCopied, style: theme.textTheme.titleSmall),
          for (final n in review.notCopied)
            Padding(
              padding: const EdgeInsets.only(top: FHSpace.small),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Wrap(
                    spacing: FHSpace.small,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      StrategyKindChip(n.kind),
                      Text(
                        n.feature == null
                            ? n.name
                            : l10n.copyStrategyOn(n.name, n.feature!.name),
                      ),
                    ],
                  ),
                  isLock(n.why)
                      ? LockNote(leftOutWords(l10n, n.why, name))
                      : Text(
                          leftOutWords(l10n, n.why, name),
                          style: theme.textTheme.bodySmall,
                        ),
                ],
              ),
            ),
        ],
      ],
    );
  }
}

/// Whether anyone in the environment will see something different.
class _Effect extends StatelessWidget {
  final CopyReview review;

  const _Effect(this.review);

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final colours = FHColors.of(context);
    final changed = review.featuresChanged;
    final (icon, colour, title, detail) = review.values == 0
        ? (
            Icons.remove_circle_outline,
            theme.colorScheme.onSurfaceVariant,
            l10n.copyNothing,
            l10n.copyNothingWhy,
          )
        : changed > 0
        ? (
            Icons.warning_amber_outlined,
            colours.warning,
            l10n.copyPeopleSee,
            l10n.copyPeopleSeeDetail(review.values, changed),
          )
        : (
            Icons.check_circle_outline,
            colours.success,
            l10n.copyNobodySees,
            l10n.copyNobodySeesDetail(review.values),
          );
    return Row(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Icon(icon, color: colour),
        const SizedBox(width: FHSpace.small),
        Expanded(
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Text(title, style: theme.textTheme.titleSmall),
              Text(detail, style: theme.textTheme.bodySmall),
            ],
          ),
        ),
      ],
    );
  }
}

/// How it went in each environment, and what to do next.
class CopyOutcomes extends StatelessWidget {
  final CopyStrategiesBloc bloc;
  final CopyDraft draft;
  final List<CopyOutcome> outcomes;

  /// starts a scheduled rollout of the features copied to an environment, or null if there are none of those
  final void Function(CopyOutcome outcome)? onRollout;

  const CopyOutcomes({
    super.key,
    required this.bloc,
    required this.draft,
    required this.outcomes,
    required this.onRollout,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final failed = outcomes.any((o) => o.failed);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.large,
      children: [
        SideBySide(
          atLeast: 340.0,
          children: [for (final o in outcomes) _outcome(context, o)],
        ),
        Wrap(
          spacing: FHSpace.medium,
          runSpacing: FHSpace.small,
          children: [
            if (failed)
              FHTestId(
                'copy-try-again',
                child: FilledButton(
                  onPressed: bloc.tryFailedAgain,
                  child: Text(l10n.copyTryAgain),
                ),
              ),
            FHTestId(
              'copy-another',
              child: OutlinedButton(
                onPressed: bloc.another,
                child: Text(l10n.copyAnother),
              ),
            ),
          ],
        ),
      ],
    );
  }

  Widget _outcome(BuildContext context, CopyOutcome outcome) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final colours = FHColors.of(context);
    final review = outcome.review;
    final name = review.environment.name;
    final (icon, colour, title) = outcome.failed
        ? (
            Icons.error_outline,
            theme.colorScheme.error,
            outcome.uncertain ? l10n.copyUncertain : l10n.copyFailed,
          )
        : outcome.nothing
        ? (
            Icons.remove_circle_outline,
            theme.colorScheme.onSurfaceVariant,
            l10n.copyNothingWas,
          )
        : (
            Icons.check_circle_outline,
            colours.success,
            review.featuresChanged > 0
                ? l10n.copyDoneSeen
                : l10n.copyDoneUnseen,
          );
    final groups = outcome.copied?.groups.map((g) => g.name).toList() ?? [];
    return EnvironmentCard(
      environment: review.environment,
      children: [
        FHTestId(
          'copy-outcome-$name',
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Icon(icon, color: colour),
              const SizedBox(width: FHSpace.small),
              Expanded(child: Text(title, style: theme.textTheme.titleSmall)),
            ],
          ),
        ),
        if (outcome.failed)
          for (final why in failureWords(l10n, outcome, draft.data))
            Padding(
              padding: const EdgeInsets.only(top: FHSpace.small),
              child: Text(why),
            ),
        if (groups.isNotEmpty)
          Padding(
            padding: const EdgeInsets.only(top: FHSpace.small),
            child: Text(l10n.copyGroupsCreated(listed(l10n, groups))),
          ),
        if (outcome.relocked)
          Padding(
            padding: const EdgeInsets.only(top: FHSpace.small),
            child: LockNote(l10n.copyRelocked),
          ),
        if (onRollout != null && outcome.copied?.features.isNotEmpty == true)
          Padding(
            padding: const EdgeInsets.only(top: FHSpace.medium),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(l10n.copyRolloutHint, style: theme.textTheme.bodySmall),
                FHTestId(
                  'copy-rollout-$name',
                  child: TextButton(
                    onPressed: () => onRollout!(outcome),
                    child: Text(l10n.copyRollout),
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }
}
