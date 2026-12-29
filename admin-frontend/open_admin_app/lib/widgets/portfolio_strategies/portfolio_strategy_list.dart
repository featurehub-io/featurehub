import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_remote_table.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/portfolio_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_never_matches_icon.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';

class PortfolioStrategyList extends StatefulWidget {
  const PortfolioStrategyList({super.key});

  @override
  PortfolioStrategyListState createState() => PortfolioStrategyListState();
}

class PortfolioStrategyListState extends State<PortfolioStrategyList> {
  late PortfolioStrategyDataTableSource source;
  late PortfolioStrategyBloc bloc;

  @override
  void initState() {
    super.initState();
    bloc = BlocProvider.of<PortfolioStrategyBloc>(context);
    source = PortfolioStrategyDataTableSource(bloc, context);
  }

  @override
  void dispose() {
    source.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final debouncer = Debouncer(milliseconds: 500);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        StreamBuilder<String?>(
            stream: bloc.currentPortfolioIdStream,
            builder: (context, snapshot) {
              if (snapshot.hasData && snapshot.data != null) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Padding(
                      padding: const EdgeInsets.symmetric(
                          vertical: 16.0, horizontal: 8.0),
                      child: StreamBuilder<ReleasedPortfolio?>(
                          stream:
                              bloc.mrClient.streamValley.currentPortfolioStream,
                          builder: (context, portfolioSnapshot) {
                            final canCreate = portfolioSnapshot.hasData &&
                                (portfolioSnapshot.data!
                                        .currentPortfolioStrategyEditDelete ||
                                    portfolioSnapshot.data!
                                        .currentPortfolioStrategyEditor ||
                                    portfolioSnapshot
                                        .data!.currentPortfolioOrSuperAdmin);
                            return Row(
                              children: [
                                if (canCreate)
                                  FilledButton.icon(
                                    icon: const Icon(Icons.add),
                                    label: Text(l10n.createNewStrategy),
                                    onPressed: () {
                                      ManagementRepositoryClientBloc.router
                                          .navigateTo(
                                              '/create-portfolio-strategy',
                                              params: {
                                            'pid': [bloc.portfolioId ?? '']
                                          });
                                    },
                                  ),
                              ],
                            );
                          }),
                    ),
                    const FHPageDivider(),
                    const SizedBox(height: 16.0),
                    Container(
                        constraints: const BoxConstraints(maxWidth: 300),
                        child: TextField(
                          decoration: InputDecoration(
                            hintText: l10n.searchStrategy,
                            icon: const Icon(Icons.search),
                          ),
                          onChanged: (val) {
                            debouncer.run(
                              () {
                                source.filterServerSide(val);
                              },
                            );
                          },
                        )),
                    const SizedBox(height: 16.0),
                    SelectionArea(
                      child: FHRemoteTable(
                        availableRowsPerPage: const [10, 20, 50, 100],
                        columns: [
                          DataColumn(
                              label: Text(l10n.columnStrategyName),
                              onSort: source.sort),
                          DataColumn(
                            label: Text(l10n.columnDateCreated),
                          ),
                          DataColumn(label: Text(l10n.columnDateUpdated)),
                          DataColumn(label: Text(l10n.columnCreatedBy)),
                          DataColumn(
                            label: Text(l10n.columnUsedIn),
                          ),
                          DataColumn(
                            label: Padding(
                              padding: const EdgeInsets.only(left: 12.0),
                              child: Text(l10n.columnActions),
                            ),
                          ),
                        ],
                        source: source,
                      ),
                    )
                  ],
                );
              }
              return StreamBuilder<ReleasedPortfolio?>(
                  stream: bloc.mrClient.streamValley.currentPortfolioStream,
                  builder: (context, snapshot) {
                    if (snapshot.hasData && snapshot.data!.isNull()) {
                      return FHSelectableText(l10n.noApplicationsAccessMessage,
                          style: Theme.of(context).textTheme.bodySmall);
                    }
                    return const SizedBox.shrink();
                  });
            }),
      ],
    );
  }
}

