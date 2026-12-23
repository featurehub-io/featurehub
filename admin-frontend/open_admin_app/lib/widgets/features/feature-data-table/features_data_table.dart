import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/material.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/custom_column_sizer.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/features_data_source.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/handle_validation_messages.dart';
import 'package:open_admin_app/widgets/features/feature_dashboard_constants.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';
import 'package:syncfusion_flutter_core/theme.dart';
import 'package:syncfusion_flutter_datagrid/datagrid.dart';

import 'package:open_admin_app/widgets/common/fh_multiselect.dart';

class FeaturesDataTable extends StatefulWidget {
  const FeaturesDataTable({super.key, this.title, required this.bloc});
  final String? title;
  final PerApplicationFeaturesBloc bloc;

  @override
  FeaturesDataTableState createState() => FeaturesDataTableState();
}

class FeaturesDataTableState extends State<FeaturesDataTable> {
  late FeaturesDataSource _featuresDataSource;
  List<FeatureStatusFeatures> featuresList = [];

  int _maxFeatures = 0;
  int _pageIndex = 0;
  List<FeatureValueType> _selectedFeatureTypes = [];
  List<String> _selectedEnvironmentList = [];
  List<String> _selectedFeatureFilterIds = [];
  final CustomColumnSizer _customColumnSizer = CustomColumnSizer();
  final TextEditingController _searchTermController = TextEditingController(text: '');
  late FeatureFilterBloc _filterBloc;
  bool _refreshing = false;

