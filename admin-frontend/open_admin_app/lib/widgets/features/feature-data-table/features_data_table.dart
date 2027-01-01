import 'dart:async';
import 'dart:math';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/cell-view/value_cell.dart';
import 'package:open_admin_app/widgets/features/edit-feature/feature_cell_holder.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/features_table_pager.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/filter_menu.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/handle_validation_messages.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/pinned_table.dart';
import 'package:open_admin_app/widgets/features/feature_dashboard_constants.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';

/// The features of an application, with their value in each of its environments, and what narrows them down.
class FeaturesDataTable extends StatefulWidget {
  const FeaturesDataTable({super.key, required this.bloc});
  final PerApplicationFeaturesBloc bloc;

  @override
  FeaturesDataTableState createState() => FeaturesDataTableState();
}

class FeaturesDataTableState extends State<FeaturesDataTable> {
  PerApplicationFeaturesBloc get _bloc => widget.bloc;

  CollectedFeatureTableData? _table;

  // by environment id, then feature key
  Map<String, Map<String, FeatureValue>> _values = {};
  List<String> _selectedEnvironmentList = [];

  // the page asked for, until it has loaded or failed to
  int? _askedPage;

  bool _comfortable = false;

  final _searchDebouncer = Debouncer(milliseconds: 500);
  bool _typing = false;
  late final TextEditingController _searchTermController;
  late StreamSubscription<CollectedFeatureTableData?> _featuresSubscription;
  late StreamSubscription<void> _viewReplacedSubscription;
  late FeatureFilterBloc _filterBloc;

  @override
  void initState() {
    super.initState();
    _searchTermController = TextEditingController(text: _bloc.searchFieldTerm);
    _filterBloc = BlocProvider.of<FeatureFilterBloc>(context);
    _featuresSubscription = _bloc.appFeatureValuesStream.listen(_show);
    // a link to the features, or Clear all, does away with a search still being typed
    _viewReplacedSubscription = _bloc.viewReplacedStream.listen((_) {
      _searchDebouncer.cancel();
      _typing = false;
      _searchTermController.text = _bloc.searchFieldTerm;
    });
    prefs.getBool(keyFeaturesComfortable).then((comfortable) {
      if (mounted && comfortable == true) setState(() => _comfortable = true);
    });
  }

  @override
  void dispose() {
    _searchDebouncer.cancel();
    _featuresSubscription.cancel();
    _viewReplacedSubscription.cancel();
    _searchTermController.dispose();
    super.dispose();
  }

  void _show(CollectedFeatureTableData? table) => setState(() {
    _table = table;
    _askedPage = null;
    if (table == null) return;
    _values = {
      for (final environment in table.applicationFeatureValues.environments)
        environment.environmentId: {
          for (final value in environment.features) value.key: value,
        },
    };
    _selectedEnvironmentList = _bloc.selectedEnvironmentNamesByUser;
    // it may have been searched for by the address, or cleared
    if (!_typing && _searchTermController.text != _bloc.searchFieldTerm) {
      _searchTermController.text = _bloc.searchFieldTerm;
    }
  });

  Future<void> _showPage(int page) async {
    setState(() => _askedPage = page);
    await _bloc.showPage(page);
    // if it failed to load, the pager goes back to the page still shown
    if (mounted && _askedPage == page) setState(() => _askedPage = null);
  }

  void _search() {
    _searchDebouncer.cancel();
    _typing = false;
    setState(() {
      _bloc.searchFor(_searchTermController.text);
    });
  }

  void _setIncludeArchived(bool selected) => setState(() {
    _bloc.showArchived(selected);
  });

  void _clearFilters() {
    final shown = _bloc.shownView;
    setState(() {
      _bloc.showView(FeaturesTableView(descending: shown.descending));
    });
  }

