import 'dart:async';
import 'dart:convert';

import 'package:dio/dio.dart' show Options;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/config/route_handlers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/routes/fh_navigator.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/edit_feature_value_widget.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_override.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/json_viewer_field.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';
import 'package:shared_preferences/shared_preferences.dart';

// The page that edits the value of a feature in an environment, opened by its address alone. The real bloc and editor
// are used, with only the server faked.

const _app = 'app-pastry';

/// the policy that the environment prod has
final _charSiu = EnvironmentPolicy(
    id: 'policy-char-siu',
    name: 'char-siu',
    colour: EnvironmentPolicyColour.RED,
    lockDefault: true,
    retireDefault: false,
    aiChanges: false,
    deleteWarning: true,
    legacyProduction: true,
    originalProduction: true,
    version: 1);
const _portfolio = 'portfolio-kwong';

final l10n = AppLocalizationsEn();

FeatureValue _value(String key, String env, String? value,
        {bool locked = false,
        bool group = false,
        bool applicationStrategy = false}) =>
    FeatureValue(
      id: 'fv-$key-$env',
      key: key,
      environmentId: env,
      locked: locked,
      retired: false,
      version: 1,
      value: value,
      // ignore: deprecated_member_use
      valueString: value,
      rolloutStrategies: [],
      featureGroupStrategies: [
        if (group)
          ThinGroupRolloutStrategy(
              featureGroupId: 'g1', name: 'regulars', value: 'x')
      ],
      rolloutStrategyInstances: [
        if (applicationStrategy)
          RolloutStrategyInstance(
              strategyId: 's-isaan', name: 'isaan', value: 'isaan')
      ],
      portfolioStrategyInstances: [],
    );

class _Server extends ApiClient {
  var values = <String, String?>{'dev': 'tofu-dev', 'prod': 'tofu-prod'};
  var canLock = false;

  /// what allows changing its values
  var change = [RoleType.CHANGE_VALUE];

  /// whether its values have a feature group's strategy
  var groups = false;

  /// whether its values have an application strategy
  var applicationStrategies = false;
  var locked = <String>{};
  var noAccess = <String>{};
  var refuses = false;

  /// what saving waits for before it is answered
  Future<void>? saveHeld;
  var type = FeatureValueType.STRING;

  /// environments the feature has no value in
  var missing = <String>{};

  /// the page of the search the feature is on
  var onPage = 0;

  /// what loading the application is answered with, when not found
  int? applicationError;
  final saved = <FeatureValue>[];

  /// the scheduled rollout that covers it, by environment
  var rollouts = <String, ScheduledRollout>{};
  final rolloutsAsked = <String>[];

  /// what was done to a scheduled rollout
  final rolloutActions = <String>[];

  /// whether reading the feature again fails
  var readFails = false;

  /// what reading the feature again waits for
  Completer<void>? readHeld;

