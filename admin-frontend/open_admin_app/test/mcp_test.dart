import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/ai_assistants_route.dart';
import 'package:open_admin_app/widgets/mcp/mcp_connections_bloc.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_controller.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_widget.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_system_config_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);
  final snackbars = <Widget?>[];
  final errors = <Object?>[];

  @override
  final ApiClient apiClient = ApiClient(basePath: 'https://omuandco.example/');

  @override
  late final ServerCapabilities identityProviders =
      ServerCapabilities(this, apiClient);

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;

  @override
  void removeOverlay() => overlay.value = null;

  @override
  void addSnackbar(Widget? content) => snackbars.add(content);

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle,
          bool showDetails = true,
          String messageBody = ''}) async =>
      errors.add(e);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

McpSession _session(String id, String client,
        {McpScope scope = McpScope.read,
        DateTime? revoked,
        McpEndReason? reason,
        Duration endsIn = const Duration(hours: 20),
        bool verified = true}) =>
    McpSession(
        id: id,
        personId: 'p-$id',
        personName: 'Lingling Kwong',
        personEmail: 'ling@omuandco.example',
        clientName: client,
        clientVerified: verified ? 'kwongpastry.example' : null,
        redirectHost: 'kwongpastry.example',
        redirectVerified: verified,
        scope: scope,
        loginProvider: 'local',
        whenCreated: DateTime.now().subtract(const Duration(hours: 4)),
        expiresAt: DateTime.now().add(endsIn),
        whenRevoked: revoked,
        revokeReason: reason);

class _McpApi implements McpSessionServiceApi {
  List<McpSession> own = [_session('s1', 'Chago')];
  List<McpSession> all = [
    _session('s1', 'Chago'),
    _session('s2', 'Fiona', scope: McpScope.full)
  ];
  List<McpAccessGroup> groups = [];
  final calls = <String>[];
  List<McpAccessGroupUpdate>? replaced;
  Object? failGroups;

  @override
  Future<List<McpSession>> listOwnMcpSessions({options}) async {
    calls.add('own');
    return own;
  }

  @override
  Future<List<McpSession>> listAllMcpSessions({options}) async {
    calls.add('all');
    return all;
  }

  @override
  Future<void> revokeMcpSession(String sessionId, {options}) async {
    calls.add('revoke $sessionId');
    own = own
        .map((s) => s.id == sessionId
            ? _session(s.id, s.clientName,
                revoked: DateTime.now(), reason: McpEndReason.REVOKED)
            : s)
        .toList();
  }

  @override
  Future<List<McpAccessGroup>> getMcpAccessGroups({options}) async {
    if (failGroups != null) throw failGroups!;
    return groups;
  }

