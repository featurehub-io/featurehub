import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/identity_providers.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/config/route_handlers.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/copy_strategies_route.dart';
import 'package:open_admin_app/routes/not_found_route.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_strategies_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

import 'copy_strategies_data.dart';

class _Valley implements StreamValley {
  final environments = BehaviorSubject<List<Environment>>.seeded([
    for (final name in ['isaan', 'kohn kaen', 'production'])
      Environment(
        id: 'e-$name',
        name: name,
        applicationId: 'app',
        version: 1,
        policy: name != 'production'
            ? null
            : EnvironmentPolicy(
                id: 'p',
                name: 'keep silent',
                colour: EnvironmentPolicyColour.RED,
                lockDefault: true,
                retireDefault: false,
                aiChanges: false,
                deleteWarning: true,
                legacyProduction: true,
                originalProduction: true,
                version: 1,
              ),
      ),
  ]);

  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      environments;
  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream =>
      Stream.value([]);
  @override
  Stream<String?> get currentAppIdStream => Stream.value('app');
  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Providers implements ServerCapabilities {
  final _Client client;
  _Providers(this.client);

  @override
  bool get copyStrategiesSupported => client.canCopy;
  @override
  bool get scheduledRolloutsSupported => true;
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final valley = _Valley();
  bool canCopy = true;
  @override
  StreamValley get streamValley => valley;
  @override
  ServerCapabilities get identityProviders => _Providers(this);
  @override
  String? get currentPid => 'pid';
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Server
    implements
        CopyStrategiesServiceApi,
        FeatureServiceApi,
        FeatureGroupServiceApi,
        ApplicationRolloutStrategyServiceApi,
        PortfolioRolloutStrategyServiceApi,
        FeatureFilterServiceApi {
  @override
  Never get apiDelegate => throw UnimplementedError();

  List<FeatureValue> production = plain();
  List<FeatureGroup> groups = [];
  Object? loadFails;
  int loads = 0;

  /// how many more features there are, each with a strategy in isaan
  int more = 0;
  final copies = <(String, CopyStrategies)>[];

  /// how many shared strategies it gives at a time, with others before those the features have
  int? sharedAtATime;

  List<T> _pageOf<T>(List<T> all, int? page) {
    final size = sharedAtATime;
    return size == null
        ? all
        : all.skip((page ?? 0) * size).take(size).toList();
  }

  /// what each environment answers, if it isn't that it has been copied to
  final refuses = <String, Object>{};
  Completer<void>? slow;

  @override
  Future<CopiedStrategies> copyStrategies(
    String eid,
    CopyStrategies copyStrategies, {
    dynamic options,
  }) async {
    await slow?.future;
    copies.add((eid, copyStrategies));
    if (refuses[eid] case final refusal?) throw refusal;
    return CopiedStrategies(
      features: [
        for (final f in copyStrategies.features)
          CopiedStrategiesFeature(featureId: f.featureId, version: 9),
      ],
      groups: [],
    );
  }

  @override
  Future<ApplicationFeatureValues>
  findAllFeatureAndFeatureValuesForEnvironmentsByApplication(
    String id, {
    dynamic options,
    String? filter,
    int? max,
    int? page,
    List<FeatureValueType>? featureTypes,
    SortOrder? sortOrder,
    List<String>? featureFilter,
    List<String>? environmentIds,
    bool? includeArchived,
  }) async {
    loads++;
    if (loadFails case final e?) throw e;
    if (id == 'omu') {
      return ApplicationFeatureValues(
        applicationId: id,
        features: features,
        environments: [
          for (final name in ['omu', 'chago'])
            EnvironmentFeatureValues(
              environmentId: 'e-$name',
              environmentName: name,
              roles: everything.toList(),
              features: plain(),
            ),
        ],
        maxFeatures: features.length,
      );
    }
    EnvironmentFeatureValues values(String name, List<FeatureValue> values) =>
        EnvironmentFeatureValues(
          environmentId: 'e-$name',
          environmentName: name,
          roles: everything.toList(),
          features: values,
        );
    final others = [
      for (var i = 0; i < more; i++)
        feature('juad_$i', FeatureValueType.STRING),
    ];
    List<FeatureValue> withOthers(
      List<FeatureValue> of, [
      bool strategies = false,
    ]) => [
      ...of,
      for (final f in others)
        fv(
          f.key,
          'soft',
          strategies: [
            if (strategies) own('s', 'fiona', 'firm', percentage: 100000),
          ],
        ),
    ];
    return ApplicationFeatureValues(
      applicationId: 'app',
      features: [...features, ...others],
      environments: [
        values('isaan', withOthers(isaanValues, true)),
        values('kohn kaen', withOthers(plain())),
        values('production', withOthers(production)),
      ],
      maxFeatures: features.length,
    );
  }

  @override
  Future<FeatureGroupList> listFeatureGroups(
    String appId, {
    dynamic options,
    String? filter,
    int? max,
    int? page,
    SortOrder? sortOrder,
    String? environmentId,
  }) async => FeatureGroupList(
    count: groups.length,
    featureGroups: [
      for (final g in groups)
        FeatureGroupListGroup(
          id: g.id,
          name: g.name,
          description: '',
          order: 1,
          environmentId: g.environmentId,
          environmentName: g.environmentName,
          version: g.version,
          hasStrategy: g.strategies?.isNotEmpty == true,
          features: [
            for (final f in g.features) FeatureGroupListFeature(key: f.key),
          ],
        ),
    ],
  );

  @override
  Future<FeatureGroup> getFeatureGroup(
    String appId,
    String fgId, {
    dynamic options,
  }) async => groups.firstWhere((g) => g.id == fgId);

  @override
  Future<ApplicationRolloutStrategyList> listApplicationStrategies(
    String appId, {
    dynamic options,
    bool? includeArchived,
    String? filter,
    int? page,
    int? max,
    SortOrder? sortOrder,
    bool? includeWhoChanged,
    bool? includeUsage,
  }) async => ApplicationRolloutStrategyList(
    max: sharedAtATime == null ? 1 : 2,
    page: page ?? 0,
    items: [
      for (final s in _pageOf([
        if (sharedAtATime != null)
          ApplicationRolloutStrategy(id: 'a-abu', name: 'abu'),
        ...applicationStrategies.values,
      ], page))
        ListApplicationRolloutStrategyItem.fromJson({
          'strategy': s.toJson(),
          'whenUpdated': '2027-01-01T00:00:00Z',
          'whenCreated': '2027-01-01T00:00:00Z',
          'updatedBy': {'name': 'orm', 'email': 'orm@omu.co'},
        }),
    ],
  );

  @override
  Future<PortfolioRolloutStrategyList> listPortfolioStrategies(
    String portfolioId, {
    dynamic options,
    bool? includeArchived,
    String? filter,
    int? page,
    int? max,
    SortOrder? sortOrder,
    bool? includeWhoChanged,
    bool? includeUsage,
  }) async => PortfolioRolloutStrategyList(
    max: sharedAtATime == null ? 1 : 2,
    page: page ?? 0,
    items: [
      for (final s in _pageOf([
        if (sharedAtATime != null)
          PortfolioRolloutStrategy(id: 'p-abu', name: 'abu'),
        ...portfolioStrategies.values,
      ], page))
        ListPortfolioRolloutStrategyItem.fromJson({
          'strategy': s.toJson(),
          'whenUpdated': '2027-01-01T00:00:00Z',
          'whenCreated': '2027-01-01T00:00:00Z',
          'updatedBy': {'name': 'orm', 'email': 'orm@omu.co'},
        }),
    ],
  );

  @override
  Future<SearchFeatureFilterResult> findFeatureFilters(
    String id, {
    dynamic options,
    String? filter,
    int? max,
    int? page,
    SortOrder? sortOrder,
    bool? includeDetails,
  }) async => throw ApiException(500, 'filters are broken');

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Finder _id(String id) =>
    find.byWidgetPredicate((w) => w is FHTestId && w.id == id);

ApiException _refusal(CopyStrategiesRefusalCode code, {String? featureId}) =>
    ApiException(
      409,
      jsonEncode(
        CopyStrategiesRefusal(
          reasons: [
            CopyStrategiesRefusalReason(
              code: code,
              message: 'refused',
              featureId: featureId,
            ),
          ],
        ).toJson(),
      ),
    );

void main() {
  late _Server server;
  late _Client client;

  setUp(() {
    server = _Server();
    client = _Client();
  });

  Future<void> open(
    WidgetTester tester, {
    double width = 1300,
    double height = 2400,
    bool dark = false,
  }) async {
    tester.view.physicalSize = Size(width, height);
    tester.view.devicePixelRatio = 1.0;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      MaterialApp(
        theme: dark ? darkTheme : myTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: SingleChildScrollView(
            child: BlocProvider<CopyStrategiesBloc>(
              creator: (_, _) => CopyStrategiesBloc(
                client,
                nameOfCopy: (name, environment) => '$name (from $environment)',
                api: server,
                features: server,
                groups: server,
                applicationStrategies: server,
                portfolioStrategies: server,
                filters: server,
              ),
              child: const CopyStrategiesRoute(),
            ),
          ),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> tap(WidgetTester tester, Finder finder) async {
    await tester.ensureVisible(finder);
    await tester.pumpAndSettle();
    await tester.tap(finder);
    await tester.pumpAndSettle();
  }

  /// the button inside a test id: the middle of a tile's own box can be beside it
  Future<void> tapId(WidgetTester tester, String id) =>
      tap(tester, _id(id).first);

  /// scrolls what the search found, as only those in sight are built
  Future<void> toFound(WidgetTester tester, Finder finder) async {
    final list = find.descendant(
      of: find.byKey(const ValueKey('copy-found')),
      matching: find.byType(Scrollable),
    );
    tester.state<ScrollableState>(list.first).position.jumpTo(0);
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(finder, 60, scrollable: list.first);
    await tester.pumpAndSettle();
  }

  Future<void> choose(
    WidgetTester tester, {
    List<String> targets = const ['production'],
    List<String> features = const ['kwong_pastry'],
  }) async {
    for (final t in targets) {
      await tapId(tester, 'copy-to-$t');
    }
    await tapId(tester, 'copy-search');
    for (final f in features) {
      await toFound(tester, _id('copy-feature-$f'));
      await tapId(tester, 'copy-feature-$f');
    }
    await tapId(tester, 'copy-search-close');
  }

  bool enabled(WidgetTester tester, String id) =>
      tester
          .widget<ButtonStyleButton>(
            find.descendant(
              of: _id(id),
              matching: find.bySubtype<ButtonStyleButton>(),
            ),
          )
          .onPressed !=
      null;

  testWidgets('strategies are chosen, given values, reviewed and copied', (
    tester,
  ) async {
    await open(tester);
    expect(
      find.text('Choose at least one environment to copy to.'),
      findsOneWidget,
    );
    expect(enabled(tester, 'copy-next'), false);
    await choose(tester, targets: ['kohn kaen', 'production']);
    expect(find.text('Choose features (1 chosen)'), findsOneWidget);

    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-on-kwong_pastry-ling-production');
    expect(find.text('Everyone who matches gets ON.'), findsOneWidget);

    await tapId(tester, 'copy-next');
    expect(find.text('People will see a change'), findsOneWidget);
    expect(find.text('Nobody will see a change'), findsOneWidget);
    expect(server.copies, isEmpty);

    await tapId(tester, 'copy-next');
    expect(server.copies.map((c) => c.$1), ['e-kohn kaen', 'e-production']);
    final sent = server.copies.last.$2.features.single.strategies;
    expect(sent.map((s) => (s.strategyId, s.value, s.percentage)), [
      ('ling', true, null),
      ('half', false, 0),
      ('p-orm', false, 0),
    ]);
    expect(find.text('Copied, and people now see a change'), findsOneWidget);
    expect(find.text('Copied, and nobody sees a change'), findsOneWidget);
    expect(find.text('Create scheduled rollout'), findsNWidgets(2));

    // another starts with the same environments, and nothing chosen
    await tapId(tester, 'copy-another');
    expect(server.loads, 2);
    expect(find.text('Nothing chosen yet'), findsOneWidget);
    expect(find.text('Choose at least one feature.'), findsOneWidget);
  });

  testWidgets(
    'one environment failing does not stop the others, and can be tried again',
    (tester) async {
      server.refuses['e-kohn kaen'] = _refusal(
        CopyStrategiesRefusalCode.CHANGED,
        featureId: 'f-kwong_pastry',
      );
      await open(tester);
      await choose(tester, targets: ['kohn kaen', 'production']);
      await tapId(tester, 'copy-next');
      await tapId(tester, 'copy-next');
      await tapId(tester, 'copy-next');
      expect(find.text('Nothing was copied'), findsOneWidget);
      expect(
        find.text('kwong pastry was changed by someone else.'),
        findsOneWidget,
      );
      expect(find.text('Copied, and nobody sees a change'), findsOneWidget);

      server.refuses.clear();
      server.copies.clear();
      await tapId(tester, 'copy-try-again');
      expect(server.loads, 2);
      expect(_id('copy-review-kohn kaen'), findsOneWidget);
      expect(_id('copy-review-production'), findsNothing);
      await tapId(tester, 'copy-next');
      expect(server.copies.map((c) => c.$1), ['e-kohn kaen']);
    },
  );

  testWidgets('each step starts at the top of the page', (tester) async {
    await open(tester, height: 500);
    await choose(tester, features: ['kwong_pastry', 'tofu', 'juad']);
    await tapId(tester, 'copy-next');
    final page = Scrollable.of(
      tester.element(find.byType(CopyStrategiesRoute)),
    );
    expect(page.position.pixels, 0);
    expect(page.position.maxScrollExtent, greaterThan(0));
    await tapId(tester, 'copy-next');
    expect(page.position.pixels, 0);
  });

  testWidgets('a failure the server does not explain is still said', (
    tester,
  ) async {
    server.refuses['e-production'] = ApiException(502, 'bad gateway');
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    expect(find.textContaining('Review it again to see'), findsOneWidget);
  });

  testWidgets('it can be copied only once, and not changed meanwhile', (
    tester,
  ) async {
    server.slow = Completer();
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    expect(find.text('Copying...'), findsOneWidget);
    expect(enabled(tester, 'copy-next'), false);
    expect(enabled(tester, 'copy-back'), false);
    server.slow!.complete();
    await tester.pumpAndSettle();
    expect(server.copies, hasLength(1));
  });

  testWidgets('a locked feature is unlocked for the copy', (tester) async {
    server.production = plain(locked: true);
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-next');
    expect(find.text('Locked in production'), findsOneWidget);
    expect(
      find.text("Locked in production, so it's left out."),
      findsNWidgets(3),
    );
    await tapId(tester, 'copy-unlock-kwong pastry-production');
    expect(
      find.text('Unlocked in production for this copy, then locked again'),
      findsOneWidget,
    );
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    expect(server.copies.single.$2.features.single.unlock, true);
    expect(
      find.text('Features you unlocked for the copy are locked again.'),
      findsOneWidget,
    );
  });

  testWidgets('a name that is there has to be answered before copying', (
    tester,
  ) async {
    server.production = [
      fv(
        'kwong_pastry',
        false,
        strategies: [
          own('x', 'ling', false, rules: [country('china')]),
        ],
      ),
    ];
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-next');
    expect(
      find.text(
        'production has another strategy called ling, with different rules.',
      ),
      findsOneWidget,
    );
    await tapId(tester, 'copy-next');
    expect(enabled(tester, 'copy-next'), false);
    await tapId(tester, 'copy-step-setValues');
    await tapId(tester, 'copy-add-kwong_pastry-ling-production');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    expect(
      server.copies.single.$2.features.single.strategies.first.name,
      'ling (from isaan)',
    );
  });

  testWidgets('a group is asked about once all of its features are chosen', (
    tester,
  ) async {
    server.groups = [
      featureGroup('g', 'isaan', 'always wonder', {
        'kwong_pastry': true,
        'uni': true,
      }),
    ];
    await open(tester);
    await choose(tester);
    expect(find.textContaining('unless you add uni'), findsOneWidget);
    expect(enabled(tester, 'copy-next'), true);
    await tapId(tester, 'copy-group-complete-always wonder');
    expect(
      find.text('Decide whether to create the always wonder group.'),
      findsOneWidget,
    );
    expect(enabled(tester, 'copy-next'), false);
    await tapId(tester, 'copy-group-create-always wonder');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    expect(server.copies.single.$2.groups.single.featureGroupId, 'g');
  });

  testWidgets(
    'a change is warned of when a strategy checked later gives something else',
    (tester) async {
      server.production = [
        fv('kwong_pastry', false, groups: {'keep silent': 'true'}),
      ];
      await open(tester);
      await choose(tester);
      await tapId(tester, 'copy-next');
      expect(
        find.text(
          'Checked before keep silent, so anyone who matches both gets OFF instead.',
        ),
        findsWidgets,
      );
      expect(
        find.text('Same as everyone else gets, so nothing changes.'),
        findsNothing,
      );
      await tapId(tester, 'copy-next');
      expect(find.text('People will see a change'), findsOneWidget);
    },
  );

  testWidgets('every page of the shared strategies is loaded', (tester) async {
    server.sharedAtATime = 1;
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    final sent = server.copies.single.$2.features.single.strategies;
    // it isn't left with the 40% the shared strategy has
    expect(sent.firstWhere((s) => s.strategyId == 'p-orm').percentage, 0);
  });

  testWidgets('an answer that never came is not said to be nothing copied', (
    tester,
  ) async {
    server.refuses['e-kohn kaen'] = Exception('the connection was lost');
    server.refuses['e-production'] = ApiException(403, 'no');
    await open(tester);
    await choose(tester, targets: ['kohn kaen', 'production']);
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    expect(find.text('This may have been copied'), findsOneWidget);
    // the server did answer about this one
    expect(find.text('Nothing was copied'), findsOneWidget);
  });

  testWidgets('one that may have been copied is not added again unasked', (
    tester,
  ) async {
    final there = own('x', 'ling', false, rules: [country('china')]);
    server.production = [
      fv('kwong_pastry', false, strategies: [there]),
    ];
    server.refuses['e-production'] = ApiException(504, 'too slow');
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-add-kwong_pastry-ling-production');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');

    // it was, although nobody heard
    server.production = [
      fv(
        'kwong_pastry',
        false,
        version: 8,
        strategies: [
          there,
          own('y', 'ling (from isaan)', false, rules: [country('thailand')]),
        ],
      ),
    ];
    server.refuses.clear();
    await tapId(tester, 'copy-try-again');
    expect(enabled(tester, 'copy-next'), false);
    expect(find.textContaining('called ling'), findsNothing);
    await tapId(tester, 'copy-back');
    expect(find.textContaining('called ling'), findsOneWidget);
  });

  testWidgets('another application chosen while copying loses no results', (
    tester,
  ) async {
    server.slow = Completer();
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    final dynamic applications = tester.widget(
      find.descendant(
        of: _id('application-selector'),
        matching: find.byWidgetPredicate((w) => w is FHDropdownButton),
      ),
    );
    expect(applications.onChanged, null);
    client.valley.environments.add([
      Environment(id: 'e-omu', name: 'omu', applicationId: 'omu', version: 1),
    ]);
    await tester.pumpAndSettle();
    expect(server.loads, 1);
    server.slow!.complete();
    await tester.pumpAndSettle();
    expect(find.text('Copied, and nobody sees a change'), findsOneWidget);
    // it would be of the other application's features
    expect(find.text('Create scheduled rollout'), findsNothing);
    await tapId(tester, 'copy-another');
    expect(server.loads, 2);
    final dynamic from = tester.widget(
      find.descendant(
        of: _id('copy-from'),
        matching: find.byWidgetPredicate((w) => w is FHDropdownButton),
      ),
    );
    expect(from.value, 'e-omu');
  });

  testWidgets('a group that is there without a strategy has its name too', (
    tester,
  ) async {
    server.groups = [
      featureGroup('g', 'isaan', 'always wonder', {'kwong_pastry': true}),
      featureGroup('o', 'production', 'always wonder', {'tofu': 'soft'})
        ..strategies = [],
      // from the last time
      featureGroup('c', 'production', 'always wonder (from isaan)', {
        'tofu': 'soft',
      }),
    ];
    await open(tester);
    await choose(tester);
    await tapId(tester, 'copy-group-create-always wonder');
    await tapId(tester, 'copy-next');
    expect(
      find.text('production has another feature group called always wonder.'),
      findsOneWidget,
    );
    await tapId(tester, 'copy-add-always wonder-production');
    await tapId(tester, 'copy-next');
    await tapId(tester, 'copy-next');
    expect(
      server.copies.single.$2.groups.single.name,
      'always wonder (from isaan) 2',
    );
  });

  test('the page is not found on a server that cannot copy', () {
    Widget page() => RouteCreator().copyStrategies(client);
    expect(page(), isNot(isA<SizedBox>()));
    client.canCopy = false;
    expect((page() as SizedBox).child, isA<NotFoundRoute>());
  });

  testWidgets('what is typed is said to be wrong, and stops the copy', (
    tester,
  ) async {
    await open(tester);
    await choose(tester, features: ['tofu']);
    await tapId(tester, 'copy-next');
    final percentage = find.descendant(
      of: _id('copy-percentage-tofu-silken-production'),
      matching: find.byType(TextField),
    );
    await tester.enterText(percentage, '1000');
    await tester.pumpAndSettle();
    expect(find.text('Set values (1 to sort out)'), findsOneWidget);
    await tapId(tester, 'copy-next');
    expect(enabled(tester, 'copy-next'), false);
    expect(find.text('1 value needs fixing in Set values.'), findsOneWidget);
    await tapId(tester, 'copy-back');
    // it is still there to put right
    expect(find.text('1000'), findsOneWidget);
  });

  testWidgets('what the search finds drops down, to be added and removed', (
    tester,
  ) async {
    await open(tester);
    await tapId(tester, 'copy-to-production');
    // nothing is listed until it is looked for
    expect(find.text('tofu'), findsNothing);
    expect(find.textContaining('Search above'), findsOneWidget);

    await tapId(tester, 'copy-search');
    expect(find.text('4 features'), findsOneWidget);
    await toFound(tester, find.textContaining('1 more has'));
    expect(
      find.textContaining('1 more has no strategies in isaan'),
      findsOneWidget,
    );
    expect(_id('copy-feature-uni'), findsNothing);

    final search = find.descendant(
      of: _id('copy-search'),
      matching: find.byType(TextField),
    );
    await tester.enterText(search, 'chago');
    await tester.pumpAndSettle();
    expect(_id('copy-feature-kwong_pastry'), findsNothing);
    await tapId(tester, 'copy-feature-tofu');
    // it stays open, to add more
    expect(find.text('Added'), findsOneWidget);
    expect(_id('copy-remove-tofu'), findsOneWidget);
    await tapId(tester, 'copy-feature-tofu');
    expect(_id('copy-remove-tofu'), findsNothing);

    await tester.enterText(search, '');
    await tester.pumpAndSettle();
    await tapId(tester, 'copy-add-all');
    expect(find.text('4 features to copy'), findsOneWidget);
    await tester.sendKeyEvent(LogicalKeyboardKey.escape);
    await tester.pumpAndSettle();
    expect(_id('copy-feature-tofu'), findsNothing);

    await tapId(tester, 'copy-remove-tofu');
    expect(find.text('3 features to copy'), findsOneWidget);
    await tapId(tester, 'copy-clear');
    expect(find.text('Nothing chosen yet'), findsOneWidget);
  });

  testWidgets('what is found says in short what each strategy does', (
    tester,
  ) async {
    server.groups = [
      featureGroup('g', 'isaan', 'always wonder', {
        'kwong_pastry': true,
        'uni': true,
      }),
    ];
    await open(tester);
    await tapId(tester, 'copy-search');
    expect(find.text('Country equals thailand'), findsOneWidget);
    expect(find.text('ON · Country equals thailand'), findsWidgets);
    expect(find.text('ON at 50%'), findsOneWidget);
    // everything here is a strategy, so its kind doesn't say so
    for (final kind in ['Inline', 'Portfolio', 'Group']) {
      expect(find.text(kind), findsWidgets);
    }
    expect(find.textContaining('Feature Strategy'), findsNothing);
    await toFound(tester, find.text('silken at 20%'));
    // its own percentage here, not that of the application strategy
    expect(find.text('firm at 10%'), findsOneWidget);
  });

  for (final (width, height) in [(420.0, 860.0), (1400.0, 620.0)]) {
    testWidgets('what is found fits in a window of $width by $height', (
      tester,
    ) async {
      await open(tester, width: width, height: height);
      await tapId(tester, 'copy-search');
      final found = tester.getRect(
        find
            .ancestor(
              of: find.byKey(const ValueKey('copy-found')),
              matching: find.byType(Material),
            )
            .first,
      );
      expect(found.top, greaterThanOrEqualTo(0));
      expect(found.bottom, lessThanOrEqualTo(height));
      expect(found.height, greaterThan(200));

      // and still does when the window is made another size
      tester.view.physicalSize = const Size(420, 760);
      await tester.pumpAndSettle();
      expect(
        tester.getRect(find.byKey(const ValueKey('copy-found'))).bottom,
        lessThanOrEqualTo(760),
      );
    });
  }

  testWidgets('a tap elsewhere closes what the search found', (tester) async {
    await open(tester);
    await tapId(tester, 'copy-search');
    expect(_id('copy-feature-tofu'), findsOneWidget);
    await tester.tapAt(const Offset(5, 2300));
    await tester.pumpAndSettle();
    expect(_id('copy-feature-tofu'), findsNothing);
  });

  testWidgets(
    'hundreds of features are searched, and only those in sight built',
    (tester) async {
      server.more = 600;
      await open(tester, height: 900);
      await tapId(tester, 'copy-search');
      expect(find.text('604 features'), findsOneWidget);
      expect(find.text('Add').evaluate().length, lessThan(30));
      await tapId(tester, 'copy-add-all');
      await tapId(tester, 'copy-search-close');
      expect(find.text('604 features to copy'), findsOneWidget);
      expect(find.text('Show 554 more'), findsOneWidget);
    },
  );

  testWidgets('the same environments being sent again loses nothing', (
    tester,
  ) async {
    await open(tester);
    await choose(tester);
    final environments = client.valley.environments;
    environments.add([...environments.value]);
    await tester.pumpAndSettle();
    expect(server.loads, 1);
    expect(enabled(tester, 'copy-next'), true);
    environments.add(environments.value.sublist(1));
    await tester.pumpAndSettle();
    expect(server.loads, 2);
  });

  testWidgets('a load that fails can be tried again', (tester) async {
    server.loadFails = ApiException(500, 'no');
    await open(tester);
    expect(_id('copy-next'), findsNothing);
    server.loadFails = null;
    await tap(tester, find.text('Retry'));
    expect(_id('copy-next'), findsOneWidget);
  });

  for (final width in [380.0, 800.0, 1300.0]) {
    testWidgets('every step fits when it is $width wide', (tester) async {
      server.production = [
        fv(
          'kwong_pastry',
          false,
          locked: true,
          strategies: [
            own('x', 'ling', false, rules: [country('china')]),
          ],
        ),
        fv('tofu', 'soft'),
        fv('juad', '{"a":1}'),
        fv('uni', false),
      ];
      server.groups = [
        featureGroup('g', 'isaan', 'always wonder', {
          'kwong_pastry': true,
          'uni': true,
        }),
      ];
      await open(tester, width: width, dark: width == 800);
      await choose(
        tester,
        targets: ['kohn kaen', 'production'],
        features: ['kwong_pastry', 'tofu', 'juad', 'uni'],
      );
      await tap(
        tester,
        find.byTooltip('Show details of ling on kwong pastry').first,
      );
      expect(find.text('Locked in production'), findsOneWidget);
      await tapId(tester, 'copy-group-create-always wonder');
      await tapId(tester, 'copy-next');
      await tapId(tester, 'copy-next');
      expect(_id('copy-review-production'), findsOneWidget);
      // an overflow fails the test
    });
  }
}
