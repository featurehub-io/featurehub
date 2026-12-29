import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_widgets.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';

/// a point's change to a target, such as "25% · ON"
String changeWords(AppLocalizations l10n, ScheduledRolloutStep step) =>
    stepText(l10n, DraftStep.of(step));

/// Who a strategy, or a feature group's strategies, are for.
String rulesWords(
  AppLocalizations l10n,
  List<ScheduledRolloutMatchRules> rules,
) => rules
    .map(
      (r) => r.attributes.isEmpty
          ? l10n.rolloutCopyRulesEveryone
          : r.attributes.map((a) => ruleInShort(l10n, a)).join(' · '),
    )
    .toSet()
    .join(l10n.rolloutCopyRulesOr);

StrategyTooltipKind? kindOfTarget(ScheduledRolloutTargetType type) =>
    switch (type) {
      ScheduledRolloutTargetType.FV_DEFAULT => null,
      ScheduledRolloutTargetType.FV_INLINE => StrategyTooltipKind.custom,
      ScheduledRolloutTargetType.FV_APP_LINK => StrategyTooltipKind.application,
      ScheduledRolloutTargetType.FV_PORTFOLIO_LINK =>
        StrategyTooltipKind.portfolio,
      ScheduledRolloutTargetType.FG_VALUE => StrategyTooltipKind.group,
    };

/// Why something isn't copied, or pulled, to [to]. Without [leftOut] it is because they chose that.
String whyLeftOut(
  AppLocalizations l10n, {
  required String feature,
  required ScheduledRolloutTargetType type,
  required String? name,
  required ScheduledRolloutLeftOutReason? leftOut,
  required String to,
  required bool sameEnvironment,
}) {
  final why = switch ((leftOut, type)) {
    (null, _) => l10n.rolloutCopyLeftChosen,
    (ScheduledRolloutLeftOutReason.FEATURE_ARCHIVED, _) =>
      l10n.rolloutCopyLeftArchived,
    (_, ScheduledRolloutTargetType.FV_DEFAULT) => l10n.rolloutCopyLeftNoValue(
      to,
    ),
    (
      _,
      ScheduledRolloutTargetType.FV_APP_LINK ||
          ScheduledRolloutTargetType.FV_PORTFOLIO_LINK,
    ) =>
      l10n.rolloutCopyLeftShared(feature, to),
    _ when sameEnvironment => l10n.rolloutCopyLeftGone,
    (_, ScheduledRolloutTargetType.FG_VALUE) => l10n.rolloutCopyLeftNoGroup(
      feature,
      to,
    ),
    _ => l10n.rolloutCopyLeftNoStrategy(feature, to),
  };
  return '$feature, ${targetWords(l10n, type, name)}: $why';
}

/// A short label with an icon, in a colour.
class RolloutTag extends StatelessWidget {
  final IconData icon;
  final String text;
  final Color background;
  final Color foreground;

  const RolloutTag({
    super.key,
    required this.icon,
    required this.text,
    required this.background,
    required this.foreground,
  });

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.fromLTRB(8.0, 4.0, 10.0, 4.0),
    decoration: BoxDecoration(color: background, borderRadius: FHRadius.small),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(icon, size: 14.0, color: foreground),
        const SizedBox(width: 6.0),
        Flexible(
          child: Text(
            text,
            style: Theme.of(context).textTheme.labelMedium
                ?.copyWith(color: foreground),
          ),
        ),
      ],
    ),
  );
}

/// whether something has been chosen, in words, colour and icon
class RolloutChosenTag extends StatelessWidget {
  final bool chosen;

  const RolloutChosenTag({super.key, required this.chosen});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final colours = FHColors.of(context);
    return chosen
        ? RolloutTag(
            icon: Icons.check,
            text: l10n.rolloutCopyChosen,
            background: colours.successContainer,
            foreground: colours.onSuccessContainer,
          )
        : RolloutTag(
            icon: Icons.warning,
            text: l10n.rolloutCopyChoose,
            background: colours.warningContainer,
            foreground: colours.onWarningContainer,
          );
  }
}

/// One of a few choices, with room to say what each means.
class RolloutChoice<T> {
  final String id;
  final T value;
  final Widget title;
  final String subtitle;

  const RolloutChoice({
    required this.id,
    required this.value,
    required this.title,
    required this.subtitle,
  });
}

/// Boxes to choose one of, as many side by side as fit.
class RolloutChoices<T> extends StatelessWidget {
  /// what is being chosen, for a screen reader
  final String label;

  /// how wide each has to be, or null for one above another, as in a dialog
  final double? atLeast;
  final T? value;

