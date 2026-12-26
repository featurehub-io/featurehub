import 'dart:async';
import 'dart:math';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_multiselect.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/cell-view/value_cell.dart';
import 'package:open_admin_app/widgets/features/edit-feature/feature_cell_holder.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/features_table_pager.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/handle_validation_messages.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/pinned_table.dart';
import 'package:open_admin_app/widgets/features/feature_dashboard_constants.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';

const _densityKey = 'features_comfortable';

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
    prefs.getBool(_densityKey).then((comfortable) {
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
      // all the chips: showing archived features has its own checkbox
      _bloc.showView(
        FeaturesTableView(
          includeArchived: shown.includeArchived,
          descending: shown.descending,
        ),
      );
    });
  }

  void _setComfortable(bool comfortable) {
    setState(() => _comfortable = comfortable);
    prefs.saveBool(_densityKey, comfortable);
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
        borderRadius: BorderRadius.circular(12),
      ),
      clipBehavior: Clip.antiAlias,
      child: child,
    );
  }

  Widget _filters(AppLocalizations l10n, CollectedFeatureTableData table) {
    final hintStyle = Theme.of(context).textTheme.bodyMedium;
    final shown = _bloc.shownView;
    return StreamBuilder<SearchFeatureFilterResult?>(
      stream: _filterBloc.filterResultStream,
      builder: (context, filterSnapshot) {
        final filters = filterSnapshot.data?.filters;
        return Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Wrap(
              spacing: 12.0,
              runSpacing: 12.0,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                _searchField(l10n),
                _picker(
                  300,
                  FHMultiSelect(
                    hint: Text(
                      l10n.selectEnvironmentsToDisplay,
                      overflow: TextOverflow.ellipsis,
                      style: hintStyle,
                    ),
                    onChanged: (List<String> selectedValues) {
                      setState(() {
                        _selectedEnvironmentList = selectedValues;
                      });
                      _bloc.updateShownEnvironments(selectedValues);
                    },
                    icon: const Icon(Icons.visibility_outlined, size: 18),
                    availableValues: table.availableEnvironments
                        .map((e) => e.name)
                        .toList(),
                    selectedValues: _selectedEnvironmentList,
                  ),
                ),
                _picker(
                  250,
                  FHMultiSelect(
                    icon: const Icon(Icons.filter_alt_outlined, size: 18),
                    hint: Text(
                      l10n.filterByFeatureType,
                      overflow: TextOverflow.ellipsis,
                      style: hintStyle,
                    ),
                    onChanged: (List<String> selection) => setState(() {
                      _bloc.filterByFeatureTypes(
                        selection.map(convertToFeatureValueType).toList(),
                      );
                    }),
                    availableValues: FeatureValueType.values
                        .map((e) => e.name!)
                        .toList(),
                    selectedValues: shown.types.map((e) => e.name!).toList(),
                  ),
                ),
                if (filters != null)
                  _picker(
                    250,
                    FHMultiSelect<SearchFeatureFilterItem>(
                      icon: const Icon(Icons.filter_list, size: 18),
                      selectedDisplay: Text(
                        '${l10n.filterByFeatureFilters} (${shown.featureFilterIds.length})',
                        overflow: TextOverflow.ellipsis,
                        style: hintStyle,
                      ),
                      hint: Text(
                        l10n.filterByFeatureFilters,
                        overflow: TextOverflow.ellipsis,
                        style: hintStyle,
                      ),
                      whenEmpty: (close) => _noFeatureFilters(l10n, close),
                      availableValues: filters,
                      selectedValues: filters
                          .where((f) => shown.featureFilterIds.contains(f.id))
                          .toList(),
                      itemLabel: (f) => f.name,
                      onChanged: (selection) => setState(() {
                        _bloc.filterByFeatureFilters(
                          selection.map((f) => f.id).toList(),
                        );
                      }),
                    ),
                  ),
                Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    InkWell(
                      onTap: () => _setIncludeArchived(!shown.includeArchived),
                      borderRadius: BorderRadius.circular(4.0),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Checkbox(
                            value: shown.includeArchived,
                            visualDensity: VisualDensity.compact,
                            materialTapTargetSize:
                                MaterialTapTargetSize.shrinkWrap,
                            onChanged: (selected) =>
                                _setIncludeArchived(selected ?? false),
                          ),
                          const SizedBox(width: 4.0),
                          Text(l10n.showArchivedFeatures, style: hintStyle),
                          const SizedBox(width: 8.0),
                        ],
                      ),
                    ),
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
  }

  /// in place of an empty list, which looks broken
  Widget _noFeatureFilters(AppLocalizations l10n, VoidCallback close) {
    final portfolio = _bloc.mrClient.streamValley.currentPortfolio;
    final canCreate =
        portfolio.currentPortfolioOrSuperAdmin ||
        portfolio.currentPortfolioFeatureCreator;
    return Padding(
      padding: const EdgeInsets.all(12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: [
          Text(l10n.noFeatureFiltersYet),
          if (canCreate)
            TextButton(
              style: TextButton.styleFrom(
                padding: const EdgeInsets.symmetric(vertical: 8),
              ),
              onPressed: () {
                close();
                ManagementRepositoryClientBloc.router.navigateTo(
                  '/feature-filters',
                );
              },
              child: Text(l10n.setUpFeatureFilters),
            )
          else ...[
            const SizedBox(height: 4),
            Text(l10n.askForFeatureFilters),
          ],
        ],
      ),
    );
  }

  Widget _picker(double maxWidth, Widget child) => Container(
    constraints: BoxConstraints(maxWidth: maxWidth, maxHeight: 45),
    child: child,
  );

  Widget _searchField(AppLocalizations l10n) => Container(
    constraints: const BoxConstraints(maxWidth: 300, minWidth: 150),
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
        border: const OutlineInputBorder(),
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
            style: TextStyle(fontSize: 13, color: palette.muted),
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
              textStyle: const TextStyle(fontSize: 13),
              side: BorderSide(color: palette.border),
              foregroundColor: palette.muted,
              selectedForegroundColor: palette.valueText,
              selectedBackgroundColor: palette.valueBack,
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
    final production = table.availableEnvironments
        // ignore: deprecated_member_use
        .where((e) => e.production == true)
        .map((e) => e.id)
        .toSet();

    return LayoutBuilder(
      builder: (context, constraints) => PinnedTable(
        pinnedWidth: constraints.maxWidth < 800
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
            production.contains(environment.environmentId)
                ? _headerCell(
                    environment.environmentName,
                    colour: palette.productionHeader,
                    textColour: palette.productionText,
                    trailing: ProductionBadge(l10n.productionBadge),
                  )
                : _headerCell(
                    environment.environmentName,
                    colour: palette.header,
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
                  color: production.contains(environment.environmentId)
                      ? palette.production
                      : palette.card,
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
    final style = TextStyle(fontSize: 12, color: palette.muted);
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
              legend(const DefaultValueBadge(), l10n.defaultValue),
              Text(
                l10n.strategiesLegend,
                style: style.copyWith(fontWeight: FontWeight.w600),
              ),
              for (final (kind, name) in [
                (StrategyTooltipKind.custom, l10n.strategyKindCustom),
                (StrategyTooltipKind.application, l10n.strategyKindApplication),
                (StrategyTooltipKind.portfolio, l10n.strategyKindPortfolio),
                (StrategyTooltipKind.group, l10n.strategyKindGroup),
              ])
                legend(StrategyBadge(kind), name),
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
                style: TextStyle(fontSize: 13, color: palette.valueText),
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