  void _setComfortable(bool comfortable) {
    setState(() => _comfortable = comfortable);
    prefs.saveBool(keyFeaturesComfortable, comfortable);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final table = _table;

    if (table == null) return const FHLoadingIndicator();

    if (table.availableEnvironments.isEmpty) {
      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[const NoEnvironmentMessage(), _refreshButton(l10n)],
      );
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        _panel(
          Padding(
            padding: const EdgeInsets.all(12),
            child: _filters(l10n, table),
          ),
        ),
        const SizedBox(height: 16),
        _panel(
          table.applicationFeatureValues.features.isEmpty
              ? Padding(
                  padding: const EdgeInsets.all(24),
                  child: Text(l10n.noFeaturesToDisplay),
                )
              : Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [_grid(l10n, table), _footer(l10n, table)],
                ),
        ),
        const SizedBox(height: 16),
      ],
    );
  }

  Widget _panel(Widget child) {
    final palette = FeaturesPalette.of(context);
    return Material(
      color: palette.card,
      shape: RoundedRectangleBorder(
        side: BorderSide(color: palette.border),
        borderRadius: FHRadius.medium,
      ),
      clipBehavior: Clip.antiAlias,
      child: child,
    );
  }

  Widget _filters(AppLocalizations l10n, CollectedFeatureTableData table) =>
      StreamBuilder<SearchFeatureFilterResult?>(
        stream: _filterBloc.filterResultStream,
        builder: (context, filterSnapshot) {
          final filters = filterSnapshot.data?.filters;
          return Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              Wrap(
                spacing: 12,
                runSpacing: 12,
                alignment: WrapAlignment.spaceBetween,
                crossAxisAlignment: WrapCrossAlignment.center,
                children: [
                  Wrap(
                    spacing: 12,
                    runSpacing: 12,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [_searchField(l10n), _filterMenu(l10n, filters)],
                  ),
                  Wrap(
                    spacing: 4,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      _environmentMenu(l10n, table),
                      _refreshButton(l10n),
                    ],
                  ),
                ],
              ),
              const SizedBox(height: 12),
              _summary(l10n, table, filters ?? []),
            ],
          );
        },
      );

  /// which features are shown
  Widget _filterMenu(
    AppLocalizations l10n,
    List<SearchFeatureFilterItem>? filters,
  ) {
    final view = _bloc.shownView;
    final count =
        view.types.length +
        view.featureFilterIds.length +
        (view.includeArchived ? 1 : 0);
    return FilterMenu(
      label: count == 0 ? l10n.filtersButton : l10n.filtersButtonActive(count),
      icon: Icons.filter_list,
      active: count > 0,
      width: 380,
      builder: (context, close) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        mainAxisSize: MainAxisSize.min,
        children: [
          FilterSection(
            title: l10n.filterSectionType,
            children: [
              for (final pair in FeatureValueType.values.slices(2))
                Row(
                  children: [
                    for (final type in pair)
                      Expanded(
                        child: FilterOption(
                          label: type.name!,
                          selected: view.types.contains(type),
                          onChanged: (selected) => setState(() {
                            _bloc.filterByFeatureTypes([
                              ...view.types.where((t) => t != type),
                              if (selected) type,
                            ]);
                          }),
                        ),
                      ),
                  ],
                ),
            ],
          ),
          if (filters != null) ...[
            const SizedBox(height: 16),
            FilterSection(
              title: l10n.filterSectionFeatureFilters,
              children: [
                if (filters.isEmpty)
                  _noFeatureFilters(l10n, close)
                else ...[
                  _FeatureFilterOptions(
                    filters: filters,
                    selectedIds: view.featureFilterIds,
                    onChanged: (ids) => setState(() {
                      _bloc.filterByFeatureFilters(ids);
                    }),
                  ),
                  if (_canSetUpFilters)
                    _setUpFilters(l10n.manageFeatureFilters, close),
                ],
              ],
            ),
          ],
          const SizedBox(height: 16),
          FilterSection(
            title: l10n.archivedFeatureBadge,
            children: [
              FilterOption(
                label: l10n.showArchivedFeatures,
                selected: view.includeArchived,
                onChanged: _setIncludeArchived,
              ),
            ],
          ),
        ],
      ),
    );
  }

  /// which environments are shown
  Widget _environmentMenu(
    AppLocalizations l10n,
    CollectedFeatureTableData table,
  ) {
    final environments = table.availableEnvironments;
    void show(Set<String> names) {
      final shown = [
        for (final e in environments)
          if (names.contains(e.name)) e.name,
      ];
      setState(() => _selectedEnvironmentList = shown);
      _bloc.updateShownEnvironments(shown);
    }

    final selected = _selectedEnvironmentList.toSet();
    final shown = environments.where((e) => selected.contains(e.name)).length;
    final all = shown == environments.length;
    return FilterMenu(
      label: l10n.environmentsShownButton(shown, environments.length),
      icon: Icons.visibility_outlined,
      active: !all,
      width: 300,
      alignEnd: true,
      builder: (context, close) => FilterSection(
        title: l10n.environmentsToShow,
        children: [
          for (final environment in environments)
            FilterOption(
              label: environment.name,
              selected: selected.contains(environment.name),
              trailing: PolicyMark(environment.policy),
              onChanged: (ticked) => show(
                ticked
                    ? {...selected, environment.name}
                    : selected.difference({environment.name}),
              ),
            ),
          Align(
            alignment: Alignment.centerLeft,
            child: TextButton(
              onPressed: all
                  ? null
                  : () => show(environments.map((e) => e.name).toSet()),
              child: Text(l10n.showAllEnvironments),
            ),
          ),
        ],
      ),
    );
  }

  bool get _canSetUpFilters {
    final portfolio = _bloc.mrClient.streamValley.currentPortfolio;
    return portfolio.currentPortfolioOrSuperAdmin ||
        portfolio.currentPortfolioFeatureCreator;
  }

  Widget _setUpFilters(String label, VoidCallback close) => Align(
    alignment: Alignment.centerLeft,
    child: TextButton(
      onPressed: () {
        close();
        ManagementRepositoryClientBloc.router.navigateTo('/feature-filters');
      },
      child: Text(label),
    ),
  );

  /// in place of an empty list, which looks broken
  Widget _noFeatureFilters(AppLocalizations l10n, VoidCallback close) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    mainAxisSize: MainAxisSize.min,
    children: [
      Text(l10n.noFeatureFiltersYet),
      const SizedBox(height: 4),
      if (_canSetUpFilters)
        _setUpFilters(l10n.setUpFeatureFilters, close)
      else
        Text(l10n.askForFeatureFilters),
    ],
  );

  Widget _searchField(AppLocalizations l10n) => Container(
    constraints: const BoxConstraints(maxWidth: 330, minWidth: 150),
    child: TextField(
      controller: _searchTermController,
      decoration: InputDecoration(
        isDense: true,
        hintText: l10n.searchFeatures,
        hintStyle: Theme.of(context).textTheme.bodyMedium,
        suffixIcon: ListenableBuilder(
          listenable: _searchTermController,
          builder: (context, _) => _searchTermController.text.isEmpty
              ? const Icon(Icons.search, size: 18)
              : IconButton(
                  tooltip: l10n.clearSearch,
                  icon: const Icon(Icons.clear, size: 18),
                  onPressed: () {
                    _searchTermController.clear();
                    _search();
                  },
                ),
        ),
      ),
      onChanged: (_) {
        _typing = true;
        _searchDebouncer.run(_search);
      },
    ),
  );

  /// what the table is narrowed to, each of which can be taken away, and which features are showing
  Widget _summary(
    AppLocalizations l10n,
    CollectedFeatureTableData table,
    List<SearchFeatureFilterItem> filters,
  ) {
    final palette = FeaturesPalette.of(context);
    final view = _bloc.shownView;
    final total = table.applicationFeatureValues.maxFeatures;
    final first = table.page * table.rowsPerPage + 1;
    final chips = <(String, VoidCallback)>[
      if (view.search.isNotEmpty)
        (
          l10n.filterChipSearch(view.search),
          () {
            _searchTermController.clear();
            _search();
          },
        ),
      for (final type in view.types)
        (
          l10n.filterChipType(type.name!),
          () => setState(() {
            _bloc.filterByFeatureTypes(
              view.types.where((t) => t != type).toList(),
            );
          }),
        ),
      for (final id in view.featureFilterIds)
        (
          // one that is gone still has to be taken away
          l10n.filterChipFilter(
            filters.firstWhereOrNull((f) => f.id == id)?.name ?? '?',
          ),
          () => setState(() {
            _bloc.filterByFeatureFilters(
              view.featureFilterIds.where((f) => f != id).toList(),
            );
          }),
        ),
      if (view.includeArchived)
        (l10n.filterChipArchived, () => _setIncludeArchived(false)),
    ];

    return Wrap(
      spacing: 12,
      runSpacing: 8,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        for (final (label, remove) in chips)
          ActiveFilter(label: label, onRemoved: remove),
        if (chips.isNotEmpty)
          TextButton(
            onPressed: _clearFilters,
            child: Text(l10n.clearAllFilters),
          ),
        if (total > 0)
          Text(
            l10n.showingFeatures(
              first,
              min(first + table.rowsPerPage - 1, total),
              total,
            ),
            style: Theme.of(context).textTheme.bodySmall?.copyWith(color: palette.muted),
          ),
        Semantics(
          container: true,
          explicitChildNodes: true,
          label: l10n.densityLabel,
          child: SegmentedButton<bool>(
            segments: [
              ButtonSegment(value: false, label: Text(l10n.densityCompact)),
              ButtonSegment(value: true, label: Text(l10n.densityComfortable)),
            ],
            selected: {_comfortable},
            showSelectedIcon: false,
            style: SegmentedButton.styleFrom(
              visualDensity: VisualDensity.compact,
              tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              textStyle: Theme.of(context).textTheme.labelMedium,
              side: BorderSide(color: palette.border),
            ),
            onSelectionChanged: (selection) =>
                _setComfortable(selection.single),
          ),
        ),
      ],
    );
  }

  Widget _grid(AppLocalizations l10n, CollectedFeatureTableData table) {
    final palette = FeaturesPalette.of(context);
    final descending = _bloc.shownView.descending;
    final features = table.applicationFeatureValues.features;
    final environments = table.applicationFeatureValues.environments
        .where((e) => _selectedEnvironmentList.contains(e.environmentName))
        .toList();
    final policies = {
      for (final e in table.availableEnvironments) e.id: e.policy,
    };

    return LayoutBuilder(
      builder: (context, constraints) => PinnedTable(
        pinnedWidth: constraints.maxWidth < FHWindow.expanded
            ? featureNameCellWidth
            : featureNameCellWideWidth,
        columnWidth: featureValueCellWidth,
        maxColumnWidth: featureValueCellMaxWidth,
        maxHeight: tableHeight,
        headerHeight: 48,
        minRowHeight: 66,
        borderColor: palette.border,
        rowsId: (
          table.applicationFeatureValues.applicationId,
          table.page,
          table.rowsPerPage,
          table.view,
        ),
        header: [
          _headerCell(
            l10n.featuresColumnHeader,
            colour: palette.header,
            trailing: IconButton(
              tooltip: descending
                  ? l10n.sortFeaturesAscending
                  : l10n.sortFeaturesDescending,
              visualDensity: VisualDensity.compact,
              icon: Icon(
                descending
                    ? Icons.arrow_upward
                    : Icons.arrow_downward,
                size: 16,
              ),
              onPressed: () => setState(() {
                _bloc.sortFeatures(descending: !descending);
              }),
            ),
          ),
          for (final environment in environments)
            _environmentHeader(
              environment.environmentName,
              policies[environment.environmentId],
              palette,
            ),
        ],
        rows: [
          for (final feature in features)
            [
              ColoredBox(
                color: palette.card,
                child: FeatureCellHolder(
                  key: ValueKey(feature.id ?? feature.key),
                  feature: feature,
                ),
              ),
              for (final environment in environments)
                ColoredBox(
                  color: palette.card,
                  child: ValueCellHolder(
                    key: ValueKey(
                      '${feature.id ?? feature.key}/${environment.environmentId}',
                    ),
                    feature: feature,
                    efv: environment,
                    fv: _values[environment.environmentId]![feature.key],
                    afv: table.applicationFeatureValues,
                    comfortable: _comfortable,
                  ),
                ),
            ],
        ],
      ),
    );
  }

  /// An environment's name in the colour of its policy, whose name follows it.
  Widget _environmentHeader(
    String name,
    EnvironmentPolicy? policy,
    FeaturesPalette palette,
  ) {
    final colours = policyColoursOf(context, policy);
    return DecoratedBox(
      position: DecorationPosition.foreground,
      decoration: BoxDecoration(
        border: Border(
          top: BorderSide(
            color: colours?.strong ?? palette.border,
            width: colours == null ? 1 : 4,
          ),
        ),
      ),
      child: _headerCell(
        name,
        colour: colours?.container ?? palette.header,
        textColour: colours?.onContainer,
        trailing: policy == null
            ? null
            : Flexible(
                child: Text(
                  policy.name,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: Theme.of(context).textTheme.bodySmall?.copyWith(
                    color: colours!.onContainer,
                  ),
                ),
              ),
      ),
    );
  }

  Widget _headerCell(
    String text, {
    required Color colour,
    Color? textColour,
    Widget? trailing,
  }) => Container(
    color: colour,
    padding: const EdgeInsets.symmetric(horizontal: 14.0),
    child: Row(
      children: [
        Flexible(
          child: Tooltip(
            message: text,
            excludeFromSemantics: true,
            child: Text(
              text,
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: TextStyle(color: textColour, fontWeight: FontWeight.bold),
            ),
          ),
        ),
        if (trailing != null) ...[const SizedBox(width: 8), trailing],
      ],
    ),
  );

  Widget _footer(AppLocalizations l10n, CollectedFeatureTableData table) {
    final palette = FeaturesPalette.of(context);
    final style = Theme.of(context).textTheme.bodySmall!.copyWith(
      color: palette.muted,
    );
    Widget legend(Widget mark, String text) => Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        mark,
        const SizedBox(width: 6),
        Text(text, style: style),
      ],
    );

    return Container(
      color: palette.header,
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: 24,
        runSpacing: 10,
        children: [
          Wrap(
            spacing: 14,
            runSpacing: 6,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Text(
                l10n.strategiesLegend,
                style: style.copyWith(fontWeight: FontWeight.bold),
              ),
              for (final (kind, name) in [
                (StrategyTooltipKind.custom, l10n.strategyKindCustom),
                (StrategyTooltipKind.application, l10n.strategyKindApplication),
                (StrategyTooltipKind.portfolio, l10n.strategyKindPortfolio),
                (StrategyTooltipKind.group, l10n.strategyKindGroup),
              ])
                legend(StrategyKindBar(kind), name),
            ],
          ),
          FeaturesTablePager(
            page: _askedPage ?? table.page,
            pageCount:
                (table.applicationFeatureValues.maxFeatures / table.rowsPerPage)
                    .ceil(),
            rowsPerPage: table.rowsPerPage,
            onPage: _showPage,
            onRowsPerPage: _bloc.showRowsPerPage,
          ),
        ],
      ),
    );
  }

  Widget _refreshButton(AppLocalizations l10n) => FHTestId(
    'features-refresh',
    child: StreamBuilder<bool>(
      stream: _bloc.refreshingStream,
      initialData: _bloc.refreshing,
      builder: (context, snapshot) {
        final refreshing = snapshot.data == true;
        return IconButton(
          tooltip: l10n.refresh,
          onPressed: refreshing ? null : _bloc.refresh,
          icon: refreshing
              ? const SizedBox(
                  width: 18,
                  height: 18,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              : const Icon(Icons.refresh, size: 18),
        );
      },
    ),
  );
}

