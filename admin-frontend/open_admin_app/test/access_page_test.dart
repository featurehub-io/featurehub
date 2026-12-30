import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/apps/group_permissions_widget.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/apps/service_account_permissions_widget.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

const _app = 'app-uni';

/// What the server has: the permissions of everyone, and every save it was sent.
class _Server {
  final groups = [
    Group(id: 'g-omu', name: 'Omu&Co', version: 1),
    Group(id: 'g-admin', name: 'LingOrm Administrators', version: 1, admin: true),
    Group(id: 'g-orm', name: 'กรณ์นภัส', version: 1),
    Group(
        id: 'g-fwend', name: 'Fwend', version: 1, portfolioRoles: {PortfolioGroupRoleType.GROUP_MEMBER_MANAGER}),
  ];
  final groupRoles = <String, Map<String, List<RoleType>>>{
    'g-omu': {'e-isaan': [RoleType.READ]}
  };
  final applicationRoles = <String, List<ApplicationRoleType>>{};
  final accounts = [ServiceAccount(id: 'sa-tofu', name: 'tofu', version: 1, description: 'char-siu')];
  final accountRoles = <String, Map<String, List<RoleType>>>{
    'sa-tofu': {'e-isaan': [RoleType.READ]}
  };

  final groupSaves = <UpdateGroup>[];
  final applicationSaves = <bool>[];
  final accountSaves = <ServiceAccount>[];
  Object? refuses;
  Object? readFails;

  /// what a save of a group waits for
  Future<void>? slow;

  /// what the next read of one group, or of one service account, waits for: it is answered with what was there before
  Future<void>? slowRead;

  /// what someone else does just after the next read of one group, or of one service account, is answered
  void Function()? afterRead;

  Future<T> read<T>(T now) async {
    final wait = slowRead;
    slowRead = null;
    await wait;
    final then = afterRead;
    afterRead = null;
    then?.call();
    return now;
  }

  void maybeRefuse() {
    final e = refuses;
    if (e != null) throw e;
  }
}

class _Environments implements EnvironmentServiceApi {
  final _Server server;
  _Environments(this.server);

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName != #findEnvironments) return super.noSuchMethod(invocation);
    final fails = server.readFails;
    if (fails != null) return Future<List<Environment>>.error(fails);
    return Future<List<Environment>>.value([
      for (final env in _environments())
        env
          ..groupRoles = [
            for (final MapEntry(key: group, value: roles) in server.groupRoles.entries)
              if (roles[env.id] != null)
                EnvironmentGroupRole(environmentId: env.id, groupId: group, roles: [...roles[env.id]!])
          ]
    ]);
  }
}

class _Groups implements GroupServiceApi {
  final _Server server;
  _Groups(this.server);

