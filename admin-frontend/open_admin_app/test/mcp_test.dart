import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/ai_assistants_route.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/mcp/mcp_connections_bloc.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_controller.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_duration.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_skills.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_system_config_widget.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_bloc.dart';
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

  /// when set, a replace waits for it; [replaces] counts the ones begun
  Completer<void>? holdReplace;
  int replaces = 0;
  Object? failReplace;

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
    replaces++;
    if (holdReplace != null) await holdReplace!.future;
    if (failReplace != null) throw failReplace!;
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

SystemConfig _config(String key, Object? value, {int version = 1}) =>
    SystemConfig(key: key, encrypted: false, version: version, value: value);

/// every MCP setting, as the server sends them, with those in [changed] different
List<SystemConfig> _configs([Map<String, Object?> changed = const {}]) => [
      for (final e in {
        'mcp.access': 'EVERYONE',
        'mcp.session.max-ttl': 'P1D',
        'mcp.access-token.ttl': 'PT30M',
        'mcp.client-policy': 'ANY',
        'mcp.allowed-clients': <String>[],
        'mcp.allow-local-assistants': false,
        'mcp.trusted-app-schemes': <String>[],
        for (final group in mcpWriteSkills)
          for (final skill in group.skills) skill.key: true,
        ...changed,
      }.entries)
        _config(e.key, e.value)
    ];

Future<void> _pumpSettings(WidgetTester tester, _Client client, _McpApi api, _ConfigApi configApi,
        {void Function()? onGroupsMade}) =>
    _pump(
        tester,
        client,
        BlocProvider<SystemConfigBloc>(
            creator: (_, _) => _ConfigBloc(configApi, client),
            child: McpSystemConfigWidget(groupsController: () {
              onGroupsMade?.call();
              return McpAccessGroupsController(api, _PortfolioApi());
            })));

Future<void> _tap(WidgetTester tester, Finder finder) async {
  await tester.ensureVisible(finder);
  await tester.tap(finder);
  await tester.pumpAndSettle();
}

final _save = find.widgetWithText(FilledButton, 'Save');

bool _canSave(WidgetTester tester) => tester.widget<FilledButton>(_save).onPressed != null;

/// the settings the last save sent
Map<String, Object?> _sent(_ConfigApi api) => {for (final c in api.saved.last.configs) c.key: c.value};

bool? _ticked(WidgetTester tester, String id) =>
    tester.widget<CheckboxListTile>(find.descendant(of: _testId(id), matching: find.byType(CheckboxListTile))).value;

Finder _testId(String id) => find.byWidgetPredicate((w) => w is FHTestId && w.id == id);

class _ConfigApi implements SystemConfigServiceApi {
  final List<SystemConfig> configs;

  /// what each save sent
  final saved = <UpdatedSystemConfigs>[];

  Object? failSave;

  _ConfigApi(this.configs);

  @override
  Future<SystemConfigs> getSystemConfig({options, List<String>? filters}) async =>
      SystemConfigs(configs: configs);