class PortfolioStrategyDataTableSource
    extends RemoteTableSource<ListPortfolioRolloutStrategyItem> {
  String lastSearchTerm = '';
  final PortfolioStrategyBloc bloc;
  final BuildContext context;
  late final StreamSubscription<String?> _changed;

  PortfolioStrategyDataTableSource(this.bloc, this.context) {
    _changed = bloc.mrClient.streamValley.currentPortfolioIdStream.listen((value) {
      reload();
    });
  }

  @override
  void dispose() {
    _changed.cancel();
    super.dispose();
  }

  void filterServerSide(String filterQuery) {
    lastSearchTerm = filterQuery.toLowerCase().trim();
    reload();
  }

  @override
  Future<RemoteTablePage<ListPortfolioRolloutStrategyItem>> fetchPage() async {
    final data = await bloc.getStrategiesData(
        lastSearchTerm.isNotEmpty ? lastSearchTerm : null,
        sortAscending
            ? SortOrder.ASC
            : SortOrder.DESC,
        page: firstRowIndex ~/ rowsPerPage,
        pageSize: rowsPerPage);
    List<ListPortfolioRolloutStrategyItem> rs = data.items;
    return RemoteTablePage(
      data.max,
      rs,
    );
  }

  @override
  DataRow buildRow(int index, ListPortfolioRolloutStrategyItem strategy) {
    final l10n = AppLocalizations.of(context)!;
    final usage = strategy.usage ?? [];
    final appCount = usage.map((e) => e.appId).toSet().length;
    final envCount = usage.length;
    final featureCount = usage.map((e) => e.featuresCount).sum;

    return DataRow.byIndex(
        index: index,
        cells: [
          DataCell(Row(children: [
            Flexible(child: Text(strategy.strategy.name)),
            StrategyNeverMatchesIcon(attributes: strategy.strategy.attributes),
          ])),
          DataCell(Text(
            DateFormat('yyyy-MM-dd HH:mm:ss').format(strategy.whenCreated),
          )),
          DataCell(Text(
            DateFormat('yyyy-MM-dd HH:mm:ss').format(strategy.whenUpdated),
          )),
          DataCell(
            Text(strategy.updatedBy.email),
          ),
          DataCell(Text(l10n.portfolioStrategyUsage(appCount, envCount, featureCount))),
          DataCell(Row(children: <Widget>[
            StreamBuilder<ReleasedPortfolio?>(
                stream: bloc.mrClient.streamValley.currentPortfolioStream,
                builder: (context, portfolioSnapshot) {
                  final rel = portfolioSnapshot.data;
                  final canEdit = rel != null &&
                      (rel.currentPortfolioStrategyEditDelete ||
                          rel.currentPortfolioStrategyEditor ||
                          rel.currentPortfolioOrSuperAdmin);
                  // editing does not include deleting: only PORTFOLIO_STRATEGY_EDIT_AND_DELETE (or an admin) may delete
                  final canDelete = rel != null &&
                      (rel.currentPortfolioStrategyEditDelete ||
                          rel.currentPortfolioOrSuperAdmin);
                  if (!canEdit) return const SizedBox.shrink();
                  return Row(children: [
                    FHIconButton(
                        tooltip: AppLocalizations.of(context)!.editNamed(strategy.strategy.name),
                        icon: const Icon(Icons.edit),
                        onPressed: () => {
                              ManagementRepositoryClientBloc.router.navigateTo(
                                  '/edit-portfolio-strategy',
                                  params: {
                                    'id': [strategy.strategy.id],
                                    'pid': [bloc.portfolioId ?? '']
                                  })
                            }),
                    if (canDelete)
                    FHBusyIconButton(
                        tooltip: AppLocalizations.of(context)!.deleteNamed(strategy.strategy.name),
                      icon: const Icon(Icons.delete),
                      onPressed: () async {
                        final impact =
                            await RolloutImpactChecker(bloc.mrClient.apiClient)
                                .deletingPortfolioStrategy(bloc.portfolioId!, strategy.strategy.id);
                        // they have gone to another page meanwhile
                        if (!context.mounted) return;
                        bloc.mrClient.addOverlay((BuildContext context) {
                          return FHDeleteThingWarningWidget(
                            thing:
                                l10n.portfolioStrategyThingLabel(strategy.strategy.name),
                            content: l10n.portfolioStrategyDeleteContent,
                            bloc: bloc.mrClient,
                            warning: impact.needsWarning
                                ? RolloutImpactNotice(impact, of: RolloutImpactOf.portfolioStrategy)
                                : null,
                            deleteSelected: () async {
                              try {
                                await bloc.deleteStrategy(strategy.strategy.id);
                                reload();
                                bloc.mrClient.addSnackbar(Text(
                                    l10n.portfolioStrategyDeleted(
                                        strategy.strategy.name)));
                                return true;
                              } catch (e, s) {
                                await bloc.mrClient.dialogError(e, s);
                                return false;
                              }
                            },
                          );
                        });
                      },
                    ),
                  ]);
                }),
          ])),
        ],
        onSelectChanged: (newValue) {
          final rel = bloc.mrClient.streamValley.currentPortfolio;
          final canEdit = rel.currentPortfolioStrategyEditDelete ||
              rel.currentPortfolioStrategyEditor ||
              rel.currentPortfolioOrSuperAdmin;
          if (canEdit) {
            ManagementRepositoryClientBloc.router
                .navigateTo('/edit-portfolio-strategy', params: {
              'id': [strategy.strategy.id],
              'pid': [bloc.portfolioId ?? '']
            });
          }
        });
  }
}
