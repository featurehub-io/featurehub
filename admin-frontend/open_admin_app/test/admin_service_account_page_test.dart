import 'dart:convert';

import 'package:dio/dio.dart' show Options;
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:open_admin_app/config/route_handlers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:openapi_dart_common/openapi.dart';

/// The server, with two admin service accounts, each with a token that is about to expire. Revoking a token resolves
/// its notification.
class _Server extends ApiClient {
  final names = {'chago': 'Chago pipeline', 'tofu': 'Tofu pipeline'};
  final revoked = <String>{};

  Map<String, Object?> _token(String account) => {
        'id': 'token-$account',
        'name': 'deploy-$account',
        'hint': 'fhp_...x7Qa',
        'scopes': ['full'],
        'whenCreated': '2026-01-14T09:30:00Z',
        'whenExpires': '2099-01-14T09:30:00Z',
      };

  Map<String, Object?> _notice(String account) => {
        'id': 'notice-$account',
        'code': 'token.expiring',
        'severity': 'WARNING',
        'audience': 'SUPERADMIN',
        'subjectType': 'PAT',
        'subjectId': 'token-$account',
        'params': {
          'tokenName': 'deploy-$account',
          'tokenHint': 'fhp_...x7Qa',
          'expiresAt': '2099-01-14T09:30:00Z',
          'ownerId': account,
          'ownerName': names[account],
          'ownerType': 'SERVICEACCOUNT',
        },
        'whenCreated': '2026-12-22T00:00:00Z',
        'read': false,
      };

  @override
  Future<ApiResponse> invokeAPI(String path, Iterable<QueryParam> queryParams,
      Object? body, List<String> authNames, Options options) async {
    final open = names.keys.where((a) => !revoked.contains(a));
    final account =
        names.keys.where((a) => path.contains('/person/$a')).firstOrNull;
    final Object json;
    if (path.endsWith('/notifications')) {
      json = [for (final a in open) _notice(a)];
    } else if (account != null && path.contains('/access-tokens')) {
      if (options.method == 'DELETE') {
        revoked.add(account);
        return ApiResponse(204, {}, const Stream.empty());
      }
      json = [if (open.contains(account)) _token(account)];
    } else if (account != null) {
      json = {
        'id': {'id': account},
        'name': names[account],
        'version': 1,
        'groups': [],
      };
    } else {
      json = []; // portfolios and scopes
    }
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }
}

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);

  @override
  final _Server apiClient = _Server();

  @override
  late PersonServiceApi personServiceApi = PersonServiceApi(apiClient);

  @override
  late PortfolioServiceApi portfolioServiceApi = PortfolioServiceApi(apiClient);

  @override
  final PersonState personState = PersonState();

  @override
  late final ServerCapabilities identityProviders =
      ServerCapabilities(this, apiClient)
        ..capabilities = {
          'personal-access-tokens': 'true',
          'notifications': 'true'
        };

  @override
  int session = 1;

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;

  @override
  void removeOverlay() => overlay.value = null;

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle,
          bool showDetails = true,
          String messageBody = ''}) async =>
      fail('$e\n$s');

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  late _Client client;

  setUp(() => client = _Client());

  /// the account's page, as the router shows it
  Future<void> show(WidgetTester tester, String account) async {
    await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      // the test font is far wider than the real one, which the page's fixed width is for
      builder: (context, child) => MediaQuery(
          data: MediaQuery.of(context)
              .copyWith(textScaler: const TextScaler.linear(0.5)),
          child: child!),
      home: Scaffold(
        body: Stack(children: [
          SingleChildScrollView(
              child: RouteCreator().editAdminApiKey(client, params: {
            'id': [account]
          })),
          ValueListenableBuilder<WidgetBuilder?>(
              valueListenable: client.overlay,
              builder: (context, dialog, _) =>
                  dialog == null ? const SizedBox() : dialog(context)),
        ]),
      ),
    ));
    await settle(tester);
  }

  testWidgets('revoking the token the banner warns about clears the banner',
      (tester) async {
    tester.view.physicalSize = const Size(2000, 2000);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await show(tester, 'chago');
    expect(find.textContaining('The token "deploy-chago"'), findsOneWidget);

    await tester.ensureVisible(find.byIcon(Icons.block));
    await tester.pump();
    await tester.tap(find.byIcon(Icons.block));
    await settle(tester);
    await tester.tap(find.text('Revoke'));
    await settle(tester);

    expect(client.apiClient.revoked, {'chago'});
    expect(find.textContaining('The token "deploy-chago"'), findsNothing);
  });

  testWidgets(
      "going from one account's page to another's, as a notification does, shows the other",
      (tester) async {
    tester.view.physicalSize = const Size(2000, 2000);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await show(tester, 'chago');
    expect(find.text('Chago pipeline'), findsOneWidget);
    expect(find.text('deploy-chago'), findsOneWidget);

    await show(tester, 'tofu');

    expect(find.text('Tofu pipeline'), findsOneWidget);
    expect(find.text('deploy-tofu'), findsOneWidget);
    expect(find.textContaining('The token "deploy-tofu"'), findsOneWidget);
    expect(find.textContaining('deploy-chago'), findsNothing);
  });
}

/// the page's requests complete outside the test's clock
Future<void> settle(WidgetTester tester) async {
  for (var i = 0; i < 6; i++) {
    await tester.runAsync(pumpEventQueue);
    await tester.pump(const Duration(milliseconds: 100));
  }
}
