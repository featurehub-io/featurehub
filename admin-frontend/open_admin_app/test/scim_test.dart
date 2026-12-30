import 'dart:async';

import 'dart:convert';
import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/scim_route.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/scim/directory_group_mapping_dialog.dart';
import 'package:open_admin_app/widgets/scim/scim_bloc.dart';
import 'package:open_admin_app/widgets/scim/scim_token_dialogs.dart';
import 'package:openapi_dart_common/openapi.dart';

const _value = 'fhs_kwongpastryisaan0123456789';
const _base = 'https://flags.omuandco.example/scim/v2';

/// another superuser's change, made once, straight after whichever of the page's two loads (the SCIM config, the stored
/// settings' versions) is answered first
void Function()? _between;

void _afterRead() {
  final change = _between;
  _between = null;
  change?.call();
}

final _superusers = Group(id: 'g-super', name: 'Omu&Co Superusers', admin: true, version: 1);

class _PersonState implements PersonState {
  @override
  Group? personInSuperuserGroup() => _superusers;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);
  final snackbars = <Widget?>[];
  final errors = <Object?>[];

  @override
  final ApiClient apiClient = ApiClient(basePath: 'https://omuandco.example');

  @override
  PersonState personState = _PersonState();

  @override
  int session = 1;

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

ScimToken _token(String name, {DateTime? lastUsed}) => ScimToken(
    id: 'id-$name',
    name: name,
    hint: 'fhs_...$name',
    whenCreated: DateTime.utc(2026, 12, 1),
    whenExpires: DateTime.utc(2027, 12, 1),
    whenLastUsed: lastUsed);

class _ScimApi implements ScimServiceApi {
  ScimConfig config = ScimConfig(
      enabled: true,
      baseUrl: _base,
      baseUrlWarning: null,
      seatCap: 40,
      activeSeats: 12,
      allowSuperuserMapping: false,
      allowPortfolioAdminMapping: false,
      allowSuperuserEmailChange: false,
      tokens: [_token('Okta', lastUsed: DateTime.utc(2026, 12, 20))]);
  List<DirectoryGroup> groups = [];
  final calls = <String>[];
  ApiException? refuseMappings;
  ApiException? refuseCreate;

  /// while set, a mapping save isn't answered until it completes
  Completer<void>? holdMappings;

  /// the mappings' version each save was made from
  final mappingVersions = <int>[];

  @override
  // a new object each time, as from the server: the page must tell a reload from a change
  Future<ScimConfig> getScimConfig({options}) async {
    final read = ScimConfig.fromJson(jsonDecode(jsonEncode(config.toJson())) as Map<String, dynamic>);
    _afterRead();
    return read;
  }

  @override
  Future<CreatedScimToken> createScimToken(CreateScimToken request,
      {options}) async {
    calls.add('create ${request.name}');
    if (refuseCreate != null) throw refuseCreate!;
    config.tokens = [...config.tokens, _token(request.name)];
    return CreatedScimToken(
        id: 'id-${request.name}',
        name: request.name,
        hint: 'fhs_...',
        whenCreated: DateTime.now(),
        whenExpires: request.expiresAt!,
        token: _value);
  }

  @override
  Future<void> revokeScimToken(String tokenId, {options}) async {
    calls.add('revoke $tokenId');
    config.tokens = config.tokens.where((t) => t.id != tokenId).toList();
  }

  @override
  Future<DirectoryGroups> listDirectoryGroups(
      {options, String? filter, int? max, int? page}) async {
    calls.add('list filter=$filter page=$page');
    final found = groups
        .where((g) =>
            filter == null ||
            g.displayName.toLowerCase().contains(filter.toLowerCase()))
        .toList();
    return DirectoryGroups(
        total: found.length,
        groups: found.skip(page! * max!).take(max).toList());
  }

