import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/apps/manage_service_accounts_bloc.dart';
import 'package:open_admin_app/widgets/apps/service_account_list_widget.dart';
import 'package:open_admin_app/widgets/common/fh_undo_message.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

class _Valley implements StreamValley {
  final bool admin;
  _Valley(this.admin);

  @override
  Stream<String?> get currentPortfolioIdStream => Stream.value('p-omu');
  @override
  Future<void> getCurrentPortfolioServiceAccounts({bool force = false}) async {}
  @override
  void triggerRocket() {}

  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => Stream.value(ReleasedPortfolio(
      portfolio: Portfolio(id: 'p-omu', name: 'Omu&Co', version: 1),
      currentPortfolioOrSuperAdmin: admin,
      currentPortfolioFeatureCreator: admin,
      currentPortfolioGroupManager: admin,
      currentPortfolioStrategyEditor: admin,
      currentPortfolioStrategyEditDelete: admin));

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  final said = <Widget?>[];
  final errors = <String?>[];
  @override
  final StreamValley streamValley;
  _Client(bool admin) : streamValley = _Valley(admin);
  @override
  void addSnackbar(Widget? content) => said.add(content);
  @override
  void customError({String messageTitle = 'failure', String messageBody = ''}) => errors.add(messageTitle);
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      errors.add(messageTitle);
  @override
  bool get userIsSuperAdmin => true;
  @override
  bool get userIsCurrentPortfolioAdmin => true;
  @override
  final apiClient = ApiClient();
  @override
  late final portfolioServiceApi = PortfolioServiceApi(apiClient);
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// has two service accounts, and can fail to list them
class _Server implements HttpClientAdapter {
  bool broken = false;
  final accounts = [_account('chago'), _account('tofu')];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<List<int>>? body, Future<void>? cancelFuture) async {
    ResponseBody answer(Object? json, [int status = 200]) => ResponseBody.fromString(jsonEncode(json), status,
        headers: {Headers.contentTypeHeader: [Headers.jsonContentType]});
    if (options.method == 'DELETE') {
      accounts.removeWhere((a) => options.path.contains(a.id));
      return answer(true);
    }
    if (!options.path.contains('service-account')) {
      return answer({'id': 'p-omu', 'name': 'Omu&Co', 'version': 1, 'applications': []});
    }
    return broken ? answer('', 500) : answer(accounts);
  }

  @override
  void close({bool force = false}) {}
}

class _Bloc implements ManageServiceAccountsBloc {
  @override
  String? portfolioId = 'p-omu';
  @override
  final _Client mrClient;
  final accounts = BehaviorSubject<List<ServiceAccount>>();
  final portfolio = BehaviorSubject<Portfolio>();
  final resets = <(String, ResetApiKeyType)>[];
  final deletes = <String>[];
  bool refuse = false;
  Object? fails;
  Future<void>? slow;

  _Bloc(this.mrClient);

  @override
  Stream<List<ServiceAccount>> get serviceAccountsList => accounts.stream;
  @override
  Stream<Portfolio> get applicationsList => portfolio.stream;
  @override
  Future<bool> resetApiKey(String id, ResetApiKeyType keyType) async {
    resets.add((id, keyType));
    await slow;
    return !refuse;
  }

  @override
  Future<bool> deleteServiceAccount(String sid) async {
    deletes.add(sid);
    await slow;
    if (fails != null) throw fails!;
    return !refuse;
  }

