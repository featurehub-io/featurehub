import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart' show Options;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/manage_group_route.dart';
import 'package:open_admin_app/widgets/apps/group_permissions_widget.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/apps/service_account_permissions_widget.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

const _pastry = 'app-kwong-pastry';
const _isaan = 'env-isaan';
const _fwend = 'g-fwend';
const _uni = 'g-uni';

/// The server, with a group and a service account, and another of each when [other] and [otherAccount] are set. It keeps
/// their roles as they are sent, and answers with what it kept.
class _Server extends ApiClient {
  Group group = Group(id: _fwend, name: 'Fwend', version: 1, portfolioId: 'p-omu');
  Group? other;
  bool refuse = false;

  ServiceAccount account = ServiceAccount(id: 'sa-chago', name: 'Chago', version: 1, permissions: []);
  ServiceAccount? otherAccount;

  /// what a request waits for before it is answered, by its method and the end of its path
  final holds = <String, Completer<void>>{};

  set groupRoles(List<RoleType> roles) =>
      group.environmentRoles = [EnvironmentGroupRole(environmentId: _isaan, groupId: _fwend, roles: roles)];
  List<RoleType> get groupRoles => group.environmentRoles.single.roles;

  set accountRoles(List<RoleType> roles) =>
      account.permissions = [ServiceAccountPermission(environmentId: _isaan, permissions: roles)];
  List<RoleType> get accountRoles => account.permissions.single.permissions;

  Set<ApplicationRoleType> get appRoles => {for (final r in group.applicationRoles) ...r.roles};
  Set<RoleType> get environmentRoles => {for (final r in group.environmentRoles) ...r.roles};

  @override
  Future<ApiResponse> invokeAPI(String path, Iterable<QueryParam> queryParams, Object? body, List<String> authNames,
      Options options) async {
    for (final MapEntry(:key, :value) in holds.entries.toList()) {
      if ('${options.method} $path'.endsWith(key)) await value.future;
    }
    final Object json;
    if (path.contains('/application/')) {
      json = Application(id: _pastry, name: 'kwong pastry', description: 'char-siu', portfolioId: 'p-omu', version: 1,
          environments: [Environment(id: _isaan, name: 'isaan', applicationId: _pastry, version: 1)]);
    } else if (path.endsWith('/portfolio/p-omu/service-account')) {
      if (options.method == 'PUT') {
        final sent = ServiceAccount.fromJson(jsonDecode(jsonEncode(body)));
        if (sent.id == otherAccount?.id) {
          otherAccount = sent;
        } else {
          account = sent;
        }
        json = sent;
      } else {
        json = [account, ?otherAccount];
      }
    } else if (path.contains('/service-account/')) {
      json = path.endsWith('/${otherAccount?.id}') ? otherAccount! : account;
    } else if (path.endsWith('/v2/group')) {
      if (refuse) return ApiResponse(403, {}, Stream.value(utf8.encode('{}')));
      final sent = UpdateGroup.fromJson(jsonDecode(jsonEncode(body)));
      final was = sent.id == _uni ? other! : group;
      expect(sent.version, was.version);
      final saved = Group(id: was.id, name: was.name, version: was.version + 1, portfolioId: 'p-omu',
          applicationRoles: sent.applicationRoles, environmentRoles: sent.environmentRoles);
      if (sent.id == _uni) {
        other = saved;
      } else {
        group = saved;
      }
      json = saved;
    } else if (path.contains('/group/')) {
      json = path.endsWith('/$_uni') ? other! : group;
    } else {
      json = [];
    }
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }
}

class _Valley implements StreamValley {
  final groups = BehaviorSubject<List<Group>>();

  /// what reading the environments again waits for
  Completer<void>? environments;

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async {
    await environments?.future;
    return [];
  }

  @override
  Stream<List<Group>> get currentPortfolioGroupsStream => groups.stream;
  @override
  Stream<String?> get currentAppIdStream => Stream.value(_pastry);
  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => Stream.value(ReleasedPortfolio(
      portfolio: Portfolio(id: 'p-omu', name: 'Omu&Co', version: 1),
      currentPortfolioOrSuperAdmin: true,
      currentPortfolioFeatureCreator: true,
      currentPortfolioGroupManager: true,
      currentPortfolioStrategyEditor: true,
      currentPortfolioStrategyEditDelete: true));
  @override
  Future<void> refreshWebhookTypes() async {}
  @override
  Future<void> getEnvironmentServiceAccountPermissions() async {}

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final said = <String>[];
  final errors = <Object?>[];

