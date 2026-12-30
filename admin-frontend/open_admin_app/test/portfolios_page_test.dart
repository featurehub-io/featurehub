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
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_widget.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

class _Client implements ManagementRepositoryClientBloc {
  final said = <String>[];
  final errors = <Object?>[];
  @override
  final bool userIsSuperAdmin;
  _Client(this.userIsSuperAdmin);
  @override
  void addSnackbar(Widget? content) => said.add((content as Text).data!);
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      errors.add(e);
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Bloc implements PortfolioBloc {
  @override
  final _Client mrClient;
  @override
  final String? search;
  final portfolios = BehaviorSubject<List<Portfolio>>();
  final deletes = <String>[];
  Object? refuses;
  Future<void>? slow;

  _Bloc(this.mrClient, this.search);

  @override
  Stream<List<Portfolio>> get portfolioSearch => portfolios.stream;
  @override
  Future deletePortfolio(String portfolioId, bool includeGroups, bool includeApplications) async {
    deletes.add(portfolioId);
    await slow;
    if (refuses != null) throw refuses!;
    return true;
  }

  @override
  Future<void> refresh() async =>
      portfolios.add([for (final p in portfolios.value) if (!deletes.contains(p.id)) p]);
  @override
  void dispose() {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Portfolio _portfolio(String name, {int applications = 1, int groups = 2}) =>
    Portfolio(
        id: 'p-$name',
        name: name,
        description: '$name pastry',
        version: 1,
        applicationCount: applications,
        groupCount: groups);

/// answers the search for portfolios with one that has only the counts, as the server does
class _Server implements HttpClientAdapter {
  final asked = <Uri>[];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<List<int>>? body, Future<void>? cancelFuture) async {
    asked.add(options.uri);
    return ResponseBody.fromString(
        jsonEncode([_portfolio('Kwong Pastry', applications: 4, groups: 3).toJson()]), 200,
        headers: {Headers.contentTypeHeader: [Headers.jsonContentType]});
  }

  @override
  void close({bool force = false}) {}
}

class _Valley implements StreamValley {
  @override
  Stream<String?> get globalRefresherStream => const Stream.empty();
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _ServedClient extends _Client {
  final _api = ApiClient(basePath: 'http://localhost');
  final _valley = _Valley();

  _ServedClient(_Server server) : super(true) {
    _api.setAuthentication('bearerAuth', OAuth(accessToken: 'tofu'));
    (_api.apiClientDelegate as DioClientDelegate).client.httpClientAdapter = server;
  }

  @override
  ApiClient get apiClient => _api;
  @override
  StreamValley get streamValley => _valley;
}

Finder _id(String id) =>
    find.byWidgetPredicate((w) => w is Semantics && w.properties.identifier == id, description: 'test id $id');

void main() {
  late _Bloc bloc;

  Future<void> show(WidgetTester tester,
      {bool admin = true,
      List<Portfolio>? portfolios,
      String? search,
      String language = 'en',
      Size size = const Size(1300, 900),
      bool dark = false}) async {
    bloc = _Bloc(_Client(admin), search);
    bloc.portfolios.add(portfolios ?? [_portfolio('Omu&Co'), _portfolio('鄺玲玲', applications: 3, groups: 1)]);
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      locale: Locale(language),
      theme: dark ? buildTheme(flexSchemeDark, FHColors.dark) : buildTheme(flexSchemeLight, FHColors.light),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: BlocProvider<PortfolioBloc>(
            creator: (_, _) => bloc, child: const SingleChildScrollView(child: PortfolioListWidget())),
      ),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String id) async {
    await tester.ensureVisible(_id(id));
    await tester.tap(_id(id), warnIfMissed: false);
    await tester.pumpAndSettle();
  }

  Future<void> type(WidgetTester tester, String name) async {
    await tester.enterText(find.descendant(of: _id('portfolio-confirm-name'), matching: find.byType(TextField)), name);
    await tester.pumpAndSettle();
  }

  testWidgets('each says how much is in it', (tester) async {
    await show(tester);
    Finder inChip(String id, String text) => find.descendant(of: _id(id), matching: find.text(text));
    expect(inChip('portfolio-applications-Omu&Co', '1 application'), findsOneWidget);
    expect(inChip('portfolio-groups-Omu&Co', '2 groups'), findsOneWidget);
    expect(inChip('portfolio-applications-鄺玲玲', '3 applications'), findsOneWidget);
    expect(inChip('portfolio-groups-鄺玲玲', '1 group'), findsOneWidget);
  });

  test('only how many are in each is asked for, not every application and group', () async {
    final server = _Server();
    final bloc = PortfolioBloc(null, _ServedClient(server));
    addTearDown(bloc.dispose);
    final found = (await bloc.portfolioSearch.first).single;
    expect((found.applicationCount, found.groupCount), (4, 3));
    expect(server.asked.single.queryParameters, {'order': 'ASC', 'includeCounts': 'true'});
  });

  testWidgets('is only deleted once its own name is typed', (tester) async {
    await show(tester);
    await tap(tester, 'portfolio-delete-鄺玲玲');
    expect(find.textContaining('3 applications and 1 group go too'), findsOneWidget);
    expect(find.textContaining('So do its service accounts'), findsOneWidget);
    for (final wrong in ['', '鄺玲', 'Omu&Co']) {
      await type(tester, wrong);
      await tap(tester, 'portfolio-confirm-delete');
      await tester.testTextInput.receiveAction(TextInputAction.done);
      await tester.pumpAndSettle();
    }
    expect(bloc.deletes, isEmpty);

    await type(tester, '鄺玲玲');
    await tap(tester, 'portfolio-confirm-delete');
    expect(bloc.deletes, ['p-鄺玲玲']);
    expect(bloc.mrClient.said, ["Portfolio '鄺玲玲' deleted!"]);
    expect(_id('portfolio-delete-鄺玲玲'), findsNothing);
    expect(_id('portfolio-delete-Omu&Co'), findsOneWidget);
  });

  testWidgets('a name typed for one is not there when asked again, or for another', (tester) async {
    await show(tester);
    await tap(tester, 'portfolio-delete-Omu&Co');
    await type(tester, 'Omu&Co');
    await tap(tester, 'portfolio-delete-鄺玲玲');
    expect(_id('portfolio-confirm-delete'), findsOneWidget, reason: 'only one is asked about');
    await tap(tester, 'portfolio-delete-Omu&Co');
    await tap(tester, 'portfolio-confirm-delete');
    expect(bloc.deletes, isEmpty);
  });

  testWidgets('a refused delete says why and can be tried again, and a slow one is only sent once', (tester) async {
    await show(tester);
    await tap(tester, 'portfolio-delete-Omu&Co');
    await type(tester, 'Omu&Co');
    bloc.refuses = StateError('kwong pastry is closed');
    await tap(tester, 'portfolio-confirm-delete');
    expect(bloc.mrClient.errors, hasLength(1));
    expect(bloc.mrClient.said, isEmpty);

    bloc.refuses = null;
    bloc.deletes.clear();
    final done = Completer<void>();
    bloc.slow = done.future;
    await tap(tester, 'portfolio-confirm-delete');
    await tap(tester, 'portfolio-confirm-delete');
    expect(bloc.deletes, ['p-Omu&Co']);
    done.complete();
    await tester.pumpAndSettle();
    expect(bloc.mrClient.said, hasLength(1));
  });

  testWidgets('asking about another during a slow delete leaves the question and what was typed', (tester) async {
    await show(tester);
    await tap(tester, 'portfolio-delete-Omu&Co');
    await type(tester, 'Omu&Co');
    final done = Completer<void>();
    bloc
      ..slow = done.future
      ..refuses = StateError('kwong pastry is closed');
    await tap(tester, 'portfolio-confirm-delete');
    await tap(tester, 'portfolio-delete-鄺玲玲');
    done.complete();
    await tester.pumpAndSettle();
    expect(find.descendant(of: _id('portfolio-confirm-name'), matching: find.text('Omu&Co')), findsOneWidget);

    await tap(tester, 'portfolio-delete-鄺玲玲');
    expect(find.descendant(of: _id('portfolio-confirm-name'), matching: find.text('Omu&Co')), findsNothing);
    expect(find.textContaining('3 applications and 1 group go too'), findsOneWidget, reason: 'it can be asked about now');
  });

  testWidgets('only a superuser can change them', (tester) async {
    await show(tester, admin: false);
    expect(_id('portfolio-applications-Omu&Co'), findsOneWidget);
    expect(_id('portfolio-edit-Omu&Co'), findsNothing);
    expect(_id('portfolio-delete-Omu&Co'), findsNothing);
  });

  testWidgets('there is a field to find one only above ten, which starts with what the address says', (tester) async {
    final ten = [for (var i = 0; i < 10; i++) _portfolio('Chago $i')];
    await show(tester, portfolios: ten, search: 'fiona');
    expect(_id('portfolio-find'), findsNothing);
    expect(_id('portfolio-edit-Chago 9'), findsOneWidget, reason: 'nothing is hidden without a field that says why');

    bloc.portfolios.add([...ten, _portfolio('Fiona')]);
    await tester.pumpAndSettle();
    expect(_id('portfolio-edit-Fiona'), findsOneWidget);
    expect(_id('portfolio-edit-Chago 9'), findsNothing);
    // the end of its name and the start of its description
    await tester.enterText(find.byType(TextField), 'fiona fiona');
    await tester.pumpAndSettle();
    expect(_id('portfolio-edit-Fiona'), findsNothing);
    await tester.enterText(find.byType(TextField), 'nobody');
    await tester.pumpAndSettle();
    expect(find.text('No portfolio matches "nobody"'), findsOneWidget);
  });

  testWidgets('deleting is asked about in Chinese', (tester) async {
    await show(tester, language: 'zh', portfolios: [Portfolio(id: 'p', name: '鄺玲玲', description: '小籠包', version: 1)]);
    await tap(tester, 'portfolio-delete-鄺玲玲');
    final english = tester.widgetList<Text>(find.byType(Text)).map((t) => t.data ?? '').where(RegExp('[A-Za-z]{2,}').hasMatch);
    expect(english, isEmpty);
  });

  for (final dark in [false, true]) {
    testWidgets('fits a phone with the question open${dark ? ', in dark' : ''}', (tester) async {
      await show(tester, size: const Size(390, 844), dark: dark);
      await tap(tester, 'portfolio-delete-Omu&Co');
      expect(tester.takeException(), isNull);
      expect(tester.getRect(_id('portfolio-confirm-delete')).right, lessThan(390));
    });
  }
}
