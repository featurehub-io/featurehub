import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart' show Options;
import 'package:flutter/gestures.dart' show PointerDeviceKind;
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/filter_menu.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/cell-view/value_cell.dart';
import 'package:open_admin_app/widgets/features/edit-feature/feature_cell_holder.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/features_data_table.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/pinned_table.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_badge.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';
import 'package:shared_preferences/shared_preferences.dart';

// What the features table shows and what its controls ask the server for, whichever widgets it is built from: nothing
// here names the grid library, so that the table can be replaced with these tests unchanged. The real bloc is used,
// with only the server faked, so they don't depend on how the table and the bloc talk to each other either.

const _portfolio = 'portfolio-kwong';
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

final l10n = AppLocalizationsEn();

typedef _Query = Map<String, List<String>>;

String _envId(String name) => 'id-$name';

Feature _feature(String key, FeatureValueType type, {DateTime? archived}) =>
    Feature(
      id: 'id-$key',
      key: key,
      name: 'Name of $key',
      valueType: type,
      version: 1,
      whenArchived: archived,
    );

FeatureValue _value(
  String key,
  String env,
  dynamic value, {
  bool locked = false,
  bool retired = false,
  List<RolloutStrategy>? custom,
  List<ThinGroupRolloutStrategy>? group,
  List<RolloutStrategyInstance>? application,
  List<RolloutStrategyInstance>? portfolio,
}) => FeatureValue(
  id: 'fv-$key-$env',
  key: key,
  environmentId: _envId(env),
  locked: locked,
  retired: retired,
  version: 1,
  value: value,
  // ignore: deprecated_member_use
  valueBoolean: value is bool ? value : null,
  // ignore: deprecated_member_use
  valueString: value is String ? value : null,
  // ignore: deprecated_member_use
  valueNumber: value is num ? value : null,
  rolloutStrategies: custom ?? [],
  featureGroupStrategies: group ?? [],
  rolloutStrategyInstances: application ?? [],
  portfolioStrategyInstances: portfolio ?? [],
);

/// Holds one application, and notes what the table asks for.
class _Server extends ApiClient {
  var environments = ['dev', 'prod'];
  var features = <Feature>[];

  /// by environment name. As the server does, a value is sent for every feature: one not here is off, or not set
  var values = <String, List<FeatureValue>>{};

  /// the environments the person has no roles in
  var noAccess = <String>{};

  /// the features the server sends no value for at all
  var missing = <String>{};

  /// how many features there are over every page, when more than are in [features]
  int? total;

  /// whether loading the table fails
  var failing = false;

  var shownIds = <String>[];
  var filters = <String>[];

  /// what the feature filters wait for before they load
  Future<void>? filtersHeld;

  /// the scheduled rollouts of each environment, by name
  var rollouts = <String, List<ScheduledRollout>>{};

  /// the environments whose scheduled rollouts don't load
  var rolloutsFail = <String>{};

  /// what the scheduled rollouts wait for before they load
  Future<void>? rolloutsHeld;
  final rolloutsAsked = <String>[];

  /// the queries the table has been loaded with
  final loads = <_Query>[];
  final savedEnvironments = <HiddenEnvironments>[];

  List<FeatureValue> _values(String env) {
    final set = values[env] ?? [];
    return [
      ...set,
      for (final f in features)
        if (!missing.contains(f.key) && !set.any((v) => v.key == f.key))
          _value(
            f.key,
            env,
            f.valueType == FeatureValueType.BOOLEAN ? false : null,
          ),
    ];
  }

  Object _applicationFeatures(String path, _Query query) {
    final ids = query['environmentIds'] ?? [];
    return ApplicationFeatureValues(
      applicationId: path
          .split('/')
          .firstWhere((p) => p == 'noodles', orElse: () => _app),
      features: features,
      maxFeatures: total ?? features.length,
      environments: [
        for (final env in environments)
          if (ids.isEmpty || ids.contains(_envId(env)))
            EnvironmentFeatureValues(
              environmentId: _envId(env),
              environmentName: env,
              features: noAccess.contains(env) ? [] : _values(env),
              roles: noAccess.contains(env)
                  ? []
                  : [RoleType.READ, RoleType.CHANGE_VALUE],
            ),
      ],
    ).toJson();
  }

  @override
  Future<ApiResponse> invokeAPI(
    String path,
    Iterable<QueryParam> queryParams,
    Object? body,
    List<String> authNames,
    Options options,
  ) async {
    final Object json;
    if (path.endsWith('/all-feature-environment')) {
      final query = <String, List<String>>{};
      for (final q in queryParams) {
        query.putIfAbsent(q.name, () => []).add(q.value);
      }
      loads.add(query);
      if (failing) {
        throw ApiException(500, 'try later');
      }
      json = _applicationFeatures(path, query);
    } else if (path.endsWith('/scheduled-rollouts')) {
      final env = path.split('/')[3].substring('id-'.length);
      rolloutsAsked.add(env);
      final found = rollouts[env] ?? [];
      await rolloutsHeld;
      if (rolloutsFail.contains(env)) throw ApiException(500, 'try later');
      json = ScheduledRolloutList(scheduledRollouts: found).toJson();
    } else if (path.endsWith('/hidden-environments')) {
      if (options.method == 'GET') {
        json = HiddenEnvironments(environmentIds: shownIds).toJson();
      } else {
        json = body!;
        savedEnvironments.add(
          HiddenEnvironments.fromJson(body as Map<String, dynamic>),
        );
      }
    } else if (path.endsWith('/environment')) {
      json = [
        for (final env in environments)
          Environment(
            id: _envId(env),
            name: env,
            applicationId: _app,
            policy: env == 'prod' ? _charSiu : null,
            version: 1,
          ).toJson(),
      ];
    } else if (path.endsWith('/application')) {
      json = [Application(id: _app, name: 'Pastry', version: 1).toJson()];
    } else if (path.contains('strateg')) {
      json = {'max': 0, 'page': 0, 'items': []};
    } else if (path.contains('/feature-filter')) {
      await filtersHeld;
      json = SearchFeatureFilterResult(
        pagination: PaginationResult(
          total: filters.length,
          page: 0,
          pageSize: filters.length,
        ),
        filters: [
          for (final f in filters)
            SearchFeatureFilterItem(id: 'id-$f', name: f, version: 1),
        ],
      ).toJson();
    } else {
      throw ApiException(404, 'nothing at ${options.method} $path');
    }
    return ApiResponse(200, {}, Stream.value(utf8.encode(jsonEncode(json))));
  }
}

class _StreamValley implements StreamValley {
  final appIds = BehaviorSubject<String?>.seeded(_app);
  final portfolioIds = BehaviorSubject<String?>.seeded(_portfolio);

  @override
  Stream<String?> get currentAppIdStream => appIds.stream;

  @override
  Stream<String?> get currentPortfolioIdStream => portfolioIds.stream;

  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream => const Stream.empty();

  var createsFilters = true;

  @override
  ReleasedPortfolio get currentPortfolio => ReleasedPortfolio(
    portfolio: Portfolio(id: _portfolio, name: 'Kwong', description: '', version: 1),
    currentPortfolioOrSuperAdmin: false,
    currentPortfolioFeatureCreator: createsFilters,
    currentPortfolioGroupManager: false,
    currentPortfolioStrategyEditDelete: false,
    currentPortfolioStrategyEditor: false,
  );

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final errors = <Object?>[];

  @override
  final _Server apiClient;

  @override
  final _StreamValley streamValley = _StreamValley();

  _Client(this.apiClient);

  @override
  late final ServerCapabilities identityProviders =
      ServerCapabilities(this, apiClient);

  @override
  String? get currentPid => _portfolio;

  @override
  FeatureFilterServiceApi get featureFilterServiceApi =>
      FeatureFilterServiceApi(apiClient);

  @override
  bool get userHasFeatureEditRoleInCurrentApplication => true;

  /// where it went
  final routes = <RouteChange>[];

  @override
  void swapRoutes(RouteChange route) => routes.add(route);

