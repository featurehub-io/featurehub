import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart' show Options;
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/edit_user_route.dart';
import 'package:open_admin_app/routes/register_url_route.dart';
import 'package:open_admin_app/widgets/setup/setup_bloc.dart';
import 'package:open_admin_app/widgets/setup/setup_widget.dart';
import 'package:open_admin_app/widgets/user/common/select_portfolio_group_bloc.dart';
import 'package:open_admin_app/widgets/user/edit/edit_user_bloc.dart';
import 'package:open_admin_app/widgets/user/register/register_url_bloc.dart';
import 'package:open_admin_app/widgets/user/update/password_reset_widget.dart';
import 'package:openapi_dart_common/openapi.dart';

/// The server wants 12 characters now, but the pages loaded a policy of 8.
final _rejection = ApiException(400, jsonEncode({'violatedRules': ['MIN_LENGTH'], 'minLength': 12, 'maxLength': 40}));
const _password = 'Ormkorn1';
final _rejectedFor = find.text('• At least 12 characters');

class _FakeAuthService implements AuthServiceApi {
  // made when a test first uses it: an error in one made in setUp would not reach the page under test
  late final resetting = Completer<Person>();
  @override
  Future<Person> personByToken(String token, {Options? options}) async =>
      Person(email: 'orm@omu.co', name: 'Orm Kornaphat');
  @override
  Future<TokenizedPerson> registerPerson(PersonRegistrationDetails details, {Options? options}) async => throw _rejection;
  @override
  Future<Person> resetPassword(String id, PasswordReset passwordReset, {Options? options}) => resetting.future;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _FakeSetupService implements SetupServiceApi {
  late final settingUp = Completer<TokenizedPerson>();
  @override
  Future<TokenizedPerson> setupSiteAdmin(SetupSiteAdmin setupSiteAdmin, {Options? options}) => settingUp.future;
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _FakePersonService implements PersonServiceApi {
  int version = 1;
  final saved = <UpdatePerson>[];
  @override
  Future<Person> getPerson(String id,
          {bool? includeGroups, bool? includeAcls, Options? options}) async =>
      Person(id: PersonId(id: id), version: version, name: 'Lingling Kwong', email: 'ling@omu.co', groups: []);
  @override
  Future<void> updatePersonV2(String id, UpdatePerson updatePerson, {Options? options}) async => saved.add(updatePerson);
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _FakePortfolioService implements PortfolioServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) => Future.value(<Portfolio>[]);
}

class _FakeClient implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);
  final errors = <dynamic>[];
  var overlaysRemoved = 0;

  @override
  PasswordPolicy? passwordPolicy;
  @override
  final _FakeAuthService authServiceApi = _FakeAuthService();
  @override
  final _FakeSetupService setupApi = _FakeSetupService();
  @override
  final _FakePersonService personServiceApi = _FakePersonService();
  @override
  final PortfolioServiceApi portfolioServiceApi = _FakePortfolioService();
  @override
  late final ServerCapabilities identityProviders = ServerCapabilities(this, ApiClient(basePath: 'http://localhost'));
  @override
  final PersonState personState = PersonState();

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;
  @override
  void removeOverlay() {
    overlaysRemoved++;
    overlay.value = null;
  }

  @override
  Future<void> dialogError(e, StackTrace? s,
      {String? messageTitle, bool showDetails = true, String messageBody = ''}) async => errors.add(e);
  @override
  Future<void> replaceTempPassword(String id, String password) async => throw _rejection;
  @override
  void dispose() {}
  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

