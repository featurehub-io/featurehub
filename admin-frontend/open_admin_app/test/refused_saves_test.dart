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
import 'package:open_admin_app/widgets/application-strategies/edit_application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/application-strategies/edit_application_strategy_provider.dart';
import 'package:open_admin_app/widgets/apps/app_update_dialog_widget.dart';
import 'package:open_admin_app/widgets/apps/apps_bloc.dart';
import 'package:open_admin_app/widgets/apps/manage_service_accounts_bloc.dart';
import 'package:open_admin_app/widgets/apps/service_account_list_widget.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';
import 'package:open_admin_app/widgets/group/group_update_widget.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_widget.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/edit_portfolio_strategy_bloc.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/edit_portfolio_strategy_provider.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editor_provider.dart';
import 'package:openapi_dart_common/openapi.dart';

// A form waits for the server's answer: it closes and says it saved only if it did, and otherwise keeps what was typed.

/// answers a save with [status], once [hold] lets it, any search with nothing, and that any strategy is valid
class _Server implements HttpClientAdapter {
  int status = 200;
  Completer<void>? hold;
  final saves = <String>[];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<List<int>>? body, Future<void>? cancelFuture) async {
    final json = {Headers.contentTypeHeader: [Headers.jsonContentType]};
    if (options.method == 'GET') return ResponseBody.fromString('[]', 200, headers: json);
    if (options.path.contains('validat')) {
      return ResponseBody.fromString(
          jsonEncode({'customStategyViolations': [], 'sharedStrategyViolations': [], 'violations': []}), 200,
          headers: json);
    }
    final sent = jsonDecode(utf8.decode(await body!.expand((b) => b).toList())) as Map<String, dynamic>;
    saves.add('${options.method} ${sent['name']}/${sent['description']}');
    await hold?.future;
    if (status != 200) return ResponseBody.fromString('', status, headers: json);
    // only a new strategy is answered with 201
    final created = options.method == 'POST' && options.path.contains('strategy');
    return ResponseBody.fromString(
        jsonEncode({'id': 'p-omu', 'name': sent['name'], 'version': 2}), created ? 201 : 200,
        headers: json);
  }

  @override
  void close({bool force = false}) {}
}

class _Valley implements StreamValley {
  @override
  Stream<String?> get globalRefresherStream => const Stream.empty();
  @override
  Stream<String?> get currentPortfolioIdStream => const Stream.empty();
  @override
  Stream<List<Group>> get currentPortfolioGroupsStream => const Stream.empty();
  @override
  Future<List<Group>> getCurrentPortfolioGroups({bool force = false}) async => [];
  @override
  Future<List<ServiceAccount>> getCurrentPortfolioServiceAccounts({bool force = false}) async => [];
  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream => const Stream.empty();
  @override
  Future<void> getCurrentPortfolioApplications({FindApplicationsFunc? findApp}) async {}
  @override
  set includeEnvironmentsInApplicationRequest(bool include) {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final ApiClient apiClient;
  @override
  final StreamValley streamValley = _Valley();
  final open = ValueNotifier(true);
  final errors = <String>[];
  final said = <String>[];

  _Client(_Server server) : apiClient = ApiClient(basePath: 'http://localhost') {
    apiClient.setAuthentication('bearerAuth', OAuth(accessToken: 'tofu'));
    (apiClient.apiClientDelegate as DioClientDelegate).client.httpClientAdapter = server;
  }

  @override
  void removeOverlay() => open.value = false;

  @override
  void addSnackbar(Widget? content) => said.add((content as Text).data!);

  @override
  void customError({String messageTitle = 'failure', String messageBody = ''}) => errors.add(messageTitle);

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
      {String? messageTitle, bool showDetails = true, String messageBody = ''}) async {
    errors.add('${messageTitle ?? (e as ApiException).code}');
  }

  @override
  Future<void> refreshPortfolios() async {}
  @override
  void processLandingActions() {}

