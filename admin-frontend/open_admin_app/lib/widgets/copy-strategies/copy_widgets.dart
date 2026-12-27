import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

/// Which kind of strategy something is, in words as well as its colour.
class StrategyKindChip extends StatelessWidget {
  final StrategyTooltipKind kind;

  const StrategyKindChip(this.kind, {super.key});

  static IconData icon(StrategyTooltipKind kind) => switch (kind) {
    StrategyTooltipKind.custom => Icons.flag_outlined,
    StrategyTooltipKind.application => Icons.grid_view,
    StrategyTooltipKind.portfolio => Icons.business_center_outlined,
    StrategyTooltipKind.group => Icons.auto_awesome_motion_outlined,
  };

  @override
  Widget build(BuildContext context) {
    final colour = kind.colour(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 6.0, vertical: 1.0),
      decoration: BoxDecoration(
        border: Border.all(color: colour),
        borderRadius: FHRadius.extraSmall,
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(icon(kind), size: 13.0, color: colour),
          const SizedBox(width: 4.0),
          Flexible(
            child: Text(
              kindInShort(AppLocalizations.of(context)!, kind),
              overflow: TextOverflow.ellipsis,
              style: Theme.of(context).textTheme.labelSmall
                  ?.copyWith(color: colour),
            ),
          ),
        ],
      ),
    );
  }
}

/// What each kind of strategy is.
class StrategyKindsKey extends StatelessWidget {
  const StrategyKindsKey({super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Wrap(
      spacing: FHSpace.large,
      runSpacing: FHSpace.small,
      children: [
        for (final kind in StrategyTooltipKind.values)
          SizedBox(
            width: 230.0,
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                StrategyKindChip(kind),
                const SizedBox(height: 2.0),
                Text(
                  aboutKind(l10n, kind),
                  style: Theme.of(context).textTheme.bodySmall,
                ),
              ],
            ),
          ),
      ],
    );
  }
}

/// Something that is locked, or that has been unlocked, with the lock used everywhere else.
class LockNote extends StatelessWidget {
  final String text;
  final bool open;

  const LockNote(this.text, {super.key, this.open = false});

  @override
  Widget build(BuildContext context) {
    final colour = FeaturesPalette.of(context).lockedText;
    return Row(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Icon(
          open ? Icons.lock_open : Icons.lock_outline,
          size: 16.0,
          color: colour,
        ),
        const SizedBox(width: 6.0),
        Flexible(
          child: Text(
            text,
            style: Theme.of(context).textTheme.bodySmall
                ?.copyWith(color: colour),
          ),
        ),
      ],
    );
  }
}

/// A message in a box of the colour it is about.
class CopyNotice extends StatelessWidget {
  final Widget child;
  final bool error;

  const CopyNotice({super.key, required this.child, this.error = false});

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final colours = FHColors.of(context);
    final text = error ? scheme.onErrorContainer : colours.onWarningContainer;
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.all(12.0),
      decoration: BoxDecoration(
        color: error ? scheme.errorContainer : colours.warningContainer,
        borderRadius: FHRadius.small,
      ),
      child: DefaultTextStyle.merge(
        style: TextStyle(color: text),
        child: IconTheme.merge(
          data: IconThemeData(color: text),
          child: child,
        ),
      ),
    );
  }
}

/// The band across the top of everything about one environment, in the colour of its policy.
class EnvironmentBand extends StatelessWidget {
  final CopyEnvironment environment;

  const EnvironmentBand(this.environment, {super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final colours = policyColoursOf(context, environment.policy);
    final text = colours?.onContainer ?? theme.colorScheme.onSurfaceVariant;
    return Container(
      width: double.infinity,
      padding: const EdgeInsets.symmetric(horizontal: 12.0, vertical: 8.0),
      decoration: BoxDecoration(
        color: colours?.container ?? theme.colorScheme.surfaceContainerHighest,
        border: Border(
          top: BorderSide(
            color: colours?.strong ?? theme.colorScheme.outline,
            width: 4.0,
          ),
        ),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            environment.name,
            overflow: TextOverflow.ellipsis,
            style: theme.textTheme.titleMedium?.copyWith(color: text),
          ),
          Text(
            environment.policy == null
                ? l10n.envPolicyNone
                : l10n.envPolicyNamed(environment.policy!.name),
            overflow: TextOverflow.ellipsis,
            style: theme.textTheme.bodySmall?.copyWith(color: text),
          ),
        ],
      ),
    );
  }
}

/// A box with something about one environment, under its band.
class EnvironmentCard extends StatelessWidget {
  final CopyEnvironment environment;
  final List<Widget> children;