FeatureValueType convertToFeatureValueType(String value) => FeatureValueType
    .values
    .firstWhere((t) => t.name == value, orElse: () => FeatureValueType.BOOLEAN);

/// Something the table is narrowed to, with a button that takes it away.
class ActiveFilter extends StatelessWidget {
  final String label;
  final VoidCallback onRemoved;

  const ActiveFilter({super.key, required this.label, required this.onRemoved});

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    return Material(
      color: palette.valueBack,
      shape: const StadiumBorder(),
      child: Padding(
        padding: const EdgeInsets.only(left: 12, right: 2),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          children: [
            Flexible(
              child: Text(
                label,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                style: Theme.of(context).textTheme.labelMedium?.copyWith(
                  color: palette.valueText,
                ),
              ),
            ),
            IconButton(
              tooltip: AppLocalizations.of(context)!.removeFilterNamed(label),
              icon: const Icon(Icons.close),
              iconSize: 16,
              color: palette.valueText,
              padding: EdgeInsets.zero,
              constraints: const BoxConstraints(minWidth: 30, minHeight: 30),
              style: IconButton.styleFrom(
                tapTargetSize: MaterialTapTargetSize.shrinkWrap,
              ),
              onPressed: onRemoved,
            ),
          ],
        ),
      ),
    );
  }
}

