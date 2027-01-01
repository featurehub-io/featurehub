import 'dart:async';
import 'dart:convert';
import 'dart:math';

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
import 'package:open_admin_app/theme/features_palette.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/edit_feature_value_widget.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/add_strategy_panel.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_override.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/strategies_card.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/edit_json_value_container.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/json_viewer_field.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';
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
        bool secondGroup = false,
        bool applicationStrategy = false,
        dynamic sharedValue = 'isaan',
        List<RolloutStrategy> own = const []}) =>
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
      rolloutStrategies: own,
      featureGroupStrategies: [
        if (group)
          ThinGroupRolloutStrategy(
              featureGroupId: 'g1', name: 'regulars', value: 'x'),
        if (group && secondGroup)
          ThinGroupRolloutStrategy(
              featureGroupId: 'g2', name: 'staff', value: 'x')
      ],
      rolloutStrategyInstances: [
        if (applicationStrategy)
          RolloutStrategyInstance(
              strategyId: 's-isaan', name: 'isaan', value: sharedValue)
      ],
      portfolioStrategyInstances: [],
    );

RolloutStrategyAttribute _rule(String field, String value) =>
    RolloutStrategyAttribute(
        id: field,
        conditional: RolloutStrategyAttributeConditional.EQUALS,
        fieldName: field,
        values: [value],
        type: RolloutStrategyFieldType.STRING);

class _Server extends ApiClient {
  var values = <String, String?>{'dev': 'tofu-dev', 'prod': 'tofu-prod'};
  var canLock = false;

  /// what allows changing its values
  var change = [RoleType.CHANGE_VALUE];

  /// whether its values have a feature group's strategy
  var groups = false;
  var secondGroup = false;

  /// whether its values have an application strategy
  var applicationStrategies = false;

  var updatesFail = false;

  /// its values' own strategies
  var own = <RolloutStrategy>[];

  /// the application and portfolio strategies there are, and whether reading them fails
  var shared = <String>[];
  var portfolio = <String>[];
  var sharedFail = false;

  /// what was changed in each environment, newest first
  var history = <String, List<FeatureHistoryValue>>{};
  var historyFails = false;

  /// the environment, start and number asked for
  final historyAsked = <(String, int, int)>[];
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

