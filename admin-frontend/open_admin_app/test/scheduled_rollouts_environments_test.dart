import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/scheduled_rollouts_route.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:rxdart/rxdart.dart';

const _pastry = 'app-kwong-pastry';
const _omu = 'app-omu-and-co';

Environment _environment(String id, {String application = _pastry}) =>
    Environment(
      id: id,
      name: id,
      description: '',
      version: 1,
      applicationId: application,
      production: false,
    );

class _Valley implements StreamValley {
  final environments = BehaviorSubject<List<Environment>>();

  @override
  String? currentAppId = _pastry;

  @override
  String? currentEnvId;

  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      environments.stream;

  @override
  Stream<String?> get currentEnvIdStream => const Stream.empty();

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final _Valley streamValley = _Valley();

  @override
  void setCurrentEnvId(String? envId) => streamValley.currentEnvId = envId;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// What the person may do in each environment, by application. An environment that isn't here is one they have no
/// role in, as the server leaves those out.
class _Applications implements ApplicationServiceApi {
  final roles = <String, Map<String, List<RoleType>>>{
    _pastry: {
      'khon kaen': [RoleType.READ],
      'uni': [RoleType.READ, RoleType.CHANGE_VALUE],
    },
    _omu: {
      'chago': [RoleType.READ],
    },
  };

  /// the permissions of these applications are only answered once their completer is completed
  final slow = <String, Completer<void>>{};

  @override
  Future<ApplicationPermissions> applicationPermissions(
    String id, {
    dynamic options,
  }) async {
    await slow[id]?.future;
    return ApplicationPermissions(
      applicationRoles: [ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE],
      environments: [
        for (final e in (roles[id] ?? {}).entries)
          EnvironmentPermission(id: e.key, name: e.key, roles: e.value),
      ],
    );
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Features implements EnvironmentFeatureServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Groups implements FeatureGroupServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Api implements ScheduledRolloutServiceApi {
  final listed = <String>[];

  @override
  Future<ScheduledRolloutList> listScheduledRollouts(
    String eid, {
    bool? includeArchived,
    dynamic options,
  }) async {
    listed.add(eid);
    return ScheduledRolloutList(scheduledRollouts: []);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Finder _byId(String id) =>
    find.byWidgetPredicate((w) => w is FHTestId && w.id == id);

void main() {
  late _Client client;
  late _Applications applications;
  late _Api api;
  ScheduledRolloutsBloc? made;

  setUp(() {
    TestWidgetsFlutterBinding.ensureInitialized();
    client = _Client();
    applications = _Applications();
    api = _Api();
  });

  tearDown(() {
    made?.dispose();
    made = null;
  });

  /// made in the test, so that a widget test's fake time runs what it listens to
  ScheduledRolloutsBloc start() => made = ScheduledRolloutsBloc(
    client,
    api: api,
    features: _Features(),
    groups: _Groups(),
    applications: applications,
  );

  List<String> ids(List<Environment> environments) => [
    for (final e in environments) e.id,
  ];

  test('only the environments the person has a role in are offered', () async {
    final bloc = start();
    client.streamValley.environments.add([
      for (final e in ['isaan', 'khon kaen', 'uni']) _environment(e),
    ]);
    await pumpEventQueue();

    expect(ids(bloc.environments), ['khon kaen', 'uni']);
    expect(ids(await bloc.environmentsStream.first), ['khon kaen', 'uni']);
    // the first is chosen for them, and it isn't the one they have no role in
    expect(bloc.environmentId, 'khon kaen');
    expect(api.listed, ['khon kaen']);
  });

  test('someone with only an application role is offered no environment, and none is listed', () async {
    final bloc = start();
    applications.roles[_pastry] = {};
    client.streamValley.environments.add([
      for (final e in ['isaan', 'khon kaen']) _environment(e),
    ]);
    await pumpEventQueue();

    expect(bloc.environments, isEmpty);
    expect(bloc.environmentId, isNull);
    expect(api.listed, isEmpty);
  });

  test('the environment remembered from another page is not chosen if they have no role in it', () async {
    final bloc = start();
    client.streamValley.currentEnvId = 'isaan';
    client.streamValley.environments.add([
      for (final e in ['isaan', 'uni']) _environment(e),
    ]);
    await pumpEventQueue();

    expect(bloc.environmentId, 'uni');
  });

  test('the environments of an application left meanwhile are ignored when its permissions arrive late', () async {
    final bloc = start();
    final left = applications.slow[_pastry] = Completer();
    client.streamValley.environments.add([
      for (final e in ['isaan', 'uni']) _environment(e),
    ]);
    await pumpEventQueue();
    client.streamValley.environments.add([
      _environment('chago', application: _omu),
    ]);
    await pumpEventQueue();
    expect(ids(bloc.environments), ['chago']);

    left.complete();
    await pumpEventQueue();

    expect(ids(bloc.environments), ['chago']);
    expect(bloc.environmentId, 'chago');
  });

  testWidgets(
    'the page offers neither the environment nor a new scheduled rollout where they have no role',
    (tester) async {
      tester.view.physicalSize = const Size(1280, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      applications.roles[_pastry] = {};
      client.streamValley.environments.add([_environment('isaan')]);
      final bloc = start();
      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(
            body: SingleChildScrollView(
              child: BlocProvider.builder(
                creator: (_, _) => bloc,
                autoDispose: false,
                builder: (_, _) => const ScheduledRolloutsRoute(),
              ),
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();

      expect(_byId('environment-selector'), findsNothing);
      expect(_byId('rollout-new'), findsNothing);
      final l10n = await AppLocalizations.delegate.load(const Locale('en'));
      expect(find.text(l10n.noEnvironmentsAvailable), findsOneWidget);
    },
  );
}