  Group _now(String id) {
    final group = server.groups.firstWhere((g) => g.id == id);
    return Group(id: id, name: group.name, version: group.version, portfolioRoles: group.portfolioRoles, environmentRoles: [
      for (final MapEntry(key: env, value: roles) in (server.groupRoles[id] ?? {}).entries)
        EnvironmentGroupRole(environmentId: env, groupId: id, roles: [...roles])
    ], applicationRoles: [
      if (server.applicationRoles[id] != null)
        ApplicationGroupRole(applicationId: _app, groupId: id, roles: [...server.applicationRoles[id]!])
    ]);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) {
    final args = invocation.positionalArguments;
    if (invocation.memberName == #getGroup) return server.read<Group>(_now(args[0]));
    if (invocation.memberName == #updateGroupOnPortfolioV2) {
      return Future<Group>(() async {
        await server.slow;
        server.maybeRefuse();
        final update = args[1] as UpdateGroup;
        final group = server.groups.firstWhere((g) => g.id == update.id);
        if (group.version != update.version) throw ApiException(422, 'version');
        group.version = group.version + 1;
        server.groupSaves.add(update);
        for (final role in update.environmentRoles) {
          (server.groupRoles[update.id] ??= {})[role.environmentId] = role.roles;
        }
        final application = invocation.namedArguments[#updateApplicationGroupRoles] == true;
        server.applicationSaves.add(application);
        if (application) server.applicationRoles[update.id] = [...?update.applicationRoles?.expand((r) => r.roles)];
        return _now(update.id);
      });
    }
    return super.noSuchMethod(invocation);
  }
}

class _Accounts implements ServiceAccountServiceApi {
  final _Server server;
  _Accounts(this.server);

  ServiceAccount _now(ServiceAccount a) =>
      ServiceAccount(id: a.id, name: a.name, version: a.version, description: a.description, permissions: [
        for (final MapEntry(key: env, value: roles) in (server.accountRoles[a.id] ?? {}).entries)
          ServiceAccountPermission(environmentId: env, permissions: [...roles])
      ]);

  @override
  dynamic noSuchMethod(Invocation invocation) {
    final args = invocation.positionalArguments;
    if (invocation.memberName == #searchServiceAccountsInPortfolio) {
      // the whole portfolio when no application is given; the other application is in another portfolio, which has none
      final applicationId = invocation.namedArguments[#applicationId];
      return Future<List<ServiceAccount>>.value([
        if (applicationId == null || applicationId == _app)
          for (final a in server.accounts) _now(a)
      ]);
    }
    if (invocation.memberName == #getServiceAccount) {
      return server.read<ServiceAccount>(_now(server.accounts.firstWhere((a) => a.id == args[0])));
    }
    if (invocation.memberName == #updateServiceAccountOnPortfolio) {
      return Future<ServiceAccount>(() {
        server.maybeRefuse();
        final update = args[1] as ServiceAccount;
        final account = server.accounts.firstWhere((a) => a.id == update.id);
        if (account.version != update.version) throw ApiException(422, 'version');
        account.version = account.version! + 1;
        server.accountSaves.add(update);
        server.accountRoles[update.id] = {for (final p in update.permissions) p.environmentId: p.permissions};
        return _now(update);
      });
    }
    return super.noSuchMethod(invocation);
  }
}

class _Valley implements StreamValley {
  /// reads the portfolio's groups again
  Future<List<Group>> Function()? readGroups;

  @override
  Future<List<Group>> getCurrentPortfolioGroups({bool force = false}) => readGroups!();
  @override
  void triggerRocket() {}
  @override
  Future<void> getEnvironmentServiceAccountPermissions() async {}

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Client implements ManagementRepositoryClientBloc {
  final _Server server;
  final said = <String>[];
  final errors = <Object?>[];
  final routes = BehaviorSubject<RouteChange?>();
  @override
  final _Valley streamValley = _Valley();
  @override
  late final EnvironmentServiceApi environmentServiceApi = _Environments(server);
  @override
  late final GroupServiceApi groupServiceApi = _Groups(server);
  @override
  late final ServiceAccountServiceApi serviceAccountServiceApi = _Accounts(server);
  @override
  final ServerCapabilities identityProviders = _Providers();

  _Client(this.server);

  @override
  bool get rocketOpened => false;
  @override
  RouteChange? get currentRoute => routes.valueOrNull;
  @override
  Stream<RouteChange?> get routeChangedStream => routes.stream;
  @override
  void swapRoutes(RouteChange route) => routes.add(route);
  @override
  void addSnackbar(Widget? content) => said.add((content as Text).data!);
  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle, bool showDetails = true, String messageBody = ''}) async =>
      errors.add(e);
  @override
  void customError({String messageTitle = 'failure', String messageBody = ''}) => errors.add(messageTitle);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Providers implements ServerCapabilities {
  @override
  bool get featurePropertyExtendedDataEnabled => false;

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

class _Bloc implements ManageAppBloc {
  @override
  final _Client mrClient;
  final environments = BehaviorSubject.seeded(_environments());
  late final groups = BehaviorSubject.seeded(mrClient.server.groups);

  _Bloc(this.mrClient) {
    mrClient.streamValley.readGroups = () async {
      groups.add(mrClient.server.groups);
      return mrClient.server.groups;
    };
  }

  /// another application, with an environment of its own
  void choose(String app) {
    applicationId = app;
    environments.add([Environment(id: 'e-uni', name: 'uni', applicationId: app, version: 1)]);
  }

  @override
  String? applicationId = _app;
  @override
  Portfolio? get portfolio => Portfolio(id: 'p-omu', name: 'Omu&Co', version: 1);
  @override
  Stream<List<Environment>> get environmentsStream => environments.stream;
  @override
  Stream<List<Group>> get groupsStream => groups.stream;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

List<Environment> _environments([String app = _app]) => [
      Environment(id: 'e-isaan', name: 'isaan', applicationId: app, version: 1),
      Environment(
          id: 'e-kk',
          name: 'kohn kaen',
          applicationId: app,
          version: 1,
          priorEnvironmentId: 'e-isaan',
          policy: EnvironmentPolicy(
              id: 'policy',
              name: 'production',
              colour: EnvironmentPolicyColour.RED,
              lockDefault: true,
              retireDefault: false,
              aiChanges: false,
              deleteWarning: true,
              legacyProduction: true,
              originalProduction: true,
              version: 1)),
    ];

Finder _id(String id) =>
    find.byWidgetPredicate((w) => w is Semantics && w.properties.identifier == id, description: 'test id $id');

void main() {
  late _Server server;
  late _Client client;
  late _Bloc bloc;

  setUp(() {
    server = _Server();
    client = _Client(server);
    bloc = _Bloc(client);
  });

  Future<void> show(WidgetTester tester, Widget page, {Size size = const Size(1300, 900), ThemeData? theme}) async {
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(MaterialApp(
      theme: theme ?? buildTheme(flexSchemeLight, FHColors.light),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
        body: BlocProvider<ManagementRepositoryClientBloc>(
            creator: (_, _) => client, child: BlocProvider<ManageAppBloc>(creator: (_, _) => bloc, child: page)),
      ),
    ));
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, String id) async {
    await tester.ensureVisible(_id(id));
    await tester.tap(_id(id));
    await tester.pumpAndSettle();
  }

  /// presses [save], and chooses another application before what it reads first is answered
  Future<void> switchDuringSave(WidgetTester tester, String save) async {
    final read = Completer<void>();
    server.slowRead = read.future;
    await tester.tap(_id(save));
    await tester.pump();
    bloc.choose('app-chago');
    await tester.pump(const Duration(milliseconds: 100));
    read.complete();
    await tester.pumpAndSettle();
  }

  String said(WidgetTester tester, String id) => tester.getSemantics(_id(id)).getSemanticsData().label;

  Future<void> showGroups(WidgetTester tester, {Size size = const Size(1300, 900)}) {
    client.routes.add(RouteChange('/app-settings', params: {'tab': ['group-permissions']}));
    return show(tester, const GroupPermissionsWidget(), size: size);
  }

  group('the table of everyone', () {
    testWidgets('says what each group may do in each environment', (tester) async {
      await showGroups(tester);
      expect(said(tester, 'group-access-Omu&Co-isaan'), 'Omu&Co in isaan: View');
      expect(said(tester, 'group-access-Omu&Co-kohn kaen'), 'Omu&Co in kohn kaen: No access');
      expect(said(tester, 'group-access-LingOrm Administrators-isaan'), 'LingOrm Administrators in isaan: Manage');
      expect(said(tester, 'group-access-Fwend-isaan'), 'Fwend in isaan: No access');
      // administrators are the least often looked for
      expect(tester.getTopLeft(find.text('LingOrm Administrators')).dy,
          greaterThan(tester.getTopLeft(find.text('Fwend')).dy));
    });

    testWidgets("can't change administrators, nor a group that manages members, which the server ignores",
        (tester) async {
      await showGroups(tester);
      for (final name in ['LingOrm Administrators', 'Fwend']) {
        await tester.tap(_id('group-access-$name-isaan'), warnIfMissed: false);
        await tester.pumpAndSettle();
        expect(_id('group-access-level-view'), findsNothing);
        await tap(tester, 'group-access-open-$name');
        expect(_id('group-level-isaan-view'), findsNothing);
        await tap(tester, 'group-access-back');
      }
    });

    testWidgets('changes to several groups are saved together, each sending only what changed', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-kohn kaen');
      await tap(tester, 'group-access-level-change');
      expect(find.textContaining('This is production. Everyone in Omu&Co'), findsOneWidget);
      await tap(tester, 'group-access-กรณ์นภัส-isaan');
      await tap(tester, 'group-access-level-view');
      expect(find.textContaining('This is production'), findsNothing);
      expect(find.text('2 changes'), findsOneWidget);

      await tap(tester, 'group-permissions-update');
      expect(server.groupSaves.map((s) => s.id), ['g-omu', 'g-orm']);
      expect(server.groupSaves.first.environmentRoles.map((r) => r.environmentId), ['e-kk']);
      expect(server.applicationSaves, [false, false]);
      expect(client.said, ['Permissions saved for Omu&Co, กรณ์นภัส']);
      expect(_id('group-permissions-update'), findsNothing);
      expect(said(tester, 'group-access-Omu&Co-kohn kaen'), 'Omu&Co in kohn kaen: Change');
    });

    testWidgets('a refused save is said, and the change is kept to be tried again', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-level-manage');
      server.refuses = ApiException(500, 'kwong pastry is closed');
      await tap(tester, 'group-permissions-update');
      expect(client.errors, hasLength(1));
      expect(client.said, isEmpty);
      expect(find.text('1 change'), findsOneWidget);

      server.refuses = null;
      await tap(tester, 'group-permissions-update');
      expect(client.said, ["Group 'Omu&Co' updated!"]);
      expect(server.groupRoles['g-omu']!['e-isaan'], containsAll([RoleType.LOCK, RoleType.UNLOCK]));
    });

    testWidgets('someone else saving the group first neither refuses this save nor is undone by it', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-level-change');
      server.groups.first.version = 7;
      server.groupRoles['g-omu']!['e-kk'] = [RoleType.READ];
      await tap(tester, 'group-permissions-update');
      expect(client.errors, isEmpty);
      expect(server.groupRoles['g-omu']!['e-kk'], [RoleType.READ]);
      expect(said(tester, 'group-access-Omu&Co-kohn kaen'), 'Omu&Co in kohn kaen: View');
    });

    testWidgets('a change someone else makes during the save refuses it, and is not undone by it', (tester) async {
      await showGroups(tester);
      server.applicationRoles['g-omu'] = [ApplicationRoleType.APP_STRATEGY_CREATE];
      await tap(tester, 'group-access-open-Omu&Co');
      await tap(tester, 'group-permissions-feature-role-create');
      server.afterRead = () {
        server.groups.first.version++;
        server.applicationRoles['g-omu'] = [];
      };
      await tap(tester, 'group-permissions-update');
      expect(client.errors, hasLength(1));
      expect(server.applicationRoles['g-omu'], isEmpty);
      expect(find.text('1 change'), findsOneWidget);

      await tap(tester, 'group-permissions-update');
      expect(server.applicationRoles['g-omu'], [ApplicationRoleType.FEATURE_CREATE]);
    });

    testWidgets('a group that has come to manage members is not said to be saved, and is shown as it is now',
        (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-level-change');
      await tap(tester, 'group-access-กรณ์นภัส-isaan');
      await tap(tester, 'group-access-level-view');
      server.groups[2] = Group(
          id: 'g-orm', name: 'กรณ์นภัส', version: 2, portfolioRoles: {PortfolioGroupRoleType.GROUP_MEMBER_MANAGER});
      await tap(tester, 'group-permissions-update');
      expect(client.errors, ['Permissions not saved for กรณ์นภัส']);
      expect(client.said, ["Group 'Omu&Co' updated!"]);
      expect(server.groupSaves.map((s) => s.id), ['g-omu']);
      expect(_id('group-permissions-update'), findsNothing);
      await tester.tap(_id('group-access-กรณ์นภัส-isaan'), warnIfMissed: false);
      await tester.pumpAndSettle();
      expect(said(tester, 'group-access-กรณ์นภัส-isaan'), 'กรณ์นภัส in isaan: No access');
      expect(_id('group-access-level-view'), findsNothing);
    });

    testWidgets('what was read before a save does not replace what was saved', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      // opening another cell of the group reads it again: that answer is late
      final late = Completer<void>();
      server.slowRead = late.future;
      await tap(tester, 'group-access-Omu&Co-kohn kaen');
      await tap(tester, 'group-access-level-view');
      await tap(tester, 'group-permissions-update');
      late.complete();
      await tester.pumpAndSettle();
      expect(server.groupRoles['g-omu']!['e-kk'], [RoleType.READ]);
      expect(said(tester, 'group-access-Omu&Co-kohn kaen'), 'Omu&Co in kohn kaen: View');
    });

    testWidgets('one looked at but not changed shows what it may do when everyone is read again', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-กรณ์นภัส-isaan');
      server.groupRoles['g-omu'] = {};
      await tap(tester, 'group-access-level-view');
      await tap(tester, 'group-permissions-update');
      expect(said(tester, 'group-access-Omu&Co-isaan'), 'Omu&Co in isaan: No access');
    });

    testWidgets('changes are still there after looking at another tab', (tester) async {
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['group-permissions']}));
      final tabs = TabController(length: 2, vsync: tester);
      addTearDown(tabs.dispose);
      await show(tester,
          TabBarView(controller: tabs, children: const [GroupPermissionsWidget(), Center(child: Text('Fwend'))]));
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-level-change');
      tabs.index = 1;
      await tester.pumpAndSettle();
      expect(find.text('Fwend'), findsOneWidget);
      tabs.index = 0;
      await tester.pumpAndSettle();
      expect(find.text('1 change'), findsOneWidget);
      await tap(tester, 'group-permissions-update');
      expect(server.groupSaves.map((s) => s.id), ['g-omu']);
    });

    testWidgets('discarding puts everything back', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-level-none');
      expect(said(tester, 'group-access-Omu&Co-isaan'), 'Omu&Co in isaan: No access. Not saved');
      await tap(tester, 'group-permissions-cancel');
      expect(said(tester, 'group-access-Omu&Co-isaan'), 'Omu&Co in isaan: View');
      expect(server.groupSaves, isEmpty);
    });

    testWidgets('changes for an application that was left are not made to the next', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-level-none');
      bloc.applicationId = 'app-chago';
      bloc.environments.add(_environments('app-chago'));
      await tester.pumpAndSettle();
      expect(_id('group-permissions-update'), findsNothing);
    });

    testWidgets('a save is finished in the application it was made in, though another is chosen meanwhile',
        (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-Omu&Co-isaan');
      await tap(tester, 'group-access-level-none');
      await tap(tester, 'group-access-กรณ์นภัส-isaan');
      await tap(tester, 'group-access-level-view');
      await switchDuringSave(tester, 'group-permissions-update');
      expect(server.groupSaves.map((s) => s.id), ['g-omu', 'g-orm']);
      expect(server.groupRoles['g-omu']?['e-isaan'] ?? const [], isEmpty);
      expect(server.groupRoles['g-orm']!['e-isaan'], [RoleType.READ]);
      expect(client.said, ['Permissions saved for Omu&Co, กรณ์นภัส']);
    });

    testWidgets('one that could not be read says so, and can be tried again', (tester) async {
      server.readFails = ApiException(500, 'juad');
      await showGroups(tester);
      expect(find.text("The permissions couldn't be read."), findsOneWidget);
      server.readFails = null;
      await tester.tap(find.text('Try again'));
      await tester.pumpAndSettle();
      expect(_id('group-access-Omu&Co-isaan'), findsOneWidget);
    });

    for (final size in [const Size(390, 760), const Size(700, 500), const Size(1300, 900)]) {
      testWidgets('fits a window ${size.width.toInt()} wide, in dark too', (tester) async {
        client.routes.add(RouteChange('/app-settings', params: {'tab': ['group-permissions']}));
        await show(tester, const GroupPermissionsWidget(),
            size: size, theme: buildTheme(flexSchemeDark, FHColors.dark));
        await tap(tester, 'group-access-Omu&Co-isaan');
        // where there is no room for the panel, everything the group may do is opened instead
        expect(_id('group-access-back'), size.width < 840 ? findsOneWidget : findsNothing);
        if (size.width >= 840) await tap(tester, 'group-access-everything');
        await tap(tester, 'group-permissions-more-isaan');
        await tap(tester, 'group-permission-isaan-LOCK');
        expect(_id('group-permissions-update'), findsOneWidget);
      });
    }
  });

  group('one group', () {
    testWidgets('named in the address is opened though the groups come after the page', (tester) async {
      bloc.groups.add([]);
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['group-permissions'], 'group': ['g-orm']}));
      Timer(const Duration(milliseconds: 500), () => bloc.groups.add(server.groups));
      await show(tester, const GroupPermissionsWidget());
      expect(said(tester, 'group-permissions-group'), contains('กรณ์นภัส'));
      expect(client.currentRoute!.params['group'], ['g-orm']);
    });

    testWidgets('is given single permissions, and read comes with them', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-open-กรณ์นภัส');
      expect(client.currentRoute!.params['group'], ['g-orm'], reason: 'the address leads back here');
      await tap(tester, 'group-permissions-more-isaan');
      await tap(tester, 'group-permission-isaan-LOCK');
      expect(_id('group-level-isaan-custom'), findsOneWidget);
      await tap(tester, 'group-permissions-update');
      expect(server.groupRoles['g-orm'], {'e-isaan': unorderedEquals([RoleType.READ, RoleType.LOCK])});
    });

    testWidgets('may set values without retiring them, and both are saved as the role from before the two', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-open-กรณ์นภัส');
      await tap(tester, 'group-permissions-more-isaan');
      expect(_id('group-permission-isaan-CHANGE_VALUE'), findsNothing);
      for (final (press, roles) in [
        ('SET_VALUE', [RoleType.READ, RoleType.SET_VALUE]),
        ('RETIRE', [RoleType.READ, RoleType.CHANGE_VALUE]),
        ('SET_VALUE', [RoleType.READ, RoleType.RETIRE]),
      ]) {
        await tap(tester, 'group-permission-isaan-$press');
        await tap(tester, 'group-permissions-update');
        expect(server.groupRoles['g-orm'], {'e-isaan': unorderedEquals(roles)});
      }
    });

    testWidgets('another opened while a slow save is on its way keeps its own permissions', (tester) async {
      await showGroups(tester);
      final saving = Completer<void>();
      server.slow = saving.future;
      await tap(tester, 'group-access-open-Omu&Co');
      await tap(tester, 'group-level-isaan-manage');
      await tester.tap(_id('group-permissions-update'));
      await tester.pump();
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['group-permissions'], 'group': ['g-orm']}));
      // the save is still waiting, and shows that it is
      await tester.pump(const Duration(milliseconds: 500));
      await tester.pump(const Duration(milliseconds: 500));
      saving.complete();
      server.slow = null;
      await tester.pumpAndSettle();
      expect(server.groupSaves.map((s) => s.id), ['g-omu']);
      expect(said(tester, 'group-permissions-group'), contains('กรณ์นภัส'));

      await tap(tester, 'group-level-isaan-view');
      await tap(tester, 'group-permissions-update');
      expect(server.groupSaves.map((s) => s.id), ['g-omu', 'g-orm']);
      expect(server.groupRoles['g-orm'], {'e-isaan': [RoleType.READ]});
      expect(server.groupRoles['g-omu']!['e-isaan'], containsAll([RoleType.LOCK, RoleType.CHANGE_VALUE]));
    });

    testWidgets('has its strategy permission changed twice, and each is saved', (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-open-Omu&Co');
      for (final (to, roles) in [
        ('create', [ApplicationRoleType.APP_STRATEGY_CREATE]),
        ('none', <ApplicationRoleType>[]),
        ('all', [ApplicationRoleType.APP_STRATEGY_CREATE, ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE]),
      ]) {
        await tap(tester, 'group-permissions-strategy-role-$to');
        await tap(tester, 'group-permissions-update');
        expect(server.applicationRoles['g-omu'], roles);
      }
      expect(server.groupRoles['g-omu'], {'e-isaan': [RoleType.READ]}, reason: 'nothing else was sent');
    });

    testWidgets("the menu's option for the page goes back to the table, and changes are still there", (tester) async {
      await showGroups(tester);
      await tap(tester, 'group-access-open-Omu&Co');
      await tap(tester, 'group-level-isaan-none');
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['group-permissions']}));
      await tester.pumpAndSettle();
      expect(said(tester, 'group-access-Omu&Co-isaan'), 'Omu&Co in isaan: No access. Not saved');
    });
  });

  group('service accounts', () {
    testWidgets('one named in the address is opened, and going back takes it out of the address', (tester) async {
      client.routes.add(RouteChange('/app-settings', params: {
        'tab': ['service-accounts'],
        'service-account': ['sa-tofu']
      }));
      await show(tester, const ServiceAccountPermissionsWidget());
      expect(_id('sa-level-isaan-view'), findsOneWidget);
      expect(find.text('Across the whole application'), findsNothing, reason: 'only groups have those');
      await tap(tester, 'sa-access-back');
      expect(client.currentRoute!.params.containsKey('service-account'), isFalse);
      expect(said(tester, 'sa-access-tofu-isaan'), 'tofu in isaan: View');
    });

    testWidgets('a change to one environment sends the others as they are, or they would be taken away',
        (tester) async {
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['service-accounts']}));
      await show(tester, const ServiceAccountPermissionsWidget());
      await tap(tester, 'sa-access-tofu-kohn kaen');
      await tap(tester, 'sa-access-level-change');
      expect(find.textContaining("Anything using tofu's keys"), findsOneWidget);
      await tap(tester, 'sa-permissions-update');
      expect({for (final p in server.accountSaves.single.permissions) p.environmentId: p.permissions}, {
        'e-isaan': [RoleType.READ],
        'e-kk': unorderedEquals([RoleType.READ, RoleType.CHANGE_VALUE]),
      });
      expect(client.said, ["Service account 'tofu' updated!"]);
    });

    testWidgets('a save is finished in the application it was made in, though another is chosen meanwhile',
        (tester) async {
      server.accounts.add(ServiceAccount(id: 'sa-chago', name: 'chago', version: 1, description: 'kwong pastry'));
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['service-accounts']}));
      await show(tester, const ServiceAccountPermissionsWidget());
      await tap(tester, 'sa-access-tofu-kohn kaen');
      await tap(tester, 'sa-access-level-view');
      await tap(tester, 'sa-access-chago-isaan');
      await tap(tester, 'sa-access-level-view');
      await switchDuringSave(tester, 'sa-permissions-update');
      expect(server.accountRoles['sa-tofu'], {'e-isaan': [RoleType.READ], 'e-kk': [RoleType.READ]});
      expect(server.accountRoles['sa-chago'], {'e-isaan': [RoleType.READ], 'e-kk': <RoleType>[]});
      expect(client.said, ['Permissions saved for tofu, chago']);
    });

    testWidgets('access someone else takes away during the save is not given back', (tester) async {
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['service-accounts']}));
      await show(tester, const ServiceAccountPermissionsWidget());
      await tap(tester, 'sa-access-tofu-kohn kaen');
      await tap(tester, 'sa-access-level-view');
      server.afterRead = () {
        server.accounts.single.version = 9;
        server.accountRoles['sa-tofu'] = {};
      };
      await tap(tester, 'sa-permissions-update');
      expect(client.errors, hasLength(1));
      expect(server.accountRoles['sa-tofu'], isEmpty);
      await tap(tester, 'sa-permissions-update');
      expect(server.accountRoles['sa-tofu'], {'e-isaan': <RoleType>[], 'e-kk': [RoleType.READ]});
    });

    testWidgets('access someone else gave since the page was opened is kept by a save', (tester) async {
      client.routes.add(RouteChange('/app-settings', params: {'tab': ['service-accounts']}));
      await show(tester, const ServiceAccountPermissionsWidget());
      await tap(tester, 'sa-access-tofu-kohn kaen');
      await tap(tester, 'sa-access-level-view');
      server.accountRoles['sa-tofu'] = {
        'e-isaan': [RoleType.READ, RoleType.LOCK]
      };
      await tap(tester, 'sa-permissions-update');
      expect(server.accountRoles['sa-tofu'], {
        'e-isaan': unorderedEquals([RoleType.READ, RoleType.LOCK]),
        'e-kk': [RoleType.READ],
      });
    });
  });
}
