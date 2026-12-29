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

/// The server, with one group and one service account. It keeps their roles as they are sent, and answers with what it
/// kept.
class _Server extends ApiClient {
  Group group = Group(id: _fwend, name: 'Fwend', version: 1, portfolioId: 'p-omu');
  bool refuse = false;

  ServiceAccount account = ServiceAccount(id: 'sa-chago', name: 'Chago', version: 1, permissions: []);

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
    final Object json;
    if (path.contains('/application/')) {
      json = Application(id: _pastry, name: 'kwong pastry', description: 'char-siu', portfolioId: 'p-omu', version: 1,
          environments: [Environment(id: _isaan, name: 'isaan', applicationId: _pastry, version: 1)]);
    } else if (path.endsWith('/portfolio/p-omu/service-account')) {
      if (options.method == 'PUT') {
        account = ServiceAccount.fromJson(jsonDecode(jsonEncode(body)));
        json = account;
      } else {
        json = [account];
      }
    } else if (path.contains('/service-account/')) {
      json = account;
    } else if (path.endsWith('/v2/group')) {
      if (refuse) return ApiResponse(403, {}, Stream.value(utf8.encode('{}')));
      final sent = UpdateGroup.fromJson(jsonDecode(jsonEncode(body)));
      expect(sent.version, group.version);
      group = Group(id: _fwend, name: 'Fwend', version: group.version + 1, portfolioId: 'p-omu',
          applicationRoles: sent.applicationRoles, environmentRoles: sent.environmentRoles);
      json = group;
    } else if (path.contains('/group/')) {
      json = group;
    } else {
      json = [];
    }
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }
}

class _Valley implements StreamValley {
  final groups = BehaviorSubject<List<Group>>();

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
  bool get rocketOpened => false;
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
