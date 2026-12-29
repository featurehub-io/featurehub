import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/admin_sdk_service_account/list_admin_service_accounts_widget.dart';
import 'package:open_admin_app/widgets/apps/manage_service_accounts_bloc.dart';
import 'package:open_admin_app/widgets/apps/service_account_list_widget.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';
import 'package:open_admin_app/widgets/group/group_update_widget.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_widget.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:open_admin_app/widgets/user/list/list_users_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);

  @override
  late final ServerCapabilities identityProviders = ServerCapabilities(this, ApiClient());
  @override
  Person get person => Person(id: PersonId(id: 'ling'), name: 'Ling');
  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Portfolios implements PortfolioBloc {
  @override
  final ManagementRepositoryClientBloc mrClient;
  _Portfolios(this.mrClient);
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Groups implements GroupBloc {
  @override
  final ManagementRepositoryClientBloc mrClient;
  _Groups(this.mrClient);
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _ServiceAccounts implements ManageServiceAccountsBloc {
  @override
  final ManagementRepositoryClientBloc mrClient;
  _ServiceAccounts(this.mrClient);
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// the only person, or admin service account, there is
class _People implements ListUsersBloc {
  @override
  final ManagementRepositoryClientBloc mrClient;
  _People(this.mrClient);

  @override
  Future<SearchPersonResult> findPeople(int? pageSize, int? startAt, String? filter, SortOrder? sortOrder,
          PersonType personType,
          {SearchPersonSortBy? sortBy, bool? includeDeactivated}) async =>
      SearchPersonResult(max: 1, people: [], outstandingRegistrations: [], summarisedPeople: [
        SearchPerson(
            id: 'orm', name: 'Ormkorn', email: 'orm@omu.co', version: 1, personType: personType, groupCount: 1)
      ]);

  @override
  List<SearchPerson> transformAdminApiKeys(SearchPersonResult data) => data.summarisedPeople;

  @override
  List<SearchPersonEntry> transformPeople(SearchPersonResult data) => [
        for (final p in data.summarisedPeople)
          SearchPersonEntry(p, OutstandingRegistration(expired: false, id: '', token: ''), data.max)
      ];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  final client = _Client();

  // the ones that are made where the row is
  Widget page(Widget list) => SingleChildScrollView(
      child: BlocProvider<ListUsersBloc>(creator: (_, _) => _People(client), child: list));

  for (final (what, show, inRow, english, chinese) in [
    (
      'portfolio',
      () => (PortfolioDeleteDialogWidget(
          portfolio: Portfolio(id: 'p', name: 'Ormkorn', version: 1), bloc: _Portfolios(client))),
      false,
      "Delete portfolio 'Ormkorn'?",
      '删除项目组合「Ormkorn」？'
    ),
    (
      'group',
      () => (
          GroupDeleteDialogWidget(group: Group(id: 'g', name: 'Ormkorn', version: 1), bloc: _Groups(client))),
      false,
      "Delete group 'Ormkorn'?",
      '删除用户组「Ormkorn」？'
    ),
    (
      'service account',
      () => (ServiceAccountDeleteDialogWidget(
          serviceAccount: ServiceAccount(id: 's', name: 'Ormkorn', version: 1), bloc: _ServiceAccounts(client))),
      false,
      "Delete service account 'Ormkorn'?",
      '删除服务账号「Ormkorn」？'
    ),
    ('user', () => page(const PersonListWidget()), true, "Delete user 'Ormkorn'?", '删除用户「Ormkorn」？'),
    (
      'admin service account',
      () => page(const AdminServiceAccountsListWidget()),
      true,
      "Delete service account 'Ormkorn'?",
      '删除服务账号「Ormkorn」？'
    ),
  ]) {
    for (final (language, title) in [('en', english), ('zh', chinese)]) {
      testWidgets('the title of the dialog that deletes: $what, in $language',
          (tester) async {
        tester.view.physicalSize = const Size(2400, 1200);
        tester.view.devicePixelRatio = 1;
        addTearDown(tester.view.reset);
        client.overlay.value = null;
        await tester.pumpWidget(MaterialApp(
            locale: Locale(language),
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: Scaffold(
                body: Stack(children: [
              show(),
              ValueListenableBuilder(
                  valueListenable: client.overlay,
                  builder: (context, builder, _) => builder == null ? const SizedBox.shrink() : builder(context)),
            ]))));
        await tester.pumpAndSettle();
        if (inRow) {
          await tester.tap(find.byIcon(Icons.delete));
          await tester.pumpAndSettle();
        }
        expect(find.text(title), findsOneWidget);
      });
    }
  }
}
