import 'dart:async';
import 'dart:convert';
import 'dart:math';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:logging/logging.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/application-strategies/application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/application-strategies/application_strategy_list.dart';
import 'package:open_admin_app/widgets/common/fh_remote_table.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/portfolio_strategy_bloc.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/portfolio_strategy_list.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:open_admin_app/widgets/user/list/list_users_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Valley implements StreamValley {
  @override
  Stream<String?> get globalRefresherStream => const Stream.empty();
  @override
  Stream<String?> get currentAppIdStream => Stream.value('a1');
  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream => Stream.value(
      [Application(id: 'a1', name: 'App', description: '', version: 1, environments: [], features: [])]);
  @override
  Stream<String?> get currentPortfolioIdStream => Stream.value('p1');
  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => Stream.value(currentPortfolio);
  @override
  ReleasedPortfolio get currentPortfolio => ReleasedPortfolio(
      portfolio: Portfolio(id: 'p1', name: 'Omu&Co', version: 1),
      currentPortfolioOrSuperAdmin: true,
      currentPortfolioFeatureCreator: false,
      currentPortfolioGroupManager: false,
      currentPortfolioStrategyEditor: false,
      currentPortfolioStrategyEditDelete: false);
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Capabilities implements ServerCapabilities {
  @override
  bool get hasLocal => false;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final StreamValley streamValley = _Valley();
  @override
  final ApiClient apiClient = ApiClient();
  @override
  final ServerCapabilities identityProviders = _Capabilities();
  @override
  bool get userHasAppStrategyCreationRoleInCurrentApplication => false;
  @override
  bool get userHasAppStrategyEditRoleInCurrentApplication => true;
  @override
  bool get userHasAppStrategyDeleteRoleInCurrentApplication => true;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

String _name(int i) => 'Person ${'$i'.padLeft(2, '0')}';

/// A server with [count] people, that answers at once unless [answer] says otherwise.
class _Users extends ListUsersBloc {
  int count;
  int atLeast = 0; // the fewest rows it returns, if it has them, however few are asked for
  final asked = <({int? size, int? from, String? filter, SortOrder? order, SearchPersonSortBy? by})>[];
  Future<void> Function(String? filter)? answer;

  _Users(this.count) : super(null, _Client());

  @override
  Future<SearchPersonResult> findPeople(int? pageSize, int? startAt,
      String? filter, SortOrder? sortOrder, PersonType personType,
      {SearchPersonSortBy? sortBy, bool? includeDeactivated, PersonStatus? status}) async {
    asked.add((size: pageSize, from: startAt, filter: filter, order: sortOrder, by: sortBy));
    await answer?.call(filter);
    final found = [
      for (var i = 1; i <= count; i++)
        if (filter == null || _name(i).toLowerCase().contains(filter))
          SearchPerson(
              id: 'p$i', name: _name(i), email: 'p$i@example.com', version: 1, groupCount: 1,
              status: PersonStatus.active, personType: PersonType.person)
    ];
    return SearchPersonResult(
        max: found.length,
        people: [],
        summarisedPeople: found.skip(startAt!).take(max(pageSize!, atLeast)).toList(),
        outstandingRegistrations: []);
  }
}

/// A server with 25 strategies, for the application or the portfolio asked about.
class _Strategies implements HttpClientAdapter {
  final asked = <Uri>[];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<List<int>>? body, Future<void>? cancelFuture) async {
    asked.add(options.uri);
    final query = options.uri.queryParameters;
    final page = int.parse(query['page'] ?? '0');
    final max = int.parse(query['max'] ?? '20');
    final found = [
      for (var i = 1; i <= 25; i++)
        if (_strategy(i).toLowerCase().contains(query['filter'] ?? '')) _strategy(i)
    ];
    if (query['sortOrder'] == 'DESC') found.setAll(0, found.reversed.toList());
    return ResponseBody.fromString(
        jsonEncode({
          'max': found.length,
          'page': page,
          'items': [
            for (final name in found.skip(page * max).take(max))
              {
                'strategy': {'id': name, 'name': name, 'attributes': []},
                'whenCreated': '2026-01-01T00:00:00Z',
                'whenUpdated': '2026-01-01T00:00:00Z',
                'updatedBy': {'email': 'ling@omu.co'},
                'usage': []
              }
          ]
        }),
        200,
        headers: {
          Headers.contentTypeHeader: [Headers.jsonContentType]
        });
  }

  @override
  void close({bool force = false}) {}
}