  @override
  void dispose() {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

ServiceAccount _account(String name, [Map<String, List<RoleType>> roles = const {}]) =>
    ServiceAccount(id: 'sa-$name', name: name, version: 1, description: '$name pastry', permissions: [
      for (final MapEntry(key: env, value: roles) in roles.entries)
        ServiceAccountPermission(environmentId: env, permissions: roles)
    ]);

Environment _env(String app, String name) => Environment(id: '$app-$name', name: name, applicationId: app, version: 1);

Finder _id(String id) =>
    find.byWidgetPredicate((w) => w is Semantics && w.properties.identifier == id, description: 'test id $id');

void main() {
  late _Bloc bloc;

  Future<void> show(WidgetTester tester,
      {bool admin = true, List<ServiceAccount>? accounts, Size size = const Size(1300, 900), bool dark = false}) async {
    bloc = _Bloc(_Client(admin));
    bloc.accounts.add(accounts ??
        [
          _account('chago', {'uni-isaan': [RoleType.READ], 'uni-kohn kaen': [RoleType.READ], 'uni-gone': []}),
          _account('tofu')
        ]);
    bloc.portfolio.add(Portfolio(id: 'p-omu', name: 'Omu&Co', version: 1, applications: [
      Application(id: 'uni', name: 'uni', description: '', portfolioId: 'p-omu', version: 1,
          environments: [_env('uni', 'isaan'), _env('uni', 'kohn kaen'), _env('uni', 'gone')]),
      Application(id: 'juad', name: 'juad', description: '', portfolioId: 'p-omu', version: 1,
          environments: [_env('juad', 'isaan')]),
    ]));
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      theme: dark ? buildTheme(flexSchemeDark, FHColors.dark) : buildTheme(flexSchemeLight, FHColors.light),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: BlocProvider<ManagementRepositoryClientBloc>(
            creator: (_, _) => bloc.mrClient,
            child: BlocProvider<ManageServiceAccountsBloc>(
                creator: (_, _) => bloc,
                child: const SingleChildScrollView(child: ServiceAccountsListWidget()))),
      ),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String id) async {
    await tester.ensureVisible(_id(id));
    await tester.tap(_id(id));
    await tester.pumpAndSettle();
  }

  testWidgets('each application says which environments the account reaches', (tester) async {
    await show(tester);
    Finder inTile(String id, String text) => find.descendant(of: _id(id), matching: find.text(text));
    expect(inTile('sa-application-chago-uni', 'isaan'), findsOneWidget);
    expect(inTile('sa-application-chago-uni', 'kohn kaen'), findsOneWidget);
    expect(inTile('sa-application-chago-uni', 'gone'), findsNothing, reason: 'an empty permission is no access');
    expect(inTile('sa-application-chago-juad', 'No access yet. Add some'), findsOneWidget);
  });

  testWidgets('resetting says what is affected first, and resets only the kind chosen', (tester) async {
    await show(tester);
    await tap(tester, 'sa-reset-chago');
    expect(bloc.resets, isEmpty);
    expect(find.text('Affects uni (isaan, kohn kaen).'), findsOneWidget);
    await tap(tester, 'sa-confirm-reset-server');
    expect(bloc.resets, [('sa-chago', ResetApiKeyType.serverEvalOnly)]);
    expect(_id('sa-confirm-reset-server'), findsNothing);
    final said = bloc.mrClient.said.single as FHActionMessage;
    expect([said.message, said.label], ['chago has new server keys', 'See API keys']);
  });

  testWidgets('keeping the keys resets nothing, and only one account is asked about at a time', (tester) async {
    await show(tester);
    await tap(tester, 'sa-reset-chago');
    await tap(tester, 'sa-reset-tofu');
    expect(find.text('Affects uni (isaan, kohn kaen).'), findsNothing);
    expect(find.text('It has no access to any environment, so nothing should be using it.'), findsOneWidget);
    await tap(tester, 'confirm-keep');
    expect(_id('sa-confirm-reset-client'), findsNothing);
    expect(bloc.resets, isEmpty);
  });

  testWidgets('a slow reset is only asked for once', (tester) async {
    await show(tester);
    final done = Completer<void>();
    bloc.slow = done.future;
    await tap(tester, 'sa-reset-chago');
    await tap(tester, 'sa-confirm-reset-client');
    await tap(tester, 'sa-confirm-reset-client');
    await tap(tester, 'confirm-keep');
    expect(bloc.resets, hasLength(1));
    done.complete();
    await tester.pumpAndSettle();
    expect(_id('sa-confirm-reset-client'), findsNothing);
  });

  testWidgets('a refused reset says so and can be tried again', (tester) async {
    await show(tester);
    bloc.refuse = true;
    await tap(tester, 'sa-reset-chago');
    await tap(tester, 'sa-confirm-reset-client');
    expect((bloc.mrClient.said.single as Text).data, 'Unable to reset API Key');
    bloc.refuse = false;
    await tap(tester, 'sa-confirm-reset-client');
    expect(bloc.resets, hasLength(2));
    expect(_id('sa-confirm-reset-client'), findsNothing);
  });

  testWidgets('deleting is asked about in the card, and a refusal leaves it there', (tester) async {
    await show(tester);
    await tap(tester, 'sa-delete-chago');
    expect(bloc.deletes, isEmpty);
    expect(find.textContaining("this can't be undone"), findsOneWidget);
    bloc.refuse = true;
    await tap(tester, 'sa-confirm-delete');
    expect(bloc.mrClient.said, isEmpty);
    expect(_id('sa-confirm-delete'), findsOneWidget);
    bloc
      ..refuse = false
      ..fails = ApiException(500, 'juad');
    await tap(tester, 'sa-confirm-delete');
    expect(bloc.mrClient.errors, List.filled(2, "Couldn't delete service account chago"));
    expect(_id('sa-confirm-delete'), findsOneWidget);
    bloc.fails = null;
    await tap(tester, 'sa-confirm-delete');
    expect(bloc.deletes, List.filled(3, 'sa-chago'));
    expect((bloc.mrClient.said.single as Text).data, "Service account 'chago' deleted!");
  });

  testWidgets('one that finishes does not close the question about another', (tester) async {
    await show(tester);
    final done = Completer<void>();
    bloc.slow = done.future;
    await tap(tester, 'sa-delete-chago');
    await tap(tester, 'sa-confirm-delete');
    await tap(tester, 'sa-reset-tofu');
    done.complete();
    await tester.pumpAndSettle();
    expect(_id('sa-confirm-reset-server'), findsOneWidget);
  });

  testWidgets('just after switching portfolio, nothing is said about what is affected', (tester) async {
    await show(tester);
    bloc.portfolioId = 'p-kwong';
    bloc.accounts.add([_account('fiona', {'bakery-isaan': [RoleType.READ]})]);
    await tester.pumpAndSettle();
    await tap(tester, 'sa-delete-fiona');
    expect(_id('sa-confirm-delete'), findsOneWidget);
    expect(find.textContaining('It has no access'), findsNothing);
    bloc.portfolio.add(Portfolio(id: 'p-kwong', name: 'kwong pastry', version: 1, applications: [
      Application(id: 'bakery', name: 'bakery', description: '', portfolioId: 'p-kwong', version: 1,
          environments: [_env('bakery', 'isaan')])
    ]));
    await tester.pumpAndSettle();
    expect(find.text('Affects bakery (isaan).'), findsOneWidget);
  });

  testWidgets('one that was deleted goes from the list even if the list cannot be read again', (tester) async {
    final server = _Server();
    final client = _Client(true);
    client.apiClient.setAuthentication('bearerAuth', OAuth(accessToken: 'juad'));
    (client.apiClient.apiClientDelegate as DioClientDelegate).client.httpClientAdapter = server;
    await tester.runAsync(() async {
      final real = ManageServiceAccountsBloc('p-omu', client);
      expect((await real.serviceAccountsList.first).map((a) => a.name), ['chago', 'tofu']);
      server.broken = true;
      expect(await real.deleteServiceAccount('sa-chago'), isTrue);
      expect((await real.serviceAccountsList.first).map((a) => a.name), ['tofu']);
      expect(client.errors, hasLength(1));
      real.dispose();
    });
  });

  testWidgets('someone who is not an administrator is offered nothing to change', (tester) async {
    await show(tester, admin: false);
    expect(find.text('chago'), findsOneWidget);
    for (final what in ['reset', 'edit', 'delete']) {
      expect(_id('sa-$what-chago'), findsNothing);
    }
  });

  testWidgets('there is a field to find one only above ten', (tester) async {
    await show(tester, accounts: [for (var i = 0; i < 10; i++) _account('fiona $i')]);
    expect(_id('sa-find'), findsNothing);
    bloc.accounts.add([for (var i = 0; i < 10; i++) _account('fiona $i'), _account('หลิงหลิง')]);
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextField), 'หลิง');
    await tester.pumpAndSettle();
    expect(_id('sa-reset-หลิงหลิง'), findsOneWidget);
    expect(_id('sa-reset-fiona 1'), findsNothing);
    // the end of its name and the start of its description, which are not next to each other on the page
    await tester.enterText(find.byType(TextField), 'fiona 1 fiona');
    await tester.pumpAndSettle();
    expect(_id('sa-reset-fiona 1'), findsNothing);
    await tester.enterText(find.byType(TextField), 'nobody');
    await tester.pumpAndSettle();
    expect(find.text('No service account matches "nobody"'), findsOneWidget);

    // the field goes, and comes back, with what is being looked for in it
    final eleven = bloc.accounts.value;
    bloc.accounts.add([_account('tofu')]);
    await tester.pumpAndSettle();
    expect(_id('sa-reset-tofu'), findsOneWidget);
    bloc.accounts.add(eleven);
    await tester.pumpAndSettle();
    expect(tester.widget<TextField>(find.byType(TextField)).controller?.text, 'nobody');
  });

  for (final dark in [false, true]) {
    testWidgets('fits a phone with the question open${dark ? ', in dark' : ''}', (tester) async {
      await show(tester, size: const Size(390, 844), dark: dark);
      await tap(tester, 'sa-reset-chago');
      expect(tester.takeException(), isNull);
      expect(tester.getRect(_id('sa-confirm-reset-server')).right, lessThan(390));
    });
  }
}