  @override
  Future<ApiResponse> invokeAPI(
      String path,
      Iterable<QueryParam> queryParams,
      Object? body,
      List<String> authNames,
      Options options) async {
    final Object json;
    if (path.endsWith('/feature/tofu/scheduled-rollouts')) {
      final env = path.split('/')[3];
      rolloutsAsked.add(env);
      json = ScheduledRolloutList(scheduledRollouts: [?rollouts[env]]).toJson();
    } else if (path.contains('/scheduled-rollout/')) {
      if (options.method != 'GET') {
        rolloutActions.add(path.split('/').last);
        rollouts['prod']!.status = ScheduledRolloutStatus.PAUSED;
      }
      json = rollouts['prod']!.toJson();
    } else if (path.endsWith('/all-feature-environment')) {
      await readHeld?.future;
      if (readFails) throw ApiException(500, 'try later');
      expect(queryParams.any((q) => q.name == 'filter' && q.value.endsWith('ofu')),
          isTrue);
      final page = int.parse(
          queryParams.where((q) => q.name == 'page').firstOrNull?.value ?? '0');
      json = ApplicationFeatureValues(
        applicationId: _app,
        // the server finds what contains the key too
        features: [
          for (final key in ['silken_tofu', if (page == onPage) 'tofu'])
            Feature(
                id: 'id-$key',
                key: key,
                name: 'Name of $key',
                valueType: type,
                version: 1)
        ],
        maxFeatures: 2 + onPage,
        environments: [
          for (final env in values.keys)
            EnvironmentFeatureValues(
              environmentId: env,
              environmentName: 'the-$env',
              features: noAccess.contains(env)
                  ? []
                  : [
                      _value('silken_tofu', env, 'silken'),
                      if (!missing.contains(env))
                        _value('tofu', env, values[env],
                            locked: locked.contains(env),
                            group: groups,
                            applicationStrategy: applicationStrategies),
                    ],
              roles: noAccess.contains(env)
                  ? []
                  : [
                      RoleType.READ,
                      ...change,
                      RoleType.UNLOCK,
                      if (canLock) RoleType.LOCK,
                    ],
            ),
        ],
      ).toJson();
    } else if (path.endsWith('/environment')) {
      json = [
        for (final env in values.keys)
          Environment(
                  id: env,
                  name: 'the-$env',
                  applicationId: _app,
                  version: 1,
                  policy: env == 'prod' ? _charSiu : null)
              .toJson()
      ];
    } else if (options.method == 'GET' && path.endsWith('/application/$_app')) {
      if (applicationError != null) {
        throw ApiException(applicationError!, 'no application');
      }
      json = Application(
              id: _app, name: 'Pastry', version: 1, portfolioId: _portfolio)
          .toJson();
    } else if (options.method == 'PUT') {
      await saveHeld;
      if (refuses) throw ApiException(409, 'someone else changed it');
      saved.addAll((body as List).map((v) => v is FeatureValue
          ? v
          : FeatureValue.fromJson(v as Map<String, dynamic>)));
      json = <Object>[];
    } else {
      throw ApiException(404, 'nothing at ${options.method} $path');
    }
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }
}

class _StreamValley implements StreamValley {
  final portfolioIds = BehaviorSubject<String?>.seeded('portfolio-other');

  @override
  Stream<String?> get currentPortfolioIdStream => portfolioIds.stream;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final errors = <Object?>[];
  final routes = <RouteChange>[];
  final portfolios = <String?>[];
  final environments = <String?>[];

  @override
  final _Server apiClient;
  @override
  final _StreamValley streamValley = _StreamValley();
  @override
  final adminUiLevelCheck = AdminUiLevelCheck();

  _Client(this.apiClient);

  @override
  late final ServerCapabilities identityProviders =
      ServerCapabilities(this, apiClient);

  @override
  void swapRoutes(RouteChange route) => routes.add(route);

  @override
  void setCurrentEnvId(String? id) => environments.add(id);

