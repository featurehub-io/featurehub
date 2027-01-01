import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/split_add.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/features/strategy_rule_text.dart';

/// The "Add strategy" button, which opens what can be added: a new strategy, or an application or portfolio strategy
/// there is already.
class AddStrategyPanel extends StatefulWidget {
  final EditingFeatureValueBloc bloc;

  const AddStrategyPanel({super.key, required this.bloc});

  @override
  State<AddStrategyPanel> createState() => _AddStrategyPanelState();
}

class _AddStrategyPanelState extends State<AddStrategyPanel> {
  bool _open = false;
  String _search = '';
  final _scroll = ScrollController();

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  void _toggle() {
    setState(() {
      _open = !_open;
      _search = '';
    });
    if (_open) widget.bloc.loadSharedStrategies(again: true);
  }

  void _create() {
    _toggle();
    showAddStrategyDialog(context, widget.bloc);
  }

  void _add(SharedStrategy strategy) {
    _toggle();
    widget.bloc.addSharedStrategy(strategy);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        FHTestId(
          'feature-value-add-strategy',
          child: Semantics(
            expanded: _open,
            child: TextButton.icon(
              onPressed: _toggle,
              icon: Icon(_open ? Icons.expand_less : Icons.add, size: 18),
              label: Text(l10n.addStrategy),
            ),
          ),
        ),
        if (_open) _panel(l10n),
      ],
    );
  }

  Widget _panel(AppLocalizations l10n) {
    final palette = FeaturesPalette.of(context);
    final line = Border(top: BorderSide(color: palette.border));
    return Container(
      constraints: const BoxConstraints(maxWidth: 560),
      margin: const EdgeInsets.fromLTRB(8, 4, 8, 8),
      child: Material(
        color: palette.card,
        elevation: 3,
        clipBehavior: Clip.antiAlias,
        shape: RoundedRectangleBorder(
          side: BorderSide(color: palette.border),
          borderRadius: FHRadius.medium,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            _Choice(
              id: 'feature-value-create-strategy',
              kind: StrategyTooltipKind.custom,
              name: l10n.createStrategyHere,
              about: l10n.thisFeatureOnly,
              action: true,
              onTap: _create,
            ),
            Container(
              decoration: BoxDecoration(border: line),
              padding: const EdgeInsets.fromLTRB(16, 12, 16, 8),
              // read out on its own, not with the text around it
              child: Semantics(
                container: true,
                child: TextField(
                  onChanged: (text) => setState(() => _search = text),
                  decoration: InputDecoration(
                    isDense: true,
                    labelText: l10n.searchSharedStrategies,
                    prefixIcon: const Icon(Icons.search, size: 18),
                  ),
                ),
              ),
            ),
            StreamBuilder<SharedStrategies>(
              stream: widget.bloc.sharedStrategies,
              initialData: widget.bloc.sharedStrategies.value,
              builder: (context, snapshot) => _shared(l10n, snapshot.data!),
            ),
            Container(
              decoration: BoxDecoration(border: line),
              padding: const EdgeInsets.all(FHSpace.extraSmall),
              alignment: Alignment.centerLeft,
              child: TextButton(
                onPressed: () => ManagementRepositoryClientBloc.router
                    .navigateTo(
                      '/feature-groups',
                      params: {
                        'appid': [widget.bloc.applicationId],
                      },
                    ),
                child: Text(l10n.groupStrategiesSetElsewhere),
              ),
            ),
          ],
        ),
      ),
    );
  }

  Widget _shared(AppLocalizations l10n, SharedStrategies strategies) {
    if (strategies.loading) {
      return const Padding(
        padding: EdgeInsets.all(FHSpace.medium),
        child: FHLoadingIndicator(),
      );
    }

    final search = _search.trim().toLowerCase();
    final rows = <Widget>[];
    for (final (title, all) in [
      (l10n.applicationStrategiesUsed, strategies.application),
      (l10n.portfolioStrategiesUsed, strategies.portfolio),
    ]) {
      final found = [
        for (final s in all ?? <SharedStrategy>[])
          if ((s, _rule(l10n, s)) case (
            final strategy,
            final rule,
          ) when '${strategy.name} $rule'.toLowerCase().contains(search))
            (strategy, rule),
      ];
      if (found.isEmpty) continue;
      rows.add(
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 12, 16, 4),
          child: Semantics(
            container: true,
            header: true,
            child: Text(
              title,
              style: Theme.of(context).textTheme.titleSmall,
            ),
          ),
        ),
      );
      for (final (strategy, rule) in found) {
        final used = widget.bloc.uses(strategy);
        rows.add(
          _Choice(
            kind: strategy.kind,
            name: strategy.name,
            about: rule,
            note: used ? l10n.strategyAlreadyUsed : null,
            onTap: used ? null : () => _add(strategy),
          ),
        );
      }
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (rows.isNotEmpty)
          ConstrainedBox(
            constraints: const BoxConstraints(maxHeight: 320),
            child: Scrollbar(
              controller: _scroll,
              thumbVisibility: true,
              child: ListView.builder(
                controller: _scroll,
                shrinkWrap: true,
                itemCount: rows.length,
                itemBuilder: (_, i) => rows[i],
              ),
            ),
          )
        else if (strategies.loaded)
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 4, 16, 12),
            child: Text(
              search.isEmpty
                  ? l10n.noSharedStrategies
                  : l10n.noSharedStrategyMatches(_search.trim()),
            ),
          ),
        if (!strategies.loaded)
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 4, 4, 4),
            child: Row(
              children: [
                Expanded(child: Text(l10n.sharedStrategiesNotLoaded)),
                TextButton(
                  onPressed: widget.bloc.loadSharedStrategies,
                  child: Text(l10n.retry),
                ),
              ],
            ),
          ),
      ],
    );
  }

  String _rule(AppLocalizations l10n, SharedStrategy strategy) =>
      strategyRuleText(
        l10n,
        percentage: strategy.percentage,
        attributes: strategy.attributes,
      );
}

class _Choice extends StatelessWidget {
  final String? id;
  final StrategyTooltipKind kind;
  final String name;
  final String about;
  final String? note;

  /// whether it does something, rather than being one of a list
  final bool action;

  /// null for one that can't be chosen
  final VoidCallback? onTap;

  const _Choice({
    this.id,
    required this.kind,
    required this.name,
    required this.about,
    this.note,
    this.action = false,
    required this.onTap,
  });

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    final muted = Theme.of(context).textTheme.bodySmall?.copyWith(color: palette.muted);
    final choice = Semantics(
      button: true,
      enabled: onTap != null,
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 8),
          child: Row(
            children: [
              Container(
                width: 4,
                height: 32,
                decoration: BoxDecoration(
                  color: kind.colour(context),
                  borderRadius: FHRadius.extraSmall,
                ),
              ),
              const SizedBox(width: 10),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: 2,
                  children: [
                    Text(
                      name,
                      style: action
                          ? TextStyle(
                              fontWeight: FontWeight.bold,
                              color: Theme.of(context).colorScheme.primary,
                            )
                          : TextStyle(
                              color: onTap == null ? palette.muted : null,
                            ),
                    ),
                    Text(
                      about,
                      maxLines: 2,
                      overflow: TextOverflow.ellipsis,
                      style: muted,
                    ),
                  ],
                ),
              ),
              if (note != null) ...[
                const SizedBox(width: 10),
                Text(note!, style: muted),
              ],
            ],
          ),
        ),
      ),
    );
    return id == null
        ? MergeSemantics(child: choice)
        : FHTestId(id!, child: choice);
  }
}