String _strategy(int i) => 'Tofu ${'$i'.padLeft(2, '0')}';

void main() {
  Future<void> show(WidgetTester tester, Widget page, {double width = 2400}) async {
    tester.view.physicalSize = Size(width, 2000);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      debugShowCheckedModeBanner: false,
      theme: myTheme,
      darkTheme: darkTheme,
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(body: SingleChildScrollView(child: page)),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> showUsers(WidgetTester tester, _Users users) => show(
      tester,
      BlocProvider<ListUsersBloc>(
          creator: (_, _) => users, child: const PersonListWidget()));

  List<String> shown(WidgetTester tester) => tester
      .widgetList<Text>(find.descendant(
          of: find.byType(DataTable),
          matching: find.textContaining(RegExp(r'^Person \d\d$'))))
      .map((t) => t.data!)
      .toList();

  List<String> people(int from, int to) =>
      [for (var i = from; i <= to; i++) _name(i)];

  Future<void> tapAnd(WidgetTester tester, Finder finder) async {
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  /// draws the scrollbar under the table, not the one of the row that has the page size
  void Function(Canvas) drawBar(WidgetTester tester) {
    final bar = find
        .descendant(
            of: find.byType(FHRemoteTable),
            matching: find.byWidgetPredicate((w) => w is CustomPaint && w.foregroundPainter is ScrollbarPainter))
        .first;
    return (canvas) => tester.widget<CustomPaint>(bar).foregroundPainter!.paint(canvas, tester.getSize(bar));
  }

  bool enabled(WidgetTester tester, IconData icon) =>
      tester.widget<IconButton>(find.widgetWithIcon(IconButton, icon)).onPressed !=
      null;

  testWidgets('the buttons go to the next, last, previous and first page',
      (tester) async {
    await showUsers(tester, _Users(25));
    expect(shown(tester), people(1, 10));
    expect(find.text('1–10 of 25'), findsOneWidget);
    expect(enabled(tester, Icons.chevron_left), isFalse);
    expect(enabled(tester, Icons.skip_previous), isFalse);

    await tapAnd(tester, find.byIcon(Icons.chevron_right));
    expect(shown(tester), people(11, 20));

    await tapAnd(tester, find.byIcon(Icons.skip_next));
    expect(shown(tester), people(21, 25));
    expect(find.text('21–25 of 25'), findsOneWidget);
    expect(enabled(tester, Icons.chevron_right), isFalse);
    expect(enabled(tester, Icons.skip_next), isFalse);

    await tapAnd(tester, find.byIcon(Icons.chevron_left));
    expect(shown(tester), people(11, 20));

    await tapAnd(tester, find.byIcon(Icons.skip_previous));
    expect(shown(tester), people(1, 10));
  });

  testWidgets('the people fit on a phone, before and after a page is changed', (tester) async {
    await show(tester, BlocProvider<ListUsersBloc>(creator: (_, _) => _Users(25), child: const PersonListWidget()),
        width: 390);
    expect(drawBar(tester), paintsNothing);
    await tapAnd(tester, find.byIcon(Icons.chevron_right));
    expect(drawBar(tester), paintsNothing);
  });

  testWidgets('the last page is full when the rows fill it', (tester) async {
    await showUsers(tester, _Users(20));
    await tapAnd(tester, find.byIcon(Icons.skip_next));
    expect(shown(tester), people(11, 20));
    expect(enabled(tester, Icons.chevron_right), isFalse);
  });

  testWidgets('a bigger page can be chosen, whatever the number of rows',
      (tester) async {
    await showUsers(tester, _Users(15));
    await tapAnd(tester, find.byIcon(Icons.chevron_right));
    await tapAnd(tester, find.byType(DropdownButton<int>));
    await tapAnd(tester, find.text('20').last);
    expect(shown(tester), people(1, 15));
  });

  testWidgets('a server that returns more rows than the page holds',
      (tester) async {
    await showUsers(tester, _Users(25)..atLeast = 20);
    expect(shown(tester), people(1, 10));
    await tapAnd(tester, find.byIcon(Icons.chevron_right));
    expect(shown(tester), people(11, 20));
  });

  testWidgets('rows that go while a later page is shown: the last page is shown',
      (tester) async {
    final users = _Users(25);
    await showUsers(tester, users);
    await tapAnd(tester, find.byIcon(Icons.skip_next));
    users.count = 12;
    await tapAnd(tester, find.text('Name'));
    expect(shown(tester), people(11, 12));

    users.count = 0;
    await tapAnd(tester, find.text('Name'));
    expect(find.text('0–0 of 0'), findsOneWidget);
    expect(enabled(tester, Icons.chevron_left), isFalse);
  });

  testWidgets('a switch to dark recolours the rows, and stays on the page',
      (tester) async {
    final users = _Users(25);
    await showUsers(tester, users);
    await tapAnd(tester, find.byIcon(Icons.chevron_right));
    Color? info() => tester
        .widget<Text>(find.descendant(of: find.byType(DataTable), matching: find.text('Active')).first)
        .style
        ?.color;
    final light = info();
    final asked = users.asked.length;

    tester.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    addTearDown(tester.platformDispatcher.clearPlatformBrightnessTestValue);
    await tester.pumpAndSettle();

    expect(info(), isNot(light));
    expect(shown(tester), people(11, 20));
    expect(users.asked.length, asked);
  });

  testWidgets('sorting asks the server for the order', (tester) async {
    final users = _Users(5);
    await showUsers(tester, users);
    expect(users.asked.last.order, SortOrder.ASC);
    expect(users.asked.last.by, SearchPersonSortBy.name);

    await tapAnd(tester, find.text('Name'));
    expect(users.asked.last.order, SortOrder.DESC);

    await tapAnd(tester, find.text('Status'));
    expect(users.asked.last.order, SortOrder.ASC);
    expect(users.asked.last.by, SearchPersonSortBy.activationStatus);
  });

  Future<void> search(WidgetTester tester, String text) async {
    await tester.enterText(find.byType(TextField), text);
    await tester.pump(const Duration(milliseconds: 600)); // the debounce
  }

  testWidgets('searching goes back to the first page', (tester) async {
    await showUsers(tester, _Users(25));
    await tapAnd(tester, find.byIcon(Icons.skip_next));
    await search(tester, 'Person 0');
    await tester.pumpAndSettle();
    expect(shown(tester), people(1, 9));
  });

  testWidgets('an answer to an earlier search that arrives late is ignored',
      (tester) async {
    final users = _Users(25);
    await showUsers(tester, users);
    final slow = Completer<void>();
    users.answer = (filter) async {
      if (filter == 'person 0') await slow.future;
    };

    await search(tester, 'Person 0');
    expect(find.byType(CircularProgressIndicator), findsOneWidget);
    await search(tester, 'Person 25');
    await tester.pumpAndSettle();
    expect(shown(tester), people(25, 25));

    slow.complete();
    await tester.pumpAndSettle();
    tester.element(find.byType(PersonListWidget)).markNeedsBuild();
    await tester.pumpAndSettle();
    expect(shown(tester), people(25, 25));
  });

  testWidgets('a failure is shown and logged, and can be tried again', (tester) async {
    final users = _Users(25);
    await showUsers(tester, users);
    users.answer = (_) async => throw ApiException(500, 'broken');
    final logged = <LogRecord>[];
    final logs = Logger.root.onRecord.listen(logged.add);
    addTearDown(logs.cancel);
    await tapAnd(tester, find.byIcon(Icons.chevron_right));
    expect(find.byType(DataTable), findsNothing);
    expect(logged.single.message, contains('broken'));
    expect(logged.single.stackTrace, isNotNull);

    users.answer = null;
    await tapAnd(tester, find.text('Retry'));
    expect(shown(tester), people(11, 20));
  });

  testWidgets('leaving the page while it loads', (tester) async {
    final users = _Users(5);
    await showUsers(tester, users);
    final slow = Completer<void>();
    users.answer = (_) => slow.future;
    await search(tester, 'Person');
    await tester.pumpWidget(const SizedBox());
    slow.complete();
    await tester.pumpAndSettle();
    expect(tester.takeException(), isNull);
  });

  final lists = <String, (String, Widget Function(_Client))>{
    'application': (
      '/mr-api/application/a1/strategy',
      (client) => BlocProvider<ApplicationStrategyBloc>(
          creator: (_, _) => ApplicationStrategyBloc(client), child: const ApplicationStrategyList())
    ),
    'portfolio': (
      '/mr-api/portfolio/p1/strategy',
      (client) => BlocProvider<PortfolioStrategyBloc>(
          creator: (_, _) => PortfolioStrategyBloc(client), child: const PortfolioStrategyList())
    ),
  };
  for (final MapEntry(key: name, value: (path, list)) in lists.entries) {
    testWidgets('the $name strategies are asked for and shown a page at a time', (tester) async {
      final server = _Strategies();
      final client = _Client();
      client.apiClient.setAuthentication('bearerAuth', OAuth(accessToken: 'tofu'));
      (client.apiClient.apiClientDelegate as DioClientDelegate).client.httpClientAdapter = server;
      await show(tester, list(client));

      void showing(int from, int to, {required String of, bool descending = false}) {
        final names = [for (var i = from; i <= to; i++) _strategy(i)];
        expect(
            tester
                .widgetList<Text>(
                    find.descendant(of: find.byType(DataTable), matching: find.textContaining(RegExp(r'^Tofu \d\d$'))))
                .map((t) => t.data!),
            descending ? names.reversed : names);
        expect(find.text(of), findsOneWidget);
      }

      Map<String, String?> asked() {
        expect(server.asked.last.path, endsWith(path));
        final query = server.asked.last.queryParameters;
        return {for (final q in ['page', 'max', 'filter', 'sortOrder']) q: query[q]};
      }

      showing(1, 10, of: '1–10 of 25');
      expect(asked(), {'page': '0', 'max': '10', 'filter': null, 'sortOrder': 'ASC'});

      await tapAnd(tester, find.byIcon(Icons.skip_next));
      showing(21, 25, of: '21–25 of 25');
      expect(asked(), {'page': '2', 'max': '10', 'filter': null, 'sortOrder': 'ASC'});

      await tapAnd(tester, find.byType(DropdownButton<int>));
      await tapAnd(tester, find.text('20').last);
      showing(21, 25, of: '21–25 of 25');
      expect(asked(), {'page': '1', 'max': '20', 'filter': null, 'sortOrder': 'ASC'});

      await tapAnd(tester, find.byIcon(Icons.skip_previous));
      await tapAnd(tester, find.text('Name'));
      showing(6, 25, of: '1–20 of 25', descending: true);

      await tapAnd(tester, find.byIcon(Icons.chevron_right));
      await search(tester, 'Tofu 0');
      await tester.pumpAndSettle();
      showing(1, 9, of: '1–9 of 9', descending: true);
      expect(asked(), {'page': '0', 'max': '20', 'filter': 'tofu 0', 'sortOrder': 'DESC'});
    });

    for (final (width, shows) in [(3000.0, false), (1000.0, true)]) {
      testWidgets('the $name strategies ${shows ? 'have a scrollbar before anything is scrolled' : 'have no scrollbar'} '
          'on a page $width wide', (tester) async {
        final client = _Client();
        client.apiClient.setAuthentication('bearerAuth', OAuth(accessToken: 'tofu'));
        (client.apiClient.apiClientDelegate as DioClientDelegate).client.httpClientAdapter = _Strategies();
        await show(tester, list(client), width: width);
        expect(drawBar(tester), shows ? isNot(paintsNothing) : paintsNothing);
      });
    }
  }
}