  @override
  final _Server apiClient = _Server();
  @override
  final _Valley streamValley = _Valley();
  @override
  late final GroupServiceApi groupServiceApi = GroupServiceApi(apiClient);
  @override
  late final ApplicationServiceApi applicationServiceApi = ApplicationServiceApi(apiClient);
  @override
  late final ServiceAccountServiceApi serviceAccountServiceApi = ServiceAccountServiceApi(apiClient);
  @override
  late final ServerCapabilities identityProviders = ServerCapabilities(this, apiClient);
  @override
  bool get userIsCurrentPortfolioAdmin => true;
  @override
  bool rocketOpened = false;
  @override
  bool isPortfolioOrSuperAdminForCurrentPid() => true;
  @override
  bool canManageGroupMembers(String? pid) => true;
  @override
  void addSnackbar(Widget? content) => said.add((content as Text).data!);
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      apiClient.refuse ? errors.add(e) : fail('$e\n$s');

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Finder _id(String id) => find.byWidgetPredicate((w) => w is FHTestId && w.id == id, description: 'test id $id');

Future<void> _show(WidgetTester tester, Widget page) async {
  tester.view.physicalSize = const Size(2400, 1600);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);
  await tester.pumpWidget(MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(body: SingleChildScrollView(child: page))));
  await tester.pumpAndSettle();
}