  @override
  Future<SystemConfigs> createOrUpdateSystemConfigs(UpdatedSystemConfigs updatedSystemConfigs,
      {options}) async {
    if (failSave != null) throw failSave!;
    saved.add(updatedSystemConfigs);
    return SystemConfigs(configs: configs);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _ConfigBloc implements SystemConfigBloc {
  @override
  final SystemConfigServiceApi systemConfigServiceApi;
  @override
  final ManagementRepositoryClientBloc mrClient;

  _ConfigBloc(this.systemConfigServiceApi, this.mrClient);

  @override
  void dispose() {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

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

    test("a connection the browser's clock, a little ahead, thinks has just expired is still live", () {
      final now = DateTime.now();
      final session = _session('s9', 'Juad', endsIn: const Duration(seconds: -30));
      expect(mcpLive(session, now), isTrue);
      expect(mcpLive(_session('s10', 'Juad', endsIn: const Duration(minutes: -10)), now), isFalse);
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
    test('a stored duration is shown in the largest unit that gives a whole number', () {
      for (final (stored, amount, unit) in [
        ('P1D', '1', McpDurationUnit.days),
        ('PT24H', '1', McpDurationUnit.days),
        ('PT8H', '8', McpDurationUnit.hours),
        ('P1DT12H', '36', McpDurationUnit.hours),
        ('PT30M', '30', McpDurationUnit.minutes),
        ('PT300S', '5', McpDurationUnit.minutes),
        ('p1dt1h1m', '1501', McpDurationUnit.minutes),
        ('PT5M10.5S', '5', McpDurationUnit.minutes),
        // signs, which the server also reads
        ('+PT30M', '30', McpDurationUnit.minutes),
        ('PT1H-30M', '30', McpDurationUnit.minutes),
        ('-PT-30M', '30', McpDurationUnit.minutes),
        ('P+1DT-12H', '12', McpDurationUnit.hours),
      ]) {
        final shown = McpDurationInput.of(stored);
        expect((shown.amount, shown.unit), (amount, unit), reason: stored);
        expect(shown.value(stored), same(stored), reason: 'unchanged, so there is nothing to save');
      }
      for (final bad in ['', 'P', 'PT', 'P1DT', '1D', 'P1W', 'PT+M', '--PT1M', '+P', 'tofu', null]) {
        expect(mcpDurationSeconds(bad), isNull, reason: '$bad');
        expect(McpDurationInput.of(bad).amount, '');
      }
    });

    test('a length of time is saved as the server reads it, and only within what it accepts', () {
      expect(const McpDurationInput('7', McpDurationUnit.days).value('P1D'), 'P7D');
      expect(const McpDurationInput(' 8 ', McpDurationUnit.hours).value('P1D'), 'PT8H');
      expect(const McpDurationInput('45', McpDurationUnit.minutes).value('PT30M'), 'PT45M');
      expect(const McpDurationInput('24', McpDurationUnit.hours).value('P1D'), 'P1D', reason: 'the same length');

      bool ok(String amount, McpDurationUnit unit) =>
          McpDurationInput(amount, unit).within(const Duration(minutes: 5), const Duration(days: 30));
      expect(ok('5', McpDurationUnit.minutes), isTrue);
      expect(ok('30', McpDurationUnit.days), isTrue);
      expect(ok('4', McpDurationUnit.minutes), isFalse);
      expect(ok('31', McpDurationUnit.days), isFalse);
      for (final bad in ['', '0', '-1', '1.5', 'ling']) {
        expect(ok(bad, McpDurationUnit.days), isFalse, reason: bad);
      }
    });

    test('allowed assistants are one per line, so a metadata URL may have a comma in it', () {
      expect(mcpAllowedClients('claude.ai\n\n  chatgpt.com \nhttps://kwongpastry.example/client.json?a=1,2\n'),
          ['claude.ai', 'chatgpt.com', 'https://kwongpastry.example/client.json?a=1,2']);
      expect(mcpAllowedClients('  \n'), isEmpty);
    });

    test("allowed host names are lowercased, as the server only accepts them so, and so are a metadata URL's scheme and host, but not its path", () {
      expect(mcpAllowedClients('Claude.ai\nChatGPT.com\nHTTPS://KwongPastry.example/Client.json'),
          ['claude.ai', 'chatgpt.com', 'https://kwongpastry.example/Client.json']);
    });

    test('allowed assistants that are unchanged keep their value, so saving them sends nothing', () {
      final current = ['claude.ai', 'chatgpt.com'];
      expect(identical(mcpAllowedClientsValue(current, 'claude.ai\nchatgpt.com\n'), current), isTrue);
      expect(mcpAllowedClientsValue(current, 'claude.ai'), ['claude.ai']);
      expect(mcpAllowedClientsValue(null, 'kwongpastry.example'), ['kwongpastry.example']);
    });

    test('trusted app links are their schemes alone, lowercased, one per line or separated by commas or spaces', () {
      expect(mcpTrustedAppSchemes('cursor\n\n  VSCode \ncom.kwongpastry.app'), ['cursor', 'vscode', 'com.kwongpastry.app']);
      expect(mcpTrustedAppSchemes('cursor, vscode ormkorn'), ['cursor', 'vscode', 'ormkorn']);
      expect(mcpTrustedAppSchemes('cursor:\nvscode://\nCursor'), ['cursor', 'vscode'],
          reason: 'what follows the scheme is left out, and each is listed once');
      expect(mcpTrustedAppSchemes('  \n'), isEmpty);
    });

    test("a trusted app link must be a scheme that can be an app's link", () {
      for (final ok in ['cursor', 'vscode', 'com.kwongpastry.app', 'x-lingorm+app', '', 'cursor\nvscode:']) {
        expect(mcpTrustedAppSchemesProblem(ok), isFalse, reason: ok);
      }
      for (final bad in ['https', 'http://', 'javascript', '1password', 'kwong_pastry', 'cursor://anysphere', 'หลิงหลิง']) {
        expect(mcpTrustedAppSchemesProblem(bad), isTrue, reason: bad);
      }
    });

    test('a trusted app link stops a save only when it is changed to one that can\'t be an app\'s link', () {
      final stored = ['https', 'cursor'];
      expect(mcpTrustedAppSchemesBlocksSave(stored, 'https\ncursor'), isFalse,
          reason: 'a stored value the server would now refuse leaves other settings free to be saved');
      expect(mcpTrustedAppSchemesBlocksSave(stored, 'https\ncursor\nvscode'), isTrue);
      expect(mcpTrustedAppSchemesBlocksSave(['cursor'], 'cursor\nkwong_pastry'), isTrue);
      expect(mcpTrustedAppSchemesBlocksSave(['cursor'], 'cursor\nvscode'), isFalse);
      expect(mcpTrustedAppSchemesBlocksSave(null, 'k${'w' * 63}'), isFalse);
      expect(mcpTrustedAppSchemesBlocksSave(null, 'k${'w' * 64}'), isTrue,
          reason: 'a scheme over 64 characters would be cut short when stored with a sign-in');
    });

    test('trusted app links that are unchanged keep their value, so saving them sends nothing', () {
      final current = ['cursor', 'vscode'];
      expect(identical(mcpTrustedAppSchemesValue(current, 'cursor\nvscode:\n'), current), isTrue);
      expect(mcpTrustedAppSchemesValue(current, 'cursor'), ['cursor']);
      expect(mcpTrustedAppSchemesValue(null, 'Cursor'), ['cursor']);
    });

    testWidgets("with the allowlist, superusers list the app links they trust, warned that a browser's passes access to a website",
        (tester) async {
      final configs = [
        SystemConfig(key: 'mcp.client-policy', encrypted: false, version: 1, value: 'ALLOWLIST'),
        SystemConfig(key: 'mcp.allowed-clients', encrypted: false, version: 1, value: ['claude.ai']),
        SystemConfig(key: 'mcp.allow-local-assistants', encrypted: false, version: 1, value: true),
        SystemConfig(key: 'mcp.trusted-app-schemes', encrypted: false, version: 3, value: ['cursor']),
      ];
      final configApi = _ConfigApi(configs);
      await _pump(
          tester,
          client,
          BlocProvider<SystemConfigBloc>(
              creator: (_, _) => _ConfigBloc(configApi, client),
              child: McpSystemConfigWidget(groupsController: () => McpAccessGroupsController(api, _PortfolioApi()))));

      final field = find.descendant(of: _testId('mcp-trusted-app-schemes'), matching: find.byType(TextField));
      expect(field, findsOneWidget);
      expect(tester.widget<EditableText>(find.descendant(of: field, matching: find.byType(EditableText))).controller.text,
          'cursor');
      expect(find.textContaining('x-safari-https'), findsOneWidget);
      expect(find.textContaining('pass access on to a website'), findsOneWidget);
      expect(find.textContaining('localhost'), findsWidgets, reason: 'the switch is only for this computer');

      // a scheme that can't be an app's link is refused, and nothing is saved
      await tester.enterText(field, 'cursor\nhttps');
      await tester.pumpAndSettle();
      expect(_canSave(tester), isFalse);
      expect(find.text("Each line must be an app link's scheme alone, such as cursor: not http or https"), findsOneWidget);
      expect(configApi.saved, isEmpty);

      await tester.enterText(field, 'Cursor:\nvscode://');
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(FilledButton, 'Save'));
      await tester.pumpAndSettle();
      expect(configApi.saved, hasLength(1));
      final sent = configApi.saved.single.configs.singleWhere((c) => c.key == 'mcp.trusted-app-schemes');
      expect(sent.value, ['cursor', 'vscode']);
      expect(sent.version, 3);
      expect(configApi.saved.single.configs.map((c) => c.key), ['mcp.trusted-app-schemes'],
          reason: 'nothing else changed');
    });

    testWidgets('every kind of change has a checkbox, and unticking one saves only that', (tester) async {
      final configApi = _ConfigApi(_configs());
      await _pumpSettings(tester, client, api, configApi);

      for (final title in ['Set feature values', 'Set the value a strategy serves', 'Retire features and bring them back',
        'Create features', 'Edit feature names and descriptions']) {
        expect(find.text(title), findsOneWidget);
      }
      expect(find.text('All on'), findsOneWidget);
      expect(find.textContaining('already connected'), findsWidgets);
      expect(_canSave(tester), isFalse, reason: 'nothing has changed');
      expect(find.text('No unsaved changes'), findsOneWidget);

      await _tap(tester, _testId('mcp-skills-create-features'));
      expect(_ticked(tester, 'mcp-skills-create-features'), isFalse);
      expect(_ticked(tester, 'mcp-skills-all-changes'), isNull, reason: 'some are on');
      expect(find.text('4 of 5 on'), findsOneWidget);
      expect(find.text('You have unsaved changes'), findsOneWidget);

      await _tap(tester, _save);
      expect(_sent(configApi), {'mcp.skills.create-features': false});
      expect(_ticked(tester, 'mcp-skills-create-features'), isFalse);
      expect(_canSave(tester), isFalse);
    });

    testWidgets('making changes ticks every kind of change, then unticks them all and says nothing can be changed',
        (tester) async {
      final configApi = _ConfigApi(_configs({'mcp.skills.retire-features': false}));
      await _pumpSettings(tester, client, api, configApi);
      const nothing = "Assistants can't change anything, even with read and change access.";

      await _tap(tester, _testId('mcp-skills-all-changes'));
      expect(find.text('All on'), findsOneWidget);
      expect(find.text(nothing), findsNothing);

      await _tap(tester, _testId('mcp-skills-all-changes'));
      expect(find.text('All off'), findsOneWidget);
      expect(find.text(nothing), findsOneWidget);
      expect(find.text('Always on'), findsOneWidget, reason: 'looking things up stays on');

      await _tap(tester, _save);
      expect(_sent(configApi), {
        for (final key in ['feature-values', 'strategy-values', 'create-features', 'feature-details'])
          'mcp.skills.$key': false,
      }, reason: 'one that was off already is not sent');
    });

    testWidgets('a skill that has never been stored is shown on, as the server takes it to be', (tester) async {
      await _pumpSettings(tester, client, api, _ConfigApi(_configs({'mcp.skills.strategy-values': null})));
      expect(_ticked(tester, 'mcp-skills-strategy-values'), isTrue);
      expect(find.text('All on'), findsOneWidget);
      expect(_canSave(tester), isFalse);
    });

    testWidgets('a skill that only reads has a checkbox under looking things up, and is not one of the changes',
        (tester) async {
      final settings = {
        'mcp.skills.tofu': _config('mcp.skills.tofu', true),
        'mcp.skills.feature-values': _config('mcp.skills.feature-values', true),
      };
      await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
            body: SingleChildScrollView(
                child: StatefulBuilder(
                    builder: (context, setState) => McpSkillsEditor(
                        settings: settings,
                        onChanged: () => setState(() {}),
                        readSkills: [McpSkillInfo('mcp.skills.tofu', (_) => 'See the tofu', (_) => 'Silken or firm')])))),
      ));
      await _tap(tester, find.text('See the tofu'));
      expect(settings['mcp.skills.tofu']!.value, isFalse);
      expect(find.text('All on'), findsOneWidget);
    });

    testWidgets('without the skill settings, as from a server that has none, no changes are listed', (tester) async {
      await _pumpSettings(tester, client, api, _ConfigApi([_config('mcp.access', 'EVERYONE')]));
      expect(find.text('Look things up'), findsOneWidget);
      expect(find.text('Make changes'), findsNothing);
    });

    testWidgets('while nobody may connect only that choice is shown, and what was chosen before is kept', (tester) async {
      final configApi = _ConfigApi(_configs({'mcp.access': 'NONE', 'mcp.skills.create-features': false}));
      await _pumpSettings(tester, client, api, configApi);

      expect(find.textContaining("AI assistants can't connect"), findsOneWidget);
      for (final hidden in ['What assistants can do', 'Which assistants', 'Signing in again']) {
        expect(find.text(hidden), findsNothing);
      }

      await _tap(tester, find.text('Everyone'));
      for (final shown in ['What assistants can do', 'Which assistants', 'Signing in again']) {
        expect(find.text(shown), findsOneWidget);
      }
      expect(_ticked(tester, 'mcp-skills-create-features'), isFalse);

      await _tap(tester, _save);
      expect(_sent(configApi), {'mcp.access': 'EVERYONE'});
    });

    testWidgets('how long a connection lasts is a number and a unit, and one out of range is refused', (tester) async {
      final configApi = _ConfigApi(_configs());
      await _pumpSettings(tester, client, api, configApi);
      final amount = find.descendant(of: _testId('mcp-session-max-ttl'), matching: find.byType(TextField));

      await tester.enterText(amount, '31');
      await tester.pumpAndSettle();
      expect(find.text('Enter from 5 minutes to 30 days'), findsOneWidget);
      expect(_canSave(tester), isFalse);

      await tester.enterText(amount, '8');
      await tester.pumpAndSettle();
      await _tap(tester, _testId('mcp-session-max-ttl-unit'));
      await tester.tap(find.text('hours').last);
      await tester.pumpAndSettle();
      expect(find.text('Enter from 5 minutes to 30 days'), findsNothing);
      await _tap(tester, _save);
      expect(_sent(configApi), {'mcp.session.max-ttl': 'PT8H'});
    });

    testWidgets("a length out of range doesn't stop nobody being allowed to connect, once it is hidden, nor is it sent",
        (tester) async {
      final configApi = _ConfigApi(_configs());
      await _pumpSettings(tester, client, api, configApi);
      await tester.enterText(find.descendant(of: _testId('mcp-session-max-ttl'), matching: find.byType(TextField)), '99');
      await tester.pumpAndSettle();
      expect(_canSave(tester), isFalse);

      await _tap(tester, find.text('Nobody'));
      expect(_canSave(tester), isTrue);
      await _tap(tester, _save);
      expect(_sent(configApi), {'mcp.access': 'NONE'});
    });

    testWidgets('discarding puts back every setting and the groups', (tester) async {
      final configApi = _ConfigApi(_configs({'mcp.access': 'GROUPS', 'mcp.client-policy': 'ALLOWLIST'}));
      await _pumpSettings(tester, client, api, configApi);
      await _tap(tester, _testId('mcp-skills-feature-values'));
      await tester.enterText(
          find.descendant(of: _testId('mcp-allowed-clients'), matching: find.byType(TextField)), 'kwongpastry.example');
      await tester.enterText(find.descendant(of: _testId('mcp-session-max-ttl'), matching: find.byType(TextField)), '7');
      await _tap(tester, find.text('Add a group'));
      await _tap(tester, find.text('Khon Kaen: Uni').last);
      expect(_testId('mcp-group-scope-g-uni'), findsOneWidget);

      await _tap(tester, _testId('mcp-settings-discard'));
      expect(find.text('No unsaved changes'), findsOneWidget);
      expect(_ticked(tester, 'mcp-skills-feature-values'), isTrue);
      expect(find.text('kwongpastry.example'), findsNothing);
      expect(find.text('7'), findsNothing);
      expect(find.text('No groups are chosen, so nobody can connect.'), findsOneWidget);
      expect(configApi.saved, isEmpty);
      expect(api.replaces, 0);
    });

    testWidgets('headings stand out from the text around them', (tester) async {
      await _pumpSettings(tester, client, api, _ConfigApi(_configs({})));
      for (final heading in [
        'Who may connect', 'What assistants can do', 'Which assistants', 'Signing in again', // the sections
        'Look things up', 'Always on', 'What this includes', 'Make changes', 'All on',
        'In one environment', 'Across an application', 'Advanced',
      ]) {
        expect(tester.widget<Text>(find.text(heading)).style?.fontWeight, FontWeight.w500, reason: heading);
      }
      expect(tester.widget<Text>(find.text('Create features')).style?.fontWeight, FontWeight.w400);
    });

    testWidgets('Advanced looks like something to open, with its arrow in front, and opens', (tester) async {
      await _pumpSettings(tester, client, api, _ConfigApi(_configs({})));
      final title = find.text('Advanced');
      final arrow = find.descendant(
          of: find.ancestor(of: title, matching: find.byType(ExpansionTile)), matching: find.byIcon(Icons.expand_more));
      final primary = Theme.of(tester.element(title)).colorScheme.primary;
      expect(tester.widget<Text>(title).style?.color, primary);
      expect(IconTheme.of(tester.element(arrow)).color, primary);
      expect(tester.getRect(arrow).right, lessThanOrEqualTo(tester.getRect(title).left));
      expect(tester.getRect(title).left - tester.getRect(arrow).right, lessThan(12.0), reason: 'beside its title');

      expect(find.text('Each access token lasts'), findsNothing);
      await _tap(tester, title);
      expect(find.text('Each access token lasts'), findsOneWidget);
    });

    testWidgets("why Save is off is said beside it, when what is wrong is inside Advanced and that has been closed",
        (tester) async {
      await _pumpSettings(tester, client, api, _ConfigApi(_configs()));
      expect(_testId('mcp-settings-blocked'), findsNothing);
      await _tap(tester, find.text('Advanced'));
      await tester.enterText(find.descendant(of: _testId('mcp-access-token-ttl'), matching: find.byType(TextField)), '2');
      await tester.pumpAndSettle();
      await _tap(tester, find.text('Advanced'));
      expect(_testId('mcp-access-token-ttl'), findsNothing, reason: 'it is closed');
      expect(_canSave(tester), isFalse);
      expect(find.descendant(of: _testId('mcp-settings-blocked'),
          matching: find.textContaining('Each access token lasts')), findsOneWidget);

      await _tap(tester, _testId('mcp-settings-discard'));
      expect(_testId('mcp-settings-blocked'), findsNothing);
    });

    testWidgets('a failed save keeps what was changed, to try again', (tester) async {
      final configApi = _ConfigApi(_configs())..failSave = ApiException(500, 'chago');
      await _pumpSettings(tester, client, api, configApi);
      await _tap(tester, _testId('mcp-skills-create-features'));
      await _tap(tester, _save);
      expect(_ticked(tester, 'mcp-skills-create-features'), isFalse);
      expect(_canSave(tester), isTrue);

      configApi.failSave = null;
      await _tap(tester, _save);
      expect(_sent(configApi), {'mcp.skills.create-features': false});
    });

    testWidgets('trusted app links are only shown with the allowlist, as any assistant may connect without it', (tester) async {
      final configs = [
        SystemConfig(key: 'mcp.client-policy', encrypted: false, version: 1, value: 'ANY'),
        SystemConfig(key: 'mcp.trusted-app-schemes', encrypted: false, version: 1, value: ['cursor']),
      ];
      await _pump(
          tester,
          client,
          BlocProvider<SystemConfigBloc>(
              creator: (_, _) => _ConfigBloc(_ConfigApi(configs), client),
              child: McpSystemConfigWidget(groupsController: () => McpAccessGroupsController(api, _PortfolioApi()))));
      expect(_testId('mcp-trusted-app-schemes'), findsNothing);
    });

    testWidgets('assistants on people\'s own computers are allowed with a checkbox, which says why they can\'t be listed',
        (tester) async {
      final field = SystemConfig(key: 'mcp.allow-local-assistants', version: 1, encrypted: false, value: false);
      await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: McpAllowLocalAssistants(field: field)),
      ));