  @override
  Portfolio? get currentPortfolio => Portfolio(id: 'p-omu', name: 'Omu&Co', version: 1);
  @override
  String? get currentPid => 'p-omu';
  @override
  String? getCurrentPid() => 'p-omu';
  @override
  String? get currentAid => 'a-orm';
  @override
  bool get userIsCurrentPortfolioAdmin => false;
  @override
  bool get userIsSuperAdmin => false;
  @override
  late final GroupServiceApi groupServiceApi = GroupServiceApi(apiClient);

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Filters implements FeatureFilterBloc {
  @override
  Stream<SearchFeatureFilterResult?> get filterResultStream => const Stream.empty();
  @override
  Stream<MatchingFilterResults?> get matchingResultsStream => const Stream.empty();

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// shows [form] until the overlay is removed
Future<void> _show(WidgetTester tester, _Client client, WidgetBuilder form) async {
  await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
          body: ValueListenableBuilder(
              valueListenable: client.open,
              builder: (context, open, _) => open ? form(context) : const SizedBox.shrink()))));
  await tester.pumpAndSettle(const Duration(milliseconds: 400));
}

void main() {
  late _Server server;
  late _Client client;
  setUp(() {
    server = _Server();
    client = _Client(server);
  });

  group('portfolio', () {
    late PortfolioBloc bloc;

    Future<void> show(WidgetTester tester, {Portfolio? portfolio}) async {
      bloc = PortfolioBloc(null, client);
      addTearDown(bloc.dispose);
      await _show(tester, client, (_) => PortfolioUpdateDialogWidget(bloc: bloc, portfolio: portfolio));
    }

    Future<void> save(WidgetTester tester, String button, String name) async {
      await tester.enterText(find.byType(TextFormField).first, name);
      await tester.enterText(find.byType(TextFormField).last, 'always wonder');
      await tester.tap(find.text(button));
      await tester.pumpAndSettle(const Duration(milliseconds: 400));
    }

    final dialog = find.byType(PortfolioUpdateDialogWidget);
    Portfolio omu() => Portfolio(id: 'p-omu', name: 'Omu&Co', description: 'kwong pastry', version: 1);

    testWidgets('a new portfolio with a name already used says so, and stays open to be changed', (tester) async {
      await show(tester);
      server.status = 409;
      await save(tester, 'Create', 'LingOrm');

      expect(server.saves, ['POST LingOrm/always wonder']);
      expect(client.errors, ["Portfolio 'LingOrm' already exists"]);
      expect(client.said, isEmpty, reason: 'it was not created');
      expect(dialog, findsOneWidget);
      expect(find.text('LingOrm'), findsOneWidget);

      server.status = 200;
      await save(tester, 'Create', 'หลิงหลิง');
      expect(dialog, findsNothing);
      expect(client.said, hasLength(1));
    });

    for (final (status, error) in [(409, "Portfolio 'LingOrm' already exists"), (422, '422')]) {
      testWidgets('a change refused with $status keeps what was typed, and leaves the listed portfolio alone',
          (tester) async {
        final portfolio = omu();
        await show(tester, portfolio: portfolio);
        server.status = status;
        await save(tester, 'Update', 'LingOrm');

        expect(client.errors, [error]);
        expect(client.said, isEmpty);
        expect(dialog, findsOneWidget);
        expect(portfolio.name, 'Omu&Co');
        expect(portfolio.description, 'kwong pastry');

        tester.element(dialog).markNeedsBuild();
        await tester.pumpAndSettle();
        expect(find.text('LingOrm'), findsOneWidget, reason: 'still there when it is drawn again');
      });
    }

    testWidgets('it stays open until the server has saved the change', (tester) async {
      await show(tester, portfolio: omu());
      server.hold = Completer();
      await save(tester, 'Update', 'LingOrm');
      expect(server.saves, ['PUT LingOrm/always wonder']);
      expect(dialog, findsOneWidget);
      expect(client.said, isEmpty);

      server.hold!.complete();
      await tester.pumpAndSettle(const Duration(milliseconds: 400));
      expect(dialog, findsNothing);
      expect(client.said, hasLength(1));
    });

    testWidgets('something opened after it was cancelled is not closed when the save finishes', (tester) async {
      await show(tester);
      server.hold = Completer();
      await save(tester, 'Create', 'LingOrm');
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
      expect(dialog, findsNothing);

      client.open.value = true;
      await tester.pumpAndSettle();
      server.hold!.complete();
      await tester.pumpAndSettle(const Duration(milliseconds: 400));
      expect(dialog, findsOneWidget);
      expect(client.said, hasLength(1), reason: 'it was still created');
    });
  });

  group('service account', () {
    testWidgets('a change that is refused keeps the dialog open to try again, and the listed one as it was',
        (tester) async {
      final account = ServiceAccount(
          id: 's-orm', name: 'ormkorn', description: 'isaan', version: 1, featureFilters: ['f-tofu']);
      final bloc = ManageServiceAccountsBloc('p-omu', client);
      addTearDown(bloc.dispose);
      await _show(
          tester,
          client,
          (_) => BlocProvider<FeatureFilterBloc>.fromBloc(
              bloc: _Filters(),
              child: ServiceAccountUpdateDialogWidget(
                  bloc: bloc,
                  serviceAccount: account)));
      final dialog = find.byType(ServiceAccountUpdateDialogWidget);
      Future<void> save() async {
        await tester.tap(find.text('Update'));
        await tester.pumpAndSettle();
      }

      await tester.enterText(find.byType(TextFormField).first, 'chago');
      await tester.enterText(find.byType(TextFormField).last, 'char-siu');
      for (final (status, error) in [(409, "Service account 'chago' already exists"), (500, '500')]) {
        server.status = status;
        client.errors.clear();
        await save();
        expect(client.errors, [error]);
        expect(client.said, isEmpty);
        expect(dialog, findsOneWidget);
        expect(find.text('chago'), findsOneWidget);
        expect((account.name, account.description), ('ormkorn', 'isaan'));
        expect(account.featureFilters, ['f-tofu']);
      }
      expect(server.saves, everyElement('PUT chago/char-siu'));

      server.status = 200;
      await save();
      expect(dialog, findsNothing);
      expect(client.said, ["Service account 'chago' updated!"]);
      expect((account.name, account.description), ('chago', 'char-siu'), reason: 'saved, though the list was not read again');
      expect(account.featureFilters, isEmpty);
    });
  });

  group('application', () {
    testWidgets('a change that is refused keeps the dialog open to try again, and the listed one as it was',
        (tester) async {
      final application =
          Application(id: 'a-orm', name: 'ormkorn', description: 'isaan', portfolioId: 'p-omu', version: 1);
      final bloc = AppsBloc(client);
      addTearDown(bloc.dispose);
      await _show(tester, client, (_) => AppUpdateDialogWidget(bloc: bloc, application: application));
      final dialog = find.byType(AppUpdateDialogWidget);
      Future<void> save() async {
        await tester.tap(find.text('Update'));
        await tester.pumpAndSettle();
      }

      await tester.enterText(find.byType(TextFormField).first, 'chago');
      await tester.enterText(find.byType(TextFormField).last, 'char-siu');
      for (final (status, error) in [(409, "Application 'chago' already exists"), (500, '500')]) {
        server.status = status;
        client.errors.clear();
        await save();
        expect(client.errors, [error]);
        expect(client.said, isEmpty);
        expect(dialog, findsOneWidget);
        expect(find.text('chago'), findsOneWidget);
        expect((application.name, application.description), ('ormkorn', 'isaan'));
      }

      server.status = 200;
      await save();
      expect(dialog, findsNothing);
      expect(client.said, ['Application chago updated!']);
      expect((application.name, application.description), ('chago', 'char-siu'), reason: 'saved, though the list was not read again');
      expect(server.saves, everyElement('PUT chago/char-siu'));
    });
  });

  group('group', () {
    final dialog = find.byType(GroupUpdateDialogWidget);

    Future<void> save(WidgetTester tester, String button) async {
      await tester.enterText(find.byType(TextFormField).first, 'Fwend');
      await tester.tap(find.text(button));
      await tester.pumpAndSettle();
    }

    testWidgets('a new name that is refused keeps the dialog open, and the listed group as it was', (tester) async {
      final bloc = GroupBloc(null, client);
      addTearDown(bloc.dispose);
      final group = Group(id: 'g-ling', name: 'หลิงหลิง', version: 1);
      await _show(tester, client, (_) => GroupUpdateDialogWidget(bloc: bloc, group: group));
      server.status = 409;
      await save(tester, 'Update');
      expect(client.errors, ['Failed to update group']);
      expect(client.said, isEmpty);
      expect(dialog, findsOneWidget);
      expect(find.text('Fwend'), findsOneWidget);
      expect(group.name, 'หลิงหลิง');

      server.status = 200;
      await save(tester, 'Update');
      expect(dialog, findsNothing);
      expect(client.said, ["Group 'Fwend' updated!"]);
    });

    testWidgets('a new group with a name already used can be given another', (tester) async {
      final bloc = GroupBloc(null, client);
      addTearDown(bloc.dispose);
      await _show(tester, client, (_) => GroupUpdateDialogWidget(bloc: bloc));
      server.status = 409;
      await save(tester, 'Create');
      expect(client.errors, ["Group 'Fwend' already exists"]);
      expect(client.said, isEmpty);
      expect(dialog, findsOneWidget);
      expect(find.text('Fwend'), findsOneWidget);
    });
  });

  final strategies = <String, (StrategyEditorProvider Function(String?), String)>{
    'application strategy': (
      (id) => EditApplicationStrategyProvider(
          EditApplicationStrategyBloc(client, strategyId: id, applicationId: 'a-orm')),
      "Application strategy with name 'tofu' already exists"
    ),
    'portfolio strategy': (
      (id) => EditPortfolioStrategyProvider(EditPortfolioStrategyBloc(client, strategyId: id, portfolioId: 'p-omu')),
      "Portfolio strategy with name 'tofu' already exists"
    ),
  };
  for (final MapEntry(key: name, value: (provider, taken)) in strategies.entries) {
    for (final id in [null, 'st-kwong']) {
      testWidgets('${id == null ? 'a new' : 'a changed'} $name that is refused stays in the editor', (tester) async {
        // the editor has a fixed width, which the test font overflows
        final original = FlutterError.onError;
        FlutterError.onError = (details) {
          if (!details.exceptionAsString().contains('overflowed')) original?.call(details);
        };
        try {
          tester.view.physicalSize = const Size(2400, 1600);
          tester.view.devicePixelRatio = 1.0;
          addTearDown(tester.view.reset);
          final strategy = id == null
              ? EditingRolloutStrategy.newStrategy(name: 'uni')
              : RolloutStrategy(id: id, name: 'uni', percentage: 100000).toEditing();
          await _show(
              tester,
              client,
              (context) => TextButton(
                  onPressed: () => Navigator.push(
                      context,
                      MaterialPageRoute(
                          builder: (_) => Scaffold(
                              body: BlocProvider.builder(
                                  creator: (_, _) => StrategyEditorBloc(strategy, provider(id)),
                                  builder: (_, b) => StrategyEditingWidget(bloc: b, editable: true))))),
                  child: const Text('open')));
          await tester.tap(find.text('open'));
          await tester.pumpAndSettle();
          final editor = find.byType(StrategyEditingWidget);
          Future<void> enter() async {
            await tester.showKeyboard(find.byType(TextFormField).first);
            await tester.testTextInput.receiveAction(TextInputAction.done);
            await tester.pumpAndSettle();
          }

          await tester.enterText(find.byType(TextFormField).first, 'tofu');
          for (final (status, error) in [(409, taken), (500, '500')]) {
            server.status = status;
            client.errors.clear();
            await enter();
            expect(client.errors, [error]);
            expect(editor, findsOneWidget);
            expect(find.text('tofu'), findsOneWidget);
          }

          server.status = 200;
          await enter();
          expect(server.saves, hasLength(3));
          expect(editor, findsNothing);
        } finally {
          FlutterError.onError = original;
        }
      });
    }
  }
}
