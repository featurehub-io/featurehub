import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/admin_sdk_service_account/admin_sa_reset_key_dialog_widget.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_remote_table.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';

class AdminServiceAccountsListWidget extends StatefulWidget {
  const AdminServiceAccountsListWidget({super.key});

  @override
  AdminServiceAccountsListWidgetState createState() =>
      AdminServiceAccountsListWidgetState();
}

class AdminServiceAccountsListWidgetState
    extends State<AdminServiceAccountsListWidget> {
  late AdminServiceAccountDataTableSource source;
  late ListUsersBloc bloc;

  @override
  void initState() {
    super.initState();
    bloc = BlocProvider.of<ListUsersBloc>(context);
    source = AdminServiceAccountDataTableSource(bloc, context);
  }

  @override
  void dispose() {
    source.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final debouncer = Debouncer(milliseconds: 500);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Container(
            constraints: const BoxConstraints(maxWidth: 300),
            child: TextField(
              decoration: InputDecoration(
                hintText: AppLocalizations.of(context)!.searchServiceAccounts,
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
            alwaysShowScrollbar: true,
            columns: [
              DataColumn(
                  label: Text(AppLocalizations.of(context)!.colName),
                  onSort: source.sort),
              DataColumn(
                label: Text(AppLocalizations.of(context)!.colGroups),
              ),
              DataColumn(
                label: Padding(
                  padding: const EdgeInsets.only(left: 12.0),
                  child: Text(AppLocalizations.of(context)!.colActions),
                ),
              ),
            ],
            source: source,
          ),
        ),
      ],
    );
  }
}

class AdminServiceAccountDataTableSource
    extends RemoteTableSource<SearchPerson> {
  String lastSearchTerm = '';
  final ListUsersBloc bloc;
  final BuildContext context;

  AdminServiceAccountDataTableSource(this.bloc, this.context);

  void filterServerSide(String filterQuery) {
    lastSearchTerm = filterQuery.toLowerCase().trim();
    reload();
  }

  @override
  Future<RemoteTablePage<SearchPerson>> fetchPage() async {
    final data = await bloc.findPeople(
      rowsPerPage,
      firstRowIndex,
      lastSearchTerm.isNotEmpty ? lastSearchTerm : null,
      sortAscending
          ? SortOrder.ASC
          : SortOrder.DESC,
      PersonType.serviceAccount,
    );
    final userList = bloc.transformAdminApiKeys(data);
    return RemoteTablePage(
      data.max,
      userList.toList(),
    );
  }

  @override
  DataRow buildRow(int index, SearchPerson serviceAccount) {
    return DataRow.byIndex(
        index: index,
        cells: [
          DataCell(Text(
            serviceAccount.name,
          )),
          DataCell(Text('${serviceAccount.groupCount}')),
          DataCell(Row(children: <Widget>[
            FHIconButton(
                tooltip: AppLocalizations.of(context)!.detailsOfNamed(serviceAccount.name),
              icon: const Icon(Icons.info),
              onPressed: () => bloc.mrClient.addOverlay((BuildContext context) {
                return ServiceAccountInfoDialog(bloc, serviceAccount);
              }),
            ),
            FHIconButton(
                tooltip: AppLocalizations.of(context)!.editNamed(serviceAccount.name),
                icon: const Icon(Icons.edit),
                onPressed: () => {
                      ManagementRepositoryClientBloc.router
                          .navigateTo('/edit-admin-service-account', params: {
                        'id': [serviceAccount.id]
                      })
                    }),
            // const SizedBox(
            //   width: 8.0,
            // ),
            FHIconButton(
              icon: const Icon(
                Icons.refresh,
              ),
              tooltip: AppLocalizations.of(context)!.resetAdminSdkToken,
              onPressed: () => bloc.mrClient.addOverlay((BuildContext context) {
                return AdminSAKeyResetDialogWidget(
                  person: serviceAccount,
                  bloc: bloc,
                );
              }),
            ),
            FHIconButton(
                tooltip: AppLocalizations.of(context)!.deleteNamed(serviceAccount.name),
              icon: const Icon(Icons.delete),
              onPressed: () =>
                  bloc.mrClient.addOverlay((BuildContext overlayContext) {
                final l10n = AppLocalizations.of(overlayContext)!;
                return FHDeleteThingWarningWidget(
                  thing: "service account '${serviceAccount.name}'",
                  content: l10n.adminSADeleteContent,
                  bloc: bloc.mrClient,
                  deleteSelected: () async {
                    try {
                      await bloc.deletePerson(serviceAccount.id, true);
                      reload();
                      bloc.mrClient.addSnackbar(
                          Text(l10n.adminSADeleted(serviceAccount.name)));
                      return true;
                    } catch (e, s) {
                      await bloc.mrClient.dialogError(e, s);
                      return false;
                    }
                  },
                );
              }),
            ),
          ])),
        ],
        onSelectChanged: (newValue) {
          ManagementRepositoryClientBloc.router
              .navigateTo('/edit-admin-service-account', params: {
            'id': [serviceAccount.id]
          });
        });
  }
}