  const EnvironmentCard({
    super.key,
    required this.environment,
    required this.children,
  });

  @override
  Widget build(BuildContext context) => Card(
    margin: EdgeInsets.zero,
    clipBehavior: Clip.antiAlias,
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        EnvironmentBand(environment),
        Padding(
          padding: const EdgeInsets.all(FHSpace.medium),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: children,
          ),
        ),
      ],
    ),
  );
}

/// Boxes side by side, as many as fit, that share the width evenly.
class SideBySide extends StatelessWidget {
  final double atLeast;
  final List<Widget> children;

  const SideBySide({super.key, required this.atLeast, required this.children});

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, size) {
      const gap = FHSpace.medium;
      final fit = ((size.maxWidth + gap) / (atLeast + gap)).floor().clamp(
        1,
        children.isEmpty ? 1 : children.length,
      );
      final width = (size.maxWidth - gap * (fit - 1)) / fit;
      return Wrap(
        spacing: gap,
        runSpacing: gap,
        children: [
          for (final c in children)
            // a hair less, so rounding never leaves the last without room
            SizedBox(width: (width - 0.01).clamp(0.0, width), child: c),
        ],
      );
    },
  );
}

/// A strategy's kind and name, with a button that shows who it is for and what it does in each environment.
class StrategyLine extends StatefulWidget {
  final SourceStrategy strategy;
  final Feature? feature;

  /// what else to say under its rules
  final List<Widget> Function(BuildContext context) more;

  /// a line about what it does, for when there is no room for its rules
  final String? inShort;

  const StrategyLine({
    super.key,
    required this.strategy,
    required this.feature,
    required this.more,
    this.inShort,
  });

  @override
  State<StrategyLine> createState() => _StrategyLineState();
}

class _StrategyLineState extends State<StrategyLine> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final strategy = widget.strategy;
    final of = widget.feature == null
        ? strategy.name
        : l10n.copyStrategyOn(strategy.name, widget.feature!.name);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Wrap(
          spacing: FHSpace.small,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            StrategyKindChip(strategy.kind),
            Text(strategy.name),
            IconButton(
              icon: Icon(_open ? Icons.info : Icons.info_outline, size: 18.0),
              visualDensity: VisualDensity.compact,
              tooltip: _open
                  ? l10n.copyHideDetails(of)
                  : l10n.copyShowDetails(of),
              onPressed: () => setState(() => _open = !_open),
            ),
          ],
        ),
        if (widget.inShort case final words? when words.isNotEmpty && !_open)
          Text(
            words,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: Theme.of(context).textTheme.bodySmall,
          ),
        if (_open)
          Padding(
            padding: const EdgeInsets.only(bottom: FHSpace.small),
            child: Wrap(
              spacing: FHSpace.medium,
              runSpacing: FHSpace.small,
              children: [
                StrategyRules(strategy, feature: widget.feature),
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 340.0),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    spacing: FHSpace.extraSmall,
                    children: widget.more(context),
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }
}

/// Everything a strategy is for, as the features table shows it.
class StrategyRules extends StatelessWidget {
  final SourceStrategy strategy;

  /// null for a feature group, which gives each of its features something else
  final Feature? feature;

  const StrategyRules(this.strategy, {super.key, required this.feature});

  @override
  Widget build(BuildContext context) => StrategyTooltipCard(
    name: strategy.name,
    kind: strategy.kind,
    accent: strategy.kind.colour(context),
    showValue: feature != null,
    details: !strategy.rulesKnown
        ? null
        : StrategyTooltipDetails(
            percentage: strategy.percentage,
            percentageOverridden: strategy.percentageOverridden,
            attributes: strategy.attributes,
          ),
    type: feature?.valueType ?? FeatureValueType.STRING,
    value: strategy.value,
  );
}

/// One of a few choices, all of them showing.
class CopyChoice<T extends Object> extends StatelessWidget {
  /// each choice's id, value and name
  final List<(String, T, String)> choices;
  final T? value;
  final ValueChanged<T> onChanged;

  const CopyChoice({
    super.key,
    required this.choices,
    required this.value,
    required this.onChanged,
  });

  @override
  Widget build(BuildContext context) => Wrap(
    spacing: FHSpace.small,
    runSpacing: FHSpace.extraSmall,
    children: [
      for (final (id, choice, name) in choices)
        FHTestId(
          id,
          child: ChoiceChip(
            label: Text(name),
            selected: choice == value,
            onSelected: (_) => onChanged(choice),
          ),
        ),
    ],
  );
}
