import 'dart:async';
import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

// The portfolio dialog waits for the server's answer: it closes and says it saved only if it did.

/// answers a save with [status], once [hold] lets it, and any search with no portfolios
class _Server implements HttpClientAdapter {
  int status = 200;
  Completer<void>? hold;
  final saves = <String>[];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<List<int>>? body, Future<void>? cancelFuture) async {
    final json = {Headers.contentTypeHeader: [Headers.jsonContentType]};
    if (options.method == 'GET') return ResponseBody.fromString('[]', 200, headers: json);
    final sent = jsonDecode(utf8.decode(await body!.expand((b) => b).toList())) as Map<String, dynamic>;
    saves.add('${options.method} ${sent['name']}/${sent['description']}');
    await hold?.future;
    return ResponseBody.fromString(
        status == 200 ? jsonEncode({'id': 'p-omu', 'name': sent['name'], 'version': 2}) : '', status,
        headers: json);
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
    errors.add('${(e as ApiException).code}');
  }

  @override
  Future<void> refreshPortfolios() async {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _Server server;
  late _Client client;
  late PortfolioBloc bloc;

  Future<void> show(WidgetTester tester, {Portfolio? portfolio}) async {
    server = _Server();
    client = _Client(server);
    bloc = PortfolioBloc(null, client);
    addTearDown(bloc.dispose);
    await tester.pumpWidget(MaterialApp(
        home: Scaffold(
            body: ValueListenableBuilder(
                valueListenable: client.open,
                builder: (_, open, _) => open
                    ? PortfolioUpdateDialogWidget(bloc: bloc, portfolio: portfolio)
                    : const SizedBox.shrink()))));
    await tester.pumpAndSettle(const Duration(milliseconds: 400));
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
}