  /// what the feature, once it has been read, waits for before it is answered
  Future<void>? readResult;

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
    } else if (path.endsWith('/feature-history')) {
      String asked(String name) =>
          queryParams.firstWhere((q) => q.name == name).value;
      final env = asked('environmentIds');
      final (start, max) = (int.parse(asked('startAt')), int.parse(asked('max')));
      historyAsked.add((env, start, max));
      if (historyFails) throw ApiException(500, 'try later');
      final all = history[env] ?? [];
      json = FeatureHistoryList(max: all.length, items: [
        FeatureHistoryItem(
            envId: env,
            featureValueId: 'fv-tofu-$env',
            featureId: 'id-tofu',
            history: all.skip(start).take(max).toList())
      ]).toJson();
    } else if (!sharedFail && path.contains('/$_app/') && path.endsWith('strategy')) {
      json = ApplicationRolloutStrategyList(max: shared.length, page: 0, items: [
        for (final name in shared)
          ListApplicationRolloutStrategyItem(
              strategy: ApplicationRolloutStrategy(
                  id: 's-$name', name: name, attributes: [_rule('country', 'new_zealand')]),
              whenUpdated: DateTime.utc(2026),
              whenCreated: DateTime.utc(2026),
              updatedBy: ListApplicationRolloutStrategyItemUser(email: 'ling@mailinator.com'))
      ]).toJson();
    } else if (!sharedFail && path.contains('/$_portfolio/') && path.endsWith('strategy')) {
      json = PortfolioRolloutStrategyList(max: portfolio.length, page: 0, items: [
        for (final name in portfolio)
          ListPortfolioRolloutStrategyItem(
              strategy: PortfolioRolloutStrategy(id: 's-$name', name: name),
              whenUpdated: DateTime.utc(2026),
              whenCreated: DateTime.utc(2026),
              updatedBy: ListPortfolioRolloutStrategyItemUser(email: 'ling@mailinator.com'))
      ]).toJson();
    } else if (!sharedFail && path.endsWith('/g1')) {
      json = FeatureGroup(
          id: 'g1',
          name: 'Winter launch',
          order: 1,
          description: '',
          version: 1,
          environmentId: 'prod',
          environmentName: 'the-prod',
          features: [],
          strategies: [
            GroupRolloutStrategy(name: 'regulars', attributes: [_rule('plan', 'pro')])
          ]).toJson();
    } else if (path.endsWith('/feature-environments/tofu') && options.method == 'GET') {
      if (updatesFail) throw ApiException(500, 'try later');
      json = [
        FeatureEnvironment(
            environment: Environment(id: 'prod', name: 'the-prod', applicationId: _app, version: 1),
            roles: [RoleType.READ],
            serviceAccounts: [],
            featureValue: _value('tofu', 'prod', 'x')
              ..whenUpdated = DateTime.now().subtract(const Duration(hours: 2))
              ..whoUpdated = Person(name: 'Fwend', groups: []))
      ].map((e) => e.toJson()).toList();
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
                            secondGroup: secondGroup,
                            own: own,
                            sharedValue: type == FeatureValueType.BOOLEAN
                                ? true
                                : 'isaan',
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
      await readResult;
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

double _contrast(Color a, Color b) {
  final la = a.computeLuminance(), lb = b.computeLuminance();
  return (max(la, lb) + 0.05) / (min(la, lb) + 0.05);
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

  Future<void> show(WidgetTester tester, {ThemeData? theme}) async {
    await tester.pumpWidget(MaterialApp(
        theme: theme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
            body: SingleChildScrollView(
                child: routeCreator.featureValues(client, params: params)))));
    await tester.runAsync(pumpEventQueue);
    await tester.pumpAndSettle();
  }

  Future<void> open(WidgetTester tester,
      {Size size = const Size(1400, 1100), ThemeData? theme}) async {
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await show(tester, theme: theme);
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

  testWidgets('has the environments after what they are, or under it on a phone',
      (tester) async {
    await open(tester);
    final label = find.text(l10n.chooseEnvironment);
    final first = find.text('the-dev');
    expect(tester.getBottomRight(label).dx,
        lessThan(tester.getTopLeft(first).dx));
    expect(tester.getCenter(label).dy,
        closeTo(tester.getCenter(first).dy, 2));

    await open(tester, size: const Size(400, 900));
    expect(tester.getBottomRight(label).dy,
        lessThan(tester.getTopLeft(first).dy));
  });

  testWidgets('says that what each environment shows is its default value',
      (tester) async {
    await open(tester);
    for (final environment in ['the-dev', 'the-prod']) {
      expect(
          find.descendant(
              of: find
                  .ancestor(
                      of: find.text(environment), matching: find.byType(InkWell))
                  .first,
              matching: find.text(l10n.strategyDefault)),
          findsOneWidget);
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
    tester.view.physicalSize = const Size(400, 1100);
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
    final go = find.text(l10n.goToGroupSettings);
    await tester.ensureVisible(go);
    await tap(tester, go);
    await tap(tester, find.text(l10n.stayOnPage));
    expect(client.environments, isEmpty);

    await tap(tester, go);
    await tap(tester, find.text(l10n.leavePage));
    expect(client.routes.single.route, '/edit-feature-group-strategy-values');
    expect(client.environments, ['prod']);
  });

  testWidgets('says who changed it last, and does without if it can not',
      (tester) async {
    await open(tester);
    expect(find.text(l10n.updatedByWhen('Fwend', '2 hours ago')), findsOneWidget);

    server.updatesFail = true;
    params['envid'] = ['dev'];
    await tester.pumpWidget(const SizedBox());
    await open(tester);
    expect(find.textContaining('Updated by'), findsNothing);
    expect(field(tester), 'tofu-dev');
    expect(client.errors, isEmpty);
  });

  group('its strategies', () {
    setUp(() {
      server.type = FeatureValueType.BOOLEAN;
      server.own = [
        for (final name in ['satay', 'rojak'])
          RolloutStrategy(id: name, name: name, value: true, percentage: 500000),
      ];
      server.applicationStrategies = true;
      server.groups = true;
      server.shared = ['isaan', 'laksa'];
      server.portfolio = ['penang'];
    });

    Finder add() => find.text(l10n.addStrategy);
    double top(WidgetTester tester, String text) =>
        tester.getTopLeft(find.text(text)).dy;

    Future<void> choose(WidgetTester tester, String name) async {
      await tap(tester, add());
      final choice = find.descendant(
          of: find.byType(AddStrategyPanel), matching: find.text(name));
      await tester.ensureVisible(choice);
      await tap(tester, choice);
    }

    testWidgets('are listed in the order they are checked, then everyone else',
        (tester) async {
      await open(tester);
      await choose(tester, 'penang');
      final tops = [
        for (final text in [
          l10n.ownStrategies,
          'satay',
          'rojak',
          l10n.applicationStrategiesUsed,
          'isaan',
          l10n.portfolioStrategiesUsed,
          'penang',
          l10n.featureGroupStrategiesUsed,
          'regulars',
          l10n.everyoneElse,
        ])
          top(tester, text)
      ];
      expect(tops, [...tops]..sort());
      for (var i = 1; i <= 5; i++) {
        expect(find.text('$i'), findsOneWidget);
      }
    });

    for (final (name, theme, palette) in [
      ('light', myTheme, FeaturesPalette.light),
      ('dark', darkTheme, FeaturesPalette.dark),
    ]) {
      testWidgets('and the default value can be read in the $name theme (4.5:1)',
          (tester) async {
        await open(tester, theme: theme);
        await choose(tester, 'penang');
        for (final text in [
          l10n.whoGetsWhatOrder,
          l10n.ownStrategies,
          l10n.applicationStrategiesUsed,
          l10n.portfolioStrategiesUsed,
          l10n.featureGroupStrategiesUsed,
          'satay',
          'Country is New Zealand',
          l10n.everyoneElse,
        ]) {
          final shown = tester.widget<RichText>(find.descendant(
              of: find.text(text), matching: find.byType(RichText)).first);
          expect(_contrast(shown.text.style!.color!, palette.card),
              greaterThanOrEqualTo(4.5),
              reason: text);
        }
      });
    }

    testWidgets('of a kind there are none of have no heading', (tester) async {
      server
        ..own = []
        ..applicationStrategies = false
        ..groups = false;
      await open(tester);
      for (final heading in [
        l10n.ownStrategies,
        l10n.applicationStrategiesUsed,
        l10n.portfolioStrategiesUsed,
        l10n.featureGroupStrategiesUsed,
        l10n.everyoneElse,
      ]) {
        expect(find.text(heading), findsNothing);
      }
      expect(find.text(l10n.everyone), findsOneWidget);
    });

    testWidgets('say who they are for', (tester) async {
      await open(tester);
      expect(find.text('50% of people'), findsNWidgets(2));
      expect(find.text('Country is New Zealand'), findsOneWidget);
      expect(find.text('Plan is pro'), findsOneWidget);
    });

    testWidgets('are there without that when it can not be read',
        (tester) async {
      server.sharedFail = true;
      await open(tester);
      expect(find.text('isaan'), findsOneWidget);
      expect(find.text('regulars'), findsOneWidget);
      expect(client.errors, isEmpty);

      await tap(tester, add());
      expect(find.text(l10n.sharedStrategiesNotLoaded), findsOneWidget);
      expect(find.text(l10n.noSharedStrategies), findsNothing);
      server.sharedFail = false;
      await tap(tester, find.text(l10n.retry));
      expect(find.text('laksa'), findsOneWidget);
    });

    testWidgets('can be chosen from those there are, once each',
        (tester) async {
      await open(tester);
      await tap(tester, add());
      expect(find.text(l10n.strategyAlreadyUsed), findsOneWidget);
      expect(
          tester
              .getSemantics(
                  find.widgetWithText(TextField, l10n.searchSharedStrategies))
              .label,
          l10n.searchSharedStrategies);
      await tester.enterText(
          find.widgetWithText(TextField, l10n.searchSharedStrategies), 'peN');
      await tester.pumpAndSettle();
      expect(find.text('laksa'), findsNothing);
      expect(find.text('penang'), findsOneWidget);
      await tester.enterText(
          find.widgetWithText(TextField, l10n.searchSharedStrategies), 'tofu');
      await tester.pumpAndSettle();
      expect(find.text(l10n.noSharedStrategyMatches('tofu')), findsOneWidget);
      await tap(tester, add());

      await choose(tester, 'laksa');
      await choose(tester, 'penang');
      await tap(tester, find.text(l10n.save));
      final saved = server.saved.single;
      expect(saved.rolloutStrategyInstances!.map((s) => (s.strategyId, s.value)),
          [('s-isaan', true), ('s-laksa', true)]);
      expect(saved.portfolioStrategyInstances!.map((s) => (s.strategyId, s.value)),
          [('s-penang', true)]);
    });

    testWidgets('can be a new one, made in the same dialog as before',
        (tester) async {
      await open(tester);
      await tap(tester, add());
      await tap(tester, find.text(l10n.createStrategyHere));
      // the dialog's row of rules only fits in a real font, which is narrower than the one tests have
      expect('${tester.takeException()}', anyOf('null', contains('overflowed')));
      expect(find.text(l10n.addRolloutStrategyTargetingRules), findsOneWidget);
      expect(find.byType(StrategyEditingWidget), findsOneWidget);
    });

    testWidgets('are only moved among those of their kind', (tester) async {
      await open(tester);
      // only the two of its own have another to change places with
      final handles = find.byIcon(Icons.drag_indicator);
      expect(handles, findsNWidgets(2));

      final drag = await tester.startGesture(tester.getCenter(handles.first));
      await tester.pump(const Duration(milliseconds: 200));
      for (var i = 0; i < 10; i++) {
        await drag.moveBy(const Offset(0, 40));
        await tester.pump(const Duration(milliseconds: 50));
      }
      await tester.pump(const Duration(milliseconds: 300));
      expect(
          tester
              .widget<AnimatedOpacity>(find.ancestor(
                  of: find.text('isaan'), matching: find.byType(AnimatedOpacity)))
              .opacity,
          lessThan(1));
      await drag.up();
      await tester.pumpAndSettle();
      expect(top(tester, 'rojak'), lessThan(top(tester, 'satay')));
      expect(top(tester, 'satay'), lessThan(top(tester, 'isaan')));

      await tap(tester, find.text(l10n.save));
      expect(server.saved.single.rolloutStrategies!.map((s) => s.name),
          ['rojak', 'satay']);
    });

    testWidgets('can be removed', (tester) async {
      await open(tester);
      await tap(tester, find.byTooltip(l10n.deleteNamed('satay')));
      await tap(tester, find.byTooltip(l10n.removeNamed('isaan')));
      await tap(tester, find.text(l10n.save));
      expect(server.saved.single.rolloutStrategies!.single.name, 'rojak');
      expect(server.saved.single.rolloutStrategyInstances, isEmpty);
    });

    testWidgets('can only be looked at while it is locked', (tester) async {
      server.locked = {'prod'};
      await open(tester);
      expect(add(), findsNothing);
      expect(find.byIcon(Icons.drag_indicator), findsNothing);
      expect(find.byTooltip(l10n.deleteNamed('satay')), findsNothing);
      expect(find.byTooltip(l10n.editNamed('satay')), findsOneWidget);
    });

    /// what a screen reader can do to move them
    List<(String?, VoidCallback)> moves(WidgetTester tester) => [
          for (final s in tester.widgetList<Semantics>(find.descendant(
              of: find.byType(StrategiesCard), matching: find.byType(Semantics))))
            for (final MapEntry(:key, :value)
                in (s.properties.customSemanticsActions ?? {}).entries)
              (key.label, value)
        ];

    testWidgets('can be moved with a screen reader, but only where they can be dragged',
        (tester) async {
      server.portfolio = ['penang', 'ipoh'];
      server.secondGroup = true;
      await open(tester);
      // the two of its own, each to two places
      expect(moves(tester), hasLength(4));
      await choose(tester, 'penang');
      await choose(tester, 'ipoh');
      expect(moves(tester), hasLength(8));
      moves(tester).first.$2();
      await tester.pumpAndSettle();
      expect(top(tester, 'rojak'), lessThan(top(tester, 'satay')));
      await tap(tester, find.text(l10n.save));
      expect(server.saved.single.portfolioStrategyInstances!.map((s) => s.name),
          ['penang', 'ipoh']);
    });

    testWidgets('can not be moved with a screen reader while it is locked',
        (tester) async {
      server.locked = {'prod'};
      await open(tester);
      expect(moves(tester), isEmpty);
    });

    testWidgets('can not be moved with a screen reader by someone who can not change them',
        (tester) async {
      server
        ..change = []
        ..canLock = true;
      await open(tester);
      expect(moves(tester), isEmpty);
    });

    testWidgets('keep what is being typed as the value is locked',
        (tester) async {
      server
        ..type = FeatureValueType.NUMBER
        ..applicationStrategies = false
        ..groups = false
        ..canLock = true;
      await open(tester);
      final first = find.byType(TextField).first;
      await tester.enterText(first, '-');
      await tester.pumpAndSettle();
      await tap(tester, find.byTooltip(l10n.clickToLock));
      expect(tester.widget<TextField>(first).controller!.text, '-');
      expect(moves(tester), isEmpty);
    });

    testWidgets('keep a percentage typed just before the value is locked',
        (tester) async {
      server.canLock = true;
      await open(tester);
      final percentage = find.descendant(
          of: find.byType(PercentageOverrideWidget),
          matching: find.byType(TextField));
      // one that has been passed on, and then another
      await tester.enterText(percentage, '50');
      await tester.pump(const Duration(seconds: 1));
      await tester.enterText(percentage, '25');
      await tester.pump();
      await tester.tap(find.byTooltip(l10n.clickToLock));
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      await tester.pumpAndSettle();
      await tap(tester, find.text(l10n.save));
      expect(server.saved.single.locked, isTrue);
      expect(server.saved.single.rolloutStrategyInstances!.single.percentageOverride,
          250000);
    });

    testWidgets('new or shared, turn a flag to what the default on the page is not',
        (tester) async {
      server.own = [];
      await open(tester);
      final bloc = tester.widget<StrategiesCard>(find.byType(StrategiesCard)).bloc;
      final to = !(bloc.currentFeatureValue.valueBoolean ?? false);
      bloc.updateFeatureValueDefault(to);
      bloc.addStrategy(
          RolloutStrategy(id: 'new', name: 'satay', percentage: 500000)
              .toEditing());
      await tester.pumpAndSettle();
      await choose(tester, 'laksa');
      expect(bloc.ownStrategies.single.value, !to);
      expect(bloc.applicationInstances.last.value, !to);
    });

    testWidgets('made elsewhere since are there when the choice is opened again',
        (tester) async {
      await open(tester);
      await tap(tester, add());
      expect(find.text('char kway teow'), findsNothing);
      await tap(tester, add());
      server.shared.add('char kway teow');
      await tap(tester, add());
      expect(find.text('char kway teow'), findsOneWidget);

      // those that are known stay when they can't be read again
      await tap(tester, add());
      server.sharedFail = true;
      await tap(tester, add());
      expect(find.text('char kway teow'), findsOneWidget);
    });

    for (final (type, field) in [
      (FeatureValueType.STRING, TextField),
      (FeatureValueType.NUMBER, TextField),
      (FeatureValueType.JSON, EditJsonValueContainer),
    ]) {
      testWidgets('have room for a long ${type.name} value', (tester) async {
        server.type = type;
        await open(tester);
        for (final (width, least) in [(1400.0, 350.0), (1100.0, 230.0), (400.0, 240.0)]) {
          tester.view.physicalSize = Size(width, 1600);
          await tester.pumpAndSettle();
          expect(tester.getSize(find.byType(field).last).width,
              greaterThan(least), reason: '$width');
          expect(tester.getSize(find.text('regulars')).width, greaterThan(100));
        }
      });
    }

    for (final width in [400.0, 700.0, 1000.0, 1100.0, 1400.0]) {
      testWidgets('fit ${width.toInt()} wide', (tester) async {
        server.type = FeatureValueType.STRING;
        await open(tester, size: Size(width, 1600));
        // with room for their names
        expect(tester.getSize(find.text('regulars')).width, greaterThan(100));
        await tap(tester, add());
        expect(tester.takeException(), isNull);
      });
    }
  });

  group('the History tab', () {
    FeatureHistoryValue entry(int version, DateTime when, Object value) =>
        FeatureHistoryValue(
            version: version,
            when_: when,
            key: 'tofu',
            type: FeatureValueType.STRING,
            who: AnemicPerson(
                id: 'ling',
                name: 'Ling',
                email: 'ling@mailinator.com',
                type: PersonType.person),
            value: value,
            locked: false,
            retired: false,
            rolloutStrategies: []);
    final day = DateTime.utc(2024, 5, 1);

    setUp(() => server.history = {
          'prod': [
            entry(3, day.add(const Duration(hours: 9)), 'fried'),
            entry(2, day.add(const Duration(hours: 5)), 'steamed'),
            entry(1, day, 'raw'),
          ],
          'dev': [entry(1, day.add(const Duration(hours: 7)), 'silken')],
        });

    Future<void> openHistory(WidgetTester tester, {Size? size}) async {
      params['tab'] = ['history'];
      await open(tester, size: size ?? const Size(1400, 1100));
      await tester.runAsync(pumpEventQueue);
      await tester.pumpAndSettle();
    }

    testWidgets('is an address of its own, and says what was changed',
        (tester) async {
      await open(tester);
      expect(server.historyAsked, isEmpty);
      await tap(tester, find.text(l10n.historyTab));
      expect(client.routes.single.params, {
        'appid': [_app],
        'key': ['tofu'],
        'envid': ['prod'],
        'tab': ['history'],
      });

      await openHistory(tester);
      expect(find.text(l10n.historyChangesIn('the-prod')), findsOneWidget);
      expect(find.text(l10n.historyChangeCount(3)), findsOneWidget);
      expect(find.text(l10n.changeDefault('steamed', 'fried')), findsOneWidget);
      expect(find.text(l10n.changeDefault('raw', 'steamed')), findsOneWidget);
      expect(find.text(l10n.changeCreated('raw')), findsOneWidget);
      expect(find.text('May 1, 2024'), findsOneWidget);
      expect(find.text('ling@mailinator.com'), findsNWidgets(3));
      expect(find.byType(TextField), findsNothing);
    });

    testWidgets('has all environments together, newest first', (tester) async {
      await openHistory(tester);
      await tap(tester, find.text(l10n.historyAllEnvironments));
      expect(find.text(l10n.historyChangesInAll), findsOneWidget);
      expect(find.text(l10n.historyChangeCount(4)), findsOneWidget);
      final tops = [
        for (final text in [
          l10n.changeDefault('steamed', 'fried'),
          l10n.changeCreated('silken'),
          l10n.changeDefault('raw', 'steamed'),
          l10n.changeCreated('raw'),
        ])
          tester.getTopLeft(find.text(text)).dy
      ];
      expect(tops, [...tops]..sort());
    });

    testWidgets('leaves out environments they have no access to',
        (tester) async {
      server
        ..values['staging'] = 'tofu-staging'
        ..noAccess = {'dev'};
      await openHistory(tester);
      await tap(tester, find.text(l10n.historyAllEnvironments));
      expect(find.text(l10n.historyChangesInAllSeen), findsOneWidget);
      expect(server.historyAsked.map((a) => a.$1).toSet(), {'prod', 'staging'});
    });

    testWidgets('offers no choice when they can see only one environment',
        (tester) async {
      server.noAccess = {'dev'};
      await openHistory(tester);
      expect(find.text(l10n.historyAllEnvironments), findsNothing);
      expect(find.text(l10n.historyChangesIn('the-prod')), findsOneWidget);
    });

    testWidgets('shows a value as it was', (tester) async {
      await openHistory(tester);
      await tap(tester, find.text(l10n.historyShowDetails).at(1));
      expect(find.text(l10n.historyNoStrategies), findsOneWidget);
      expect(find.text('steamed'), findsOneWidget);
      await tap(tester, find.text(l10n.historyHideDetails));
      expect(find.text('steamed'), findsNothing);
    });

    testWidgets('reads older changes when asked, and knows what each changed',
        (tester) async {
      server.history['prod'] = [
        for (var v = 50; v >= 1; v--)
          entry(v, day.add(Duration(minutes: v)), 'v$v')
      ];
      await openHistory(tester);
      expect(find.text(l10n.historyChangeCount(50)), findsOneWidget);
      expect(find.text(l10n.changeDefault('v30', 'v31')), findsOneWidget);
      expect(find.text(l10n.changeFirstRecorded('v30')), findsNothing);
      expect(find.text(l10n.changeDefault('v29', 'v30')), findsNothing);

      for (final last in [11, 1]) {
        final older = find.text(l10n.historyShowOlder);
        await tester.ensureVisible(older);
        await tap(tester, older);
        expect(find.text(l10n.historyShowDetails), findsNWidgets(51 - last));
      }
      expect(find.text(l10n.changeDefault('v29', 'v30')), findsOneWidget);
      expect(find.text(l10n.changeCreated('v1')), findsOneWidget);
      expect(find.text(l10n.historyShowOlder), findsNothing);
      expect(server.historyAsked, [('prod', 0, 21), ('prod', 21, 20), ('prod', 41, 20)]);
    });

    testWidgets('keeps what was read when older changes can not be, and tries those again',
        (tester) async {
      server.history['prod'] = [
        for (var v = 50; v >= 1; v--)
          entry(v, day.add(Duration(minutes: v)), 'v$v')
      ];
      await openHistory(tester);
      server.historyFails = true;
      final older = find.bySemanticsIdentifier('feature-history-older');
      await tester.ensureVisible(older);
      await tap(tester, older);
      expect(find.text(l10n.historyShowDetails), findsNWidgets(20));
      expect(find.text(l10n.errorLoadingData), findsOneWidget);

      server.historyFails = false;
      await tester.ensureVisible(find.text(l10n.retry));
      await tap(tester, find.text(l10n.retry));
      expect(find.text(l10n.historyShowDetails), findsNWidgets(40));
      expect(find.text(l10n.errorLoadingData), findsNothing);
      expect(server.historyAsked, [('prod', 0, 21), ('prod', 21, 20), ('prod', 21, 20)]);
    });

    testWidgets('holds back what may have something newer before it',
        (tester) async {
      server.history['prod'] = [
        for (var v = 30; v >= 1; v--)
          entry(v, day.add(Duration(hours: v)), 'v$v')
      ];
      // older than what is read first of the other
      server.history['dev'] = [entry(1, day, 'silken')];
      await openHistory(tester);
      await tap(tester, find.text(l10n.historyAllEnvironments));
      expect(find.text(l10n.changeCreated('silken')), findsNothing);
      final older = find.text(l10n.historyShowOlder);
      await tester.ensureVisible(older);
      await tap(tester, older);
      expect(find.text(l10n.changeCreated('silken')), findsOneWidget);
      expect(find.text(l10n.historyShowDetails), findsNWidgets(31));
    });

    testWidgets('says so when it can not be read, and tries again',
        (tester) async {
      server.historyFails = true;
      await openHistory(tester);
      expect(find.text(l10n.retry), findsOneWidget);
      server.historyFails = false;
      await tap(tester, find.text(l10n.retry));
      expect(find.text(l10n.changeCreated('raw')), findsOneWidget);
    });

    testWidgets('keeps what is unsaved on the other tab, and asks nothing',
        (tester) async {
      await open(tester);
      await type(tester, 'fried');
      await tap(tester, find.text(l10n.historyTab));
      expect(find.text(l10n.leaveUnsavedTitle), findsNothing);
      params = client.routes.single.params;
      await show(tester);
      expect(find.byType(TextField), findsNothing);
      expect(find.text(l10n.save), findsOneWidget);

      await tap(tester, find.text(l10n.valuesTab));
      params = client.routes.last.params;
      await show(tester);
      expect(field(tester), 'fried');

      // another environment is still asked about
      await tap(tester, find.text('the-dev'));
      expect(find.text(l10n.leaveUnsavedTitle), findsOneWidget);
    });

    testWidgets('keeps it when the address had named no environment',
        (tester) async {
      server.noAccess = {'dev'};
      params.remove('envid');
      await open(tester);
      await type(tester, 'fried');
      await tap(tester, find.text(l10n.historyTab));
      expect(find.text(l10n.leaveUnsavedTitle), findsNothing);
      params = {...client.routes.single.params}..remove('tab');
      await show(tester);
      expect(field(tester), 'fried');
    });

    testWidgets('stays open for another environment', (tester) async {
      await openHistory(tester);
      await tap(tester, find.text('the-dev'));
      expect(client.routes.single.params['tab'], ['history']);
      params = client.routes.single.params;
      await show(tester);
      await tester.runAsync(pumpEventQueue);
      await tester.pumpAndSettle();
      expect(find.text(l10n.historyChangesIn('the-dev')), findsOneWidget);
      expect(find.text(l10n.changeCreated('silken')), findsOneWidget);
    });

    testWidgets('fits a phone', (tester) async {
      server.history['prod']!.first.value = '{"steamed": "tofu"}' * 20;
      await openHistory(tester, size: const Size(400, 900));
      expect(find.text(l10n.changeDefaultLong), findsOneWidget);
      expect(find.text('09:00 UTC'), findsOneWidget);
      await tap(tester, find.text(l10n.historyShowDetails).first);
      await tap(tester, find.text(l10n.historyAllEnvironments));
      expect(tester.takeException(), isNull);
    });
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

  testWidgets('saving stays on the page, with what is saved now',
      (tester) async {
    await open(tester);
    await type(tester, 'fried');
    server.values['prod'] = 'fried, says the server';
    // straight away, with no wait for the typing to stop
    await tap(tester, find.text(l10n.save));

    expect(server.saved.single.value, 'fried');
    expect(server.saved.single.environmentId, 'prod');
    expect(client.routes, isEmpty);
    // read again, rather than what was typed
    expect(field(tester), 'fried, says the server');
    expect(find.text(l10n.save), findsNothing);
    final router = ManagementRepositoryClientBloc.router;
    expect(await router.mayLeave('/groups'), isTrue);

    await type(tester, 'steamed');
    await tap(tester, find.text(l10n.save));
    expect(server.saved.map((v) => v.value), ['fried', 'steamed']);
  });

  testWidgets('saying that it was saved when it can not be read again, and tries again',
      (tester) async {
    await open(tester);
    await type(tester, 'fried');
    server
      ..readFails = true
      ..values['prod'] = 'fried';
    await tap(tester, find.text(l10n.save));
    expect(find.text(l10n.savedButNotRead), findsOneWidget);
    expect(find.text(l10n.featureValueNotFound), findsNothing);
    expect(find.byType(TextField), findsNothing);
    expect(client.errors, isEmpty);
    expect(await ManagementRepositoryClientBloc.router.mayLeave('/groups'), isTrue);

    server.readFails = false;
    await tap(tester, find.text(l10n.retry));
    expect(field(tester), 'fried');
    expect(server.saved, hasLength(1));
  });

  testWidgets('nothing can be changed while it is being saved', (tester) async {
    final held = Completer<void>();
    server.saveHeld = held.future;
    await open(tester);
    await type(tester, 'fried');
    await tap(tester, find.text(l10n.save));
    expect(tester.testTextInput.hasAnyClients, isFalse);
    await tester.tap(find.byType(TextField), warnIfMissed: false);
    await tester.pumpAndSettle();
    expect(tester.testTextInput.hasAnyClients, isFalse);

    held.complete();
    await tester.runAsync(pumpEventQueue);
    await tester.pumpAndSettle();
    await tester.tap(find.byType(TextField));
    await tester.pumpAndSettle();
    expect(tester.testTextInput.hasAnyClients, isTrue);
  });

  testWidgets('saving keeps how far the page is scrolled', (tester) async {
    await open(tester, size: const Size(400, 500));
    await type(tester, 'fried');
    double offset() => tester
        .state<ScrollableState>(find
            .descendant(
                of: find.bySemanticsIdentifier('feature-value-editor'),
                matching: find.byType(Scrollable))
            .first)
        .position
        .pixels;
    final before = offset();
    expect(before, greaterThan(0));
    await tap(tester, find.text(l10n.save));
    expect(find.text(l10n.save), findsNothing);
    // there is more room without the bar that Save is in
    expect(offset(), closeTo(before, 60));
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

  testWidgets('JSON being typed is kept when the window changes size',
      (tester) async {
    server.type = FeatureValueType.JSON;
    server.values = {'prod': '{"a":1}'};
    await open(tester);
    await tap(tester, find.byType(JsonViewerField));
    final json = find.descendant(
        of: find.byType(AlertDialog), matching: find.byType(EditableText));
    await tester.enterText(json, '{"b":2}');
    tester.view.physicalSize = const Size(400, 1100);
    await tester.pumpAndSettle();
    expect(tester.widget<EditableText>(json).controller.text, '{"b":2}');
    await tap(tester, find.text(l10n.setValue));
    await tap(tester, find.text(l10n.save));
    expect(server.saved.single.valueJson, '{"b":2}');
  });

  testWidgets('leaving asks only when something was changed', (tester) async {
    await open(tester);
    final router = ManagementRepositoryClientBloc.router;
    expect(await router.mayLeave('/groups'), isTrue);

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
      expect(await router.mayLeave('/groups'), isTrue);
    });

    testWidgets('goes nowhere else if the history was asked for last',
        (tester) async {
      await saving(tester);
      final router = ManagementRepositoryClientBloc.router;
      final first = router.navigateTo('/groups');
      await tester.tap(find.text(l10n.historyTab));
      await tester.pump();
      expect(client.routes.single.params['tab'], ['history']);

      await answered(tester);
      expect(await first, isFalse);
      expect(client.routes, hasLength(1));
    });

    testWidgets('stays on the history if that is all that was asked for',
        (tester) async {
      await saving(tester);
      await tester.tap(find.text(l10n.historyTab));
      await answered(tester);
      expect(client.routes.single.params['tab'], ['history']);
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

    testWidgets('shows what it sets while a saved value is being read again',
        (tester) async {
      await open(tester);
      await settle(tester);
      await type(tester, 'steamed');
      final read = Completer<void>();
      server.readResult = read.future;
      server.values['prod'] = 'steamed';
      await tap(tester, find.text(l10n.save));
      // that was read, but is still on its way
      server.readResult = null;
      await applied(tester);
      read.complete();
      await settle(tester);
      expect(field(tester), 'fried');
    });

    testWidgets('says it has changed on the History tab too', (tester) async {
      await open(tester);
      await settle(tester);
      await type(tester, 'steamed');
      params['tab'] = ['history'];
      await show(tester);
      expect(banner(), findsNothing);
      await applied(tester);
      expect(find.text(l10n.featureRolloutChangedSince), findsOneWidget);
      expect(find.text(l10n.save), findsOneWidget);

      server.readFails = true;
      await tap(tester, find.text(l10n.featureRolloutReload));
      expect(find.text(l10n.featureValueNotFound), findsNothing);
      expect(find.text(l10n.savedButNotRead), findsNothing);
      server.readFails = false;
      await tap(tester, find.text(l10n.retry));
      await settle(tester);
      expect(find.text(l10n.featureRolloutChangedSince), findsNothing);
      expect(find.text(l10n.save), findsNothing);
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
