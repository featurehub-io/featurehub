import 'package:dio/dio.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/admin-ui-reload/admin_ui_reload_widget.dart';

Headers _minimum(String? level) => Headers.fromMap({
      if (level != null) AdminUiLevelCheck.minimumHeader: [level]
    });

/// answers every request with the status and minimum level it is told to, and records the requests
class _Server implements HttpClientAdapter {
  final requests = <RequestOptions>[];
  int status = 200;
  String? minimum;

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<List<int>>? body,
      Future<void>? cancelFuture) async {
    requests.add(options);
    return ResponseBody.fromString('kwong', status, headers: {
      if (minimum != null) AdminUiLevelCheck.minimumHeader: [minimum!]
    });
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  late Map<String, String> tab;
  late int reloads;

  /// the page as it is after being loaded in the same browser tab
  AdminUiLevelCheck page(int level) => AdminUiLevelCheck(
      level: level,
      read: (key) => tab[key],
      write: (key, value) => tab[key] = value,
      reload: () => reloads++);

  setUp(() {
    tab = {};
    reloads = 0;
  });

  test('a page the server works with carries on', () {
    final check = page(2);
    for (final minimum in [null, '1', '2', '', 'chago']) {
      check.seen(_minimum(minimum));
      expect(check.current, AdminUiReload.notNeeded, reason: '$minimum');
    }
    expect(tab, isEmpty);
  });

  test('a page that is too old needs a reload, whatever other servers say', () {
    final check = page(2);
    check.seen(_minimum('3'));
    expect(check.current, AdminUiReload.needed);
    check.seen(_minimum('2'));
    check.seen(_minimum('3'));
    check.seen(_minimum(null));
    expect(check.current, AdminUiReload.needed);
  });

  test('reloading to a new page is the end of it', () {
    page(2).seen(_minimum('3'));
    final reloaded = page(3)..seen(_minimum('3'));
    expect(reloaded.current, AdminUiReload.notNeeded);
  });

  test('getting the same old page again is noticed, until a later upgrade', () {
    page(2).seen(_minimum('3'));
    expect((page(2)..seen(_minimum('3'))).current, AdminUiReload.didNotHelp);
    expect((page(3)..seen(_minimum('4'))).current, AdminUiReload.needed);
  });

  group('requests', () {
    late _Server server;
    late Dio dio;
    late ManagementRepositoryClientBloc bloc;

    setUp(() {
      TestWidgetsFlutterBinding.ensureInitialized();
      server = _Server();
      bloc = ManagementRepositoryClientBloc(basePathUrl: 'http://kwong.test');
      dio = Dio()..httpClientAdapter = server;
      bloc.addInterceptorToDio(dio);
    });

    test('say which level this page is, with the request id', () async {
      await dio.get('http://kwong.test/mr-api/tofu');
      expect(server.requests.single.headers['baggage'],
          matches(RegExp('^x-fh-reqid=\\d+,x-fh-admin-ui=$adminUiLevel\$')));
      expect(bloc.adminUiLevelCheck.current, AdminUiReload.notNeeded);
    });

    test('an answer that needs a newer page is noticed', () async {
      server.minimum = '${adminUiLevel + 1}';
      await dio.get('http://kwong.test/mr-api/tofu');
      expect(bloc.adminUiLevelCheck.current, AdminUiReload.needed);
    });

    test('so is a save refused because of it', () async {
      server.minimum = '${adminUiLevel + 1}';
      server.status = 412;
      await expectLater(dio.put('http://kwong.test/mr-api/tofu'),
          throwsA(isA<DioException>()));
      expect(bloc.adminUiLevelCheck.current, AdminUiReload.needed);
    });
  });

  group('the message', () {
    Future<void> show(WidgetTester tester, AdminUiLevelCheck check) =>
        tester.pumpWidget(MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            builder: (context, child) =>
                AdminUiReloadWidget(check: check, child: child!),
            home: Scaffold(
                body: Builder(
                    builder: (context) => TextButton(
                        onPressed: () => showDialog(
                            context: context,
                            builder: (_) => const AlertDialog(
                                content: TextField(autofocus: true))),
                        child: const Text('edit'))))));

    testWidgets('covers an open dialog, keeping what was typed in view',
        (tester) async {
      final check = page(1);
      await show(tester, check);
      await tester.tap(find.text('edit'));
      await tester.pumpAndSettle();
      await tester.enterText(find.byType(TextField), 'always wonder');
      expect(find.text('FeatureHub has been upgraded'), findsNothing);

      check.seen(_minimum('2'));
      await tester.pumpAndSettle();
      expect(find.text('FeatureHub has been upgraded'), findsOneWidget);
      expect(find.text('always wonder'), findsOneWidget);
      expect(find.byType(TextField).hitTestable(), findsNothing);
      expect(tester.testTextInput.hasAnyClients, isFalse);

      // clicking outside the message doesn't dismiss it
      await tester.tapAt(const Offset(5, 5));
      await tester.pumpAndSettle();
      expect(find.text('FeatureHub has been upgraded'), findsOneWidget);

      expect(reloads, 0);
      await tester.tap(find.text('Reload'));
      expect(reloads, 1);
    });

    testWidgets('says when reloading did not help', (tester) async {
      page(1).seen(_minimum('2'));
      final check = page(1)..seen(_minimum('2'));
      await show(tester, check);
      await tester.pumpAndSettle();
      expect(find.text('This page is still out of date'), findsOneWidget);
      await tester.tap(find.text('Reload'));
      expect(reloads, 1);
    });
  });
}
