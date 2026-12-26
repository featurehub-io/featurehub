import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

/// The colour each kind of strategy has in the features table. All have a contrast over 3:1 with what they are on.
extension StrategyKindColour on StrategyTooltipKind {
  Color colour(BuildContext context) {
    final light = Theme.of(context).brightness == Brightness.light;
    return switch (this) {
      StrategyTooltipKind.custom =>
        light ? const Color(0xff1e7f4f) : const Color(0xff5cc491),
      StrategyTooltipKind.application =>
        light ? const Color(0xff6b3fc0) : const Color(0xffb095f0),
      StrategyTooltipKind.portfolio =>
        light ? const Color(0xffb2441d) : const Color(0xfff0906a),
      StrategyTooltipKind.group =>
        light ? const Color(0xff8a5600) : const Color(0xffdda94a),
    };
  }
}

/// A short bar in the colour of a kind of strategy, always beside words that say what it is or in a tooltip.
class StrategyKindBar extends StatelessWidget {
  final StrategyTooltipKind kind;

  const StrategyKindBar(this.kind, {super.key});

  @override
  Widget build(BuildContext context) => Container(
    width: 4,
    height: 13,
    decoration: BoxDecoration(
      color: kind.colour(context),
      borderRadius: BorderRadius.circular(2),
    ),
  );
}

/// Marks the value served when no strategy matches.
class DefaultValueLabel extends StatelessWidget {
  const DefaultValueLabel({super.key});

  @override
  Widget build(BuildContext context) => Text(
    AppLocalizations.of(context)!.strategyDefault,
    maxLines: 1,
    style: TextStyle(fontSize: 12, color: FeaturesPalette.of(context).muted),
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
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      spacing: 4,
      children: [
        for (final strategy in strategies)
          StrategyTooltip(
            name: strategy.name,
            kind: strategy.kind,
            accent: strategy.kind.colour(context),
            details: strategy.details,
            loading: strategy.loading,
            type: type,
            value: strategy.value,
            child: _StrategyRow(type: type, strategy: strategy),
          ),
      ],
    );
  }
}

class _StrategyRow extends StatelessWidget {
  final FeatureValueType type;
  final StrategyShown strategy;

  const _StrategyRow({required this.type, required this.strategy});

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    return ClipRRect(
      borderRadius: BorderRadius.circular(4),
      child: Container(
        padding: const EdgeInsets.fromLTRB(8, 4, 8, 4),
        decoration: BoxDecoration(
          color: palette.header,
          border: Border(
            left: BorderSide(color: strategy.kind.colour(context), width: 4),
          ),
        ),
        child: Row(
          children: [
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    strategy.name,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: const TextStyle(fontSize: 12.5),
                  ),
                  Text(
                    strategy.kind.label(AppLocalizations.of(context)!),
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: TextStyle(fontSize: 11, color: palette.muted),
                  ),
                ],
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
    final l10n = AppLocalizations.of(context)!;
    final kinds = StrategyTooltipKind.values.where(
      (k) => strategies.any((s) => s.kind == k),
    );
    final button = Semantics(
      button: true,
      expanded: expanded,
      child: Material(
        color: palette.card,
        shape: StadiumBorder(side: BorderSide(color: palette.border)),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.fromLTRB(10, 4, 6, 4),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                for (final kind in kinds)
                  Padding(
                    padding: const EdgeInsets.only(right: 3),
                    child: StrategyKindBar(kind),
                  ),
                const SizedBox(width: 4),
                Flexible(
                  child: Text(
                    l10n.strategyCount(strategies.length),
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
    // the colours alone don't say which kinds they are
    return Tooltip(
      message: kinds.map((k) => k.label(l10n)).join(', '),
      child: button,
    );
  }
}
