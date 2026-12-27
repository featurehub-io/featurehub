import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/application_drop_down.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_choose_step.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_review_step.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_strategies_bloc.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_values_step.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_widgets.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';

/// Copies the strategies of some features from one environment to others: which features, what they give people in
/// each environment, and then a look at all of it before anything is changed.
class CopyStrategiesRoute extends StatelessWidget {
  const CopyStrategiesRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<CopyStrategiesBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView('copy-strategies');
    return StreamBuilder<CopyPage?>(
      stream: bloc.page,
      builder: (context, snapshot) => _FromTheTop(
        of: (snapshot.data?.step, snapshot.data?.outcomes != null),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            const SizedBox(height: FHSpace.small),
            FHHeader(title: l10n.copyStrategies),
            const SizedBox(height: FHSpace.small),
            const FHPageDivider(),
            const SizedBox(height: FHSpace.medium),
            if (snapshot.hasError)
              FHLoadingError(error: snapshot.error, onRetry: bloc.load)
            else
              switch (snapshot.data) {
                null => const FHLoadingIndicator(),
                CopyPage(outcomes: final outcomes?, :final draft) =>
                  CopyOutcomes(
                    bloc: bloc,
                    draft: draft,
                    outcomes: outcomes,
                    onRollout:
                        bloc
                                .mrClient
                                .identityProviders
                                .scheduledRolloutsSupported &&
                            !bloc.applicationChanged
                        ? (outcome) => _rollout(bloc, outcome)
                        : null,
                  ),
                final page => _Editing(bloc: bloc, page: page),
              },
          ],
        ),
      ),
    );
  }

  void _rollout(CopyStrategiesBloc bloc, CopyOutcome outcome) {
    bloc.mrClient.setCurrentEnvId(outcome.review.environment.id);
    ManagementRepositoryClientBloc.router.navigateTo(
      '/scheduled-rollouts',
      params: {
        'feature': [for (final f in outcome.copied!.features) f.featureId],
      },
    );
  }
}

/// Goes back to the top of the page when it shows something else, as the next step isn't where the last one's button was.
class _FromTheTop extends StatefulWidget {
  /// what is shown
  final Object? of;
  final Widget child;

  const _FromTheTop({required this.of, required this.child});

  @override
  State<_FromTheTop> createState() => _FromTheTopState();
}

class _FromTheTopState extends State<_FromTheTop> {
  @override
  void didUpdateWidget(_FromTheTop old) {
    super.didUpdateWidget(old);
    if (old.of == widget.of) return;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) Scrollable.maybeOf(context)?.position.jumpTo(0);
    });
  }

  @override
  Widget build(BuildContext context) => widget.child;
}

class _Editing extends StatelessWidget {
  final CopyStrategiesBloc bloc;
  final CopyPage page;

