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
import 'package:open_admin_app/widgets/application-strategies/application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/common/application_drop_down.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_remote_table.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_never_matches_icon.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';

class ApplicationStrategyList extends StatefulWidget {
  const ApplicationStrategyList({super.key});

  @override
  ApplicationStrategyListState createState() => ApplicationStrategyListState();
}

class ApplicationStrategyListState extends State<ApplicationStrategyList> {
  late ApplicationStrategyDataTableSource source;
  late ApplicationStrategyBloc bloc;

  @override
  void initState() {
    super.initState();
    bloc = BlocProvider.of<ApplicationStrategyBloc>(context);
    source = ApplicationStrategyDataTableSource(bloc, context);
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
        StreamBuilder<List<Application>?>(
            stream: bloc.currentApplicationsStream,
            builder: (context, snapshot) {
              if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisAlignment: MainAxisAlignment.center,
                  children: [
                    Padding(
                      padding: const EdgeInsets.symmetric(
                          vertical: 16.0, horizontal: 8.0),
                      child: Wrap(
                              crossAxisAlignment: WrapCrossAlignment.center,
                        spacing: 16.0,
                        runSpacing: 16.0,
                        children: [
                          Row(
                            children: [
                              ApplicationDropDown(
                                  applications: snapshot.data!, bloc: bloc),
                              const SizedBox(
                                width: 16.0,
                              ),
                              if (bloc.mrClient
                                  .userHasAppStrategyCreationRoleInCurrentApplication)
                                StreamBuilder<String?>(
                                    stream: bloc.currentApplicationStream,
                                    builder: (context, snapshot) {
                                      if (snapshot.hasData &&
                                          snapshot.data != null) {
                                        return FilledButton.icon(
                                          icon: const Icon(Icons.add),
                                          label: Text(l10n.createNewStrategy),
                                          onPressed: () {
                                            ManagementRepositoryClientBloc
                                                .router
                                                .navigateTo(
                                                    '/create-application-strategy',
                                                    params: {
                                                  'appid': [bloc.appId ?? ""]
                                                });
                                          },
                                        );
                                      } else {
                                        return const SizedBox.shrink();
                                      }
                                    })
                            ],
                          ),
                        ],
                      ),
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
              if (snapshot.hasData && snapshot.data!.isEmpty) {
                return StreamBuilder<ReleasedPortfolio?>(
                    stream: bloc.mrClient.streamValley.currentPortfolioStream,
                    builder: (context, snapshot) {
                      if (snapshot.hasData &&
                          snapshot.data!.currentPortfolioOrSuperAdmin) {
                        return Row(
                          children: <Widget>[
                            FHSelectableText(l10n.cannotCreateStrategyNoApps,
                                style: Theme.of(context).textTheme.bodySmall),
                          ],
                        );
                      } else {
                        return FHSelectableText(l10n.noApplicationsAccessMessage,
                            style: Theme.of(context).textTheme.bodySmall);
                      }
                    });
              }
              return const SizedBox.shrink();
            }),
      ],
    );
  }
}

class ApplicationStrategyDataTableSource
    extends RemoteTableSource<ListApplicationRolloutStrategyItem> {
  String lastSearchTerm = '';
  final ApplicationStrategyBloc bloc;
  final BuildContext context;
  late final StreamSubscription<String?> _changed;

  ApplicationStrategyDataTableSource(this.bloc, this.context) {
    _changed = bloc.mrClient.streamValley.currentAppIdStream.listen((value) {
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
  Future<RemoteTablePage<ListApplicationRolloutStrategyItem>>
      fetchPage() async {
    final data = await bloc.getStrategiesData(
        lastSearchTerm.isNotEmpty ? lastSearchTerm : null,
        sortAscending
            ? SortOrder.ASC
            : SortOrder.DESC,
        page: firstRowIndex ~/ rowsPerPage,
        pageSize: rowsPerPage);
    List<ListApplicationRolloutStrategyItem> rs = data.items;
    return RemoteTablePage(
      data.max,
      rs,
    );
  }

  @override
  DataRow buildRow(int index, ListApplicationRolloutStrategyItem strategy) {
    final l10n = AppLocalizations.of(context)!;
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
          DataCell(Text(l10n.strategyUsage(strategy.usage!.length,
              strategy.usage!.map((e) => e.featuresCount).sum))),
          DataCell(Row(children: <Widget>[
            if (bloc.mrClient.userHasAppStrategyEditRoleInCurrentApplication)
              FHIconButton(
                  tooltip: AppLocalizations.of(context)!.editNamed(strategy.strategy.name),
                  icon: const Icon(Icons.edit),
                  onPressed: () => {
                        ManagementRepositoryClientBloc.router
                            .navigateTo('/edit-application-strategy', params: {
                          'id': [strategy.strategy.id],
                          'appid': [bloc.appId ?? ""]
                        })
                      }),
            // const SizedBox(
            //   width: 8.0,
            // ),
            // editing does not include deleting: only APP_STRATEGY_EDIT_AND_DELETE may delete
            if (bloc.mrClient.userHasAppStrategyDeleteRoleInCurrentApplication)
              FHIconButton(
                  tooltip: AppLocalizations.of(context)!.deleteNamed(strategy.strategy.name),
                icon: const Icon(Icons.delete),
                onPressed: () async {
                  final impact =
                      await RolloutImpactChecker(bloc.mrClient.apiClient)
                          .deletingApplicationStrategy(bloc.appId!, strategy.strategy.id);
                  // they have gone to another page meanwhile
                  if (!context.mounted) return;
                  bloc.mrClient.addOverlay((BuildContext context) {
                    return FHDeleteThingWarningWidget(
                      thing: l10n.applicationStrategyThingLabel(strategy.strategy.name),
                      content: l10n.appStrategyDeleteContent,
                      bloc: bloc.mrClient,
                      warning: impact.needsWarning
                          ? RolloutImpactNotice(impact, of: RolloutImpactOf.applicationStrategy)
                          : null,
                      deleteSelected: () async {
                        try {
                          await bloc.deleteStrategy(strategy.strategy.id);
                          reload();
                          bloc.mrClient.addSnackbar(Text(
                              l10n.appStrategyDeleted(strategy.strategy.name)));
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
          ])),
        ],
        onSelectChanged: (newValue) {
          if (bloc.mrClient.userHasAppStrategyEditRoleInCurrentApplication) {
            ManagementRepositoryClientBloc.router
                .navigateTo('/edit-application-strategy', params: {
              'id': [strategy.strategy.id],
              'appid': [bloc.appId ?? ""]
            });
          }
        });
  }
}
