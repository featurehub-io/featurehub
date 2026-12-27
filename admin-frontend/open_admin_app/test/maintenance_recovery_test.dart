import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/api/web_interface/url_handler.dart';
import 'package:openapi_dart_common/openapi.dart';

/// a browser that keeps the session it is given
class _Browser implements AbstractWebInterface {
  String? token;

  @override
  String? getStoredAuthToken() => token;

  @override
  void setStoredAuthToken(String token) => this.token = token;

  @override
  void clearStoredAuthToken() => token = null;

  @override
  void setOrigin() {}

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Server implements HttpClientAdapter {
  bool maintenance = true;
  bool knowsSession = true;
  final asked = <String>[];

  @override
  Future<ResponseBody> fetch(RequestOptions options, Stream<List<int>>? body, Future<void>? cancelFuture) async {
    final path = options.uri.path;
    asked.add(path);
    ResponseBody answer(int status, Object body, [Map<String, List<String>> headers = const {}]) =>
        ResponseBody.fromString(jsonEncode(body), status, headers: {
          'content-type': ['application/json'],
          ...headers
        });
    if (maintenance) {
      return answer(503, 'back soon', {
        'retry-after': ['60']
      });
    }
    if (path.endsWith('/initialize')) {
      return answer(200, {
        'organization': {'name': 'omu&co', 'id': 'omu'},
        'providers': ['local'],
        'providerInfo': {},
        'capabilityInfo': {'trackingId': '', 'copy-strategies': 'true', 'scim': 'true'},
      });
    }
    if (path.endsWith('/person/self')) {
      return knowsSession
          ? answer(200, {
              'id': {'id': 'ling'},
              'name': 'Ling',
              'email': 'ling@omuandco.example',
              'groups': [],
            })
          : answer(401, {});
    }
    return answer(200, []);
  }

  @override
  void close({bool force = false}) {}
}

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();
  late _Server server;
  late _Browser browser;
  late AbstractWebInterface before;

  setUp(() {
    server = _Server();
    before = ManagementRepositoryClientBloc.webInterface;
    ManagementRepositoryClientBloc.webInterface = browser = _Browser();
  });
  tearDown(() => ManagementRepositoryClientBloc.webInterface = before);

  Future<(ManagementRepositoryClientBloc, List<RouteSlot>)> open() async {
    final bloc = ManagementRepositoryClientBloc(basePathUrl: 'http://kwong.test');
    (bloc.apiClient.apiClientDelegate as DioClientDelegate).client.httpClientAdapter = server;
    final slots = <RouteSlot>[];
    bloc.siteInitialisedStream.listen(slots.add);
    await pumpEventQueue();
    return (bloc, slots);
  }

  Future<void> comeBack(ManagementRepositoryClientBloc bloc) async {
    server.maintenance = false;
    await bloc.checkMaintenanceRecovery();
    await pumpEventQueue();
  }

  for (final (description, token, known, slot) in [
    ('with nobody signed in', null, false, RouteSlot.login),
    ('with a session the server no longer knows', 'kwong', false, RouteSlot.login),
    ('with a session it still knows', 'kwong', true, RouteSlot.portfolio),
  ]) {
    test('a page opened during maintenance knows what the server can do once it is back: $description', () async {
      browser.token = token;
      server.knowsSession = known;
      final (bloc, slots) = await open();
      expect(bloc.inMaintenanceMode, isTrue);
      expect(bloc.identityProviders.copyStrategiesSupported, isFalse);

      await comeBack(bloc);
      expect(bloc.inMaintenanceMode, isFalse);
      expect(bloc.identityProviders.copyStrategiesSupported, isTrue);
      expect(bloc.identityProviders.scimSupported, isTrue);
      expect(slots.last, slot);
      expect(browser.token, known ? token : null);
    });
  }

  test('a page that was open before maintenance goes on where it was, without starting up again', () async {
    server.maintenance = false;
    browser.token = 'kwong';
    final (bloc, slots) = await open();
    expect(slots.last, RouteSlot.portfolio);

    server.maintenance = true;
    await bloc.requestOwnDetails(routeChange: false);
    await pumpEventQueue();
    expect(slots.last, RouteSlot.maintenance);

    server.asked.clear();
    await comeBack(bloc);
    expect(slots.last, RouteSlot.portfolio);
    expect(server.asked.where((p) => p.endsWith('/initialize')), isEmpty);
  });
}