// with more than this, the feature filters can be searched
const _manyFilters = 6;

/// The portfolio's feature filters, to tick.
class _FeatureFilterOptions extends StatefulWidget {
  final List<SearchFeatureFilterItem> filters;
  final List<String> selectedIds;
  final ValueChanged<List<String>> onChanged;

  const _FeatureFilterOptions({
    required this.filters,
    required this.selectedIds,
    required this.onChanged,
  });

  @override
  State<_FeatureFilterOptions> createState() => _FeatureFilterOptionsState();
}

class _FeatureFilterOptionsState extends State<_FeatureFilterOptions> {
  final _scroll = ScrollController();
  String _find = '';

  @override
  void dispose() {
    _scroll.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final many = widget.filters.length > _manyFilters;
    final find = many ? _find.trim().toLowerCase() : '';
    final found = widget.filters
        .where((f) => f.name.toLowerCase().contains(find))
        .toList();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      mainAxisSize: MainAxisSize.min,
      children: [
        if (many)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 4),
            child: TextField(
              decoration: InputDecoration(
                isDense: true,
                hintText: l10n.findFeatureFilter,
              ),
              onChanged: (text) => setState(() => _find = text),
            ),
          ),
        if (found.isEmpty)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 8),
            child: Text(l10n.noFeatureFilterMatches),
          ),
        ConstrainedBox(
          constraints: const BoxConstraints(maxHeight: 240),
          child: Scrollbar(
            controller: _scroll,
            thumbVisibility: many,
            child: SingleChildScrollView(
              controller: _scroll,
              child: Column(
                children: [
                  for (final filter in found)
                    FilterOption(
                      key: ValueKey(filter.id),
                      label: filter.name,
                      selected: widget.selectedIds.contains(filter.id),
                      onChanged: (selected) => widget.onChanged([
                        ...widget.selectedIds.where((id) => id != filter.id),
                        if (selected) filter.id,
                      ]),
                    ),
                ],
              ),
            ),
          ),
        ),
      ],
    );
  }
}