  @override
  Future<List<McpAccessGroup>> replaceMcpAccessGroups(
      List<McpAccessGroupUpdate> updates,
      {options}) async {
    replaced = updates;
    return [
      for (final u in updates)
        McpAccessGroup(
            groupId: u.groupId,
            groupName: 'saved ${u.groupId}',
            portfolioName: 'Isaan',
            maxScope: u.maxScope)
    ];
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _PortfolioApi implements PortfolioServiceApi {
  @override
  Future<List<Portfolio>> findPortfolios(
          {options,
          bool? includeGroups,
          bool? includeApplications,
          SortOrder? order,
          String? filter,
          String? parentPortfolioId}) async =>
      [
        Portfolio(id: 'isaan', name: 'Isaan', version: 1, groups: [
          Group(id: 'g-tofu', name: 'Tofu', version: 1, portfolioId: 'isaan'),
          Group(id: 'g-juad', name: 'Juad', version: 1, portfolioId: 'isaan'),
        ]),
        Portfolio(id: 'khon-kaen', name: 'Khon Kaen', version: 1, groups: [
          Group(id: 'g-uni', name: 'Uni', version: 1, portfolioId: 'khon-kaen'),
        ]),
      ];

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Future<void> _pump(WidgetTester tester, _Client client, Widget page) async {
  tester.view.physicalSize = const Size(2000, 1600);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(BlocProvider<ManagementRepositoryClientBloc>(
      creator: (_, _) => client,
      child: MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: Stack(children: [
            SingleChildScrollView(child: page),
            ValueListenableBuilder(
                valueListenable: client.overlay,
                builder: (context, overlay, _) =>
                    overlay?.call(context) ?? const SizedBox.shrink()),
          ]),
        ),
      )));
  await tester.pumpAndSettle();
}

Future<void> _pumpConnections(
        WidgetTester tester, _Client client, _McpApi api,
        {bool everyone = false}) =>
    _pump(
        tester,
        client,
        BlocProvider<McpConnectionsBloc>(
            creator: (_, _) =>
                McpConnectionsBloc(client, everyone: everyone, api: api),
            child: const AiAssistantsRoute()));

void main() {
  late _Client client;
  late _McpApi api;

  setUp(() {
    client = _Client();
    api = _McpApi();
  });

  group('connections', () {
    testWidgets('a person sees their own connections and where to connect',
        (tester) async {
      await _pumpConnections(tester, client, api);

      expect(api.calls, ['own']);
      expect(find.text('AI assistants'), findsOneWidget);
      expect(find.text('https://omuandco.example/mcp'), findsOneWidget);
      expect(find.textContaining('Chago'), findsOneWidget);
      expect(find.text('Read only'), findsOneWidget);
      // whose it is only matters on the page of everyone's
      expect(find.text('Person'), findsNothing);
    });

    testWidgets('the address is the one the server gives, when it gives one',
        (tester) async {
      client.identityProviders.capabilities = {
        'mcp': 'true',
        'mcp.address': 'https://flags.kwongpastry.example/isaan/mcp/omu-and-co'
      };
      await _pumpConnections(tester, client, api);

      expect(
          find.text('https://flags.kwongpastry.example/isaan/mcp/omu-and-co'),
          findsOneWidget);
      expect(find.text('https://omuandco.example/mcp'), findsNothing);
    });

    testWidgets('a superuser sees everyone\'s, with whose each is',
        (tester) async {
      await _pumpConnections(tester, client, api, everyone: true);

      expect(api.calls, ['all']);
      expect(find.text('AI assistant connections'), findsOneWidget);
      expect(find.text('Person'), findsOneWidget);
      expect(find.text('Read and change'), findsOneWidget);
      expect(find.textContaining('Lingling Kwong'), findsNWidgets(2));
      // the address is for connecting your own assistant
      expect(find.text('https://omuandco.example/mcp'), findsNothing);
    });

    testWidgets('an assistant whose sign-in site is not verified says so',
        (tester) async {
      api.own = [_session('s9', 'Ormkorn', verified: false)];
      await _pumpConnections(tester, client, api);

      expect(find.text('Ormkorn (name not verified)\n(site not verified)'), findsOneWidget);
    });

    testWidgets('an assistant whose name was not verified says so, even with a verified site',
        (tester) async {
      api.own = [
        _session('s10', 'Claude', verified: true)..clientVerified = null
      ];
      await _pumpConnections(tester, client, api);

      expect(find.text('Claude (name not verified)\nkwongpastry.example'), findsOneWidget);
    });

    testWidgets('disconnecting asks first, then ends it and shows why',
        (tester) async {
      await _pumpConnections(tester, client, api);

      await tester.tap(find.byTooltip('Disconnect Chago?'));
      await tester.pumpAndSettle();
      expect(api.calls, ['own'], reason: 'nothing happens before confirming');

      await tester.tap(find.text('Disconnect'));
      await tester.pumpAndSettle();

      expect(api.calls, ['own', 'revoke s1', 'own']);
      expect(client.snackbars, hasLength(1));
      expect(find.textContaining('disconnected'), findsOneWidget);
      // an ended connection can't be disconnected again
      expect(find.byTooltip('Disconnect Chago?'), findsNothing);
    });

    testWidgets('cancelling leaves it connected', (tester) async {
      await _pumpConnections(tester, client, api);

      await tester.tap(find.byTooltip('Disconnect Chago?'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();

      expect(api.calls, ['own']);
    });

    testWidgets('an expired connection has no disconnect button',
        (tester) async {
      api.own = [
        _session('s3', 'Kornaphat', endsIn: const Duration(hours: -1))
      ];
      await _pumpConnections(tester, client, api);

      expect(find.byTooltip('Disconnect Kornaphat?'), findsNothing);
      expect(find.textContaining('Expired'), findsOneWidget);
    });

    testWidgets('a connection ended for reusing its token says so',
        (tester) async {
      api.own = [
        _session('s4', 'Sirilak',
            revoked: DateTime.now(), reason: McpEndReason.REFRESH_REUSED)
      ];
      await _pumpConnections(tester, client, api);

      expect(find.textContaining('token reused'), findsOneWidget);
    });

    testWidgets('no connections', (tester) async {
      api.own = [];
      await _pumpConnections(tester, client, api);

      expect(find.text('No AI assistants are connected.'), findsOneWidget);
    });
  });

  test('a connection is read as the server sends it, with empty fields left out',
      () {
    // the server leaves out fields that are null, such as what an unverified assistant was verified as
    final session = McpSession.fromJson({
      'id': 's5',
      'personId': 'p-orm',
      'clientName': 'Abu Chicken Kwong',
      'redirectHost': '127.0.0.1',
      'redirectVerified': false,
      'scope': 'read',
      'loginProvider': 'local',
      'whenCreated': '2026-12-22T10:43:09.135512Z',
      'expiresAt': '2026-12-23T10:43:09.135512Z',
    });

    expect(session.clientVerified, isNull);
    expect(session.revokeReason, isNull);
    expect(session.scope, McpScope.read);
  });

  group('settings', () {
    test('durations the server accepts', () {
      for (final ok in ['P1D', 'PT8H', 'PT30M', 'P1DT12H', 'p30d', ' PT5M ', 'PT300S', 'PT90S', 'PT1.5S', 'P1DT1H1M1S']) {
        expect(mcpDurationValid(ok), isTrue, reason: ok);
      }
      for (final bad in ['', 'P', 'PT', 'P1DT', '1D', 'P1W', 'PT1.5H', 'PT1.S', 'PT5S1M', 'tofu', null]) {
        expect(mcpDurationValid(bad), isFalse, reason: '$bad');
      }
    });

    test('allowed assistants are one per line, or comma separated', () {
      expect(mcpAllowedClients('claude.ai\n\n  chatgpt.com , https://kwongpastry.example/client.json\n'),
          ['claude.ai', 'chatgpt.com', 'https://kwongpastry.example/client.json']);
      expect(mcpAllowedClients('  \n'), isEmpty);
    });

    test('allowed host names are lowercased, as the server only accepts them so, but a metadata URL is kept', () {
      expect(mcpAllowedClients('Claude.ai\nChatGPT.com\nhttps://KwongPastry.example/Client.json'),
          ['claude.ai', 'chatgpt.com', 'https://KwongPastry.example/Client.json']);
    });

    test('allowed assistants that are unchanged keep their value, so saving them sends nothing', () {
      final current = ['claude.ai', 'chatgpt.com'];
      expect(identical(mcpAllowedClientsValue(current, 'claude.ai\nchatgpt.com\n'), current), isTrue);
      expect(mcpAllowedClientsValue(current, 'claude.ai'), ['claude.ai']);
      expect(mcpAllowedClientsValue(null, 'kwongpastry.example'), ['kwongpastry.example']);
    });

    testWidgets('assistants on people\'s own computers are allowed with a switch, which says why they can\'t be listed',
        (tester) async {
      final field = SystemConfig(key: 'mcp.allow-local-assistants', version: 1, encrypted: false, value: false);
      await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: McpAllowLocalAssistants(field: field)),
      ));

      expect(find.textContaining('Claude Code, Cursor or VS Code'), findsOneWidget);
      expect(tester.widget<SwitchListTile>(find.byType(SwitchListTile)).value, isFalse);

      await tester.tap(find.byType(SwitchListTile));
      await tester.pump();
      expect(field.value, isTrue);
      expect(tester.widget<SwitchListTile>(find.byType(SwitchListTile)).value, isTrue);

      await tester.tap(find.byType(SwitchListTile));
      await tester.pump();
      expect(field.value, isFalse);
    });
  });