  @override
  void initState() {
    super.initState();
    final bloc = BlocProvider.of<PerApplicationFeaturesBloc>(context);
    _filterBloc = BlocProvider.of<FeatureFilterBloc>(context);

    bloc.appFeatureValuesStream.listen((features) {
      if (mounted && features != null) {
        setState(() {
          _selectedEnvironmentList = bloc.selectedEnvironmentNamesByUser;
          var featuresList =
              FeatureStatusFeatures(features.applicationFeatureValues);
          _selectedFeatureTypes = bloc.selectedFeatureTypesByUser;
          _selectedFeatureFilterIds = bloc.selectedFeatureFilterIdsByUser;
          _featuresDataSource = FeaturesDataSource(featuresList, bloc,
              _searchTermController.text, _selectedFeatureTypes, bloc.currentRowsPerPage);
          _maxFeatures = features.applicationFeatureValues.maxFeatures;
          _pageIndex = bloc.currentPageIndex - 1;
        });
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final debouncer = Debouncer(milliseconds: 500);
    List<GridColumn> gridColumnsList = [];

    return StreamBuilder<CollectedFeatureTableData?>(
        stream: widget.bloc.appFeatureValuesStream,
        builder: (context, snapshot) {
          if (snapshot.hasData &&
              snapshot.data!.availableEnvironments.isEmpty) {
            return const Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                NoEnvironmentMessage(),
              ],
            );
          } else if (snapshot.hasData) {
            gridColumnsList = snapshot
                .data!.applicationFeatureValues.environments
                .map(
                  (entry) => GridColumn(
                    columnName: "env",
                    label: Container(
                        padding: const EdgeInsets.all(8.0),
                        alignment: Alignment.center,
                        child: Text(entry.environmentName,
                            style:
                                const TextStyle(fontWeight: FontWeight.bold))),
                    visible: _selectedEnvironmentList
                        .contains(entry.environmentName),
                  ),
                )
                .toList();

            var featuresList =
                FeatureStatusFeatures(snapshot.data!.applicationFeatureValues);
            _featuresDataSource = FeaturesDataSource(
                featuresList,
                widget.bloc,
                _searchTermController.text,
                _selectedFeatureTypes,
                widget.bloc.currentRowsPerPage);
            _maxFeatures = snapshot.data!.applicationFeatureValues.maxFeatures;

            return Card(
              elevation: 1,
              color: Theme.of(context).colorScheme.surface,
              child: Padding(
                padding: const EdgeInsets.all(8.0),
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.start,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Wrap(
                      spacing: 16.0,
                      runSpacing: 16.0,
                      children: [
                        Container(
                          constraints: const BoxConstraints(
                              maxWidth: 400, maxHeight: 45),
                          child: FHMultiSelect(
                              hint: Text(AppLocalizations.of(context)!.selectEnvironmentsToDisplay,
                                  style:
                                      Theme.of(context).textTheme.bodyMedium),
                              onChanged: (List<String> selectedValues) {
                                setState(() {
                                  _selectedEnvironmentList = selectedValues;
                                });
                                widget.bloc
                                    .updateShownEnvironments(selectedValues);
                              },
                              icon: const Icon(
                                Icons.visibility_sharp,
                                size: 18,
                              ),
                              availableValues: snapshot
                                  .data!.availableEnvironments
                                  .map((e) => e.name)
                                  .toList(),
                              selectedValues: _selectedEnvironmentList
                              // whenEmpty: 'Select Something',
                              ),
                        ),
                        Container(
                          constraints: const BoxConstraints(
                            maxWidth: 300,
                            maxHeight: 45,
                            minWidth: 30,
                          ),
                          child: FHMultiSelect(
                            icon: const Icon(
                              Icons.filter_alt,
                              size: 18,
                            ),
                            hint: Text(AppLocalizations.of(context)!.filterByFeatureType,
                                style: Theme.of(context).textTheme.bodyMedium),
                            onChanged: (List<String> selection) {
                              setState(() {
                                _selectedFeatureTypes = selection
                                    .map((e) => convertToFeatureValueType(e))
                                    .toList();
                              });
                              widget.bloc.getApplicationFeatureValuesData(
                                  widget.bloc.applicationId!,
                                  _searchTermController.text,
                                  _selectedFeatureTypes,
                                  widget.bloc.currentRowsPerPage,
                                  _pageIndex,
                                  featureFilterIds: _selectedFeatureFilterIds);
                            },
                            availableValues: FeatureValueType.values
                                .map((e) => e.name!)
                                .toList(),
                            selectedValues: _selectedFeatureTypes
                                .map((e) => e.name!)
                                .toList(),
                            // whenEmpty: 'Select Something',
                          ),
                        ),
                        StreamBuilder<SearchFeatureFilterResult?>(
                          stream: _filterBloc.filterResultStream,
                          builder: (context, filterSnapshot) {
                            if (!filterSnapshot.hasData) {
                              return const SizedBox.shrink();
                            }
                            final filters = filterSnapshot.data!.filters;
                            return Container(
                              constraints: const BoxConstraints(
                                maxWidth: 300,
                                maxHeight: 45,
                                minWidth: 30,
                              ),
                              child: FHMultiSelect<SearchFeatureFilterItem>(
                                icon: const Icon(
                                  Icons.filter_list,
                                  size: 18,
                                ),
                                selectedDisplay: Text("${l10n.filterByFeatureFilters} - ${filters.where((f) => _selectedFeatureFilterIds.contains(f.id)).map((f) => f.name).join(", ")}"),
                                hint: Text(
                                  l10n.filterByFeatureFilters,
                                  style: Theme.of(context).textTheme.bodyMedium,
                                ),
                                availableValues: filters,
                                selectedValues: filters
                                    .where((f) => _selectedFeatureFilterIds.contains(f.id))
                                    .toList(),
                                itemLabel: (f) => f.name,
                                onChanged: (selection) {
                                  setState(() {
                                    _selectedFeatureFilterIds = selection.map((f) => f.id).toList();
                                  });
                                  widget.bloc.getApplicationFeatureValuesData(
                                      widget.bloc.applicationId!,
                                      _searchTermController.text,
                                      _selectedFeatureTypes,
                                      widget.bloc.currentRowsPerPage,
                                      _pageIndex,
                                      featureFilterIds: _selectedFeatureFilterIds);
                                },
                              ),
                            );
                          },
                        ),
                        Row(
                          mainAxisSize: MainAxisSize.min,
                          children: [
                            Container(
                              constraints: const BoxConstraints(
                                  maxWidth: 300, minWidth: 150),
                              child: TextField(
                                minLines: 1,
                                maxLines: 1,
                                controller: _searchTermController,
                                decoration: InputDecoration(
                                  isDense: true,
                                  hintText: AppLocalizations.of(context)!.searchFeatures,
                                  hintStyle: Theme.of(context).textTheme.bodyMedium,
                                    suffixIcon: _searchTermController.text.isEmpty
                                        ? const Icon(Icons.search, size: 18) // show search if empty
                                        : IconButton(
                                            tooltip: AppLocalizations.of(context)!.clearSearch,
                                      icon: Icon(Icons.clear),
                                      onPressed: () {
                                        _searchTermController.clear();
                                        _bounceSearchTerm();
                                      },
                                    ),
                                  border: const OutlineInputBorder(),
                                ),
                                onChanged: (val) {
                                  debouncer.run(() {
                                    _bounceSearchTerm();
                                  });
                                },
                              ),
                            ),
                            const SizedBox(width: 8.0),
                            InkWell(
                              onTap: () => _setIncludeArchived(
                                  !widget.bloc.includeArchived),
                              borderRadius: BorderRadius.circular(4.0),
                              child: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Checkbox(
                                    value: widget.bloc.includeArchived,
                                    visualDensity: VisualDensity.compact,
                                    materialTapTargetSize:
                                        MaterialTapTargetSize.shrinkWrap,
                                    onChanged: (selected) =>
                                        _setIncludeArchived(selected ?? false),
                                  ),
                                  const SizedBox(width: 4.0),
                                  Text(l10n.showArchivedFeatures,
                                      style:
                                          Theme.of(context).textTheme.bodyMedium),
                                  const SizedBox(width: 8.0),
                                ],
                              ),
                            ),
                            FHTestId('features-refresh',
                                child: IconButton(
                                  tooltip: l10n.refreshFeatures,
                                  onPressed: _refreshing ? null : _refresh,
                                  icon: _refreshing
                                      ? const SizedBox(
                                          width: 18,
                                          height: 18,
                                          child: CircularProgressIndicator(
                                              strokeWidth: 2))
                                      : const Icon(Icons.refresh, size: 18),
                                )),
                          ],
                        ),
                      ],
                    ),
                    const SizedBox(height: 24.0),
                    if (featuresList.applicationFeatureValues.features.isEmpty)
                      Text(AppLocalizations.of(context)!.noFeaturesToDisplay),
                    if (featuresList
                        .applicationFeatureValues.features.isNotEmpty)
                      SizedBox(
                        height: tableHeight,
                        child: SfDataGridTheme(
                          data: SfDataGridThemeData(
                            selectionColor: Colors.blue.withValues(alpha: 0.3),
                            headerColor:
                                Theme.of(context).colorScheme.primaryContainer,
                          ),
                          child: SfDataGrid(
                            source: _featuresDataSource,
                            gridLinesVisibility: GridLinesVisibility.both,
                            headerGridLinesVisibility: GridLinesVisibility.both,
                            isScrollbarAlwaysShown: true,
                            rowsPerPage: widget.bloc.currentRowsPerPage,
                            defaultColumnWidth: featureValueCellWidth,
                            columnSizer: _customColumnSizer,
                            frozenColumnsCount: 1,
                            horizontalScrollPhysics:
                                const ClampingScrollPhysics(),
                            verticalScrollPhysics:
                                const ClampingScrollPhysics(),
                            onQueryRowHeight: (details) {
                              return details
                                  .getIntrinsicRowHeight(details.rowIndex);
                            },
                            columns: <GridColumn>[
                              GridColumn(
                                // minimumWidth: featureNameCellWidth,
                                // maximumWidth: featureNameCellWidth,
                                columnName: 'features name',
                                label: Container(
                                    padding: const EdgeInsets.all(16.0),
                                    alignment: Alignment.center,
                                    child: Text(AppLocalizations.of(context)!.featuresColumnHeader,
                                        style: const TextStyle(
                                            fontWeight: FontWeight.bold))),
                              ),
                              ...gridColumnsList,
                            ],
                          ),
                        ),
                      ),
                    if (_maxFeatures > 0) // only display paginator if needed
                      SfDataPager(
                        delegate: _featuresDataSource,
                        pageCount:
                            (_maxFeatures / widget.bloc.currentRowsPerPage)
                                .ceil()
                                .ceilToDouble(),
                        initialPageIndex: widget.bloc.currentPageIndex,
                        direction: Axis.horizontal,
                        onRowsPerPageChanged: (rpp) {
                          widget.bloc.currentRowsPerPage = rpp!;
                          widget.bloc.getApplicationFeatureValuesData(
                              widget.bloc.applicationId!,
                              _searchTermController.text,
                              _selectedFeatureTypes,
                              widget.bloc.currentRowsPerPage,
                              _pageIndex);
                        },
                        availableRowsPerPage: const [5, 10, 15, 20],
                      )
                  ],
                ),
              ),
            );
          } else {
            return const Center(
              child: CircularProgressIndicator(
                strokeWidth: 3,
              ),
            );
          }
        });
  }

  void _setIncludeArchived(bool selected) {
    setState(() {
      widget.bloc.includeArchived = selected;
    });
    widget.bloc.getApplicationFeatureValuesData(
        widget.bloc.applicationId!,
        _searchTermController.text,
        _selectedFeatureTypes,
        widget.bloc.currentRowsPerPage,
        _pageIndex,
        featureFilterIds: _selectedFeatureFilterIds);
  }

  Future<void> _refresh() async {
    setState(() => _refreshing = true);
    try {
      await widget.bloc.refresh();
    } finally {
      if (mounted) {
        setState(() => _refreshing = false);
      }
    }
  }

  void _bounceSearchTerm() {
    setState(() {
      widget.bloc.getApplicationFeatureValuesData(
          widget.bloc.applicationId!,
          _searchTermController.text,
          _selectedFeatureTypes,
          widget.bloc.currentRowsPerPage,
          _pageIndex,
          featureFilterIds: _selectedFeatureFilterIds);
    });
  }

  @override
  void dispose() {
    _searchTermController.dispose();
    super.dispose();
  }
}

FeatureValueType convertToFeatureValueType(String value) {
  switch (value) {
    case "BOOLEAN":
      return FeatureValueType.BOOLEAN;
    case "STRING":
      return FeatureValueType.STRING;
    case "NUMBER":
      return FeatureValueType.NUMBER;
    case "JSON":
      return FeatureValueType.JSON;
  }
  return FeatureValueType.BOOLEAN;
}