  @override
  Future<DirectoryGroup> setDirectoryGroupMappings(
      String directoryGroupId, DirectoryGroupMappings mappings,
      {options}) async {
    calls.add('map $directoryGroupId ${(mappings.groupIds.toList()..sort()).join(',')}');
    mappingVersions.add(mappings.version);
    await holdMappings?.future;
    if (refuseMappings != null) throw refuseMappings!;
    return groups.firstWhere((g) => g.id == directoryGroupId);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _ConfigApi implements SystemConfigServiceApi {
  final stored = <String, SystemConfig>{
    'scim.enabled': SystemConfig(key: 'scim.enabled', encrypted: false, version: 3, value: true),
    'scim.seat-cap': SystemConfig(key: 'scim.seat-cap', encrypted: false, version: 1, value: 40),
    'scim.mapping.allow-superuser':
        SystemConfig(key: 'scim.mapping.allow-superuser', encrypted: false, version: 2, value: true),
  };
  final saved = <List<UpdatedSystemConfig>>[];
  ApiException? refuse;
  Object? failRead;

  @override
  Future<SystemConfigs> getSystemConfig({options, List<String>? filters}) async {
    if (failRead != null) throw failRead!;
    final read = SystemConfigs(configs: stored.values.toList());
    _afterRead();
    return read;
  }

  @override
  Future<SystemConfigs> createOrUpdateSystemConfigs(
      UpdatedSystemConfigs configs,
      {options}) async {
    if (refuse != null) throw refuse!;
    saved.add(configs.configs);
    return SystemConfigs(configs: stored.values.toList());
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _PortfolioApi implements PortfolioServiceApi {
  /// while set, the portfolios aren't returned until it completes
  Completer<void>? held;
  Object? failure;

  @override
  Future<List<Portfolio>> findPortfolios(
      {options,
      bool? includeGroups,
      bool? includeApplications,
      SortOrder? order,
      String? filter,
      String? parentPortfolioId,
      bool? includeCounts}) async {
    await held?.future;
    if (failure != null) throw failure!;
    return [
        Portfolio(id: 'p-kwong', name: 'Kwong Pastry', version: 1, groups: [
          Group(id: 'g-bakers', name: 'Bakers', admin: false, portfolioId: 'p-kwong', version: 1),
          Group(id: 'g-kwong-admin', name: 'Kwong Pastry Administrators', admin: true, portfolioId: 'p-kwong', version: 1),
          Group(id: 'g-old', name: 'Char-siu', admin: false, portfolioId: 'p-kwong', version: 1,
              whenArchived: DateTime.utc(2026)),
        ]),
        Portfolio(id: 'p-isaan', name: 'Isaan', version: 1, groups: [
          Group(id: 'g-tasters', name: 'Tasters', admin: false, portfolioId: 'p-isaan', version: 1),
          Group(id: 'g-managers', name: 'Isaan Managers', admin: false, portfolioId: 'p-isaan', version: 1,
              portfolioRoles: {PortfolioGroupRoleType.GROUP_MEMBER_MANAGER}),
        ]),
      ];
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

DirectoryGroup _directoryGroup(String name,
        {List<MappedGroup> mapped = const [], int members = 3, int mappingsVersion = 0}) =>
    DirectoryGroup(
        id: 'dg-$name', displayName: name, memberCount: members, mappedGroups: mapped,
        mappingsVersion: mappingsVersion);

final _saveMappings = find.descendant(
    of: find.byType(DirectoryGroupMappingDialog), matching: find.widgetWithText(FilledButton, 'Save'));

Future<void> _pump(WidgetTester tester, _Client client, ScimBloc bloc,
    {Size size = const Size(2000, 2400), Locale? locale, double textScale = 1.0}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(BlocProvider<ManagementRepositoryClientBloc>(
      creator: (_, _) => client,
      child: MaterialApp(
        locale: locale,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        builder: (context, child) => MediaQuery(
            data: MediaQuery.of(context).copyWith(textScaler: TextScaler.linear(textScale)), child: child!),
        home: Scaffold(
          body: Stack(children: [
            SingleChildScrollView(
                child: BlocProvider<ScimBloc>(
                    creator: (_, _) => bloc, child: const ScimRoute())),
            ValueListenableBuilder(
                valueListenable: client.overlay,
                builder: (context, overlay, _) =>
                    overlay?.call(context) ?? const SizedBox.shrink()),
          ]),
        ),
      )));
  await tester.pumpAndSettle();
}

void main() {
  late _Client client;
  late _ScimApi api;
  late _ConfigApi configApi;
  late ScimBloc bloc;
  late _PortfolioApi portfolioApi;

  setUp(() {
    _between = null;
    client = _Client();
    api = _ScimApi();
    configApi = _ConfigApi();
    portfolioApi = _PortfolioApi();
  });

  // made when the page is, so it loads what each test has set up
  Future<void> pump(WidgetTester tester, {Size size = const Size(2000, 2400), Locale? locale, double textScale = 1.0}) {
    bloc = ScimBloc(client, api: api, configApi: configApi, portfolioApi: portfolioApi);
    return _pump(tester, client, bloc, size: size, locale: locale, textScale: textScale);
  }

  // laid out in full: not cut off with an ellipsis, and above the switch that follows it
  void expectWhole(WidgetTester tester, String text, {Finder? above}) {
    final found = find.text(text);
    expect(found, findsOneWidget);
    final paragraph = tester.renderObject<RenderParagraph>(found);
    expect(paragraph.didExceedMaxLines, isFalse, reason: '"$text" is cut off');
    if (above != null) {
      expect(tester.getRect(found).bottom, lessThanOrEqualTo(tester.getRect(above).top));
    }
  }

  for (final (what, locale, textScale, size, help) in [
    ('in English', null, 1.0, const Size(2000, 2400), 'The most active people and admin service accounts SCIM may bring you to. Empty for no cap.'),
    ('with the text enlarged', null, 2.0, const Size(2000, 2400),
        'The most active people and admin service accounts SCIM may bring you to. Empty for no cap.'),
    ('on a narrow window', null, 1.0, const Size(400, 2400),
        'The most active people and admin service accounts SCIM may bring you to. Empty for no cap.'),
    ('in Chinese, with the text enlarged', const Locale('zh'), 2.0, const Size(2000, 2400),
        'SCIM 最多可使活跃人员和管理员服务账号的总数达到的数量。留空表示无上限。'),
  ]) {
    testWidgets('the seat cap description is shown in full, $what', (tester) async {
      await pump(tester, locale: locale, textScale: textScale, size: size);
      expectWhole(tester, help, above: find.byType(SwitchListTile).at(1));
    });
  }

  testWidgets('a seat cap refusal is shown in full, with the text enlarged', (tester) async {
    await pump(tester, textScale: 2.0);
    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '0');
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    expectWhole(tester, 'A whole number of at least 1, or empty', above: find.byType(SwitchListTile).at(1));
  });

  testWidgets('the token name description is shown in full, with the text enlarged', (tester) async {
    await pump(tester, textScale: 2.0);
    await tester.tap(find.widgetWithText(FilledButton, 'Create SCIM token'));
    await tester.pumpAndSettle();
    expectWhole(tester, 'Which identity provider uses it, such as Okta');
  });

  testWidgets('the page shows the settings, the address, the seats and the tokens', (tester) async {
    api.config.baseUrlWarning = 'the site URL is a local address';
    await pump(tester);

    expect(find.text('User provisioning (SCIM)'), findsOneWidget);
    expect(find.text(_base), findsOneWidget);
    expect(find.text('the site URL is a local address'), findsOneWidget);
    expect(find.text('12 of 40 seats in use'), findsOneWidget);
    expect(find.text('Okta'), findsOneWidget);
    expect(find.text('fhs_...Okta'), findsOneWidget);
    final enabled = tester.widget<SwitchListTile>(find.widgetWithText(SwitchListTile, 'SCIM is on'));
    expect(enabled.value, isTrue);
    expect(tester.widget<SwitchListTile>(
        find.widgetWithText(SwitchListTile, 'Allow mapping to the superuser group')).value, isFalse);
  });

  testWidgets('with no cap, the seats say so', (tester) async {
    api.config.seatCap = null;
    configApi.stored.remove('scim.seat-cap');
    await pump(tester);
    expect(find.text('12 seats in use, no cap'), findsOneWidget);
  });

  for (final (active, cap, says) in [
    (0, null, '0 seats in use, no cap'),
    (1, null, '1 seat in use, no cap'),
    (0, 1, '0 of 1 seat in use'),
    (1, 1, '1 of 1 seat in use'),
    (1, 40, '1 of 40 seats in use'),
  ]) {
    testWidgets('$active active with ${cap ?? 'no'} cap is "$says"', (tester) async {
      api.config
        ..activeSeats = active
        ..seatCap = cap;
      // the page shows the cap that is stored
      if (cap == null) {
        configApi.stored.remove('scim.seat-cap');
      } else {
        configApi.stored['scim.seat-cap'] = SystemConfig(key: 'scim.seat-cap', encrypted: false, version: 1, value: cap);
      }
      await pump(tester);
      expect(find.text(says), findsOneWidget);
    });
  }

  testWidgets('saving sends only the settings changed on the page, at the versions loaded with it; an empty cap clears it',
      (tester) async {
    await pump(tester);

    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '');
    await tester.tap(find.widgetWithText(SwitchListTile, 'Allow mapping to portfolio administrator groups'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();

    final saved = {for (final c in configApi.saved.single) c.key: c};
    // allow-superuser is stored true while the page shows it false, but it wasn't changed here, so it isn't sent
    expect(saved.keys.toSet(), {'scim.seat-cap', 'scim.mapping.allow-portfolio-admin'});
    expect(saved['scim.seat-cap']!.value, isNull);
    expect(saved['scim.seat-cap']!.version, 1);
    expect(saved['scim.mapping.allow-portfolio-admin']!.value, isTrue);
    expect(saved['scim.mapping.allow-portfolio-admin']!.version, -1);
  });

  testWidgets("the switch for SCIM changing a superuser's email address shows the stored setting and saves it",
      (tester) async {
    api.config.allowSuperuserEmailChange = true;
    await pump(tester);
    final email = find.widgetWithText(SwitchListTile, "Allow changing a superuser's email address");
    expect(tester.widget<SwitchListTile>(email).value, isTrue);

    await tester.ensureVisible(email);
    await tester.tap(email);
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();

    final saved = {for (final c in configApi.saved.single) c.key: c};
    expect(saved.keys.toSet(), {'scim.allow-superuser-email-change'});
    expect(saved['scim.allow-superuser-email-change']!.value, isFalse);
  });

  testWidgets('a setting someone else changed after the page loaded is not put back', (tester) async {
    await pump(tester);
    // another superuser lowers the cap meanwhile
    configApi.stored['scim.seat-cap'] =
        SystemConfig(key: 'scim.seat-cap', encrypted: false, version: 2, value: 25);

    await tester.tap(find.widgetWithText(SwitchListTile, 'SCIM is on'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    expect(configApi.saved.single.map((c) => '${c.key}@${c.version}=${c.value}'), ['scim.enabled@3=false']);
  });

  testWidgets('a setting changed here that someone else changed after the page loaded is sent at the version loaded, '
      'so the server refuses it rather than losing their change', (tester) async {
    await pump(tester);
    configApi.stored['scim.seat-cap'] =
        SystemConfig(key: 'scim.seat-cap', encrypted: false, version: 2, value: 25);

    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '60');
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    expect(configApi.saved.single.map((c) => '${c.key}@${c.version}=${c.value}'), ['scim.seat-cap@1=60']);
  });

  testWidgets('a setting someone else changes while the page loads is refused when saved, not overwritten',
      (tester) async {
    // another superuser lowers the cap between the page's two loads
    _between = () {
      configApi.stored['scim.seat-cap'] =
          SystemConfig(key: 'scim.seat-cap', encrypted: false, version: 2, value: 25);
      api.config.seatCap = 25;
    };
    await pump(tester);

    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '60');
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    // the versions are read before the values, so the value shown is never older than its version: whatever the page
    // shows, a change made since its version was read is refused by the server
    final sent = configApi.saved.single.single;
    expect('${sent.key}@${sent.version}=${sent.value}', 'scim.seat-cap@1=60');
  });

  testWidgets('SCIM on and the seat cap are shown as stored, with their versions, not as another server still remembers '
      'them', (tester) async {
    // saved through another server, which this one hasn't heard of yet: it still answers with what it remembers
    configApi.stored['scim.enabled'] = SystemConfig(key: 'scim.enabled', encrypted: false, version: 4, value: false);
    configApi.stored['scim.seat-cap'] = SystemConfig(key: 'scim.seat-cap', encrypted: false, version: 2, value: 50);
    await pump(tester);

    expect(tester.widget<SwitchListTile>(find.widgetWithText(SwitchListTile, 'SCIM is on')).value, isFalse);
    expect(find.widgetWithText(TextFormField, '50'), findsOneWidget);

    // putting the cap back to what the other server remembers is a change, made at the stored version
    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '40');
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    final sent = configApi.saved.single.single;
    expect('${sent.key}@${sent.version}=${sent.value}', 'scim.seat-cap@2=40');
  });

  testWidgets('a seat cap stored empty is no cap, whatever another server still remembers', (tester) async {
    configApi.stored['scim.seat-cap'] = SystemConfig(key: 'scim.seat-cap', encrypted: false, version: 3, value: null);
    await pump(tester);
    expect(tester.widget<TextFormField>(find.widgetWithText(TextFormField, 'Seat cap')).controller!.text, '');
  });

  testWidgets('if the stored settings could not be read, the page says so rather than saving without their versions',
      (tester) async {
    configApi.failRead = ApiException(503, 'unavailable');
    await pump(tester);

    expect(find.byType(FHLoadingError), findsOneWidget);
    expect(find.widgetWithText(FilledButton, 'Save'), findsNothing);
    expect(configApi.saved, isEmpty);
  });

  testWidgets('a save the server refuses as changed elsewhere says to refresh', (tester) async {
    configApi.refuse = ApiException(400, 'Configuration `scim.seat-cap` has been changed elsewhere, please refresh and try again');
    await pump(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '60');
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    expect(find.textContaining('Someone else changed these settings'), findsOneWidget);
  });

  testWidgets('a seat cap larger than the server keeps is refused before saving', (tester) async {
    await pump(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '2147483648');
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    expect(find.text('A whole number of at least 1, or empty'), findsOneWidget);
    expect(configApi.saved, isEmpty);
  });

  testWidgets('a seat cap that is not a whole number of at least 1 is refused before saving', (tester) async {
    await pump(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '0');
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();
    expect(find.text('A whole number of at least 1, or empty'), findsOneWidget);
    expect(configApi.saved, isEmpty);
  });

  testWidgets('turning a switch off while mappings need it says what to do', (tester) async {
    api.config.allowSuperuserMapping = true;
    configApi.refuse = ApiException(400, 'remove the 2 mappings to the superuser group first');
    await pump(tester);

    await tester.tap(find.widgetWithText(SwitchListTile, 'Allow mapping to the superuser group'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();

    expect(find.textContaining('remove those mappings before turning this off'), findsOneWidget);
  });

  testWidgets('turning a switch off that someone else changed meanwhile says to refresh, not to remove mappings',
      (tester) async {
    api.config.allowSuperuserMapping = true;
    configApi.refuse = ApiException(400,
        'Configuration `scim.mapping.allow-superuser` has been changed elsewhere, please refresh and try again');
    await pump(tester);

    await tester.tap(find.widgetWithText(SwitchListTile, 'Allow mapping to the superuser group'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();

    expect(find.textContaining('Someone else changed these settings'), findsOneWidget);
    expect(find.textContaining('remove those mappings before turning this off'), findsNothing);
  });

  testWidgets('another refusal while turning a switch off is not taken for mappings that need it', (tester) async {
    api.config.allowSuperuserMapping = true;
    configApi.refuse = ApiException(400, 'scim.seat-cap must be a whole number');
    await pump(tester);

    await tester.tap(find.widgetWithText(SwitchListTile, 'Allow mapping to the superuser group'));
    await tester.pumpAndSettle();
    await tester.tap(find.widgetWithText(FilledButton, 'Save'));
    await tester.pumpAndSettle();

    expect(find.textContaining('remove those mappings before turning this off'), findsNothing);
  });

  testWidgets('a new token is shown once, with the address, and Escape does not lose it', (tester) async {
    await pump(tester);

    await tester.tap(find.widgetWithText(FilledButton, 'Create SCIM token'));
    await tester.pumpAndSettle();
    await tester.enterText(find.widgetWithText(TextFormField, 'Token name'), 'Entra ID');
    await tester.tap(find.widgetWithText(FilledButton, 'Create'));
    await tester.pumpAndSettle();

    expect(api.calls, contains('create Entra ID'));
    expect(find.byType(ScimTokenRevealDialog), findsOneWidget);
    expect(find.textContaining(_value), findsWidgets);
    // Escape reaches the dialog from whatever has the focus inside it
    await tester.tap(find.descendant(
        of: find.byType(ScimTokenRevealDialog), matching: find.byType(SelectableText)).last);
    await tester.pumpAndSettle();
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();
    expect(find.byType(ScimTokenRevealDialog), findsOneWidget);
    // and the list shows it
    expect(find.text('Entra ID'), findsWidgets);
  });

  testWidgets('a third token is refused with the server\'s reason', (tester) async {
    api.refuseCreate = ApiException(409, 'two tokens are already active: revoke one first');
    await pump(tester);

    await tester.tap(find.widgetWithText(FilledButton, 'Create SCIM token'));
    await tester.pumpAndSettle();
    await tester.enterText(find.widgetWithText(TextFormField, 'Token name'), 'Fwend');
    await tester.tap(find.widgetWithText(FilledButton, 'Create'));
    await tester.pumpAndSettle();

    expect(find.byType(CreateScimTokenDialog), findsOneWidget);
    expect(find.text('two tokens are already active: revoke one first'), findsOneWidget);
  });

  testWidgets('a token change reloads the page without losing settings typed but not saved', (tester) async {
    await pump(tester);
    await tester.enterText(find.widgetWithText(TextFormField, 'Seat cap'), '75');
    await tester.tap(find.byTooltip('Revoke Okta'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Revoke').last);
    await tester.pumpAndSettle();
    expect(api.calls, contains('revoke id-Okta'));
    expect(find.widgetWithText(TextFormField, '75'), findsOneWidget);
  });

  testWidgets('revoking a token asks first', (tester) async {
    await pump(tester);
    await tester.tap(find.byTooltip('Revoke Okta'));
    await tester.pumpAndSettle();
    expect(api.calls, isNot(contains('revoke id-Okta')));
    await tester.tap(find.text('Revoke').last);
    await tester.pumpAndSettle();
    expect(api.calls, contains('revoke id-Okta'));
    expect(find.text('No SCIM tokens yet.'), findsOneWidget);
  });

  testWidgets('directory groups show what they are mapped to, and unmapped ones say they give nothing',
      (tester) async {
    api.groups = [
      _directoryGroup('Pastry Team', mapped: [
        MappedGroup(groupId: 'g-bakers', groupName: 'Bakers', portfolioId: 'p-kwong', portfolioName: 'Kwong Pastry')
      ]),
      _directoryGroup('Fiona Fans', members: 1),
    ];
    await pump(tester);

    expect(find.text('Pastry Team'), findsOneWidget);
    expect(find.text('Kwong Pastry: Bakers'), findsOneWidget);
    expect(find.text('3 members'), findsOneWidget);
    expect(find.text('1 member'), findsOneWidget);
    expect(find.text('Not mapped: gives no access'), findsOneWidget);
  });

  testWidgets('searching asks the server from the first page', (tester) async {
    api.groups = [
      for (var i = 0; i < ScimBloc.pageSize; i++) _directoryGroup('Pastry Team $i'),
      _directoryGroup('Uni')
    ];
    await pump(tester);
    await tester.ensureVisible(find.byTooltip('Next page'));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('Next page'));
    await tester.pumpAndSettle();
    expect(api.calls.last, 'list filter=null page=1');
    // typing searches once it pauses, without Enter
    await tester.enterText(find.widgetWithText(TextField, 'Find a directory group'), 'un');
    await tester.pump(const Duration(milliseconds: 100));
    await tester.enterText(find.widgetWithText(TextField, 'Find a directory group'), 'uni');
    await tester.pump(const Duration(milliseconds: 400));
    await tester.pumpAndSettle();
    // straight to the first page, not the page shown before and then back
    expect(api.calls.where((c) => c.startsWith('list filter=uni')), ['list filter=uni page=0']);
    expect(find.text('Pastry Team 0'), findsNothing);
    expect(find.text('Uni'), findsOneWidget);
  });

  testWidgets('Enter searches straight away, and refresh shows what the identity provider pushed since',
      (tester) async {
    api.groups = [_directoryGroup('Pastry Team')];
    await pump(tester);
    await tester.enterText(find.widgetWithText(TextField, 'Find a directory group'), 'tofu');
    await tester.testTextInput.receiveAction(TextInputAction.done);
    await tester.pumpAndSettle();
    expect(api.calls.where((c) => c.startsWith('list filter=tofu')), ['list filter=tofu page=0']);
    await tester.pump(const Duration(milliseconds: 400));
    expect(api.calls.where((c) => c.startsWith('list filter=tofu')), hasLength(1),
        reason: 'the search typing started is not made again');

    api.groups = [...api.groups, _directoryGroup('Tofu Lovers')];
    await tester.tap(find.byTooltip('Refresh'));
    await tester.pumpAndSettle();
    expect(find.text('Tofu Lovers'), findsOneWidget);
  });

  group('mapping', () {
    testWidgets('a save that finishes after its dialog was cancelled does not close the dialog opened since',
        (tester) async {
      api.groups = [_directoryGroup('Pastry Team'), _directoryGroup('Tofu Team')];
      api.holdMappings = Completer<void>();
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map').first);
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(CheckboxListTile, 'Kwong Pastry: Bakers'));
      await tester.pumpAndSettle();
      await tester.tap(_saveMappings);
      await tester.pump();

      // cancelled while the save is still waiting, and the other group's dialog opened
      await tester.tap(find.descendant(
          of: find.byType(DirectoryGroupMappingDialog), matching: find.text('Cancel')));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map').last);
      await tester.pumpAndSettle();
      expect(find.text('Map Tofu Team to FeatureHub groups'), findsOneWidget);

      api.holdMappings!.complete();
      await tester.pumpAndSettle();
      expect(api.calls, contains('map dg-Pastry Team g-bakers'));
      expect(find.byType(DirectoryGroupMappingDialog), findsOneWidget);
    });

    testWidgets('admin groups can only be ticked when their switch is on; others can', (tester) async {
      api.groups = [_directoryGroup('Pastry Team')];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();

      CheckboxListTile tile(String title) =>
          tester.widget<CheckboxListTile>(find.widgetWithText(CheckboxListTile, title));
      expect(tile('Omu&Co Superusers').onChanged, isNull);
      expect(find.text('Needs scim.mapping.allow-superuser to be on'), findsOneWidget);
      expect(tile('Kwong Pastry: Kwong Pastry Administrators').onChanged, isNull);
      expect(tile('Kwong Pastry: Bakers').onChanged, isNotNull);
      // archived groups aren't offered
      expect(find.textContaining('Char-siu'), findsNothing);

      await tester.tap(find.widgetWithText(CheckboxListTile, 'Kwong Pastry: Bakers'));
      await tester.tap(find.widgetWithText(CheckboxListTile, 'Isaan: Tasters'));
      await tester.pumpAndSettle();
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();

      expect(api.calls, contains('map dg-Pastry Team g-bakers,g-tasters'));
      expect(find.byType(DirectoryGroupMappingDialog), findsNothing);
    });

    testWidgets('a group whose members manage group members needs the portfolio admin switch, as they can add anyone '
        'to its admin group', (tester) async {
      api.groups = [_directoryGroup('Pastry Team')];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();
      CheckboxListTile tile() =>
          tester.widget<CheckboxListTile>(find.widgetWithText(CheckboxListTile, 'Isaan: Isaan Managers'));
      expect(tile().onChanged, isNull);
      expect(find.text('Needs scim.mapping.allow-portfolio-admin to be on'), findsNWidgets(2));
    });

    testWidgets('with the portfolio admin switch on, a member manager group can be ticked, with a warning',
        (tester) async {
      api.config.allowPortfolioAdminMapping = true;
      api.groups = [_directoryGroup('Pastry Team')];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();
      expect(tester.widget<CheckboxListTile>(find.widgetWithText(CheckboxListTile, 'Isaan: Isaan Managers')).onChanged,
          isNotNull);
      expect(find.text("Members can add anyone to this portfolio's admin group"), findsOneWidget);
    });

    testWidgets('with the switch on, the superuser group can be ticked, with a warning', (tester) async {
      api.config.allowSuperuserMapping = true;
      api.groups = [_directoryGroup('Pastry Team')];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();

      expect(find.text('Members become superusers'), findsOneWidget);
      await tester.tap(find.widgetWithText(CheckboxListTile, 'Omu&Co Superusers'));
      await tester.pumpAndSettle();
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();
      expect(api.calls, contains('map dg-Pastry Team g-super'));
    });

    testWidgets('an admin mapping made before its switch went off can still be taken away', (tester) async {
      api.groups = [
        _directoryGroup('Pastry Team', mapped: [
          MappedGroup(groupId: 'g-kwong-admin', groupName: 'Kwong Pastry Administrators',
              portfolioId: 'p-kwong', portfolioName: 'Kwong Pastry')
        ])
      ];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();

      final admin = find.widgetWithText(CheckboxListTile, 'Kwong Pastry: Kwong Pastry Administrators');
      expect(tester.widget<CheckboxListTile>(admin).value, isTrue);
      await tester.tap(admin);
      await tester.pumpAndSettle();
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();
      expect(api.calls, contains('map dg-Pastry Team '));
    });

    testWidgets('a mapping to a group archived since is not sent, as it can\'t be seen or unticked', (tester) async {
      api.groups = [
        _directoryGroup('Pastry Team', mapped: [
          MappedGroup(groupId: 'g-old', groupName: 'Char-siu', portfolioId: 'p-kwong', portfolioName: 'Kwong Pastry'),
          MappedGroup(groupId: 'g-bakers', groupName: 'Bakers', portfolioId: 'p-kwong', portfolioName: 'Kwong Pastry'),
        ])
      ];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(CheckboxListTile, 'Isaan: Tasters'));
      await tester.pumpAndSettle();
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();
      expect(api.calls, contains('map dg-Pastry Team g-bakers,g-tasters'));
    });

    testWidgets('the filter narrows the groups by name or portfolio', (tester) async {
      api.groups = [_directoryGroup('Pastry Team')];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();
      await tester.enterText(find.widgetWithText(TextField, 'Find a group or portfolio'), 'isaan');
      await tester.pumpAndSettle();
      expect(find.byType(CheckboxListTile), findsNWidgets(2));
      expect(find.text('Isaan: Tasters'), findsOneWidget);
      await tester.enterText(find.widgetWithText(TextField, 'Find a group or portfolio'), 'taster');
      await tester.pumpAndSettle();
      expect(find.byType(CheckboxListTile), findsOneWidget);
    });

    testWidgets('Save does nothing until the groups have loaded, so it never removes every mapping unseen',
        (tester) async {
      api.groups = [
        _directoryGroup('Pastry Team', mapped: [
          MappedGroup(groupId: 'g-bakers', groupName: 'Bakers', portfolioId: 'p-kwong', portfolioName: 'Kwong Pastry'),
        ])
      ];
      portfolioApi.held = Completer<void>();
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pump();

      expect(tester.widget<FilledButton>(_saveMappings).onPressed, isNull);
      await tester.tap(_saveMappings, warnIfMissed: false);
      await tester.pump();
      expect(api.calls.where((c) => c.startsWith('map ')), isEmpty);

      portfolioApi.held!.complete();
      await tester.pumpAndSettle();
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();
      expect(api.calls, contains('map dg-Pastry Team g-bakers'));
    });

    testWidgets('Save stays off when the groups could not be loaded', (tester) async {
      api.groups = [
        _directoryGroup('Pastry Team', mapped: [
          MappedGroup(groupId: 'g-bakers', groupName: 'Bakers', portfolioId: 'p-kwong', portfolioName: 'Kwong Pastry'),
        ])
      ];
      portfolioApi.failure = ApiException(500, 'kwong pastry is closed');
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();

      await tester.tap(_saveMappings, warnIfMissed: false);
      await tester.pumpAndSettle();
      expect(api.calls.where((c) => c.startsWith('map ')), isEmpty);
      expect(find.byType(DirectoryGroupMappingDialog), findsOneWidget);
    });

    testWidgets('a save names the version of the mappings the dialog showed', (tester) async {
      api.groups = [_directoryGroup('Pastry Team', mappingsVersion: 6)];
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(CheckboxListTile, 'Isaan: Tasters'));
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();
      expect(api.mappingVersions, [6]);
    });

    testWidgets('mappings someone else changed since the dialog opened are refused, and the dialog says to refresh',
        (tester) async {
      api.groups = [_directoryGroup('Pastry Team')];
      api.refuseMappings = ApiException(409,
          "the directory group's mappings have been changed elsewhere, please refresh and try again");
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(CheckboxListTile, 'Isaan: Tasters'));
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();
      expect(find.byType(DirectoryGroupMappingDialog), findsOneWidget);
      expect(
          find.text("Someone else changed this directory group's mappings since you opened it. Close this, refresh "
              'the page and make your change again.'),
          findsOneWidget);
    });

    testWidgets('a refusal from the server stays in the dialog with its reason', (tester) async {
      api.groups = [_directoryGroup('Pastry Team')];
      api.refuseMappings = ApiException(403, 'scim.mapping.allow-superuser is off');
      await pump(tester);
      await tester.tap(find.widgetWithText(OutlinedButton, 'Map'));
      await tester.pumpAndSettle();
      await tester.tap(find.widgetWithText(CheckboxListTile, 'Isaan: Tasters'));
      await tester.tap(_saveMappings);
      await tester.pumpAndSettle();
      expect(find.byType(DirectoryGroupMappingDialog), findsOneWidget);
      expect(find.text('scim.mapping.allow-superuser is off'), findsOneWidget);
    });
  });

  test('which admin groups each switch allows', () {
    final config = ScimConfig(enabled: true, baseUrl: _base, activeSeats: 0, tokens: [],
        allowSuperuserMapping: true, allowPortfolioAdminMapping: false, allowSuperuserEmailChange: false);
    expect(scimMappingAllowed(config, const ScimGroupChoice('a', 'a', null, ScimGroupKind.superuser)), isTrue);
    expect(scimMappingAllowed(config, const ScimGroupChoice('b', 'b', 'p', ScimGroupKind.portfolioAdmin)), isFalse);
    expect(scimMappingAllowed(config, const ScimGroupChoice('c', 'c', 'p', ScimGroupKind.ordinary)), isTrue);
  });
}
