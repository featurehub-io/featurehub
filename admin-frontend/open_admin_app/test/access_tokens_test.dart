import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/access_tokens_route.dart';
import 'package:open_admin_app/routes/organization_access_tokens_route.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/create_access_token_dialog.dart';
import 'package:open_admin_app/widgets/access_tokens/organization_access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/person_access_tokens_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

const _value = 'fhp_kwongpastryisaan0123456789';

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);
  final snackbars = <Widget?>[];
  final errors = <Object?>[];

  @override
  final ApiClient apiClient = ApiClient(basePath: 'https://omuandco.example');

  @override
  int session = 1;

  // a server without notifications, so the token pages show no banner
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

PersonalAccessToken _token(String name,
        {Duration expiresIn = const Duration(days: 30),
        DateTime? revoked,
        DateTime? lastUsed,
        bool? legacy}) =>
    PersonalAccessToken(
        id: 'id-$name',
        name: name,
        hint: 'fhp_...$name',
        scopes: ['read', 'features'],
        whenCreated: DateTime.now().subtract(const Duration(days: 60)),
        whenExpires: DateTime.now().add(expiresIn),
        whenLastUsed: lastUsed,
        lastUsedIp: lastUsed == null ? null : '203.0.113.9',
        whenRevoked: revoked,
        legacy: legacy);

class _Api implements PersonalAccessTokenServiceApi {
  List<PersonalAccessToken> own = [_token('chago')];
  List<PersonAccessTokens> people = [];
  bool enabled = true;
  bool inAnyGroup = true;
  Set<String> refusedScopes = {'full'};
  ApiException? refuseCreate;
  Object? failList;
  final created = <CreatePersonalAccessToken>[];
  final calls = <String>[];
  Completer<List<PersonalAccessToken>>? slowList;
  Completer<void>? slowCreate;
  Object? failPersonList;

  @override
  Future<List<PersonalAccessToken>> listOwnAccessTokens(
      {options, int? expiresWithinDays, bool? includeExpired}) async {
    calls.add('own ended=$includeExpired');
    if (failList != null) throw failList!;
    if (slowList != null && includeExpired == true) return slowList!.future;
    return includeExpired == true
        ? own
        : own.where((t) => t.whenRevoked == null).toList();
  }

  @override
  Future<List<PersonalAccessToken>> listPersonAccessTokens(String personId,
      {options, int? expiresWithinDays, bool? includeExpired}) async {
    calls.add('list $personId');
    if (failPersonList != null) throw failPersonList!;
    return own;
  }

  @override
  Future<PersonalAccessTokenAvailability> getAccessTokenAvailability(
          {options}) async =>
      PersonalAccessTokenAvailability(enabled: enabled, inAnyGroup: inAnyGroup);

  @override
  Future<List<PersonalAccessTokenScopeInfo>> listAccessTokenScopes(
          {options}) async =>
      [
        for (final name in ['read', 'feature-values', 'features', 'full'])
          PersonalAccessTokenScopeInfo(
              name: name,
              description: 'about $name',
              allowed: !refusedScopes.contains(name))
      ];

  @override
  Future<CreatedPersonalAccessToken> createOwnAccessToken(
      CreatePersonalAccessToken request,
      {options}) async {
    if (refuseCreate != null) throw refuseCreate!;
    if (slowCreate != null) await slowCreate!.future;
    created.add(request);
    final token = _token(request.name);
    own = [...own, token];
    return CreatedPersonalAccessToken(
        id: token.id,
        name: token.name,
        hint: token.hint,
        scopes: request.scopes,
        whenCreated: token.whenCreated,
        whenExpires: token.whenExpires,
        token: _value);
  }

  @override
  Future<CreatedPersonalAccessToken> createPersonAccessToken(
      String personId, CreatePersonalAccessToken request,
      {options}) async {
    calls.add('create for $personId');
    created.add(request);
    final token = _token(request.name);
    own = [...own, token];
    return CreatedPersonalAccessToken(
        id: token.id,
        name: token.name,
        hint: token.hint,
        scopes: request.scopes,
        whenCreated: token.whenCreated,
        whenExpires: token.whenExpires,
        token: _value);
  }