class ServiceAccountInfoDialog extends StatelessWidget {
  final ListUsersBloc bloc;
  final SearchPerson entry;

  const ServiceAccountInfoDialog(this.bloc, this.entry, {super.key});

  @override
  Widget build(BuildContext context) {
    return FHAlertDialog(
      title: Text(
        AppLocalizations.of(context)!.adminSADetailsTitle,
        style: const TextStyle(fontSize: 22.0),
      ),
      content: _AdminServiceAccountInfo(bloc: bloc, foundPerson: entry),
      actions: <Widget>[
        FHFlatButton(
          title: AppLocalizations.of(context)!.ok,
          onPressed: () {
            bloc.mrClient.removeOverlay();
          },
        )
      ],
    );
  }
}

class _AdminServiceAccountInfo extends StatelessWidget {
  final ListUsersBloc bloc;
  final SearchPerson foundPerson;

  const _AdminServiceAccountInfo(
      {required this.bloc, required this.foundPerson});

  @override
  Widget build(BuildContext context) {
    return FutureBuilder<Person>(
        future: bloc.getPerson(foundPerson.id),
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting) {
            return const FHLoadingIndicator();
          } else if (snapshot.connectionState == ConnectionState.active ||
              snapshot.connectionState == ConnectionState.done) {
            if (snapshot.hasError) {
              return const FHLoadingError();
            } else if (snapshot.hasData) {
              final entry = snapshot.data!;

              entry.groups.sort((a, b) => a.name.compareTo(b.name));

              return SizedBox(
                height: 400.0,
                width: 400.0,
                child: ListView(
                  children: [
                    _AdminServiceAccountRow(
                      title: AppLocalizations.of(context)!.colName,
                      child: Text(entry.name!,
                          style: Theme.of(context).textTheme.bodyLarge),
                    ),
                    const SizedBox(height: 16.0),
                    const FHPageDivider(),
                    const SizedBox(height: 16.0),
                    if (entry.groups.isNotEmpty)
                      Row(
                        crossAxisAlignment: CrossAxisAlignment.start,
//              mainAxisAlignment: MainAxisAlignment.end,
                        children: [
                          Expanded(
                            flex: 1,
                            child: Text(
                              AppLocalizations.of(context)!.colGroups,
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                          ),
                          Expanded(
                              flex: 5,
                              child: Column(
                                  crossAxisAlignment: CrossAxisAlignment.start,
                                  children: [
                                    if (entry.groups.isNotEmpty)
                                      ...entry.groups.map((e) => Text(
                                            e.name,
                                            style: Theme.of(context)
                                                .textTheme
                                                .bodyMedium,
                                          )),
                                  ]))
                        ],
                      ),
                  ],
                ),
              );
            }
          }
          return const SizedBox.shrink();
        });
  }
}

class _AdminServiceAccountRow extends StatelessWidget {
  final String title;
  final Widget child;

  const _AdminServiceAccountRow({required this.title, required this.child});

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Expanded(
          flex: 1,
          child: Text(
            title,
            style: Theme.of(context).textTheme.bodySmall,
          ),
        ),
        Expanded(flex: 5, child: child)
      ],
    );
  }
}