  @override
  Future<void> dialogError(
    Object? e,
    StackTrace? s, {
    String? messageTitle,
    String messageBody = '',
    bool showDetails = true,
  }) async => errors.add(e);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// The parts of the table. How the header and the pager are found is all a new table might need to change.
Finder _header(String text) => find.descendant(
  of: find.byType(FeaturesDataTable),
  matching: find.byWidgetPredicate(
    (w) =>
        w is Text && w.data == text && w.style?.fontWeight == FontWeight.bold,
  ),
);

Finder _nameCell(String key) => find.byWidgetPredicate(
  (w) => w is FeatureCellHolder && w.feature.key == key,
);

Finder _cell(String key, String env) => find.byWidgetPredicate(
  (w) =>
      w is ValueCellHolder &&
      w.feature.key == key &&
      w.efv.environmentName == env,
);

Finder _inCell(String key, String env, Finder matching) =>
    find.descendant(of: _cell(key, env), matching: matching);

Finder get _rowsPerPage => find.byType(DropdownButton<int>);
Finder get _nextPage => find.byIcon(Icons.keyboard_arrow_right);
Finder get _previousPage => find.byIcon(Icons.keyboard_arrow_left);
Finder get _firstPage => find.byIcon(Icons.first_page);
Finder get _lastPage => find.byIcon(Icons.last_page);

void main() {
  late _Server server;
  late _Client client;

  setUpAll(() async {
    // loaded once for the whole app, so not inside a test, whose clock would stop with it
    SharedPreferences.setMockInitialValues({});
    await prefs.getInt('');
  });

  setUp(() async {
    // the page and rows per page the last test left
    await (await SharedPreferences.getInstance()).clear();
    server = _Server();
    client = _Client(server);
    ManagementRepositoryClientBloc.router = FHRouter(
      mrBloc: client,
      notFoundHandler: Handler(handlerFunc: (c, p) => const SizedBox()),
    );
    permissionCheckHandler = (route, bloc, {autoFailPermissions = const []}) =>
        true;
  });

  tearDown(() => expect(client.errors, isEmpty));

  Future<void> open(
    WidgetTester tester, {
    Size size = const Size(1600, 1200),
  }) async {
    tester.view.physicalSize = size;
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);

    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: BlocProvider<FeatureFilterBloc>(
            creator: (c, b) => FeatureFilterBloc(client),
            child: BlocProvider<PerApplicationFeaturesBloc>(
              creator: (c, b) => PerApplicationFeaturesBloc(client),
              child: Builder(
                builder: (context) => SingleChildScrollView(
                  child: FeaturesDataTable(
                    bloc: BlocProvider.of<PerApplicationFeaturesBloc>(context),
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
    // the rows per page and the page are read from the preferences, which were loaded outside the test's clock
    for (var i = 0; i < 20 && server.loads.isEmpty; i++) {
      await tester.runAsync(pumpEventQueue);
      await tester.pump();
    }
    await tester.pumpAndSettle();
  }

  /// what the one load of the table since [server.loads] was cleared asked for
  _Query theLoad({int since = 0}) => server.loads.skip(since).single;

  final filterMenu = find.widgetWithIcon(FilterMenu, Icons.filter_list);
  final environmentMenu = find.widgetWithIcon(
    FilterMenu,
    Icons.visibility_outlined,
  );

  Finder option(String label) => find.widgetWithText(FilterOption, label);

  bool ticked(WidgetTester tester, String label) =>
      tester.widget<FilterOption>(option(label)).selected;

  Future<void> closeMenu(WidgetTester tester) async {
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();
    expect(find.byType(FilterOption), findsNothing);
  }

  Future<void> openMenu(WidgetTester tester, Finder menu) async {
    await tester.tap(menu);
    await tester.pumpAndSettle();
  }

  /// opens [menu], ticks (or unticks) the option called [label], and closes it
  Future<void> pick(WidgetTester tester, Finder menu, String label) async {
    await openMenu(tester, menu);
    await tester.tap(option(label));
    await tester.pumpAndSettle();
    await closeMenu(tester);
  }

  Future<void> rememberRowsPerPage(int rows) async =>
      (await SharedPreferences.getInstance()).setInt(
        'features_rpp_$_app',
        rows,
      );

  void manyFeatures(int count) {
    server.features = [
      for (var i = 0; i < 5; i++) _feature('flag-$i', FeatureValueType.BOOLEAN),
    ];
    server.total = count;
  }

  group('what it shows', () {
    testWidgets('a column for the features and one for each environment', (
      tester,
    ) async {
      server.environments = ['dev', 'test', 'prod'];
      server.features = [_feature('tofu', FeatureValueType.BOOLEAN)];
      await open(tester);

      final columns = [l10n.featuresColumnHeader, 'dev', 'test', 'prod'];
      final lefts = [for (final c in columns) tester.getCenter(_header(c)).dx];
      expect(lefts, [...lefts]..sort());
      expect(server.loads, hasLength(1), reason: 'opening it loads it once');
    });

    testWidgets('each value under its own environment and beside its feature', (
      tester,
    ) async {
      server.features = [
        _feature('flag', FeatureValueType.BOOLEAN),
        _feature('text', FeatureValueType.STRING),
        _feature('count', FeatureValueType.NUMBER),
      ];
      server.values = {
        // in another order than the features
        'dev': [
          _value('count', 'dev', 7.5),
          _value('flag', 'dev', true),
          _value('text', 'dev', 'laksa'),
        ],
        'prod': [
          _value('text', 'prod', 'ramen'),
          _value('count', 'prod', 42.25),
          _value('flag', 'prod', false),
        ],
      };
      await open(tester);

      for (final (key, env, shown) in [
        ('flag', 'dev', l10n.featureOn),
        ('flag', 'prod', l10n.featureOff),
        ('text', 'dev', 'laksa'),
        ('text', 'prod', 'ramen'),
        ('count', 'dev', '7.5'),
        ('count', 'prod', '42.25'),
      ]) {
        expect(
          _inCell(key, env, find.text(shown)),
          findsOneWidget,
          reason: '$key in $env',
        );
        expect(
          tester.getTopLeft(_cell(key, env)).dy,
          tester.getTopLeft(_nameCell(key)).dy,
        );
        expect(
          tester.getTopLeft(_cell(key, env)).dx,
          moreOrLessEquals(tester.getTopLeft(_header(env)).dx - 14, epsilon: 1),
        );
      }
      expect(find.text('Name of flag'), findsOneWidget);
      expect(
        find.descendant(of: _nameCell('text'), matching: find.text('STRING')),
        findsOneWidget,
      );
    });

    testWidgets('JSON on one line', (tester) async {
      server.environments = ['dev'];
      server.features = [_feature('config', FeatureValueType.JSON)];
      final value = _value('config', 'dev', null);
      // ignore: deprecated_member_use
      value.valueJson = '{\n"spice": 3\n}';
      server.values = {
        'dev': [value],
      };
      await open(tester);

      expect(
        _inCell('config', 'dev', find.text('{"spice": 3}')),
        findsOneWidget,
      );
    });

    testWidgets('a feature with no value yet as off, or not set', (
      tester,
    ) async {
      server.environments = ['dev'];
      server.features = [
        _feature('flag', FeatureValueType.BOOLEAN),
        _feature('text', FeatureValueType.STRING),
      ];
      await open(tester);

      expect(
        _inCell('flag', 'dev', find.text(l10n.featureOff)),
        findsOneWidget,
      );
      expect(_inCell('text', 'dev', find.text(l10n.notSet)), findsOneWidget);
    });

    testWidgets('which values are locked and retired', (tester) async {
      server.features = [_feature('flag', FeatureValueType.BOOLEAN)];
      server.values = {
        'dev': [_value('flag', 'dev', true, locked: true)],
        'prod': [_value('flag', 'prod', true, retired: true)],
      };
      await open(tester);

      expect(
        _inCell('flag', 'dev', find.byType(LockedIndicator)),
        findsOneWidget,
      );
      expect(
        _inCell('flag', 'dev', find.byType(RetiredIndicator)),
        findsNothing,
      );
      expect(
        _inCell('flag', 'prod', find.byType(LockedIndicator)),
        findsNothing,
      );
      expect(
        _inCell('flag', 'prod', find.byType(RetiredIndicator)),
        findsOneWidget,
      );
    });

    testWidgets(
      'an environment the person has no access to, without a value to open',
      (tester) async {
        server.features = [_feature('flag', FeatureValueType.BOOLEAN)];
        server.values = {
          'dev': [_value('flag', 'dev', true)],
        };
        server.noAccess = {'prod'};
        await open(tester);

        expect(_inCell('flag', 'prod', find.text(l10n.noAccess)), findsOneWidget);
        expect(_inCell('flag', 'prod', find.byType(InkWell)), findsNothing);
        expect(
          _inCell('flag', 'dev', find.text(l10n.featureOn)),
          findsOneWidget,
        );
      },
    );

    testWidgets('only the environments the person chose to see', (
      tester,
    ) async {
      server.environments = ['dev', 'test', 'prod'];
      server.shownIds = [_envId('dev'), _envId('prod')];
      server.features = [_feature('flag', FeatureValueType.BOOLEAN)];
      await open(tester);

      expect(theLoad()['environmentIds'], [_envId('dev'), _envId('prod')]);
      expect(_header('dev'), findsOneWidget);
      expect(_header('prod'), findsOneWidget);
      expect(_header('test'), findsNothing);
    });

    testWidgets('a message and no pages when there are no features', (
      tester,
    ) async {
      await open(tester);

      expect(find.text(l10n.noFeaturesToDisplay), findsOneWidget);
      expect(_header('dev'), findsNothing);
      expect(_rowsPerPage, findsNothing);
    });
  });

  group('its layout', () {
    /// a feature whose value in prod has every kind of strategy, two of them custom, and one with none
    void strategies() {
      server.features = [
        _feature('plain', FeatureValueType.STRING),
        _feature('busy', FeatureValueType.STRING),
        _feature('after', FeatureValueType.STRING),
      ];
      server.values = {
        'prod': [
          _value(
            'busy',
            'prod',
            'default-value',
            custom: [
              RolloutStrategy(id: 'c1', name: 'custom-1', value: 'v-custom-1'),
              RolloutStrategy(id: 'c2', name: 'custom-2', value: 'v-custom-2'),
            ],
            group: [
              ThinGroupRolloutStrategy(name: 'group-1', value: 'v-group'),
            ],
            application: [
              RolloutStrategyInstance(
                strategyId: 'a1',
                name: 'app-1',
                value: 'v-app',
              ),
            ],
            portfolio: [
              RolloutStrategyInstance(
                strategyId: 'p1',
                name: 'portfolio-1',
                value: 'v-portfolio',
              ),
            ],
          ),
        ],
      };
    }

    /// that prod's value and its strategies are in the order they are checked, each with its kind and beside what it serves
    void expectStrategies(WidgetTester tester) {
      var above = tester.getTopLeft(_cell('busy', 'prod')).dy;
      for (final (name, kind, value) in [
        ('custom-1', l10n.tooltipFeatureStrategy, 'v-custom-1'),
        ('custom-2', l10n.tooltipFeatureStrategy, 'v-custom-2'),
        ('app-1', l10n.applicationStrategyTooltip, 'v-app'),
        ('portfolio-1', l10n.portfolioStrategyTooltip, 'v-portfolio'),
        ('group-1', l10n.groupStrategyTooltip, 'v-group'),
      ]) {
        final label = tester.getCenter(
          _inCell('busy', 'prod', find.text(name)),
        );
        final shown = tester.getCenter(
          _inCell('busy', 'prod', find.text(value)),
        );
        final row = find
            .ancestor(of: find.text(name), matching: find.byType(StrategyTooltip))
            .first;
        // its kind is a colour, a hover card and what a screen reader says
        expect(
          find.descendant(of: row, matching: find.text(kind)),
          findsNothing,
          reason: name,
        );
        expect(
          tester.widget<Text>(find.text(name)).semanticsLabel,
          '$name, $kind',
        );
        expect(
          shown.dy,
          moreOrLessEquals(tester.getCenter(row).dy, epsilon: 2),
          reason: name,
        );
        expect(label.dy, greaterThan(above), reason: name);
        above = label.dy;
      }
      // whoever is left
      final byDefault = _inCell('busy', 'prod', find.text('default-value'));
      expect(tester.getCenter(byDefault).dy, greaterThan(above));
    }

    /// that nothing is cut off, and that the row after the high one lines up in every column
    void expectRowsLineUp(WidgetTester tester) {
      final row = tester.getRect(_cell('busy', 'prod'));
      expect(
        tester
            .getBottomLeft(_inCell('busy', 'prod', find.text('v-portfolio')))
            .dy,
        lessThan(row.bottom),
      );
      expect(tester.getRect(_nameCell('busy')).height, row.height);
      for (final env in ['dev', 'prod']) {
        expect(
          tester.getTopLeft(_cell('after', env)).dy,
          tester.getTopLeft(_nameCell('after')).dy,
          reason: 'the row below lines up in $env',
        );
        expect(
          tester.getTopLeft(_cell('after', env)).dy,
          greaterThanOrEqualTo(row.bottom),
        );
      }
    }

    testWidgets('counts the strategies of a value, and lists them when asked', (
      tester,
    ) async {
      strategies();
      await open(tester);
      final before = tester.getSize(_cell('busy', 'prod')).height;

      final summary = _inCell('busy', 'prod', find.text(l10n.strategyCount(5)));
      // the default value is after them, as it is checked last
      expect(
        tester.getBottomLeft(summary).dy,
        lessThan(
          tester
              .getTopLeft(_inCell('busy', 'prod', find.byType(DefaultValueLabel)))
              .dy,
        ),
      );
      expect(summary, findsOneWidget);
      expect(find.byType(StrategySummary), findsOneWidget);
      expect(find.text('custom-1'), findsNothing);
      // its colours are only in the list, and a tooltip names the kinds
      expect(_inCell('busy', 'prod', find.byType(StrategyKindBar)), findsNothing);
      expect(
        find.byTooltip(
          'Inline Strategy, Application Strategy, Portfolio Strategy, Group Strategy',
        ),
        findsOneWidget,
      );

      await tester.tap(summary);
      await tester.pumpAndSettle();
      expect(client.routes, isEmpty); // it doesn't open the value
      expectStrategies(tester);
      expectRowsLineUp(tester);
      expect(
        tester.getSize(_cell('busy', 'prod')).height,
        greaterThan(before),
      );

      await tester.tap(summary);
      await tester.pumpAndSettle();
      expect(find.text('custom-1'), findsNothing);
      expect(tester.getSize(_cell('busy', 'prod')).height, before);
    });

    testWidgets('lists every strategy in comfortable rows, and remembers them', (
      tester,
    ) async {
      strategies();
      await open(tester);

      await tester.tap(find.text(l10n.densityComfortable));
      await tester.pumpAndSettle();
      expectStrategies(tester);
      expectRowsLineUp(tester);
      expect(find.byType(StrategySummary), findsNothing);

      // the page opened again
      await tester.pumpWidget(const SizedBox());
      server.loads.clear();
      await open(tester);
      expectStrategies(tester);

      await tester.tap(find.text(l10n.densityCompact));
      await tester.pumpAndSettle();
      expect(find.text('custom-1'), findsNothing);
      await tester.runAsync(pumpEventQueue); // saved outside the test's clock
      expect(
        (await SharedPreferences.getInstance()).getBool('features_comfortable'),
        isFalse,
      );
    });

    testWidgets('a strategy that is listed opens the value too', (
      tester,
    ) async {
      strategies();
      await open(tester);
      await tester.tap(find.text(l10n.densityComfortable));
      await tester.pumpAndSettle();

      await tester.tap(find.text('app-1'));
      await tester.pumpAndSettle();
      expect(client.routes.single.params['key'], ['busy']);
    });

    for (final width in [360.0, 700.0, 1100.0, 2400.0]) {
      testWidgets('fits a page $width wide', (tester) async {
        strategies();
        server.features.add(
          _feature('a-very-long-key-' * 6, FeatureValueType.STRING),
        );
        await open(tester, size: Size(width, 1200));
        await tester.tap(find.text(l10n.densityComfortable));
        await tester.pumpAndSettle();
        expectRowsLineUp(tester); // and nothing overflowed, which fails a test
      });
    }

    testWidgets(
      'keeps the features in view when scrolled across to more environments',
      (tester) async {
        server.environments = [for (var i = 0; i < 12; i++) 'env-$i'];
        server.features = [_feature('flag', FeatureValueType.BOOLEAN)];
        await open(tester);

        expect(_header('env-11').hitTestable(), findsNothing);
        final name = tester.getTopLeft(_nameCell('flag'));
        final header = tester.getTopLeft(_header('env-0'));

        await tester.drag(
          _cell('flag', 'env-2'),
          const Offset(-3000, 0),
          kind: PointerDeviceKind.touch,
        );
        await tester.pumpAndSettle();

        expect(tester.getTopLeft(_nameCell('flag')), name);
        expect(_header('env-11').hitTestable(), findsOneWidget);
        expect(_header('env-0').hitTestable(), findsNothing);
        expect(
          tester.getTopLeft(_cell('flag', 'env-11')).dx,
          moreOrLessEquals(
            tester.getTopLeft(_header('env-11')).dx - 14,
            epsilon: 1,
          ),
        );
        expect(tester.getTopLeft(_header('env-11')).dy, header.dy);
      },
    );

    testWidgets('keeps the features in view when it narrows while scrolled across', (
      tester,
    ) async {
      server.environments = [for (var i = 0; i < 12; i++) 'env-$i'];
      server.features = [_feature('flag', FeatureValueType.BOOLEAN)];
      await open(tester);
      final name = tester.getTopLeft(_nameCell('flag'));
      await tester.drag(
        _cell('flag', 'env-2'),
        const Offset(-3000, 0),
        kind: PointerDeviceKind.touch,
      );
      await tester.pumpAndSettle();

      // so far that it can't stay scrolled as far as it was
      server.environments = ['env-0', 'env-1', 'env-2', 'env-3', 'env-4', 'env-5', 'env-6', 'env-7'];
      final bloc = tester
          .widget<FeaturesDataTable>(find.byType(FeaturesDataTable))
          .bloc;
      await bloc.refresh();
      await tester.pumpAndSettle();
      expect(_cell('flag', 'env-8'), findsNothing);
      expect(tester.getTopLeft(_nameCell('flag')), name);

      // and when it all fits
      tester.view.physicalSize = const Size(4000, 1200);
      await tester.pumpAndSettle();
      expect(tester.getTopLeft(_nameCell('flag')), name);
    });

    testWidgets('keeps the environment names in view when scrolled down', (
      tester,
    ) async {
      server.features = [
        for (var i = 0; i < 20; i++)
          _feature('flag-$i', FeatureValueType.BOOLEAN),
      ];
      await rememberRowsPerPage(20);
      await open(tester);

      expect(theLoad()['max'], ['20']);
      final lastName = find.text('Name of flag-19');
      expect(lastName, findsOneWidget);
      expect(lastName.hitTestable(), findsNothing);
      final header = tester.getTopLeft(_header('dev'));
      final pager = tester.getTopLeft(_nextPage);

      // several times, as a table may only find out how far it goes as its rows come into view
      for (var i = 0; i < 5; i++) {
        await tester.dragFrom(
          tester.getCenter(_header('dev')) + const Offset(0, 400),
          const Offset(0, -1000),
          kind: PointerDeviceKind.touch,
        );
        await tester.pumpAndSettle();
      }

      expect(lastName.hitTestable(), findsOneWidget);
      expect(_cell('flag-19', 'dev').hitTestable(), findsOneWidget);
      expect(tester.getTopLeft(_header('dev')), header);
      expect(
        tester.getTopLeft(_cell('flag-19', 'dev')).dy,
        tester.getTopLeft(_nameCell('flag-19')).dy,
      );
      expect(tester.getTopLeft(_nextPage), pager);
    });
  });

  group('opening a value', () {
    testWidgets('edits that feature in that environment', (tester) async {
      server.features = [
        _feature('tofu', FeatureValueType.STRING),
        _feature('laksa', FeatureValueType.STRING),
      ];
      server.values = {
        for (final env in ['dev', 'prod'])
          env: [
            _value('tofu', env, 'tofu-$env'),
            _value('laksa', env, 'laksa-$env'),
          ],
      };
      await open(tester);

      await tester.tap(_inCell('laksa', 'prod', find.text('laksa-prod')));
      await tester.pumpAndSettle();

      expect(client.routes.single.route, '/feature-values');
      expect(client.routes.single.params, {
        'appid': [_app],
        'key': ['laksa'],
        'envid': [_envId('prod')],
      });
    });

    testWidgets('that isn\'t set yet edits that one', (tester) async {
      server.features = [_feature('tofu', FeatureValueType.STRING)];
      await open(tester);

      await tester.tap(_inCell('tofu', 'prod', find.text(l10n.notSet)));
      await tester.pumpAndSettle();

      expect(client.routes.single.params, {
        'appid': [_app],
        'key': ['tofu'],
        'envid': [_envId('prod')],
      });
    });

    testWidgets('the server sent nothing for isn\'t offered', (tester) async {
      server.features = [_feature('tofu', FeatureValueType.STRING)];
      server.missing = {'tofu'};
      await open(tester);

      final cell = _cell('tofu', 'prod');
      expect(cell, findsOneWidget);
      expect(
        find.descendant(of: cell, matching: find.byType(InkWell)),
        findsNothing,
      );
      await tester.tap(cell);
      await tester.pumpAndSettle();
      expect(client.routes, isEmpty);
    });

    testWidgets('of an archived feature does nothing', (tester) async {
      server.features = [
        _feature('tofu', FeatureValueType.STRING, archived: DateTime(2026)),
      ];
      server.values = {
        'dev': [_value('tofu', 'dev', 'silken')],
      };
      await open(tester);

      await tester.tap(_inCell('tofu', 'dev', find.text('silken')));
      await tester.pumpAndSettle();

      expect(client.routes, isEmpty);
      expect(find.text(l10n.restore), findsOneWidget);
    });
  });

  group('its controls', () {
    testWidgets('search once typing stops, by all that was typed', (
      tester,
    ) async {
      manyFeatures(5);
      await open(tester);
      server.loads.clear();

      await tester.enterText(find.byType(TextField), 'la');
      await tester.pump(const Duration(milliseconds: 300));
      await tester.enterText(find.byType(TextField), 'laksa');
      await tester.pump(const Duration(milliseconds: 300));
      expect(server.loads, isEmpty);
      await tester.pump(const Duration(milliseconds: 300));
      await tester.pumpAndSettle();

      expect(theLoad()['filter'], ['laksa']);

      server.loads.clear();
      await tester.tap(find.byTooltip(l10n.clearSearch));
      await tester.pumpAndSettle();
      expect(theLoad()['filter'] ?? [''], ['']);
      expect(
        tester.widget<TextField>(find.byType(TextField)).controller!.text,
        '',
      );
    });

    testWidgets(
      'filter by type, by feature filter and with archived features, all kept together',
      (tester) async {
        manyFeatures(5);
        server.filters = ['team-orm', 'team-juad'];
        await open(tester);
        expect(theLoad()['includeArchived'], ['false']);

        server.loads.clear();
        await pick(tester, filterMenu, 'STRING');
        expect(theLoad()['featureTypes'], ['STRING']);
        await tester.tapAt(const Offset(1590, 1190)); // closes the picker
        await tester.pumpAndSettle();

        server.loads.clear();
        await pick(tester, filterMenu, 'team-juad');
        expect(theLoad()['featureFilter'], ['id-team-juad']);
        expect(theLoad()['featureTypes'], ['STRING']);

        server.loads.clear();
        await pick(tester, filterMenu, l10n.showArchivedFeatures);
        expect(theLoad()['includeArchived'], ['true']);
        expect(theLoad()['featureFilter'], ['id-team-juad']);
        expect(theLoad()['featureTypes'], ['STRING']);
      },
    );

    testWidgets('show what the table is narrowed to, and take each away', (
      tester,
    ) async {
      manyFeatures(23);
      server.filters = ['team-orm'];
      await open(tester);
      expect(find.byType(ActiveFilter), findsNothing);
      expect(find.text(l10n.clearAllFilters), findsNothing);

      await pick(tester, filterMenu, 'STRING');
      await pick(tester, filterMenu, 'team-orm');
      await tester.enterText(find.byType(TextField), 'laksa');
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();

      Future<void> remove(String chip) async {
        server.loads.clear();
        await tester.tap(find.byTooltip(l10n.removeFilterNamed(chip)));
        await tester.pumpAndSettle();
        expect(find.text(chip), findsNothing);
      }

      expect(find.byType(ActiveFilter), findsNWidgets(3));
      await remove(l10n.filterChipType('STRING'));
      expect(theLoad()['featureTypes'] ?? [], isEmpty);
      expect(theLoad()['filter'], ['laksa']);
      expect(theLoad()['featureFilter'], ['id-team-orm']);

      await remove(l10n.filterChipSearch('laksa'));
      expect(theLoad()['filter'] ?? [''], ['']);
      expect(theLoad()['featureFilter'], ['id-team-orm']);
      expect(
        tester.widget<TextField>(find.byType(TextField)).controller!.text,
        '',
      );

      await remove(l10n.filterChipFilter('team-orm'));
      expect(theLoad()['featureFilter'] ?? [], isEmpty);
      expect(find.byType(ActiveFilter), findsNothing);
    });

    testWidgets('clear every filter at once', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);
      await pick(tester, filterMenu, l10n.showArchivedFeatures);
      await pick(tester, filterMenu, 'STRING');
      await tester.enterText(find.byType(TextField), 'laksa');
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();
      server.loads.clear();

      await tester.tap(find.text(l10n.clearAllFilters));
      await tester.pumpAndSettle();

      expect(theLoad()['filter'] ?? [''], ['']);
      expect(theLoad()['featureTypes'] ?? [], isEmpty);
      expect(theLoad()['includeArchived'], ['false']);
      expect(find.byType(ActiveFilter), findsNothing);
      expect(
        tester.widget<TextField>(find.byType(TextField)).controller!.text,
        '',
      );
    });

    testWidgets('sort the features either way, from the first page', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);
      expect(theLoad()['sortOrder'], isNull);
      await tester.tap(_nextPage);
      await tester.pumpAndSettle();
      server.loads.clear();

      await tester.tap(find.byTooltip(l10n.sortFeaturesDescending));
      await tester.pumpAndSettle();
      expect(theLoad()['sortOrder'], ['DESC']);
      expect(theLoad()['page'], ['0']);

      server.loads.clear();
      await tester.tap(find.byTooltip(l10n.sortFeaturesAscending));
      await tester.pumpAndSettle();
      expect(theLoad()['sortOrder'], isNull);
    });

    testWidgets('say which features are showing', (tester) async {
      manyFeatures(23);
      await open(tester);
      expect(find.text(l10n.showingFeatures(1, 5, 23)), findsOneWidget);
      await tester.tap(_lastPage);
      await tester.pumpAndSettle();
      expect(find.text(l10n.showingFeatures(21, 23, 23)), findsOneWidget);
    });

    testWidgets('choose which environments are shown, and save it', (
      tester,
    ) async {
      server.environments = ['dev', 'test', 'prod'];
      manyFeatures(5);
      await open(tester);
      server.loads.clear();

      await pick(tester, environmentMenu, 'test');

      expect(server.savedEnvironments.single.environmentIds, [
        _envId('dev'),
        _envId('prod'),
      ]);
      expect(theLoad()['environmentIds'], [_envId('dev'), _envId('prod')]);
      expect(_header('test'), findsNothing);
      expect(_header('dev'), findsOneWidget);
      expect(_header('prod'), findsOneWidget);
    });

    testWidgets('stay when the same portfolio is loaded again', (tester) async {
      manyFeatures(5);
      await open(tester);

      client.streamValley.portfolioIds.add(_portfolio);
      await tester.runAsync(pumpEventQueue);
      await tester.pump();

      expect(find.byType(FHLoadingIndicator), findsNothing);
      expect(_nameCell('flag-0'), findsOneWidget);
    });

    testWidgets('go to the next, last, previous, first and a numbered page', (
      tester,
    ) async {
      manyFeatures(23); // five pages of five
      await open(tester);
      expect(theLoad()['page'], ['0']);
      expect(theLoad()['max'], ['5']);

      for (final (button, page) in [
        (_nextPage, '1'),
        (_lastPage, '4'),
        (_previousPage, '3'),
        (_firstPage, '0'),
        (find.text('3'), '2'),
      ]) {
        server.loads.clear();
        await tester.tap(button);
        await tester.pumpAndSettle();
        expect(theLoad()['page'], [page]);
        expect(theLoad()['max'], ['5']);
      }
    });

    testWidgets('keep the search and the types when the page changes', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);
      await pick(tester, filterMenu, 'BOOLEAN');
      await tester.tapAt(const Offset(1590, 1190));
      await tester.enterText(find.byType(TextField), 'flag');
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();
      server.loads.clear();

      await tester.tap(_nextPage);
      await tester.pumpAndSettle();

      expect(theLoad()['page'], ['1']);
      expect(theLoad()['filter'], ['flag']);
      expect(theLoad()['featureTypes'], ['BOOLEAN']);
    });

    testWidgets('offer 5, 10, 15 or 20 rows a page', (tester) async {
      manyFeatures(23);
      await open(tester);
      server.loads.clear();

      await tester.tap(_rowsPerPage);
      await tester.pumpAndSettle();
      expect(
        tester
            .widget<DropdownButton<int>>(_rowsPerPage)
            .items!
            .map((i) => i.value),
        [5, 10, 15, 20],
      );
      await tester.tap(find.text('10').last);
      await tester.pumpAndSettle();

      expect(server.loads.last['max'], ['10']);
    });
  });

  group('its pages', () {
    Future<void> openPageThree(WidgetTester tester) async {
      server.filters = ['team-orm'];
      manyFeatures(23);
      await open(tester);
      await tester.tap(find.text('3'));
      await tester.pumpAndSettle();
      expect(theLoad(since: 1)['page'], ['2']);
      server.loads.clear();
    }

    Future<void> search(WidgetTester tester, String text) async {
      await tester.enterText(find.byType(TextField), text);
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();
    }

    /// that the pager is on the first page too: that is the one it goes on from, and there is none before it
    Future<void> expectPagerOnFirst(WidgetTester tester) async {
      server.loads.clear();
      await tester.tap(_previousPage, warnIfMissed: false);
      await tester.pumpAndSettle();
      expect(server.loads, isEmpty);
      await tester.tap(find.text('3'));
      await tester.pumpAndSettle();
      expect(theLoad()['page'], ['2']);
    }

    final narrowed = <String, Future<void> Function(WidgetTester)>{
      'searching': (tester) => search(tester, 'flag'),
      'choosing a type': (tester) => pick(tester, filterMenu, 'BOOLEAN'),
      'choosing a feature filter': (tester) => pick(tester, filterMenu, 'team-orm'),
      'showing archived features': (tester) async {
        await pick(tester, filterMenu, l10n.showArchivedFeatures);
      },
      'changing the rows per page': (tester) async {
        await tester.tap(_rowsPerPage);
        await tester.pumpAndSettle();
        // 23 features still have a third page of ten
        await tester.tap(find.text('10').last);
        await tester.pumpAndSettle();
      },
    };
    for (final MapEntry(key: what, value: change) in narrowed.entries) {
      testWidgets('$what goes to the first', (tester) async {
        await openPageThree(tester);

        await change(tester);
        expect(theLoad()['page'], ['0']);

        expect(tester.widget<DropdownButton<int>>(_rowsPerPage).value,
            int.parse(theLoad()['max']!.single));
        await expectPagerOnFirst(tester);
      });
    }

    testWidgets('searching and clearing it on the first page stays there', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);

      server.loads.clear();
      await search(tester, 'flag');
      expect(theLoad()['page'], ['0']);

      server.loads.clear();
      await tester.tap(find.byTooltip(l10n.clearSearch));
      await tester.pumpAndSettle();
      expect(theLoad()['page'], ['0']);
    });

    testWidgets('choosing environments stays on the page', (tester) async {
      await openPageThree(tester);
      await pick(tester, environmentMenu, 'prod');
      expect(theLoad()['page'], ['2']);
    });

    testWidgets('and rows per page keep every filter', (tester) async {
      server.filters = ['team-orm'];
      manyFeatures(43);
      await open(tester);
      await pick(tester, filterMenu, 'BOOLEAN');
      await pick(tester, filterMenu, 'team-orm');
      await pick(tester, filterMenu, l10n.showArchivedFeatures);
      await search(tester, 'flag');

      void expectFilters() {
        expect(theLoad()['filter'], ['flag']);
        expect(theLoad()['featureTypes'], ['BOOLEAN']);
        expect(theLoad()['featureFilter'], ['id-team-orm']);
        expect(theLoad()['includeArchived'], ['true']);
      }

      server.loads.clear();
      await tester.tap(_nextPage);
      await tester.pumpAndSettle();
      expect(theLoad()['page'], ['1']);
      expectFilters();

      server.loads.clear();
      await tester.tap(_rowsPerPage);
      await tester.pumpAndSettle();
      await tester.tap(find.text('10').last);
      await tester.pumpAndSettle();
      expect(theLoad()['max'], ['10']);
      expectFilters();
    });

    testWidgets('open on the one last looked at, loaded once', (tester) async {
      (await SharedPreferences.getInstance()).setInt('features_page_$_app', 2);
      manyFeatures(23);
      await open(tester);
      expect(theLoad()['page'], ['2']);

      server.loads.clear();
      await tester.tap(_nextPage);
      await tester.pumpAndSettle();
      expect(theLoad()['page'], ['3']);
    });

    for (final noodlesPage in [0, 3]) {
      testWidgets('follow another application, last on page $noodlesPage', (
        tester,
      ) async {
        await openPageThree(tester);
        (await SharedPreferences.getInstance()).setInt(
          'features_page_noodles',
          noodlesPage,
        );

        client.streamValley.appIds.add('noodles');
        for (var i = 0; i < 20 && server.loads.isEmpty; i++) {
          await tester.runAsync(pumpEventQueue);
          await tester.pump();
        }
        await tester.pumpAndSettle();

        expect(theLoad()['page'], ['$noodlesPage']);
        server.loads.clear();
        await tester.tap(_nextPage);
        await tester.pumpAndSettle();
        expect(theLoad()['page'], ['${noodlesPage + 1}']);
      });
    }
  });

  testWidgets('a search that fails says so, and a page can be asked for after it',
      (tester) async {
    manyFeatures(23);
    await open(tester);
    await tester.tap(find.text('3'));
    await tester.pumpAndSettle();
    server.loads.clear();

    server.failing = true;
    await tester.enterText(find.byType(TextField), 'flag');
    await tester.pump(const Duration(milliseconds: 600));
    await tester.pumpAndSettle();
    expect(client.errors.single, isA<ApiException>());
    client.errors.clear();

    server.failing = false;
    server.loads.clear();
    await tester.tap(find.text('1'));
    await tester.pumpAndSettle();
    expect(theLoad()['page'], ['0']);
    expect(theLoad()['filter'], ['flag']);
  });

  testWidgets('what fails to load leaves what the table says it shows', (
    tester,
  ) async {
    manyFeatures(23);
    await open(tester);
    Future<void> tap(Finder what) async {
      await tester.tap(what);
      await tester.pumpAndSettle();
    }

    Future<void> type(String text) async {
      await tester.enterText(find.byType(TextField), text);
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();
    }

    server.failing = true;
    await type('flag');
    await tap(find.byTooltip(l10n.sortFeaturesDescending));
    await pick(tester, filterMenu, l10n.showArchivedFeatures);
    expect(client.errors, hasLength(3));
    client.errors.clear();
    expect(find.byType(ActiveFilter), findsNothing);
    expect(find.byTooltip(l10n.sortFeaturesDescending), findsOneWidget);
    expect(find.text(l10n.filtersButton), findsOneWidget);

    // the next one that loads has all that was asked for
    server.failing = false;
    await tap(find.text('2'));
    expect(find.text(l10n.filterChipSearch('flag')), findsOneWidget);
    expect(find.byTooltip(l10n.sortFeaturesAscending), findsOneWidget);
    expect(find.text(l10n.filterChipArchived), findsOneWidget);

    server.failing = true;
    await tap(find.text(l10n.clearAllFilters));
    expect(client.errors, hasLength(1));
    client.errors.clear();
    expect(find.text(l10n.filterChipSearch('flag')), findsOneWidget);
  });

  testWidgets('another page starts from its first row, and a refresh stays put', (
    tester,
  ) async {
    await rememberRowsPerPage(20);
    server.features = [
      for (var i = 0; i < 20; i++) _feature('flag-$i', FeatureValueType.BOOLEAN),
    ];
    server.total = 40;
    await open(tester, size: const Size(1200, 800));
    ScrollController down() => tester
        .widgetList<SingleChildScrollView>(
          find.descendant(
            of: find.byType(PinnedTable),
            matching: find.byType(SingleChildScrollView),
          ),
        )
        .firstWhere((s) => s.scrollDirection == Axis.vertical)
        .controller!;
    down().jumpTo(300);
    await tester.pumpAndSettle();
    await tester.runAsync(
      () => BlocProvider.of<PerApplicationFeaturesBloc>(
        tester.element(find.byType(FeaturesDataTable)),
      ).refresh(),
    );
    await tester.pumpAndSettle();
    expect(down().offset, 300);

    await tester.ensureVisible(_nextPage);
    await tester.tap(_nextPage);
    await tester.pumpAndSettle();
    expect(theLoad(since: server.loads.length - 1)['page'], ['1']);
    expect(down().offset, 0);
  });

  testWidgets('says which value is the default', (tester) async {
    manyFeatures(2);
    await open(tester);
    final label = _inCell('flag-0', 'prod', find.byType(DefaultValueLabel));
    expect(label, findsOneWidget);
    // in front of the value
    expect(
      tester.getTopRight(label).dx,
      lessThan(
        tester
            .getTopLeft(_inCell('flag-0', 'prod', find.byType(FeatureValuePill)))
            .dx,
      ),
    );
    expect(find.text(l10n.featureLocked), findsNothing);
  });

  testWidgets('hovering a strategy shows the whole of what it serves', (
    tester,
  ) async {
    final long = 'every regular gets a second helping ' * 6;
    server.features = [_feature('soup', FeatureValueType.STRING)];
    server.values = {
      'prod': [
        FeatureValue(
          id: 'soup-prod',
          key: 'soup',
          version: 1,
          locked: false,
          retired: false,
          valueString: 'plain',
          rolloutStrategies: [
            RolloutStrategy(id: 's', name: 'regulars', value: long),
          ],
        ),
      ],
    };
    await open(tester);
    await tester.tap(_inCell('soup', 'prod', find.text(l10n.strategyCount(1))));
    await tester.pumpAndSettle();

    final mouse = await tester.createGesture(kind: PointerDeviceKind.mouse);
    addTearDown(mouse.removePointer);
    // over the value, which is cut off
    await mouse.addPointer(
      location: tester.getCenter(
        _inCell('soup', 'prod', find.textContaining('every regular')),
      ),
    );
    await tester.pump(const Duration(seconds: 1));
    await tester.pumpAndSettle();
    expect(
      find.descendant(
        of: find.byType(StrategyTooltipCard),
        matching: find.text(long),
      ),
      findsOneWidget,
    );
  });

  group('the filters menu', () {
    testWidgets('stays open while things are ticked, and counts them', (
      tester,
    ) async {
      manyFeatures(23);
      server.filters = ['team-orm'];
      await open(tester);
      expect(find.text(l10n.filtersButton), findsOneWidget);
      await openMenu(tester, filterMenu);
      for (final label in ['STRING', 'team-orm', l10n.showArchivedFeatures]) {
        expect(ticked(tester, label), isFalse);
        await tester.tap(option(label));
        await tester.pumpAndSettle();
        expect(ticked(tester, label), isTrue);
      }
      expect(find.text(l10n.filtersButtonActive(3)), findsOneWidget);
      expect(find.byType(ActiveFilter), findsNWidgets(3));

      server.loads.clear();
      await tester.tap(option('STRING'));
      await tester.pumpAndSettle();
      expect(theLoad()['featureTypes'] ?? [], isEmpty);
      expect(theLoad()['featureFilter'], ['id-team-orm']);
      expect(find.text(l10n.filtersButtonActive(2)), findsOneWidget);
    });

    testWidgets('closes on a click elsewhere, which does nothing else', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);
      await openMenu(tester, filterMenu);
      await tester.tap(
        find.byTooltip(l10n.sortFeaturesDescending),
        warnIfMissed: false,
      );
      await tester.pumpAndSettle();
      expect(find.byType(FilterOption), findsNothing);
      expect(find.byTooltip(l10n.sortFeaturesDescending), findsOneWidget);

      // and can be used with the keyboard alone, going back to its button
      await tester.sendKeyEvent(LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();
      expect(option('BOOLEAN'), findsOneWidget);
      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await tester.sendKeyEvent(LogicalKeyboardKey.space);
      await tester.pumpAndSettle();
      expect(find.text(l10n.filtersButtonActive(1)), findsOneWidget);
      await closeMenu(tester);
      await tester.sendKeyEvent(LogicalKeyboardKey.enter);
      await tester.pumpAndSettle();
      expect(option('BOOLEAN'), findsOneWidget);
    });

    testWidgets('can search the feature filters when there are many', (
      tester,
    ) async {
      manyFeatures(23);
      server.filters = [for (var i = 1; i <= 7; i++) 'team-$i', 'Laksa'];
      await open(tester);
      await openMenu(tester, filterMenu);
      final find_ = find.widgetWithText(TextField, l10n.findFeatureFilter);
      await tester.enterText(find_, 'lak');
      await tester.pumpAndSettle();
      expect(option('Laksa'), findsOneWidget);
      expect(option('team-1'), findsNothing);
      await tester.tap(option('Laksa'));
      await tester.pumpAndSettle();
      expect(find.text(l10n.filterChipFilter('Laksa')), findsOneWidget);
      await tester.enterText(find_, 'tofu');
      await tester.pumpAndSettle();
      expect(find.text(l10n.noFeatureFilterMatches), findsOneWidget);
      // the ones it doesn't list stay chosen
      expect(find.text(l10n.filterChipFilter('Laksa')), findsOneWidget);
    });

    testWidgets('links to the page of feature filters for those who can use it', (
      tester,
    ) async {
      manyFeatures(2);
      server.filters = ['team-orm'];
      for (final creates in [true, false]) {
        client.streamValley.createsFilters = creates;
        await tester.pumpWidget(const SizedBox());
        server.loads.clear();
        await open(tester);
        await openMenu(tester, filterMenu);
        expect(find.widgetWithText(FilterOption, 'team-orm'), findsOneWidget);
        expect(
          find.text(l10n.manageFeatureFilters),
          creates ? findsOneWidget : findsNothing,
        );
      }
    });
  });

  testWidgets('the environments menu says how many are shown, and shows all', (
    tester,
  ) async {
    manyFeatures(2);
    await open(tester);
    final total = server.environments.length;
    expect(find.text(l10n.environmentsShownButton(total, total)), findsOneWidget);
    await openMenu(tester, environmentMenu);
    expect(
      find.descendant(
        of: option('prod'),
        matching: find.byTooltip(l10n.envPolicyNamed('char-siu')),
      ),
      findsOneWidget,
    );
    await tester.tap(option('prod'));
    await tester.pumpAndSettle();
    expect(
      find.text(l10n.environmentsShownButton(total - 1, total)),
      findsOneWidget,
    );
    await tester.tap(find.text(l10n.showAllEnvironments));
    await tester.pumpAndSettle();
    expect(find.text(l10n.environmentsShownButton(total, total)), findsOneWidget);
    expect(ticked(tester, 'prod'), isTrue);
  });

  testWidgets('leaving while the feature filters load is not an error', (
    tester,
  ) async {
    for (final fails in [false, true]) {
      final held = Completer<void>();
      server.filtersHeld = held.future;
      server.loads.clear();
      manyFeatures(2);
      await open(tester);
      await tester.pumpWidget(const SizedBox());
      fails ? held.completeError(ApiException(500, 'try later')) : held.complete();
      await tester.runAsync(pumpEventQueue);
      await tester.pumpAndSettle();
      expect(client.errors, isEmpty);
    }
  });

  testWidgets('its menus stay inside a narrow window', (tester) async {
    manyFeatures(2);
    server.filters = [for (var i = 1; i <= 30; i++) 'team-$i'];
    const window = Size(380, 500);
    await open(tester, size: window);
    for (final menu in [filterMenu, environmentMenu]) {
      await openMenu(tester, menu);
      final panel = tester.getRect(
        find
            .ancestor(
              of: find.byType(FilterSection).first,
              matching: find.byType(Material),
            )
            .first,
      );
      expect((Offset.zero & window).expandToInclude(panel), Offset.zero & window);
      expect(panel.height, greaterThan(150));
      await closeMenu(tester);
    }
  });

  testWidgets('without feature filters, their list says so', (tester) async {
    manyFeatures(2);
    server.filters = [];
    for (final creates in [true, false]) {
      client.streamValley.createsFilters = creates;
      await tester.pumpWidget(const SizedBox());
      server.loads.clear();
      await open(tester);
      await openMenu(tester, filterMenu);
      expect(find.text(l10n.noFeatureFiltersYet), findsOneWidget);
      expect(find.text(l10n.askForFeatureFilters), creates ? findsNothing : findsOneWidget);
      expect(find.text(l10n.setUpFeatureFilters), creates ? findsOneWidget : findsNothing);
      if (creates) {
        await tester.tap(find.text(l10n.setUpFeatureFilters));
        await tester.pumpAndSettle();
        expect(find.text(l10n.noFeatureFiltersYet), findsNothing);
        expect(client.routes.single.route, '/feature-filters');
      }
    }
  });

  testWidgets('opened again, it is narrowed as it was last shown', (
    tester,
  ) async {
    addTearDown(FeaturesTableView.forget);
    manyFeatures(23);
    FeaturesTableView.shown(
      'another-app',
      const FeaturesTableView(search: 'chago'),
    );
    FeaturesTableView.shown(
      _app,
      const FeaturesTableView(
        search: 'flag',
        types: [FeatureValueType.BOOLEAN],
        includeArchived: true,
        descending: true,
      ),
    );
    await open(tester);
    expect(theLoad()['filter'], ['flag']);
    expect(theLoad()['sortOrder'], ['DESC']);
    expect(find.widgetWithText(TextField, 'flag'), findsOneWidget);
    expect(find.text(l10n.filterChipSearch('flag')), findsOneWidget);
    expect(find.text(l10n.filterChipType('BOOLEAN')), findsOneWidget);
    expect(find.text(l10n.filterChipArchived), findsOneWidget);
  });

  testWidgets('each application keeps its own search', (tester) async {
    addTearDown(FeaturesTableView.forget);
    manyFeatures(23);
    await open(tester);
    Future<void> switchTo(String app, String search) async {
      server.loads.clear();
      client.streamValley.appIds.add(app);
      for (var i = 0; i < 20 && server.loads.isEmpty; i++) {
        await tester.runAsync(pumpEventQueue);
        await tester.pump();
      }
      await tester.pumpAndSettle();
      expect(theLoad()['filter'] ?? [''], [search]);
      expect(
        tester.widget<TextField>(find.byType(TextField).first).controller!.text,
        search,
      );
    }

    FeaturesTableView.shown(_app, const FeaturesTableView(search: 'alpha'));
    await switchTo('noodles', '');
    FeaturesTableView.shown('noodles', const FeaturesTableView(search: 'beta'));
    await switchTo(_app, 'alpha');
    await switchTo('noodles', 'beta');
  });

  test('is restored for the application a change of portfolio ends at', () async {
    addTearDown(FeaturesTableView.forget);
    const left = FeaturesTableView(search: 'left', featureFilterIds: ['theirs']);
    FeaturesTableView.shown('left-app', left);
    FeaturesTableView.shown(_app, const FeaturesTableView(search: 'flag'));
    client.streamValley.appIds.add('left-app');
    final bloc = PerApplicationFeaturesBloc(client);
    addTearDown(bloc.dispose);
    client.streamValley.appIds.add(_app);
    while (bloc.applicationId != _app) {
      await pumpEventQueue();
    }
    expect(bloc.view, const FeaturesTableView(search: 'flag'));
  });

  test('is not restored over what the address asks for', () async {
    addTearDown(FeaturesTableView.forget);
    const asked = FeaturesTableView(search: 'asked');
    FeaturesTableView.shown(_app, const FeaturesTableView(search: 'flag'));
    final bloc = PerApplicationFeaturesBloc(client, view: asked);
    addTearDown(bloc.dispose);
    while (bloc.applicationId != _app) {
      await pumpEventQueue();
    }
    expect(bloc.view, asked);
  });

  group('what an address asks for', () {
    setUp(() => addTearDown(FeaturesTableView.forget));
    const asked = FeaturesTableView(search: 'asked', featureFilterIds: ['theirs']);
    const last = FeaturesTableView(search: 'last');

    Future<PerApplicationFeaturesBloc> opened(String? of) async {
      final bloc = PerApplicationFeaturesBloc(
        client,
        view: asked,
        viewApplicationId: of,
      );
      addTearDown(bloc.dispose);
      await bloc.appFeatureValuesStream.firstWhere((t) => t != null);
      return bloc;
    }

    Future<void> goTo(PerApplicationFeaturesBloc bloc, String app) async {
      final loads = server.loads.length;
      client.streamValley.appIds.add(app);
      while (server.loads.length == loads) {
        await pumpEventQueue();
      }
      await pumpEventQueue();
    }

    test('of another application is not used for this one', () async {
      FeaturesTableView.shown(_app, last);
      expect((await opened('noodles')).view, last);
      expect(theLoad()['filter'], ['last']);
    });

    test('of this one is', () async {
      FeaturesTableView.shown(_app, last);
      expect((await opened(_app)).view, asked);
    });

    test('starts at its first page, unless it is what that page was of', () async {
      manyFeatures(100);
      final bloc = await opened(_app);
      await bloc.getApplicationFeatureValuesData(
        _app, asked.search, [], bloc.currentRowsPerPage, 2,
        featureFilterIds: asked.featureFilterIds);
      await pumpEventQueue();
      server.loads.clear();
      await opened(_app);
      expect(theLoad()['page'], ['2']);

      FeaturesTableView.shown(_app, last);
      server.loads.clear();
      final again = PerApplicationFeaturesBloc(client);
      addTearDown(again.dispose);
      await again.appFeatureValuesStream.firstWhere((t) => t != null);
      expect(theLoad()['filter'], ['last']);
      expect(theLoad()['page'], ['0']);
    });

    test('and failed is forgotten in the next application', () async {
      FeaturesTableView.shown('noodles', last);
      final bloc = await opened(_app);
      server.failing = true;
      bloc.showView(const FeaturesTableView());
      await pumpEventQueue();
      expect((client.errors.single as ApiException).code, 500);
      client.errors.clear();
      server.failing = false;
      await goTo(bloc, 'noodles');
      expect(bloc.view, last);
    });
  });

  group('typing a search', () {
    testWidgets('and following a link to the features searches as it says', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);
      server.loads.clear();

      await tester.enterText(find.byType(TextField), 'flag');
      await tester.pump(const Duration(milliseconds: 100));
      BlocProvider.of<PerApplicationFeaturesBloc>(
        tester.element(find.byType(FeaturesDataTable)),
      ).showView(const FeaturesTableView(search: 'tofu'));
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();

      expect(theLoad()['filter'], ['tofu']);
      expect(find.widgetWithText(TextField, 'tofu'), findsOneWidget);
    });

    testWidgets('loads once, though the table changes meanwhile', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);
      server.loads.clear();

      await tester.enterText(find.byType(TextField), 'fl');
      await tester.pump(const Duration(milliseconds: 100));
      await tester.tap(_nextPage);
      await tester.pump(const Duration(milliseconds: 100));
      await tester.enterText(find.byType(TextField), 'flag');
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();

      expect(
        server.loads.map((l) => (l['page'], l['filter'])).toString(),
        '(([1], []), ([0], [flag]))',
      );
    });

    testWidgets('and leaving the page straight away searches nothing', (
      tester,
    ) async {
      manyFeatures(23);
      await open(tester);
      server.loads.clear();

      await tester.enterText(find.byType(TextField), 'flag');
      await tester.pumpWidget(const SizedBox());
      await tester.pump(const Duration(milliseconds: 600));

      expect(server.loads, isEmpty);
    });

    testWidgets('and clearing it loads once', (tester) async {
      manyFeatures(23);
      await open(tester);
      await tester.enterText(find.byType(TextField), 'flag');
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();
      server.loads.clear();

      await tester.enterText(find.byType(TextField), 'flags');
      await tester.pump(const Duration(milliseconds: 100));
      await tester.tap(find.byTooltip(l10n.clearSearch));
      await tester.pump(const Duration(milliseconds: 600));
      await tester.pumpAndSettle();

      expect(theLoad()['filter'] ?? [''], ['']);
    });
  });

  group('a value a scheduled rollout changes', () {
    final at = DateTime.utc(2027, 1, 5, 3);

    ScheduledRollout rollout(
      String env, {
      ScheduledRolloutStatus status = ScheduledRolloutStatus.RUNNING,
      List<ScheduledRolloutProblem> problems = const [],
    }) => ScheduledRollout(
      id: 'r-$env-$status',
      version: 1,
      environmentId: _envId(env),
      applicationId: _app,
      name: 'Always Wonder',
      timeZone: 'Asia/Bangkok',
      status: status,
      points: [at],
      nextPointAt: at,
      problems: problems,
      canEdit: true,
      whenCreated: at,
      whenUpdated: at,
      featureValues: [
        ScheduledRolloutFeatureValue(
          featureValueId: 'fv-tofu-$env',
          featureId: 'id-tofu',
          featureKey: 'tofu',
          outstanding: false,
          unlock: false,
          relockAtEnd: false,
          targets: [
            ScheduledRolloutTarget(
              id: 't',
              type: ScheduledRolloutTargetType.FV_DEFAULT,
              state: ScheduledRolloutTargetState.OK,
              steps: [
                ScheduledRolloutStep(
                  at: at,
                  value: ScheduledRolloutValueChange(set_: 'fried'),
                ),
              ],
            ),
          ],
        ),
      ],
    );

    final badge = find.byType(FeatureRolloutBadge);

    setUp(() {
      client.identityProviders.capabilities = {'scheduled-rollouts': 'true'};
      server.features = [
        _feature('tofu', FeatureValueType.STRING),
        _feature('juad', FeatureValueType.STRING),
      ];
    });

    testWidgets('says when, in its own cell only', (tester) async {
      server.rollouts = {
        'prod': [
          rollout('prod', status: ScheduledRolloutStatus.COMPLETED),
          rollout('prod'),
        ],
        'dev': [rollout('dev', status: ScheduledRolloutStatus.DRAFT)],
      };
      await open(tester);
      await tester.runAsync(pumpEventQueue);
      await tester.pumpAndSettle();

      expect(badge, findsOneWidget);
      expect(
        _inCell(
          'tofu',
          'prod',
          find.text(l10n.featureRolloutBadgeNext(pointText(at))),
        ),
        findsOneWidget,
      );
      expect(find.byTooltip(RegExp('Always Wonder.*\n.*fried')), findsOneWidget);
    });

    testWidgets('is not asked for where they have no access', (tester) async {
      server.noAccess = {'prod'};
      await open(tester);
      expect(server.rolloutsAsked, ['dev']);
    });

    testWidgets('is not asked for when the server has none', (tester) async {
      client.identityProviders.capabilities = {};
      await open(tester);
      expect(server.rolloutsAsked, isEmpty);
    });

    testWidgets('shows even when those of another environment do not load', (
      tester,
    ) async {
      server.rollouts = {
        'prod': [rollout('prod')],
      };
      server.rolloutsFail = {'dev'};
      await open(tester);
      await tester.runAsync(pumpEventQueue);
      await tester.pumpAndSettle();
      expect(badge, findsOneWidget);
    });

    testWidgets('keeps up when the table is loaded again, and ignores what is '
        'answered late', (tester) async {
      server.rollouts = {
        'prod': [rollout('prod')],
      };
      final slow = Completer<void>();
      server.rolloutsHeld = slow.future;
      await open(tester);
      expect(badge, findsNothing, reason: 'the table does not wait for it');

      server.rolloutsHeld = null;
      server.rollouts = {};
      final bloc = tester
          .widget<FeaturesDataTable>(find.byType(FeaturesDataTable))
          .bloc;
      await tester.runAsync(bloc.refresh);
      Future<void> settle() async {
        for (var i = 0; i < 5; i++) {
          await tester.runAsync(pumpEventQueue);
          await tester.pumpAndSettle();
        }
      }

      // the newer load is done before the older one is answered
      await settle();
      slow.complete();
      await settle();
      expect(server.rolloutsAsked, hasLength(4));
      expect(badge, findsNothing);
    });
  });
}