void main() {
  late _FakeClient client;
  setUp(() => client = _FakeClient());

  /// The page, with the overlay the client has over it, as FHScaffold does.
  Future<void> show(WidgetTester tester, Widget page) async {
    tester.view.physicalSize = const Size(1600, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: BlocProvider<ManagementRepositoryClientBloc>(
        creator: (_, __) => client,
        child: Scaffold(
          body: Stack(children: [
            SingleChildScrollView(child: page),
            ValueListenableBuilder<WidgetBuilder?>(
                valueListenable: client.overlay,
                builder: (context, overlay, _) => overlay?.call(context) ?? const SizedBox.shrink()),
          ]),
        ),
      ),
    ));
    await tester.pumpAndSettle();
  }

  Finder field(String label) => find.widgetWithText(TextFormField, label);

  /// The rejection is shown with the server's length, and goes when the password is changed.
  Future<void> expectRejectedUntilChanged(WidgetTester tester, String passwordLabel) async {
    expect(_rejectedFor, findsOneWidget);
    await tester.enterText(field(passwordLabel), '$_password!');
    await tester.pumpAndSettle();
    expect(_rejectedFor, findsNothing);
  }

  testWidgets('registration shows why the server rejected a password, until it is changed', (tester) async {
    final bloc = RegisterBloc(client);
    await show(tester, BlocProvider<RegisterBloc>(
        creator: (_, __) => bloc, child: const RegisterURLRoute('chago')));
    bloc.getDetails('chago');
    await tester.pumpAndSettle();
    await tester.enterText(field('Name'), 'Orm Kornaphat');
    await tester.enterText(field('Password'), _password);
    await tester.enterText(field('Confirm Password'), _password);
    await tester.tap(find.text('Register'));
    await tester.pumpAndSettle();

    await expectRejectedUntilChanged(tester, 'Password');
  });

  testWidgets('replacing a temporary password shows why the server rejected it, until it is changed', (tester) async {
    await show(tester, const SizedBox(height: 1000, child: ResetPasswordWidget('orm')));
    await tester.enterText(field('Password'), _password);
    await tester.enterText(field('Confirm Password'), _password);
    await tester.tap(find.text('Save'));
    await tester.pumpAndSettle();

    await expectRejectedUntilChanged(tester, 'Password');
  });

  group('resetting someone\'s password', () {
    Future<EditUserBloc> bloc() async {
      final bloc = EditUserBloc(client, 'ling', selectGroupBloc: SelectPortfolioGroupBloc(client));
      await bloc.formState.first;
      return bloc;
    }

    Future<void> submit(WidgetTester tester) async {
      final editing = (await tester.runAsync(bloc))!;
      await show(tester, const SizedBox());
      client.addOverlay((_) => UserPasswordUpdateDialogWidget(bloc: editing));
      await tester.pumpAndSettle();
      await tester.enterText(field('New password'), _password);
      await tester.enterText(field('Confirm new password'), _password);
      await tester.tap(find.text('Save'));
      await tester.pump();
    }

    testWidgets('shows why the server rejected it, until it is changed', (tester) async {
      await submit(tester);
      client.authServiceApi.resetting.completeError(_rejection);
      await tester.pumpAndSettle();

      await expectRejectedUntilChanged(tester, 'New password');
    });

    testWidgets('a rejection after it was cancelled is ignored', (tester) async {
      await submit(tester);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
      client.authServiceApi.resetting.completeError(_rejection);
      await tester.pumpAndSettle();

      expect(tester.takeException(), isNull);
      expect(client.errors, isEmpty);
    });

    testWidgets('finishing after it was cancelled leaves another dialog open', (tester) async {
      await submit(tester);
      await tester.tap(find.text('Cancel'));
      await tester.pumpAndSettle();
      client.addOverlay((_) => const Text('always wonder'));
      client.authServiceApi.resetting.complete(Person(version: 2));
      await tester.pumpAndSettle();

      expect(find.text('always wonder'), findsOneWidget);
    });

    /// The version the page saves with, after a reset that the server says made it [afterReset].
    Future<int> savedVersion(int afterReset) async {
      final editing = await bloc();
      client.authServiceApi.resetting.complete(Person(version: afterReset));
      await editing.resetUserPassword(_password);
      await editing.updatePersonDetails('ling@omu.co', 'Lingling Kwong');
      return client.personServiceApi.saved.single.version;
    }

    test('the page can be saved afterwards', () async => expect(await savedVersion(2), 2));

    test('if someone else changed the person meanwhile, saving still conflicts with their change',
        () async => expect(await savedVersion(3), 1));
  });

  group('setup', () {
    late SetupBloc setup;

    Future<void> submit(WidgetTester tester) async {
      setup = SetupBloc(client);
      await show(tester, BlocProvider<SetupBloc>(creator: (_, __) => setup, child: const SetupPageWidget()));
      await tester.enterText(field('Name'), 'Orm Kornaphat');
      await tester.enterText(field('Email address'), 'orm@omu.co');
      await tester.enterText(field('Password'), _password);
      await tester.enterText(field('Confirm Password'), _password);
      await tester.tap(find.text('Next'));
      await tester.pumpAndSettle();
      setup.orgName = 'omu&co';
      setup.portfolio = 'kwong pastry';
      setup.nextPage();
    }

    void reject() => client.setupApi.settingUp.completeError(_rejection);

    testWidgets('a rejected password goes back to its page, without saying it is all set', (tester) async {
      final states = <bool>[];
      await submit(tester);
      setup.setupState.listen(states.add);
      await tester.pumpAndSettle();
      expect(client.overlay.value, isNotNull, reason: 'page 3 covers the others');
      reject();
      await tester.pumpAndSettle();

      expect(states, isNot(contains(true)));
      expect(client.overlay.value, isNull);
      expect(find.byType(AlertDialog), findsNothing);
      await expectRejectedUntilChanged(tester, 'Password');
    });

    testWidgets('a rejection before the last page is drawn leaves nothing over the first', (tester) async {
      await submit(tester);
      reject();
      await tester.pumpAndSettle();

      expect(client.overlay.value, isNull);
      expect(_rejectedFor, findsOneWidget);
    });
  });
}