void main() {
  late _Client client;
  setUp(() => client = _Client());

  group('the permissions of a group in an application', () {
    Future<void> show(WidgetTester tester) async {
      client.streamValley.groups.add([client.apiClient.group]);
      await _show(
          tester,
          BlocProvider<ManagementRepositoryClientBloc>.fromBloc(
              bloc: client,
              child: BlocProvider<ManageAppBloc>(
                  creator: (_, _) => ManageAppBloc(client), child: const GroupPermissionsWidget())));
    }

    Future<void> pick(WidgetTester tester, String dropdown, String role) async {
      await tester.tap(_id(dropdown));
      await tester.pumpAndSettle();
      await tester.tap(find.text(role).last);
      await tester.pumpAndSettle();
    }

    Future<void> update(WidgetTester tester) async {
      await tester.tap(_id('group-permissions-update'));
      await tester.pumpAndSettle();
    }

    Future<void> choose(WidgetTester tester, String dropdown, String role) async {
      await pick(tester, dropdown, role);
      await update(tester);
    }

    Future<void> refusedUpdate(WidgetTester tester) async {
      client.apiClient.refuse = true;
      await update(tester);
      expect(client.errors, [isA<ApiException>()]);
      expect(client.said, isEmpty);
      client.apiClient.refuse = false;
    }

    for (final (what, dropdown, none, edit, roles) in [
      (
        'feature',
        'group-permissions-feature-role',
        'No feature permissions',
        'Create / Edit / Delete features',
        {ApplicationRoleType.FEATURE_CREATE, ApplicationRoleType.FEATURE_EDIT_AND_DELETE}
      ),
      (
        'application strategy',
        'group-permissions-strategy-role',
        'No app strategy permissions',
        'Create / Edit / Delete app strategies',
        {ApplicationRoleType.APP_STRATEGY_CREATE, ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE}
      ),
    ]) {
      testWidgets('the $what permission can be given and then taken away again', (tester) async {
        await show(tester);

        await choose(tester, dropdown, edit);
        expect(client.apiClient.appRoles, roles);

        await choose(tester, dropdown, none);
        expect(client.said, hasLength(2));
        expect(client.apiClient.appRoles, isEmpty);
      });

      testWidgets('a refused $what permission is not sent once it is changed back', (tester) async {
        await show(tester);
        await pick(tester, dropdown, edit);
        await refusedUpdate(tester);

        await choose(tester, dropdown, none);
        expect(client.said, hasLength(1));
        expect(client.apiClient.appRoles, isEmpty);
      });
    }

    testWidgets('a refused update says so once, keeps the choices, and can be tried again', (tester) async {
      await show(tester);
      await tester.tap(_id('group-permission-isaan-READ'));
      await pick(tester, 'group-permissions-feature-role', 'Create features');
      await refusedUpdate(tester);

      // choosing something else builds the page again
      await pick(tester, 'group-permissions-strategy-role', 'Create app strategy');
      expect(find.text('Create features'), findsOneWidget);
      expect(
          tester
              .widget<Checkbox>(
                  find.descendant(of: _id('group-permission-isaan-READ'), matching: find.byType(Checkbox)))
              .value,
          isTrue);

      await update(tester);
      expect(client.said, hasLength(1));
      expect(client.apiClient.appRoles, {ApplicationRoleType.FEATURE_CREATE, ApplicationRoleType.APP_STRATEGY_CREATE});
      expect(client.apiClient.environmentRoles, {RoleType.READ});
    });
  });

  group('choosing another while the server is slow', () {
    bool ticked(WidgetTester tester, String id) =>
        tester.widget<Checkbox>(find.descendant(of: _id(id), matching: find.byType(Checkbox))).value!;

    Future<void> press(WidgetTester tester, String id) async {
      await tester.tap(_id(id));
      await tester.pumpAndSettle();
    }

    Future<void> pick(WidgetTester tester, String dropdown, String name) async {
      await press(tester, dropdown);
      await tester.tap(find.text(name).last);
      await tester.pumpAndSettle();
    }

    Future<void> show(WidgetTester tester, Widget page) async {
      client.streamValley.groups.add([client.apiClient.group, ?client.apiClient.other]);
      final bloc = ManageAppBloc(client);
      await tester.runAsync(pumpEventQueue);
      await _show(
          tester,
          BlocProvider<ManagementRepositoryClientBloc>.fromBloc(
              bloc: client, child: BlocProvider<ManageAppBloc>(creator: (_, _) => bloc, child: page)));
    }

    group('group', () {
      const selector = 'group-permissions-group';
      const update = 'group-permissions-update';
      const read = 'group-permission-isaan-READ';
      const lock = 'group-permission-isaan-LOCK';
      const strategies = 'group-permissions-strategy-role';

      setUp(() => client.apiClient.other = Group(id: _uni, name: 'Uni', version: 7, portfolioId: 'p-omu'));

      Set<RoleType> uniRoles() => {for (final r in client.apiClient.other!.environmentRoles) ...r.roles};
      Set<ApplicationRoleType> uniAppRoles() =>
          {for (final r in client.apiClient.other!.applicationRoles) ...r.roles};

      Completer<void> slowSave() => client.apiClient.holds['PUT /mr-api/portfolio/p-omu/v2/group'] = Completer();
      Completer<void> slowEnvironments() {
        client.rocketOpened = true;
        return client.streamValley.environments = Completer();
      }

      for (final (what, slow) in [
        ('the update', slowSave),
        ('reading the environments after it', slowEnvironments),
      ]) {
        testWidgets('shows and saves the one chosen, when $what is slow', (tester) async {
          await show(tester, const GroupPermissionsWidget());
          await press(tester, read);
          await pick(tester, strategies, 'Create app strategy');
          final held = slow();
          await press(tester, update);
          await pick(tester, selector, 'Uni');

          held.complete();
          client.apiClient.holds.clear();
          await tester.pumpAndSettle();
          expect(client.said, ["Group 'Fwend' updated!"]);
          expect(ticked(tester, read), isFalse, reason: 'Uni may not read');
          expect(find.text('No app strategy permissions'), findsOneWidget);

          await press(tester, lock);
          await press(tester, update);
          expect(client.said.last, "Group 'Uni' updated!");
          expect(uniRoles(), {RoleType.LOCK});
          expect(uniAppRoles(), isEmpty);
          expect(client.apiClient.environmentRoles, {RoleType.READ});
          expect(client.apiClient.appRoles, {ApplicationRoleType.APP_STRATEGY_CREATE});
        });
      }

      testWidgets('shows what was saved, when it is chosen again before the update is done', (tester) async {
        await show(tester, const GroupPermissionsWidget());
        await press(tester, read);
        final held = slowSave();
        await press(tester, update);
        await pick(tester, selector, 'Uni');
        await pick(tester, selector, 'Fwend');
        expect(ticked(tester, read), isFalse, reason: 'not saved yet');

        held.complete();
        client.apiClient.holds.clear();
        await tester.pumpAndSettle();
        expect(ticked(tester, read), isTrue);

        await press(tester, lock);
        await press(tester, update);
        expect(client.apiClient.environmentRoles, {RoleType.READ, RoleType.LOCK});
      });

      testWidgets('shows the one chosen last, when one chosen before it is read later', (tester) async {
        client.apiClient.groupRoles = [RoleType.READ];
        await show(tester, const GroupPermissionsWidget());
        final held = client.apiClient.holds['/group/$_uni'] = Completer();
        await pick(tester, selector, 'Uni');
        await pick(tester, selector, 'Fwend');

        held.complete();
        await tester.pumpAndSettle();
        expect(ticked(tester, read), isTrue);
        await press(tester, update);
        expect(client.said, ["Group 'Fwend' updated!"]);
      });

      testWidgets('cannot be saved until the permissions of the one chosen are shown', (tester) async {
        await show(tester, const GroupPermissionsWidget());
        await press(tester, read);
        final held = client.apiClient.holds['/group/$_uni'] = Completer();
        await pick(tester, selector, 'Uni');
        await press(tester, update);
        expect(client.said, isEmpty, reason: 'Uni was chosen, but the permissions shown are still those of Fwend');
        expect(client.apiClient.environmentRoles, isEmpty);

        held.complete();
        client.apiClient.holds.clear();
        await tester.pumpAndSettle();
        expect(ticked(tester, read), isFalse, reason: 'Uni may not read');
        await press(tester, lock);
        await press(tester, update);
        expect(client.said, ["Group 'Uni' updated!"]);
        expect(uniRoles(), {RoleType.LOCK});
        expect(client.apiClient.environmentRoles, isEmpty);
      });
    });

    testWidgets('service account shows and saves the one chosen', (tester) async {
      client.apiClient.otherAccount = ServiceAccount(id: 'sa-tofu', name: 'Tofu', version: 1, permissions: []);
      await show(tester, const ServiceAccountPermissionsWidget());
      await press(tester, 'sa-permission-isaan-READ');
      final held = client.apiClient.holds['PUT /mr-api/portfolio/p-omu/service-account'] = Completer();
      await press(tester, 'sa-permissions-update');
      await pick(tester, 'sa-permissions-service-account', 'Tofu');

      held.complete();
      client.apiClient.holds.clear();
      await tester.pumpAndSettle();
      expect(client.said, ["Service account 'Chago' updated!"]);
      expect(ticked(tester, 'sa-permission-isaan-READ'), isFalse, reason: 'Tofu may not read');

      await press(tester, 'sa-permission-isaan-LOCK');
      await press(tester, 'sa-permissions-update');
      expect(client.said.last, "Service account 'Tofu' updated!");
      expect(client.apiClient.otherAccount!.permissions.single.permissions, [RoleType.LOCK]);
      expect(client.apiClient.accountRoles, [RoleType.READ]);
    });
  });

  // the group's and the service account's pages show the same two permissions for the three roles
  for (final (who, prefix, page) in [
    ('a group', 'group', const GroupPermissionsWidget() as Widget),
    ('a service account', 'sa', const ServiceAccountPermissionsWidget()),
  ]) {
    group('setting values and retiring, for $who', () {
      final set = '$prefix-permission-isaan-SET_VALUE';
      final retire = '$prefix-permission-isaan-RETIRE';

      List<RoleType> saved() => who == 'a group' ? client.apiClient.groupRoles : client.apiClient.accountRoles;

      Future<void> show(WidgetTester tester, List<RoleType> held) async {
        client.apiClient.groupRoles = [...held];
        client.apiClient.accountRoles = [...held];
        client.streamValley.groups.add([client.apiClient.group]);
        final bloc = ManageAppBloc(client);
        // the service accounts' page needs to have the portfolio
        await tester.runAsync(pumpEventQueue);
        await _show(
            tester,
            BlocProvider<ManagementRepositoryClientBloc>.fromBloc(
                bloc: client, child: BlocProvider<ManageAppBloc>(creator: (_, _) => bloc, child: page)));
      }

      bool ticked(WidgetTester tester, String id) =>
          tester.widget<Checkbox>(find.descendant(of: _id(id), matching: find.byType(Checkbox))).value!;

      testWidgets('are two columns, and the role for both is not a third', (tester) async {
        await show(tester, [RoleType.READ]);
        expect(find.text('Set value'), findsOneWidget);
        expect(find.text('Retire'), findsOneWidget);
        expect(_id('$prefix-permission-isaan-CHANGE_VALUE'), findsNothing);
      });

      for (final (held, canSet, canRetire) in [
        ([RoleType.READ], false, false),
        ([RoleType.READ, RoleType.CHANGE_VALUE], true, true),
        ([RoleType.READ, RoleType.SET_VALUE], true, false),
        ([RoleType.READ, RoleType.RETIRE], false, true),
        // only a script can have saved this
        ([RoleType.READ, RoleType.SET_VALUE, RoleType.RETIRE], true, true),
      ]) {
        testWidgets('$held shows them as $canSet and $canRetire', (tester) async {
          await show(tester, held);
          expect(ticked(tester, set), canSet);
          expect(ticked(tester, retire), canRetire);
        });
      }

      for (final (held, press, expected) in [
        ([RoleType.READ], [set], [RoleType.READ, RoleType.SET_VALUE]),
        ([RoleType.READ], [retire], [RoleType.READ, RoleType.RETIRE]),
        ([RoleType.READ], [set, retire], [RoleType.READ, RoleType.CHANGE_VALUE]),
        ([RoleType.READ, RoleType.CHANGE_VALUE], [retire], [RoleType.READ, RoleType.SET_VALUE]),
        ([RoleType.READ, RoleType.CHANGE_VALUE], [set], [RoleType.READ, RoleType.RETIRE]),
        ([RoleType.READ, RoleType.CHANGE_VALUE], [set, retire], [RoleType.READ]),
        ([RoleType.READ, RoleType.RETIRE], [set], [RoleType.READ, RoleType.CHANGE_VALUE]),
        // what isn't touched is saved as it was
        ([RoleType.READ, RoleType.CHANGE_VALUE], <String>[], [RoleType.READ, RoleType.CHANGE_VALUE]),
      ]) {
        testWidgets('$held is saved as $expected after pressing ${press.map((p) => p.split('-').last)}',
            (tester) async {
          await show(tester, held);
          for (final id in press) {
            final before = ticked(tester, id);
            await tester.tap(_id(id));
            await tester.pumpAndSettle();
            expect(ticked(tester, id), !before);
          }
          await tester.tap(_id('$prefix-permissions-update'));
          await tester.pumpAndSettle();
          expect(client.said, hasLength(1));
          expect(saved(), expected);
        });
      }
    });
  }

  testWidgets('members are sorted by the email shown, with those who show none first', (tester) async {
    client.apiClient.group.simpleMembers = [
      AnemicPerson(id: 'orm', name: 'Orm', email: 'Orm@omu.co', type: PersonType.person),
      AnemicPerson(id: 'chago', name: 'Chago', type: PersonType.serviceAccount),
      AnemicPerson(id: 'ling', name: 'หลิงหลิง', email: 'ling@omu.co', type: PersonType.person),
      // the server gives a service account an email made from its id, which isn't shown
      AnemicPerson(id: 'tofu', name: 'Tofu', email: 'n@admin.sa.featurehub.io', type: PersonType.serviceAccount),
    ];
    client.streamValley.groups.add([client.apiClient.group]);
    await _show(
        tester,
        BlocProvider<GroupBloc>(
            creator: (_, _) => GroupBloc(_fwend, client), child: const ManageGroupRoute(createGroup: false)));

    List<String> emails() => [
          for (final row in tester.widget<DataTable>(find.byType(DataTable)).rows) (row.cells[1].child as Text).data!
        ];

    Future<void> sort() async {
      await tester.tap(find.text('Email'));
      await tester.pumpAndSettle();
      expect(tester.takeException(), isNull);
    }

    expect(emails(), ['Orm@omu.co', '', 'ling@omu.co', '']);
    await sort();
    expect(emails(), ['', '', 'ling@omu.co', 'Orm@omu.co']);
    await sort();
    expect(emails(), ['Orm@omu.co', 'ling@omu.co', '', '']);
  });
}