  group('access groups', () {
    late McpAccessGroupsController controller;

    setUp(() {
      controller = McpAccessGroupsController(api, _PortfolioApi());
    });

    test('offers every portfolio group, sorted, apart from those chosen',
        () async {
      api.groups = [
        McpAccessGroup(
            groupId: 'g-juad',
            groupName: 'Juad',
            portfolioId: 'isaan',
            portfolioName: 'Isaan',
            maxScope: McpScope.full)
      ];
      await controller.load();

      expect(controller.groups.map((g) => g.label),
          ['Isaan: Juad', 'Isaan: Tofu', 'Khon Kaen: Uni']);
      expect(controller.unchosen.map((g) => g.groupId), ['g-tofu', 'g-uni']);
      expect(controller.changed, isFalse);
    });

    test('a load that finishes after the page has gone, taking its controller with it, does nothing', () async {
      final loading = controller.load();
      controller.dispose();
      await loading;
      expect(controller.loaded, isTrue);
    });

    test("the organisation's superusers group can be chosen, though it is in no portfolio",
        () async {
      controller = McpAccessGroupsController(api, _PortfolioApi(),
          superusers: Group(id: 'g-super', name: 'Super Users', version: 1, admin: true));
      await controller.load();

      expect(controller.unchosen.map((g) => g.label), contains('Super Users'));
    });

    test('a chosen group outside any portfolio stays chosen and is listed',
        () async {
      api.groups = [
        McpAccessGroup(
            groupId: 'g-super',
            groupName: 'Super Users',
            maxScope: McpScope.read)
      ];
      await controller.load();

      expect(controller.choice('g-super')!.label, 'Super Users');
      expect(controller.chosen.keys, ['g-super']);
    });

    test('adding, changing and removing are saved together', () async {
      await controller.load();
      controller.add(controller.choice('g-tofu')!, McpScope.read);
      controller.add(controller.choice('g-uni')!, McpScope.read);
      controller.setScope('g-uni', McpScope.full);
      controller.remove('g-tofu');
      expect(controller.changed, isTrue);

      await controller.save();

      expect(api.replaced!.map((u) => '${u.groupId}=${u.maxScope}'),
          ['g-uni=McpScope.full']);
      // shows what the server kept
      expect(controller.chosen['g-uni']!.groupName, 'saved g-uni');
      expect(controller.changed, isFalse);
    });

    test('removing every group saves an empty list', () async {
      api.groups = [
        McpAccessGroup(
            groupId: 'g-uni',
            groupName: 'Uni',
            portfolioName: 'Khon Kaen',
            maxScope: McpScope.read)
      ];
      await controller.load();
      controller.remove('g-uni');
      await controller.save();

      expect(api.replaced, isEmpty);
    });

    test('setting the scope a group already has is not a change', () async {
      api.groups = [
        McpAccessGroup(
            groupId: 'g-uni',
            groupName: 'Uni',
            portfolioName: 'Khon Kaen',
            maxScope: McpScope.read)
      ];
      await controller.load();
      controller.setScope('g-uni', McpScope.read);

      expect(controller.changed, isFalse);
    });

    test('a failure to load is reported, not shown as no groups', () async {
      api.failGroups = ApiException(403, 'no');
      await controller.load();

      expect(controller.loaded, isFalse);
      expect(controller.error, isA<ApiException>());
    });

    testWidgets('a group is added from the list and saved', (tester) async {
      await _pump(tester, client,
          McpAccessGroupsWidget(controller: controller));

      expect(find.text('No groups are chosen, so nobody can connect.'),
          findsOneWidget);
      final save = find.widgetWithText(FilledButton, 'Save groups');
      expect(tester.widget<FilledButton>(save).onPressed, isNull,
          reason: 'nothing to save yet');

      await tester.tap(find.text('Choose a group'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Khon Kaen: Uni').last);
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(OutlinedButton, 'Add'));
      await tester.pumpAndSettle();

      expect(find.text('Khon Kaen: Uni'), findsOneWidget);
      await tester.tap(save);
      await tester.pumpAndSettle();

      expect(api.replaced!.map((u) => '${u.groupId}=${u.maxScope}'),
          ['g-uni=McpScope.read']);
    });
  });
}