      expect(find.textContaining('localhost or a loopback address, such as Claude Code'), findsOneWidget);
      expect(find.textContaining('Cursor'), findsNothing, reason: 'its app links are trusted by scheme instead');
      expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isFalse);

      await tester.tap(find.byType(CheckboxListTile));
      await tester.pump();
      expect(field.value, isTrue);
      expect(tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value, isTrue);

      await tester.tap(find.byType(CheckboxListTile));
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

    testWidgets('a group is added with read only access as soon as it is chosen, and saved with the settings',
        (tester) async {
      final configApi = _ConfigApi(_configs({'mcp.access': 'GROUPS'}));
      await _pumpSettings(tester, client, api, configApi);
      expect(find.text('No groups are chosen, so nobody can connect.'), findsOneWidget);
      expect(_canSave(tester), isFalse, reason: 'nothing to save yet');

      await _tap(tester, find.text('Add a group'));
      await _tap(tester, find.text('Khon Kaen: Uni').last);
      expect(_testId('mcp-group-scope-g-uni'), findsOneWidget);
      expect(find.text('Uni'), findsOneWidget);
      expect(find.text('Khon Kaen'), findsOneWidget, reason: "the group's portfolio is under its name");
      final ids = tester.widgetList<FHTestId>(find.byType(FHTestId)).map((t) => t.id).toList();
      expect(ids, containsAll(['mcp-group-scope-g-uni', 'mcp-group-remove-g-uni']),
          reason: "a group's ids are by its id, as two portfolios can have groups of the same name");

      await _tap(tester, _testId('mcp-skills-create-features'));
      await _tap(tester, _save);
      expect(api.replaced!.map((u) => '${u.groupId}=${u.maxScope}'), ['g-uni=McpScope.read']);
      expect(_sent(configApi), {'mcp.skills.create-features': false});
      expect(_canSave(tester), isFalse);
    });

    testWidgets('only the groups are sent when only they have changed', (tester) async {
      final configApi = _ConfigApi(_configs({'mcp.access': 'GROUPS'}));
      await _pumpSettings(tester, client, api, configApi);
      await _tap(tester, find.text('Add a group'));
      await _tap(tester, find.text('Khon Kaen: Uni').last);
      await _tap(tester, _save);
      expect(api.replaces, 1);
      expect(configApi.saved, isEmpty);
    });

    test('adding a group and removing it again is not a change, and discarding goes back to what was saved', () async {
      api.groups = [
        McpAccessGroup(groupId: 'g-uni', groupName: 'Uni', portfolioName: 'Khon Kaen', maxScope: McpScope.read)
      ];
      await controller.load();
      controller.add(controller.choice('g-tofu')!, McpScope.read);
      expect(controller.changed, isTrue);
      controller.remove('g-tofu');
      expect(controller.changed, isFalse);

      controller.setScope('g-uni', McpScope.full);
      expect(controller.changed, isTrue);
      controller.discard();
      expect(controller.changed, isFalse);
      expect(controller.chosen['g-uni']!.maxScope, McpScope.read);
    });

    testWidgets("groups added but not saved stay while who may connect is switched away from groups and back",
        (tester) async {
      var made = 0;
      await _pumpSettings(tester, client, api, _ConfigApi(_configs({'mcp.access': 'GROUPS'})),
          onGroupsMade: () => made++);
      await _tap(tester, find.text('Add a group'));
      await _tap(tester, find.text('Khon Kaen: Uni').last);

      await _tap(tester, find.text('Everyone'));
      expect(_testId('mcp-group-scope-g-uni'), findsNothing);
      await _tap(tester, find.text('Members of chosen groups'));

      expect(made, 1, reason: 'the same groups, not ones loaded again from the server');
      expect(_testId('mcp-group-scope-g-uni'), findsOneWidget);
      expect(_canSave(tester), isTrue, reason: 'still to be saved');
    });

    testWidgets("environment policies decide where assistants can make changes, so there is no setting for it here",
        (tester) async {
      await _pumpSettings(tester, client, api, _ConfigApi(_configs()));

      expect(find.textContaining("each environment's policy says whether assistants can make changes in it"),
          findsOneWidget);
      expect(_testId('mcp-production-writes'), findsNothing);
    });

    testWidgets("the groups aren't loaded until members of chosen groups is first chosen", (tester) async {
      var made = 0;
      await _pumpSettings(tester, client, api, _ConfigApi(_configs({'mcp.access': 'NONE'})), onGroupsMade: () => made++);
      expect(made, 0);
      expect(find.text('Add a group'), findsNothing);

      await _tap(tester, find.text('Members of chosen groups'));
      expect(made, 1);
      expect(find.text('Add a group'), findsOneWidget);
    });

    testWidgets("nothing can be changed while it saves, so nothing is sent unchecked or lost", (tester) async {
      final configApi = _ConfigApi(_configs({'mcp.access': 'GROUPS'}));
      await _pumpSettings(tester, client, api, configApi);
      await _tap(tester, find.text('Add a group'));
      await _tap(tester, find.text('Khon Kaen: Uni').last);
      final amount = find.descendant(of: _testId('mcp-session-max-ttl'), matching: find.byType(TextField));
      await tester.enterText(amount, '7');
      await tester.pumpAndSettle();

      api.holdReplace = Completer<void>();
      await tester.ensureVisible(_save);
      await tester.tap(_save);
      await tester.pump();
      // still being typed in, with a length that is too long
      tester.testTextInput.updateEditingValue(const TextEditingValue(text: '99'));
      await tester.tap(_testId('mcp-skills-create-features'), warnIfMissed: false);
      await tester.pump();
      expect(tester.widget<TextField>(amount).controller!.text, '7');
      expect(_ticked(tester, 'mcp-skills-create-features'), isTrue);

      api.holdReplace!.complete();
      await tester.pumpAndSettle();
      expect(_sent(configApi), {'mcp.session.max-ttl': 'P7D'});
      await _tap(tester, _testId('mcp-skills-create-features'));
      expect(_ticked(tester, 'mcp-skills-create-features'), isFalse, reason: 'it can be changed again');
    });

    testWidgets("saving can't be pressed again while it saves, and groups that can't be saved stop the settings too",
        (tester) async {
      final configApi = _ConfigApi(_configs({'mcp.access': 'EVERYONE'}));
      await _pumpSettings(tester, client, api, configApi);
      await _tap(tester, find.text('Members of chosen groups'));
      await _tap(tester, find.text('Add a group'));
      await _tap(tester, find.text('Khon Kaen: Uni').last);

      api.holdReplace = Completer<void>();
      await tester.ensureVisible(_save);
      await tester.tap(_save);
      await tester.pump();
      expect(_canSave(tester), isFalse, reason: 'it is saving');
      api.failReplace = ApiException(500, 'chago');
      api.holdReplace!.complete();
      await tester.pumpAndSettle();
      expect(api.replaces, 1);
      expect(find.text("The groups couldn't be saved. Try again."), findsOneWidget);
      expect(configApi.saved, isEmpty, reason: 'nothing else is saved either');
      expect(_canSave(tester), isTrue, reason: 'it can be tried again');

      api.failReplace = null;
      await _tap(tester, _save);
      expect(find.text("The groups couldn't be saved. Try again."), findsNothing);
      expect(_sent(configApi), {'mcp.access': 'GROUPS'});
    });
  });
}