  const _Editing({required this.bloc, required this.page});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final draft = page.draft;
    final application = StreamBuilder<List<Application>>(
      stream: bloc.mrClient.streamValley.currentPortfolioApplicationsStream,
      builder: (context, apps) => ApplicationDropDown(
        applications: apps.data ?? const [],
        bloc: bloc,
        enabled: !page.copying,
      ),
    );
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.medium,
      children: [
        Text(l10n.copyIntro),
        application,
        if (draft.data.environments.length < 2)
          Text(l10n.copyNeedsTwoEnvironments)
        else ...[
          _environments(context),
          _steps(context),
          // nothing can be changed while it is being copied
          AbsorbPointer(
            absorbing: page.copying,
            child: switch (page.step) {
              CopyStep.choose => Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: FHSpace.large,
                children: [
                  const StrategyKindsKey(),
                  CopyChooseStep(bloc: bloc, draft: draft),
                ],
              ),
              CopyStep.setValues => CopyValuesStep(bloc: bloc, draft: draft),
              CopyStep.review => CopyReviewStep(draft: draft),
            },
          ),
          _footer(context),
        ],
      ],
    );
  }

  Widget _environments(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final draft = page.draft;
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(FHSpace.medium),
        child: Wrap(
          spacing: FHSpace.extraLarge,
          runSpacing: FHSpace.medium,
          children: [
            SizedBox(
              width: 260.0,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(l10n.copyFrom, style: theme.textTheme.labelLarge),
                  const SizedBox(height: FHSpace.small),
                  FHTestId(
                    'copy-from',
                    child: FHDropdownButton<String>(
                      isExpanded: true,
                      value: draft.source?.id,
                      items: [
                        for (final e in draft.data.environments)
                          DropdownMenuItem(
                            value: e.id,
                            child: EnvironmentName(
                              name: e.name,
                              policy: e.policy,
                            ),
                          ),
                      ],
                      onChanged: page.copying
                          ? null
                          : (id) {
                              if (id != null && id != draft.source?.id) {
                                bloc.copyFrom(id);
                              }
                            },
                    ),
                  ),
                  const SizedBox(height: FHSpace.extraSmall),
                  if (draft.source case final source?)
                    Text(
                      _policy(l10n, source),
                      style: theme.textTheme.bodySmall,
                    ),
                ],
              ),
            ),
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(l10n.copyTo, style: theme.textTheme.labelLarge),
                Wrap(
                  spacing: FHSpace.medium,
                  children: [
                    for (final e in draft.data.environments)
                      if (e.id != draft.source?.id) _target(context, e),
                  ],
                ),
              ],
            ),
          ],
        ),
      ),
    );
  }

  String _policy(AppLocalizations l10n, CopyEnvironment e) => e.policy == null
      ? l10n.envPolicyNone
      : l10n.envPolicyNamed(e.policy!.name);

  Widget _target(BuildContext context, CopyEnvironment e) {
    final l10n = AppLocalizations.of(context)!;
    final draft = page.draft;
    final can = draft.canCopyTo(e);
    return IntrinsicWidth(
      child: FHTestId(
        'copy-to-${e.name}',
        child: CheckboxListTile(
          dense: true,
          contentPadding: const EdgeInsets.only(right: FHSpace.small),
          controlAffinity: ListTileControlAffinity.leading,
          title: EnvironmentName(
            name: e.name,
            policy: e.policy,
            style: Theme.of(context).textTheme.bodyMedium,
          ),
          subtitle: Text(
            can ? _policy(l10n, e) : l10n.copyViewOnly(_policy(l10n, e)),
          ),
          value: draft.targets.contains(e),
          onChanged: can && !page.copying
              ? (on) => bloc.change((d) => d.copyTo(e.id, on == true))
              : null,
        ),
      ),
    );
  }

  Widget _steps(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final scheme = Theme.of(context).colorScheme;
    final draft = page.draft;
    final chosen = draft.chosen.length;
    final toDo = draft.problems + draft.unansweredClashes;
    String name(CopyStep step) => switch (step) {
      CopyStep.choose => l10n.copyStepChoose,
      CopyStep.setValues => l10n.copyStepValues,
      CopyStep.review => l10n.copyStepReview,
    };
    return Wrap(
      children: [
        for (final step in CopyStep.values)
          DecoratedBox(
            decoration: BoxDecoration(
              border: Border(
                bottom: BorderSide(
                  width: 3.0,
                  color: step == page.step
                      ? scheme.primary
                      : scheme.outlineVariant,
                ),
              ),
            ),
            child: Semantics(
              selected: step == page.step,
              child: FHTestId(
                'copy-step-${step.name}',
                child: TextButton(
                  onPressed:
                      page.copying ||
                          (step != CopyStep.choose && !draft.canGoOn)
                      ? null
                      : () => bloc.goTo(step),
                  child: Text(switch (step) {
                    CopyStep.choose when chosen > 0 => l10n.copyStepNote(
                      name(step),
                      l10n.copyChosenCount(chosen),
                    ),
                    CopyStep.setValues when draft.canGoOn && toDo > 0 =>
                      l10n.copyStepNote(name(step), l10n.copyToDo(toDo)),
                    _ => name(step),
                  }),
                ),
              ),
            ),
          ),
      ],
    );
  }

  /// what is in the way of going on, or worth knowing before that
  (String, bool) _message(AppLocalizations l10n) {
    final draft = page.draft;
    if (draft.targets.isEmpty) return (l10n.copyNeedsTarget, true);
    if (draft.chosen.isEmpty) return (l10n.copyNeedsFeature, true);
    if (draft.undecidedGroup case final group?) {
      return (l10n.copyNeedsGroupChoice(group.name), true);
    }
    if (page.step != CopyStep.choose) {
      if (draft.unansweredClashes case final n when n > 0) {
        return (l10n.copyNeedsAnswers(n), true);
      }
      if (draft.problems case final n when n > 0) {
        return (l10n.copyNeedsFixing(n), true);
      }
    }
    if (page.step == CopyStep.review) {
      return draft.canCopy
          ? (l10n.copyAllOrNothing, false)
          : (l10n.copyNeedsSomething, true);
    }
    final incomplete = draft.incompleteGroups.length;
    return (incomplete > 0 ? l10n.copyIncompleteGroups(incomplete) : '', false);
  }

  Widget _footer(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final draft = page.draft;
    final (message, stops) = _message(l10n);
    final step = page.step;
    final next = switch (step) {
      CopyStep.choose =>
        draft.canGoOn && draft.undecidedGroup == null
            ? () => bloc.goTo(CopyStep.setValues)
            : null,
      CopyStep.setValues => () => bloc.goTo(CopyStep.review),
      CopyStep.review => draft.canCopy ? bloc.copy : null,
    };
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const FHPageDivider(),
        const SizedBox(height: FHSpace.medium),
        if (message.isNotEmpty)
          Padding(
            padding: const EdgeInsets.only(bottom: FHSpace.small),
            child: Text(
              message,
              style: TextStyle(
                color: stops ? Theme.of(context).colorScheme.error : null,
              ),
            ),
          ),
        Wrap(
          spacing: FHSpace.medium,
          runSpacing: FHSpace.small,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            if (step != CopyStep.choose)
              FHTestId(
                'copy-back',
                child: OutlinedButton(
                  onPressed: page.copying
                      ? null
                      : () => bloc.goTo(CopyStep.values[step.index - 1]),
                  child: Text(l10n.copyBack),
                ),
              ),
            FHTestId(
              'copy-next',
              child: FilledButton(
                onPressed: page.copying ? null : next,
                child: Text(switch (step) {
                  CopyStep.choose => l10n.copyStepValues,
                  CopyStep.setValues => l10n.copyReview,
                  CopyStep.review when page.copying => l10n.copyCopying,
                  CopyStep.review => l10n.copyDo(draft.targets.length),
                }),
              ),
            ),
          ],
        ),
      ],
    );
  }
}