  /// null when it can't be changed now
  final ValueChanged<T>? onChanged;
  final List<RolloutChoice<T>> choices;

  const RolloutChoices({
    super.key,
    required this.label,
    this.atLeast,
    required this.value,
    required this.onChanged,
    required this.choices,
  });

  @override
  Widget build(BuildContext context) => Semantics(
    label: label,
    container: true,
    explicitChildNodes: true,
    child: RadioGroup<T>(
      groupValue: value,
      onChanged: (v) {
        if (v != null) onChanged?.call(v);
      },
      child: switch (atLeast) {
        null => Column(
          spacing: FHSpace.small,
          children: [for (final c in choices) _choice(context, c)],
        ),
        final atLeast => SideBySide(
          atLeast: atLeast,
          children: [for (final c in choices) _choice(context, c)],
        ),
      },
    ),
  );

  Widget _choice(BuildContext context, RolloutChoice<T> choice) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final on = choice.value == value;
    final text = on ? scheme.onPrimaryContainer : scheme.onSurface;
    return FHTestId(
      choice.id,
      child: Material(
        color: on ? scheme.primaryContainer : scheme.surface,
        shape: RoundedRectangleBorder(
          borderRadius: FHRadius.small,
          side: BorderSide(
            color: on ? scheme.primary : scheme.outlineVariant,
            width: on ? 2.0 : 1.0,
          ),
        ),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          // the radio button itself takes the focus
          canRequestFocus: false,
          onTap: onChanged == null ? null : () => onChanged!(choice.value),
          child: Padding(
            padding: const EdgeInsets.fromLTRB(4.0, 8.0, 12.0, 8.0),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Radio<T>(value: choice.value, enabled: onChanged != null),
                Expanded(
                  child: Padding(
                    padding: const EdgeInsets.symmetric(vertical: 8.0),
                    child: Column(
                      crossAxisAlignment: CrossAxisAlignment.start,
                      children: [
                        DefaultTextStyle.merge(
                          style: theme.textTheme.titleSmall?.copyWith(
                            color: text,
                          ),
                          child: choice.title,
                        ),
                        Text(
                          choice.subtitle,
                          style: theme.textTheme.bodySmall?.copyWith(
                            color: on
                                ? scheme.onPrimaryContainer
                                : scheme.onSurfaceVariant,
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

/// Asks what a strategy or feature group is in another environment.
class RolloutMatchCard extends StatelessWidget {
  final String feature;
  final String featureKey;
  final ScheduledRolloutCopyTarget target;

  /// what the environments are called
  final String from;
  final String to;

  /// what it means to leave it out
  final String leaveOutHelp;
  final bool answered;

  /// null is to leave it out, when it is [answered]
  final String? answer;

  /// why the [answer] can't be used, if it can't
  final String? problem;
  final ValueChanged<String?> onAnswer;

  const RolloutMatchCard({
    super.key,
    required this.feature,
    required this.featureKey,
    required this.target,
    required this.from,
    required this.to,
    required this.leaveOutHelp,
    required this.answered,
    required this.answer,
    this.problem,
    required this.onAnswer,
  });

  /// leaving it out, as something that can be chosen. No strategy has an empty id
  static const _leaveOut = '';

  String _rules(AppLocalizations l10n, ScheduledRolloutMatchCandidate c) {
    final words = rulesWords(l10n, c.rules);
    if (c.sameRules) return l10n.rolloutCopySameRules(words);
    // without the original's there is nothing to say they differ from
    return c.sameName && target.rules.isNotEmpty
        ? l10n.rolloutCopyDifferentRules(words)
        : words;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final question = l10n.rolloutCopyWhich(to);
    final test = '$featureKey-${target.strategyName}';
    return Card(
      margin: EdgeInsets.zero,
      child: Padding(
        padding: const EdgeInsets.all(FHSpace.medium),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(feature, style: theme.textTheme.titleMedium),
                      const SizedBox(height: FHSpace.extraSmall),
                      Wrap(
                        spacing: FHSpace.small,
                        runSpacing: FHSpace.extraSmall,
                        crossAxisAlignment: WrapCrossAlignment.center,
                        children: [
                          if (kindOfTarget(target.type) case final kind?)
                            StrategyKindChip(kind),
                          Text(target.strategyName ?? ''),
                          Text(
                            '$from: ${[for (final s in target.steps) changeWords(l10n, s)].join(' → ')}',
                            style: theme.textTheme.bodySmall,
                          ),
                        ],
                      ),
                      if (target.rules.isNotEmpty)
                        Padding(
                          padding: const EdgeInsets.only(
                            top: FHSpace.extraSmall,
                          ),
                          child: Text(
                            l10n.rolloutCopyRulesIn(
                              from,
                              rulesWords(l10n, target.rules),
                            ),
                            style: theme.textTheme.bodySmall,
                          ),
                        ),
                    ],
                  ),
                ),
                const SizedBox(width: FHSpace.small),
                RolloutChosenTag(chosen: answered && problem == null),
              ],
            ),
            const Divider(height: FHSpace.large),
            Text(question, style: theme.textTheme.titleSmall),
            const SizedBox(height: FHSpace.small),
            RolloutChoices<String>(
              label: '$feature, ${target.strategyName}: $question',
              atLeast: 260.0,
              value: answered ? answer ?? _leaveOut : null,
              onChanged: (ref) => onAnswer(ref == _leaveOut ? null : ref),
              choices: [
                for (final c in target.candidates)
                  RolloutChoice(
                    id: 'rollout-match-$test-${c.name}',
                    value: c.strategyRef,
                    title: Wrap(
                      spacing: FHSpace.small,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        Text(c.name),
                        if (c.sameName)
                          Text(
                            l10n.rolloutCopySameName,
                            style: theme.textTheme.labelMedium?.copyWith(
                              color: answer == c.strategyRef && answered
                                  ? theme.colorScheme.onPrimaryContainer
                                  : FHColors.of(context).success,
                            ),
                          ),
                      ],
                    ),
                    subtitle: _rules(l10n, c),
                  ),
                RolloutChoice(
                  id: 'rollout-match-$test-leave-out',
                  value: _leaveOut,
                  title: Text(l10n.rolloutCopyLeaveOut),
                  subtitle: leaveOutHelp,
                ),
              ],
            ),
            if (problem case final problem?)
              Padding(
                padding: const EdgeInsets.only(top: FHSpace.small),
                child: Text(
                  problem,
                  style: TextStyle(color: theme.colorScheme.error),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// A feature, and which part of its value a scheduled rollout changes.
class RolloutWhat extends StatelessWidget {
  final String feature;
  final ScheduledRolloutTargetType type;
  final String? name;

  const RolloutWhat({
    super.key,
    required this.feature,
    required this.type,
    required this.name,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final kind = kindOfTarget(type);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      mainAxisSize: MainAxisSize.min,
      children: [
        Text(feature, style: theme.textTheme.titleSmall),
        kind == null
            ? Text(l10n.rolloutDefaultValue, style: theme.textTheme.bodyMedium)
            : Row(
                mainAxisSize: MainAxisSize.min,
                spacing: 6.0,
                children: [
                  StrategyKindChip(kind),
                  ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 260.0),
                    child: Text(name ?? '', overflow: TextOverflow.ellipsis),
                  ),
                ],
              ),
      ],
    );
  }
}

/// What a scheduled rollout does at each point, to look at. It scrolls sideways where there isn't room for it.
class RolloutGrid extends StatefulWidget {
  /// what heads each point's column
  final List<Widget> points;

  /// what each row is about, and what is in it for each point
  final List<(Widget, List<Widget>)> rows;

  /// how much room there is for each of [points], and for each of [rows]
  final double headingHeight;
  final double rowHeight;

  const RolloutGrid({
    super.key,
    required this.points,
    required this.rows,
    this.headingHeight = 72.0,
    this.rowHeight = 72.0,
  });

  @override
  State<RolloutGrid> createState() => _RolloutGridState();
}

class _RolloutGridState extends State<RolloutGrid> {
  final _scroll = ScrollController();

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, size) => Scrollbar(
      controller: _scroll,
      child: SingleChildScrollView(
        controller: _scroll,
        scrollDirection: Axis.horizontal,
        child: ConstrainedBox(
          constraints: BoxConstraints(minWidth: size.maxWidth),
          child: DataTable(
            dataRowMinHeight: 56.0,
            dataRowMaxHeight: widget.rowHeight,
            headingRowHeight: widget.headingHeight,
            columns: [
              DataColumn(
                label: Text(AppLocalizations.of(context)!.rolloutWhatChanges),
              ),
              for (final p in widget.points) DataColumn(label: p),
            ],
            rows: [
              for (final (what, cells) in widget.rows)
                DataRow(
                  cells: [
                    DataCell(what),
                    for (final c in cells)
                      DataCell(
                        ConstrainedBox(
                          constraints: const BoxConstraints(maxWidth: 200.0),
                          child: c,
                        ),
                      ),
                  ],
                ),
            ],
          ),
        ),
      ),
    ),
  );
}