  @override
  Future<void> revokeOwnAccessToken(String tokenId, {options}) async {
    calls.add('revoke own $tokenId');
    own = own.where((t) => t.id != tokenId).toList();
  }

  @override
  Future<void> revokePersonAccessToken(String personId, String tokenId,
      {options}) async {
    calls.add('revoke $personId $tokenId');
  }

  @override
  Future<void> revokeAllPersonAccessTokens(String personId, {options}) async {
    calls.add('revoke all $personId');
    own = [];
    people = people.where((p) => p.person.id != personId).toList();
  }

  @override
  Future<PersonAccessTokensResult> listOrganisationAccessTokens(
      {options, int? expiresWithinDays, int? page, int? pageSize}) async {
    calls.add('organisation page=$page within=$expiresWithinDays');
    return PersonAccessTokensResult(
        people: people.skip(page! * pageSize!).take(pageSize).toList(),
        pagination: PaginationResult(
            total: people.length, page: page, pageSize: pageSize));
  }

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

Future<void> _pumpOwn(WidgetTester tester, _Client client, _Api api) => _pump(
    tester,
    client,
    BlocProvider<AccessTokensBloc>(
        creator: (_, _) => AccessTokensBloc(client, api: api),
        child: const AccessTokensRoute()));

void main() {
  late _Client client;
  late _Api api;

  setUp(() {
    client = _Client();
    api = _Api();
  });

  testWidgets(
      'a token is created, shown once with the server address, and then gone',
      (tester) async {
    await _pumpOwn(tester, client, api);

    await tester.tap(find.text('Create access token'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField), '  fiona laptop ');
    await tester.tap(find.widgetWithText(ChoiceChip, 'Features'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();

    expect(api.created.single.name, 'fiona laptop');
    expect(api.created.single.scopes, ['read', 'feature-values', 'features']);
    final days =
        api.created.single.expiresAt!.difference(DateTime.now()).inHours / 24;
    expect(days, closeTo(30, 0.1));
    expect(api.created.single.expiresAt!.isUtc, isTrue);

    expect(find.text(_value), findsOneWidget);
    expect(find.text('https://omuandco.example'), findsOneWidget);

    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();
    expect(find.text(_value), findsOneWidget,
        reason:
            'a stray Escape would lose a value that can not be shown again');

    await tester.tap(find.text('Close'));
    await tester.pumpAndSettle();
    expect(find.text(_value), findsNothing);
    expect(find.text('fiona laptop'), findsOneWidget);
  });

  testWidgets(
      'when the server refuses, the dialog stays with the reason and what was typed',
      (tester) async {
    api.refuseCreate =
        ApiException(409, 'an active token with this name already exists');
    await _pumpOwn(tester, client, api);

    await tester.tap(find.text('Create access token'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField), 'keep silent');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();

    expect(find.text('an active token with this name already exists'),
        findsOneWidget);
    expect(find.widgetWithText(TextFormField, 'keep silent'), findsOneWidget);

    api.refuseCreate = null;
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.text(_value), findsOneWidget);
  });

  Future<void> startCreating(WidgetTester tester) async {
    api.slowCreate = Completer();
    await _pumpOwn(tester, client, api);
    await tester.tap(find.text('Create access token'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField), 'abu chicken kwong');
    await tester.tap(find.text('Create'));
    await tester.pump();
  }

  testWidgets(
      'a token made after its dialog was cancelled is still shown, as it is the only chance to see it',
      (tester) async {
    await startCreating(tester);
    client.removeOverlay();
    await tester.pumpAndSettle();
    api.slowCreate!.complete();
    await tester.pumpAndSettle();
    expect(find.text(_value), findsOneWidget);
  });

  testWidgets(
      'a token made for a session that has since signed out is never shown',
      (tester) async {
    await startCreating(tester);
    client.session++;
    client.removeOverlay();
    api.slowCreate!.complete();
    await tester.pumpAndSettle();
    expect(find.text(_value), findsNothing);
    expect(client.overlay.value, isNull);
    expect(client.errors, isEmpty);
  });

  testWidgets('a token needs a name, and the error goes once it has one',
      (tester) async {
    await _pumpOwn(tester, client, api);
    await tester.tap(find.text('Create access token'));
    await tester.pumpAndSettle();
    await tester.enterText(find.byType(TextFormField), '   ');
    await tester.tap(find.text('Create'));
    await tester.pumpAndSettle();
    expect(find.text('Give the token a name'), findsOneWidget);
    expect(api.created, isEmpty);

    await tester.enterText(find.byType(TextFormField), 'always wonder');
    await tester.pumpAndSettle();
    expect(find.text('Give the token a name'), findsNothing,
        reason: 'it has a name now, so the error must not wait for Create');
  });

  testWidgets(
      'a scope the organisation does not allow is shown, and can not be chosen',
      (tester) async {
    api.refusedScopes = {'full', 'feature-values'};
    await _pumpOwn(tester, client, api);
    await tester.tap(find.text('Create access token'));
    await tester.pumpAndSettle();
    for (final needsRefused in ['Full', 'Features']) {
      expect(
          tester
              .widget<ChoiceChip>(find.widgetWithText(ChoiceChip, needsRefused))
              .onSelected,
          isNull,
          reason: '$needsRefused needs a scope that is not allowed');
    }
    for (final refused in ['full', 'feature-values']) {
      final tile = tester.widget<CheckboxListTile>(
          find.widgetWithText(CheckboxListTile, refused));
      expect(tile.onChanged, isNull);
      expect(tile.value, isFalse);
    }
  });

  String chosenPreset(WidgetTester tester) => [
        for (final chip
            in tester.widgetList<ChoiceChip>(find.byType(ChoiceChip)))
          if (chip.selected) (chip.label as Text).data!
      ].single;

  List<String> ticked(WidgetTester tester) => [
        for (final tile in tester.widgetList<CheckboxListTile>(find.descendant(
            of: find.byType(CreateAccessTokenDialog),
            matching: find.byType(CheckboxListTile))))
          if (tile.value == true) (tile.title as Text).data!
      ];

  Future<void> tap(WidgetTester tester, Type type, String text) async {
    await tester.tap(find.widgetWithText(type, text));
    await tester.pumpAndSettle();
  }

  testWidgets(
      'choosing a preset ticks its scopes, and ticking scopes chooses the preset they match',
      (tester) async {
    api.refusedScopes = {};
    await _pumpOwn(tester, client, api);
    await tester.tap(find.text('Create access token'));
    await tester.pumpAndSettle();
    expect(chosenPreset(tester), 'Read only');
    expect(ticked(tester), ['read']);
    expect(
        tester
            .widget<CheckboxListTile>(
                find.widgetWithText(CheckboxListTile, 'read'))
            .onChanged,
        isNull);
    expect(
        tester
            .widget<ChoiceChip>(find.widgetWithText(ChoiceChip, 'Limited'))
            .onSelected,
        isNull,
        reason: 'nothing has been ticked yet to go back to');

    // presets tick their scopes
    await tap(tester, ChoiceChip, 'Features');
    expect(ticked(tester), ['read', 'feature-values', 'features']);
    await tap(tester, ChoiceChip, 'Full');
    expect(ticked(tester), ['read', 'feature-values', 'features', 'full']);
    await tap(tester, ChoiceChip, 'Read only');
    expect(ticked(tester), ['read']);

    // ticking scopes chooses the preset they match
    await tap(tester, CheckboxListTile, 'features');
    expect(chosenPreset(tester), 'Limited');
    await tap(tester, CheckboxListTile, 'feature-values');
    expect(chosenPreset(tester), 'Features');
    await tap(tester, CheckboxListTile, 'features');
    expect(chosenPreset(tester), 'Limited');
    await tap(tester, CheckboxListTile, 'full');
    expect(chosenPreset(tester), 'Full');
    await tap(tester, CheckboxListTile, 'full');
    expect(chosenPreset(tester), 'Limited');
    expect(ticked(tester), ['read', 'feature-values']);

    // and Limited brings back the person's own choice
    await tap(tester, ChoiceChip, 'Read only');
    await tap(tester, ChoiceChip, 'Limited');
    expect(ticked(tester), ['read', 'feature-values']);
    await tap(tester, CheckboxListTile, 'feature-values');
    expect(chosenPreset(tester), 'Read only');
  });

  testWidgets(
      'no create button while tokens are turned off, but they can still be revoked',
      (tester) async {
    api.enabled = false;
    await _pumpOwn(tester, client, api);
    expect(find.text('Create access token'), findsNothing);
    expect(find.textContaining('turned personal access tokens off'),
        findsOneWidget);
    expect(find.byIcon(Icons.block), findsOneWidget);
  });

  testWidgets('no create button for someone in no group', (tester) async {
    api.inAnyGroup = false;
    await _pumpOwn(tester, client, api);
    expect(find.text('Create access token'), findsNothing);
    expect(find.textContaining("You aren't in any group"), findsOneWidget);
  });

  testWidgets('revoking asks first, then takes the token out of the list',
      (tester) async {
    await _pumpOwn(tester, client, api);
    await tester.tap(find.byIcon(Icons.block));
    await tester.pumpAndSettle();
    expect(find.text("Revoke 'chago'?"), findsOneWidget);
    expect(api.calls, isNot(contains('revoke own id-chago')));

    await tester.tap(find.text('Revoke'));
    await tester.pumpAndSettle();
    expect(api.calls, contains('revoke own id-chago'));
    expect(find.text('You have no access tokens.'), findsOneWidget);
    expect(client.overlay.value, isNull);
  });

  testWidgets(
      'expired and revoked tokens are shown on request, with nothing to revoke',
      (tester) async {
    api.own = [
      _token('uni',
          expiresIn: const Duration(days: 3), lastUsed: DateTime.now()),
      _token('tofu', revoked: DateTime.now()),
    ];
    await _pumpOwn(tester, client, api);
    expect(find.text('tofu'), findsNothing);
    expect(find.byIcon(Icons.warning_amber_outlined), findsOneWidget);
    expect(find.textContaining('203.0.113.9'), findsOneWidget);

    await tester.tap(find.text('Show expired and revoked tokens'));
    await tester.pumpAndSettle();
    expect(find.text('tofu'), findsOneWidget);
    expect(find.textContaining('Revoked '), findsOneWidget);
    expect(find.byIcon(Icons.block), findsOneWidget);
  });

  testWidgets('a failure to load can be retried', (tester) async {
    api.failList = ApiException(500, 'juad');
    await _pumpOwn(tester, client, api);
    expect(find.text('chago'), findsNothing);
    api.failList = null;
    await tester.tap(find.byIcon(Icons.refresh));
    await tester.pumpAndSettle();
    expect(find.text('chago'), findsOneWidget);
  });

  test('a slow answer to an earlier question does not replace the latest one',
      () async {
    final bloc = AccessTokensBloc(client, api: api);
    final seen = <AccessTokens>[];
    bloc.tokens.listen(seen.add);
    await pumpEventQueue();
    api.slowList = Completer();
    final slow = bloc.showEnded(true);
    await bloc.showEnded(false);
    api.slowList!.complete([_token('char-siu')]);
    await slow;
    await pumpEventQueue();
    expect(seen.last.includesEnded, isFalse);
    expect(seen.last.tokens.single.name, 'chago');
    bloc.dispose();
  });

  testWidgets("a superuser revokes one or all of someone's tokens",
      (tester) async {
    await _pump(
        tester,
        client,
        PersonAccessTokensWidget(
            client: client,
            personId: 'orm',
            personName: 'Orm Kornaphat',
            bloc: AccessTokensBloc(client, personId: 'orm', api: api)));
    await tester.tap(find.byIcon(Icons.block));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Revoke'));
    await tester.pumpAndSettle();
    expect(api.calls, contains('revoke orm id-chago'));

    await tester.tap(find.text('Revoke all'));
    await tester.pumpAndSettle();
    expect(find.text("Revoke all of Orm Kornaphat's access tokens?"),
        findsOneWidget);
    await tester.tap(find.text('Revoke'));
    await tester.pumpAndSettle();
    expect(api.calls, contains('revoke all orm'));
    expect(
        find.text('This person has no active access tokens.'), findsOneWidget);
  });

  testWidgets(
      'the organisation page goes back a page when its last person has no tokens left',
      (tester) async {
    api.people = [
      for (var i = 0; i < OrganizationAccessTokensBloc.pageSize + 1; i++)
        PersonAccessTokens(
            person: AccessTokenOwner(
                id: 'person-$i',
                name: 'Fwend $i',
                email: 'fwend$i@isaan.example'),
            tokens: [_token('token-$i')])
    ];
    await _pump(
        tester,
        client,
        BlocProvider<OrganizationAccessTokensBloc>(
            creator: (_, _) => OrganizationAccessTokensBloc(client, api: api),
            child: const OrganizationAccessTokensRoute()));
    expect(find.text('Fwend 0 (fwend0@isaan.example)'), findsOneWidget);
    await tester.tap(find.text('Only those expiring within 30 days'));
    await tester.pumpAndSettle();
    expect(api.calls, contains('organisation page=0 within=30'));
    await tester.tap(find.text('Only those expiring within 30 days'));
    await tester.pumpAndSettle();
    expect(api.calls.last, 'organisation page=0 within=null');

    await tester.ensureVisible(find.byTooltip('Next page'));
    await tester.tap(find.byTooltip('Next page'));
    await tester.pumpAndSettle();
    expect(find.text('Fwend 20 (fwend20@isaan.example)'), findsOneWidget);
    expect(find.text('Page 2 of 2'), findsOneWidget);

    await tester.tap(find.text('Revoke all'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Revoke'));
    await tester.pumpAndSettle();
    expect(find.text('Fwend 0 (fwend0@isaan.example)'), findsOneWidget);
    expect(find.textContaining('Page '), findsNothing);
  });

  group("an admin service account's tokens", () {
    Future<void> pumpAccount(WidgetTester tester,
            {bool serviceAccount = true}) =>
        _pump(
            tester,
            client,
            PersonAccessTokensWidget(
                client: client,
                personId: 'isaan-bot',
                personName: 'Isaan bot',
                serviceAccount: serviceAccount,
                bloc: AccessTokensBloc(client,
                    personId: 'isaan-bot',
                    serviceAccount: serviceAccount,
                    api: api)));

    testWidgets('its admins create one for the account, not for themselves',
        (tester) async {
      await pumpAccount(tester);
      await tester.tap(find.text('Create access token'));
      await tester.pumpAndSettle();
      // the scopes the organisation doesn't allow are offered as they are for your own tokens
      expect(find.text('full'), findsOneWidget);
      await tester.enterText(find.byType(TextFormField), 'kohn kaen pipeline');
      await tester.tap(find.text('Create'));
      await tester.pumpAndSettle();
      expect(api.calls, contains('create for isaan-bot'));
      expect(api.created.single.name, 'kohn kaen pipeline');
      expect(find.text(_value), findsOneWidget);
      // and when it expires
      expect(find.textContaining('This token expires on'), findsOneWidget);
    });

    testWidgets("a person's tokens can only be revoked, never created",
        (tester) async {
      await pumpAccount(tester, serviceAccount: false);
      expect(find.text('Create access token'), findsNothing);
    });

    testWidgets('an account with no tokens can still be given one',
        (tester) async {
      api.own = [];
      await pumpAccount(tester);
      expect(find.text('This account has no active access tokens.'),
          findsOneWidget);
      expect(find.text('Create access token'), findsOneWidget);
    });

    testWidgets(
        'a token moved from before 1.12 is marked, and the account is asked to replace it',
        (tester) async {
      api.own = [
        _token('Migrated token', legacy: true, expiresIn: const Duration(days: 200)),
        _token('chago')
      ];
      await pumpAccount(tester);
      expect(find.text('Legacy'), findsOneWidget);
      expect(find.textContaining('still has a token from before version 1.12'),
          findsOneWidget);
    });

    testWidgets('a revoked legacy token is marked, but nothing asks to replace it',
        (tester) async {
      api.own = [
        _token('Migrated token', legacy: true, revoked: DateTime.now()),
        _token('chago')
      ];
      await pumpAccount(tester);
      expect(find.text('Legacy'), findsOneWidget);
      expect(find.textContaining('still has a token from before version 1.12'),
          findsNothing);
    });

    testWidgets(
        'when the server refuses, it says only a Super Admin can manage them, rather than a bare error',
        (tester) async {
      api.failPersonList = ApiException(403, 'no');
      await pumpAccount(tester);
      expect(find.textContaining('Only a Super Admin can manage the tokens'),
          findsOneWidget);
      expect(find.text('Create access token'), findsNothing);
    });
  });
}