  @override
  void setCurrentPid(String? pid) {
    portfolios.add(pid);
    streamValley.portfolioIds.add(pid);
  }

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
          {String? messageTitle,
          String messageBody = '',
          bool showDetails = true}) async =>
      errors.add(e);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  late _Server server;
  late _Client client;
  late Map<String, List<String>> params;

  setUpAll(() async {
    SharedPreferences.setMockInitialValues({});
    await prefs.getInt('');
  });

  setUp(() {
    server = _Server();
    client = _Client(server);
    params = {
      'appid': [_app],
      'key': ['tofu'],
      'envid': ['prod'],
    };
    FeaturesTableView.forget();
    ManagementRepositoryClientBloc.router = FHRouter(
        mrBloc: client,
        notFoundHandler: Handler(handlerFunc: (c, p) => const SizedBox()));
    permissionCheckHandler =
        (route, bloc, {autoFailPermissions = const []}) => true;
  });

  Future<void> show(WidgetTester tester) async {
    await tester.pumpWidget(MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
            body: SingleChildScrollView(
                child: routeCreator.featureValues(client, params: params)))));
    await tester.runAsync(pumpEventQueue);
    await tester.pumpAndSettle();
  }

  Future<void> open(WidgetTester tester,
      {Size size = const Size(1400, 1100)}) async {
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await show(tester);
    await tester.runAsync(pumpEventQueue);
  }

  String field(WidgetTester tester) =>
      tester.widget<TextField>(find.byType(TextField)).controller!.text;

  Future<void> type(WidgetTester tester, String text) async {
    await tester.enterText(find.byType(TextField), text);
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.tap(finder);
    await tester.runAsync(pumpEventQueue);
    await tester.pumpAndSettle();
  }

  testWidgets('shows the feature and environment in its address',
      (tester) async {
    await open(tester);
    expect(find.text('Name of tofu'), findsOneWidget);
    expect(field(tester), 'tofu-prod');
    expect(find.byTooltip(l10n.envPolicyNamed('char-siu')), findsOneWidget);
    expect(client.errors, isEmpty);
  });

  testWidgets('makes its portfolio the current one, and leaves if another is picked',
      (tester) async {
    await open(tester);
    expect(client.portfolios, [_portfolio]);
    expect(client.routes, isEmpty);

    client.streamValley.portfolioIds.add('portfolio-other');
    await tester.runAsync(pumpEventQueue);
    expect(client.routes.single.route, '/dashboard');
    expect(client.routes.single.params, isEmpty,
        reason: 'the filters are of the portfolio being left');
  });

  testWidgets('staying when another portfolio is picked puts its own back',
      (tester) async {
    await open(tester);
    await type(tester, 'fried');
    client.streamValley.portfolioIds.add('portfolio-other');
    await tester.runAsync(pumpEventQueue);
    await tester.pumpAndSettle();
    await tap(tester, find.text(l10n.stayOnPage));

    expect(client.routes, isEmpty);
    expect(client.portfolios, [_portfolio, _portfolio]);
    expect(find.text(l10n.leaveUnsavedTitle), findsNothing);
    expect(field(tester), 'fried');
  });

  testWidgets('its portfolio is shown however late the app has one',
      (tester) async {
    client.streamValley.portfolioIds.add(null);
    await open(tester);
    await tester.pump(const Duration(minutes: 1));
    expect(client.portfolios, isEmpty);

    client.streamValley.portfolioIds.add('portfolio-other');
    for (var i = 0; i < 5; i++) {
      await tester.pump();
      await tester.runAsync(pumpEventQueue);
    }
    expect(client.portfolios, [_portfolio]);
  });

  testWidgets('is found on a later page of the search', (tester) async {
    server.onPage = 2;
    await open(tester);
    expect(field(tester), 'tofu-prod');
  });

  testWidgets('says that what each environment shows is its default value', (tester) async {
    server.values = {'dev': 'x', 'prod': 'x', 'test': 'x'};
    server.missing = {'dev'};
    server.noAccess = {'test'};
    await open(tester);
    expect(find.text(l10n.defaultValuePerEnvironment), findsOneWidget);
    for (final (env, marked) in [('dev', true), ('prod', true), ('test', false)]) {
      expect(
          find.descendant(
              of: find.ancestor(of: find.text('the-$env'), matching: find.byType(InkWell)),
              matching: find.byType(DefaultValueLabel)),
          marked ? findsOneWidget : findsNothing,
          reason: env);
    }
  });

  testWidgets('no value in an environment is told from no access to it',
      (tester) async {
    server.type = FeatureValueType.BOOLEAN;
    server.values = {'dev': 'x', 'prod': 'x', 'test': 'x'};
    server.missing = {'dev'};
    server.noAccess = {'test'};
    await open(tester);
    Finder inTab(String env, Finder what) => find.descendant(
        of: find.ancestor(
            of: find.text('the-$env'), matching: find.byType(InkWell)),
        matching: what);
    expect(inTab('dev', find.text(l10n.notSet)), findsOneWidget);
    expect(inTab('dev', find.byIcon(Icons.visibility_off_outlined)), findsNothing);
    expect(inTab('test', find.byIcon(Icons.visibility_off_outlined)), findsOneWidget);

    await tester.pumpWidget(const SizedBox());
    params['envid'] = ['dev'];
    await open(tester);
    expect(find.text(l10n.featureValueNotSet), findsOneWidget);
  });

  testWidgets('a number that isn\'t one yet can\'t be saved', (tester) async {
    server.type = FeatureValueType.NUMBER;
    server.values = {'prod': null};
    await open(tester);
    FilledButton save() => tester.widget<FilledButton>(
        find.widgetWithText(FilledButton, l10n.save));

    await type(tester, '1');
    expect(save().onPressed, isNotNull);
    await type(tester, '-');
    expect(save().onPressed, isNull);
    await type(tester, '-1');
    expect(save().onPressed, isNotNull);
    await type(tester, '-');
    await tap(tester, find.text(l10n.discardChanges));
    expect(find.text(l10n.save), findsNothing);
    expect(field(tester), '');
  });

  testWidgets('a number still being typed stays when the page changes width',
      (tester) async {
    server.type = FeatureValueType.NUMBER;
    server.values = {'prod': null};
    await open(tester);
    await type(tester, '-');
    for (final width in [700.0, 1400.0]) {
      tester.view.physicalSize = Size(width, 1100);
      await tester.pumpAndSettle();
      expect(field(tester), '-');
      expect(find.text(l10n.save), findsOneWidget);
    }
  });

  testWidgets('what was locked can\'t be locked again when the page changes width',
      (tester) async {
    server.locked = {'prod'};
    server.canLock = true;
    await open(tester);
    await tap(tester, find.byTooltip(l10n.clickToUnlock));
    expect(find.byTooltip(l10n.clickToLock), findsNothing);
    tester.view.physicalSize = const Size(700, 1100);
    await tester.pumpAndSettle();
    expect(find.text(l10n.featureIsUnlocked), findsOneWidget);
    expect(find.byTooltip(l10n.clickToLock), findsNothing);
  });

  testWidgets('going to a feature group picks its environment only if they leave',
      (tester) async {
    server.groups = true;
    await open(tester);
    // the feature's own value, above the group's
    await tester.enterText(find.byType(TextField).first, 'fried');
    await tester.pumpAndSettle();
    final go = find.byTooltip(l10n.editStrategySettings);
    await tester.ensureVisible(go);
    await tap(tester, go);
    await tap(tester, find.text(l10n.stayOnPage));
    expect(client.environments, isEmpty);

    await tap(tester, go);
    await tap(tester, find.text(l10n.leavePage));
    expect(client.routes.single.route, '/edit-feature-group-strategy-values');
    expect(client.environments, ['prod']);
  });

  testWidgets('lists its strategies in the order they are checked',
      (tester) async {
    await open(tester);
    final tops = [
      for (final heading in [
        l10n.strategyVariations,
        l10n.applicationStrategyVariations,
        l10n.portfolioStrategyVariations,
        l10n.groupStrategyVariations,
      ])
        tester.getTopLeft(find.text(heading)).dy
    ];
    expect(tops, [...tops]..sort());
    expect(tops.toSet(), hasLength(4));
  });

  testWidgets('without an environment shows the first they can see',
      (tester) async {
    server.noAccess = {'dev'};
    params.remove('envid');
    await open(tester);
    expect(field(tester), 'tofu-prod');
  });

  for (final (what, change) in <(String, void Function())>[
    ('a feature that is not there', () => params['key'] = ['ofu']),
    ('an environment that is not there', () => params['envid'] = ['staging']),
    ('an environment they have no access to', () => server.noAccess = {'prod'}),
    ('an application they may not see', () => server.applicationError = 403),
  ]) {
    testWidgets('$what is not found, without an error', (tester) async {
      change();
      await open(tester);
      expect(find.text(l10n.featureValueNotFound), findsOneWidget);
      await tap(tester, find.text(l10n.backToFeatures));
      expect(client.routes.single.route, '/dashboard');
    });
  }

  testWidgets('any other failure to load says so', (tester) async {
    server.applicationError = 500;
    await open(tester);
    expect((client.errors.single as ApiException).code, 500);
  });

  testWidgets('saving goes back to the features, narrowed as they were',
      (tester) async {
    FeaturesTableView.shown(_app, const FeaturesTableView(search: 'to&fu'));
    await open(tester);
    await type(tester, 'fried');
    // straight away, with no wait for the typing to stop
    await tap(tester, find.text(l10n.save));

    expect(server.saved.single.value, 'fried');
    expect(server.saved.single.environmentId, 'prod');
    expect(client.routes.single.route, '/dashboard');
    expect(client.routes.single.params, {
      'appid': [_app],
      'search': ['to&fu']
    });
  });

  testWidgets('what the server refuses stays on the page, with the reason',
      (tester) async {
    server.refuses = true;
    await open(tester);
    await type(tester, 'fried');
    await tap(tester, find.text(l10n.save));
    expect((client.errors.single as ApiException).code, 409);
    expect(field(tester), 'fried');
    expect(client.routes, isEmpty);

    server.refuses = false;
    await tap(tester, find.text(l10n.save));
    expect(server.saved.single.value, 'fried');
  });

  testWidgets('discarding puts back what is saved', (tester) async {
    await open(tester);
    await type(tester, 'fried');
    await tap(tester, find.text(l10n.discardChanges));
    expect(field(tester), 'tofu-prod');
    expect(find.text(l10n.save), findsNothing);
  });

  testWidgets('leaving asks only when something was changed', (tester) async {
    await open(tester);
    final router = ManagementRepositoryClientBloc.router;
    expect(await router.mayLeave(), isTrue);

    await type(tester, 'fried');
    router.navigateTo('/groups');
    await tester.pumpAndSettle();
    expect(find.text(l10n.leaveUnsavedTitle), findsOneWidget);
    await tap(tester, find.text(l10n.stayOnPage));
    expect(client.routes, isEmpty);
    expect(field(tester), 'fried');

    router.navigateTo('/groups');
    await tester.pumpAndSettle();
    await tap(tester, find.text(l10n.leavePage));
    expect(client.routes.single.route, '/groups');

    await tester.pumpWidget(const SizedBox());
    expect(router.leaveCheck, isNull);
  });

  group('leaving while it is being saved', () {
    late Completer<void> answer;

    Future<void> saving(WidgetTester tester) async {
      answer = Completer();
      server.saveHeld = answer.future;
      await open(tester);
      await type(tester, 'fried');
      await tap(tester, find.text(l10n.save));
    }

    Future<void> answered(WidgetTester tester) async {
      answer.complete();
      await tester.runAsync(pumpEventQueue);
      await tester.pumpAndSettle();
    }

    testWidgets('asks nothing, and goes once it is saved', (tester) async {
      await saving(tester);
      final router = ManagementRepositoryClientBloc.router;
      final first = router.navigateTo('/groups');
      final second = router.navigateTo('/applications');
      await tester.pump();
      expect(find.text(l10n.leaveUnsavedTitle), findsNothing);
      expect(client.routes, isEmpty);

      await answered(tester);
      expect(server.saved.single.value, 'fried');
      // where they last asked for, and not back to the features too
      expect(client.routes.single.route, '/applications');
      expect(await first, isFalse);
      expect(await second, isTrue);
      expect(find.text(l10n.leaveUnsavedTitle), findsNothing);
      expect(await router.mayLeave(), isTrue);
    });

    testWidgets('stays if it is refused, and asks after that', (tester) async {
      await saving(tester);
      server.refuses = true;
      final router = ManagementRepositoryClientBloc.router;
      router.navigateTo('/groups');
      await answered(tester);
      expect((client.errors.single as ApiException).code, 409);
      expect(client.routes, isEmpty);
      expect(field(tester), 'fried');

      router.navigateTo('/groups');
      await tester.pumpAndSettle();
      expect(find.text(l10n.leaveUnsavedTitle), findsOneWidget);
    });

    testWidgets('to another environment and back shows what was saved',
        (tester) async {
      await saving(tester);
      await tester.tap(find.text('the-dev'));
      server.values['prod'] = 'fried';
      await answered(tester);
      expect(client.routes.single.params['envid'], ['dev']);

      params = client.routes.single.params;
      await show(tester);
      expect(field(tester), 'tofu-dev');
      params = {
        ...params,
        'envid': ['prod']
      };
      await show(tester);
      expect(field(tester), 'fried');
    });
  });

  testWidgets('another environment is another address, and starts from what is saved there',
      (tester) async {
    await open(tester);
    await tap(tester, find.text('the-dev'));
    expect(client.routes.single.route, '/feature-values');
    expect(client.routes.single.params, {
      'appid': [_app],
      'key': ['tofu'],
      'envid': ['dev'],
    });

    params = client.routes.single.params;
    await show(tester);
    expect(field(tester), 'tofu-dev');
  });

  testWidgets('a locked value can not be typed in until it is unlocked',
      (tester) async {
    server.locked = {'prod'};
    await open(tester);
    expect(find.text(l10n.lockedValueBanner), findsOneWidget);
    expect(tester.widget<TextField>(find.byType(TextField)).enabled, isFalse);
    await tap(tester, find.byTooltip(l10n.clickToUnlock));
    expect(find.text(l10n.lockedValueBanner), findsNothing);
    expect(tester.widget<TextField>(find.byType(TextField)).enabled, isTrue);
  });

  group('someone who may only', () {
    Finder retired() => find.descendant(
        of: find.bySemanticsIdentifier('feature-value-retired'),
        matching: find.byType(Checkbox));
    bool isRetired(WidgetTester tester) =>
        tester.widget<Checkbox>(retired()).value!;

    testWidgets('set values can type one, but not retire it', (tester) async {
      server.change = [RoleType.SET_VALUE];
      await open(tester);
      await tap(tester, retired());
      expect(isRetired(tester), isFalse);
      expect(find.text(l10n.save), findsNothing);

      await type(tester, 'fried');
      await tap(tester, find.text(l10n.save));
      expect(server.saved.single.value, 'fried');
      expect(server.saved.single.retired, isFalse);
    });

    testWidgets('retire can save that, but not type a value', (tester) async {
      server.change = [RoleType.RETIRE];
      await open(tester);
      expect(tester.widget<TextField>(find.byType(TextField)).enabled, isFalse);

      await tap(tester, retired());
      expect(isRetired(tester), isTrue);
      await tap(tester, find.text(l10n.save));
      expect(server.saved.single.value, 'tofu-prod');
      expect(server.saved.single.retired, isTrue);
    });

    testWidgets('retire has to unlock a locked value first', (tester) async {
      server.change = [RoleType.RETIRE];
      server.locked = {'prod'};
      await open(tester);
      await tap(tester, retired());
      expect(isRetired(tester), isFalse);

      await tap(tester, find.byTooltip(l10n.clickToUnlock));
      await tap(tester, retired());
      expect(isRetired(tester), isTrue);
    });
  });

  group('with a scheduled rollout', () {
    final (first, second) = (
      DateTime.utc(2027, 1, 5, 3),
      DateTime.utc(2027, 1, 6, 3),
    );
    Finder banner() => find.bySemanticsIdentifier('feature-rollout-banner');

    ScheduledRollout rollout({DateTime? position}) => ScheduledRollout(
          id: 'r',
          version: 1,
          environmentId: 'prod',
          applicationId: _app,
          name: 'Always Wonder',
          timeZone: 'Asia/Bangkok',
          status: ScheduledRolloutStatus.RUNNING,
          points: [first, second],
          positionAt: position,
          nextPointAt: position == null ? first : second,
          problems: [],
          canEdit: true,
          whenCreated: first,
          whenUpdated: first,
          featureValues: [
            ScheduledRolloutFeatureValue(
              featureValueId: 'fv-tofu-prod',
              featureId: 'id-tofu',
              featureKey: 'tofu',
              positionAt: position,
              outstanding: false,
              unlock: false,
              relockAtEnd: false,
              targets: [
                ScheduledRolloutTarget(
                  id: 't',
                  type: ScheduledRolloutTargetType.FV_DEFAULT,
                  state: ScheduledRolloutTargetState.OK,
                  steps: [
                    for (final (at, to) in [(first, 'fried'), (second, 'braised')])
                      ScheduledRolloutStep(
                          at: at, value: ScheduledRolloutValueChange(set_: to)),
                  ],
                ),
              ],
            ),
          ],
        );

    setUp(() {
      client.identityProviders.capabilities = {'scheduled-rollouts': 'true'};
      server.rollouts = {'prod': rollout()};
    });

    Future<void> settle(WidgetTester tester) async {
      for (var i = 0; i < 3; i++) {
        await tester.runAsync(pumpEventQueue);
        await tester.pumpAndSettle();
      }
    }

    /// it does its first change, and the page looks again
    Future<void> applied(WidgetTester tester) async {
      server.values['prod'] = 'fried';
      server.rollouts['prod'] = rollout(position: first);
      await tester.pump(RolloutViewer.idle);
      await settle(tester);
    }

    testWidgets('says what it does next, and only in the environment it is in',
        (tester) async {
      await open(tester);
      await settle(tester);
      expect(banner(), findsOneWidget);
      expect(find.text(l10n.featureRolloutTitle('Always Wonder')), findsOneWidget);
      expect(find.textContaining('fried'), findsOneWidget);
      expect(find.textContaining('braised'), findsNothing);

      await tap(tester, find.text('the-dev'));
      params = client.routes.single.params;
      await show(tester);
      await settle(tester);
      expect(field(tester), 'tofu-dev');
      expect(server.rolloutsAsked, ['prod', 'dev']);
      expect(banner(), findsNothing);
      expect(client.errors, isEmpty);
    });

    testWidgets('is not asked for when the server has none', (tester) async {
      client.identityProviders.capabilities = {};
      await open(tester);
      await settle(tester);
      expect(server.rolloutsAsked, isEmpty);
      expect(banner(), findsNothing);
    });

    testWidgets('shows the value it sets, when nothing here is unsaved',
        (tester) async {
      await open(tester);
      await settle(tester);
      expect(field(tester), 'tofu-prod');
      await applied(tester);
      expect(field(tester), 'fried');
      expect(find.text(l10n.featureRolloutChangedSince), findsNothing);
      expect(find.textContaining('braised'), findsOneWidget);
    });

    testWidgets('keeps what is unsaved, says it has changed, and reloads it',
        (tester) async {
      await open(tester);
      await settle(tester);
      await type(tester, 'steamed');
      await applied(tester);
      expect(field(tester), 'steamed');
      expect(find.text(l10n.featureRolloutChangedSince), findsOneWidget);

      await tap(tester, find.text(l10n.featureRolloutReload));
      await settle(tester);
      expect(field(tester), 'fried');
      expect(find.text(l10n.featureRolloutChangedSince), findsNothing);
      expect(client.errors, isEmpty);
    });

    testWidgets('shows the value set by one that starts while it is open',
        (tester) async {
      server.rollouts = {};
      await open(tester);
      await settle(tester);
      await applied(tester);
      expect(banner(), findsOneWidget);
      expect(field(tester), 'fried');
    });

    testWidgets('says nothing when the value is as it was read',
        (tester) async {
      await open(tester);
      await settle(tester);
      await type(tester, 'steamed');
      server.rollouts['prod'] = rollout(position: first);
      await tester.pump(RolloutViewer.idle);
      await settle(tester);
      expect(find.textContaining('braised'), findsOneWidget);
      expect(field(tester), 'steamed');
      expect(find.text(l10n.featureRolloutChangedSince), findsNothing);
    });

    testWidgets('says it has changed while a save that is then refused was sent',
        (tester) async {
      await open(tester);
      await settle(tester);
      await type(tester, 'steamed');
      final held = Completer<void>();
      server
        ..saveHeld = held.future
        ..refuses = true;
      await tap(tester, find.text(l10n.save));
      await applied(tester);
      expect(find.text(l10n.featureRolloutChangedSince), findsNothing);

      held.complete();
      await settle(tester);
      expect(client.errors, hasLength(1));
      expect(field(tester), 'steamed');
      expect(find.text(l10n.featureRolloutChangedSince), findsOneWidget);
    });

    testWidgets('keeps what is typed in a dialog that is still open',
        (tester) async {
      server.type = FeatureValueType.JSON;
      await open(tester);
      await settle(tester);
      await tap(tester, find.byType(JsonViewerField));
      await tester.enterText(
          find.descendant(
              of: find.byType(AlertDialog), matching: find.byType(EditableText)),
          '{"tofu": "steamed"}');
      await applied(tester);
      await tap(tester, find.text(l10n.setValue));

      expect(find.text(l10n.featureRolloutChangedSince), findsOneWidget);
      await tap(tester, find.text(l10n.save));
      // ignore: deprecated_member_use
      expect(server.saved.single.valueJson, '{"tofu":"steamed"}');
    });

    testWidgets('keeps a percentage that is still being typed', (tester) async {
      server.applicationStrategies = true;
      await open(tester);
      await settle(tester);
      server.values['prod'] = 'fried';
      server.rollouts['prod'] = rollout(position: first);
      // it is read again just after the last key, before what was typed is passed on
      server.readHeld = Completer<void>();
      await tester.pump(RolloutViewer.idle);
      await tester.runAsync(pumpEventQueue);
      await tester.enterText(
          find.descendant(
              of: find.byType(PercentageOverrideWidget),
              matching: find.byType(EditableText)),
          '25');
      server.readHeld!.complete();
      await tester.runAsync(pumpEventQueue);
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      await settle(tester);

      expect(find.text(l10n.featureRolloutChangedSince), findsOneWidget);
      await tap(tester, find.text(l10n.save));
      expect(
          server.saved.single.rolloutStrategyInstances!.single
              .percentageOverride,
          250000);
    });

    testWidgets('says it has changed when it can not be read, even as it ends',
        (tester) async {
      await open(tester);
      await settle(tester);
      server.readFails = true;
      server.rollouts = {};
      await tester.pump(RolloutViewer.idle);
      await settle(tester);
      expect(banner(), findsNothing);
      expect(field(tester), 'tofu-prod');
      expect(find.text(l10n.featureRolloutChangedSince), findsOneWidget);

      server.readFails = false;
      server.values['prod'] = 'braised';
      await tap(tester, find.text(l10n.featureRolloutReload));
      await settle(tester);
      expect(field(tester), 'braised');
    });

    testWidgets('can be opened from here', (tester) async {
      await open(tester);
      await settle(tester);
      await tap(tester, find.text(l10n.featureRolloutOpen));
      expect(client.routes.single.route, '/scheduled-rollouts');
      expect(client.routes.single.params, {
        'envid': ['prod'],
        'id': ['r'],
      });
    });
  });

  for (final size in const [Size(1400, 900), Size(700, 900), Size(400, 800)]) {
    testWidgets('fits ${size.width.toInt()} wide', (tester) async {
      server.values = {
        for (var i = 0; i < 15; i++) 'env$i': 'value $i' * 10,
        'prod': 'tofu-prod',
      };
      await open(tester, size: size);
      expect(find.byType(EditFeatureValueWidget), findsOneWidget);
      await type(tester, 'fried');
      // the bar with Save is in sight however far the page is scrolled
      expect(tester.getRect(find.text(l10n.save)).bottom,
          lessThanOrEqualTo(size.height));
    });
  }

  group('addresses', () {
    test('what is typed is encoded, and comes back the same', () async {
      const view = FeaturesTableView(
          search: 'a&b=c, d%20+é',
          types: [FeatureValueType.JSON, FeatureValueType.NUMBER],
          featureFilterIds: ['one', 'two'],
          includeArchived: true);
      final route = FHRoutePath('/dashboard', params: view.toParams('app')).make();
      final parsed =
          await FHRouteInformationParser().parseRouteInformation(route);
      expect(parsed.routeName, '/dashboard');
      expect(FeaturesTableView.fromParams(parsed.params), view);
      expect(FeaturesTableView.applicationIn(parsed.params), 'app');
    });

    test('of a table that is not narrowed has nothing added', () {
      expect(
          FHRoutePath('/dashboard',
                  params: const FeaturesTableView().toParams('app'))
              .make()
              .uri
              .toString(),
          '/dashboard');
    });

    test('nonsense in one is ignored', () {
      expect(
          FeaturesTableView.fromParams({
            'types': ['PASTA'],
            'archived': ['maybe'],
            'search': [],
          }),
          const FeaturesTableView());
    });
  });
}
