import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

/// The letter and colour each kind of strategy has in the features table. White on them has a contrast over 4.5:1.
extension StrategyKindBadge on StrategyTooltipKind {
  String letter(AppLocalizations l10n) => switch (this) {
    StrategyTooltipKind.custom => l10n.strategyLetterCustom,
    StrategyTooltipKind.group => l10n.strategyLetterGroup,
    StrategyTooltipKind.application => l10n.strategyLetterApplication,
    StrategyTooltipKind.portfolio => l10n.strategyLetterPortfolio,
  };

  Color get colour => switch (this) {
    StrategyTooltipKind.custom => const Color(0xff1e7f4f),
    StrategyTooltipKind.group => const Color(0xff8a5600),
    StrategyTooltipKind.application => const Color(0xff6b3fc0),
    StrategyTooltipKind.portfolio => const Color(0xffb2441d),
  };
}

class StrategyBadge extends StatelessWidget {
  final StrategyTooltipKind kind;

  const StrategyBadge(this.kind, {super.key});

  @override
  Widget build(BuildContext context) => _LetterBadge(
    kind.letter(AppLocalizations.of(context)!),
    colour: kind.colour,
  );
}

/// Marks the value served when no strategy matches, in the same way as each strategy's kind.
class DefaultValueBadge extends StatelessWidget {
  const DefaultValueBadge({super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Tooltip(
      message: l10n.defaultValue,
      excludeFromSemantics: true,
      child: _LetterBadge(
        l10n.defaultValueLetter,
        colour: const Color(0xff56606e),
      ),
    );
  }
}

class _LetterBadge extends StatelessWidget {
  final String letter;
  final Color colour;

  const _LetterBadge(this.letter, {required this.colour});

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: Container(
      width: 18,
      height: 18,
      alignment: Alignment.center,
      decoration: BoxDecoration(color: colour, shape: BoxShape.circle),
      child: Text(
        letter,
        style: const TextStyle(
          fontSize: 10,
          height: 1,
          fontWeight: FontWeight.w700,
          color: Colors.white,
        ),
      ),
    ),
  );
}

/// What a value's strategy is called, serves and is for.
class StrategyShown {
  final StrategyTooltipKind kind;
  final String name;
  final dynamic value;
  final StrategyTooltipDetails? details;

  /// true while [details] is still being fetched
  final bool loading;

  const StrategyShown({
    required this.kind,
    required this.name,
    required this.value,
    this.details,
    this.loading = false,
  });
}

/// Every strategy of a value, in the order they are checked, each with the value it serves.
class StrategyList extends StatelessWidget {
  final FeatureValueType type;
  final List<StrategyShown> strategies;

  const StrategyList({super.key, required this.type, required this.strategies});

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 8, vertical: 5),
      decoration: BoxDecoration(
        color: palette.header,
        border: Border.all(color: palette.border),
        borderRadius: BorderRadius.circular(8),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final strategy in strategies)
            Padding(
              padding: const EdgeInsets.symmetric(vertical: 3),
              child: StrategyTooltip(
                name: strategy.name,
                kind: strategy.kind,
                accent: strategy.kind.colour,
                details: strategy.details,
                loading: strategy.loading,
                type: type,
                value: strategy.value,
                child: Row(
                  children: [
                    StrategyBadge(strategy.kind),
                    const SizedBox(width: 6),
                    Expanded(
                      child: Text(
                        strategy.name,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                        style: const TextStyle(fontSize: 12.5),
                      ),
                    ),
                    const SizedBox(width: 6),
                    // as wide as it needs to be, up to about half
                    ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 90),
                      child: FeatureValuePill(
                        type: type,
                        value: strategy.value,
                        small: true,
                      ),
                    ),
                  ],
                ),
              ),
            ),
        ],
      ),
    );
  }
}

/// How many strategies a value has and of which kinds; shows or hides the list of them.
class StrategySummary extends StatelessWidget {
  final List<StrategyShown> strategies;
  final bool expanded;
  final VoidCallback onTap;

  const StrategySummary({
    super.key,
    required this.strategies,
    required this.expanded,
    required this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    final kinds = StrategyTooltipKind.values.where(
      (k) => strategies.any((s) => s.kind == k),
    );
    return Semantics(
      button: true,
      expanded: expanded,
      child: Material(
        color: palette.card,
        shape: StadiumBorder(side: BorderSide(color: palette.border)),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(4, 3, 6, 3),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                for (final kind in kinds)
                  Padding(
                    padding: const EdgeInsets.only(right: 2),
                    child: StrategyBadge(kind),
                  ),
                const SizedBox(width: 4),
                Flexible(
                  child: Text(
                    AppLocalizations.of(context)!
                        .strategyCount(strategies.length),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(
                      fontSize: 12,
                      fontWeight: FontWeight.w500,
                      color: palette.muted,
                    ),
                  ),
                ),
                Icon(
                  expanded ? Icons.expand_less : Icons.expand_more,
                  size: 16,
                  color: palette.muted,
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
