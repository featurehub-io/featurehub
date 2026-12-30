import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:dio/dio.dart' show Options;
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/feature_group_settings_route.dart';
import 'package:open_admin_app/widgets/application-strategies/application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/application-strategies/application_strategy_list.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_bloc.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_card_widget.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/edit_feature_value_widget.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/portfolio_strategy_bloc.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/portfolio_strategy_list.dart';
import 'package:openapi_dart_common/openapi.dart';

// Before something that a scheduled rollout changes is taken away, they are told which, and can still say no. The real
// pages are used, with only the server faked.

ScheduledRolloutImpactTarget _target({
  String rollout = 'Always Wonder',
  ScheduledRolloutTargetType type = ScheduledRolloutTargetType.FV_INLINE,
  String ref = 's-isaan',
  String name = 'isaan',
  String feature = 'kwong_pastry',
}) => ScheduledRolloutImpactTarget(
  scheduledRolloutId: 'r-$rollout',
  scheduledRolloutName: rollout,
  featureValueId: 'fv',
  environmentName: 'khon kaen',
  applicationName: 'Omu&Co',
  featureKey: feature,
  target: ScheduledRolloutTarget(
    id: 't-$ref',
    type: type,
    strategyRef: ref,
    strategyName: name,
    state: ScheduledRolloutTargetState.OK,
    steps: [],
  ),
);

class _Server extends ApiClient {
  var targets = <ScheduledRolloutImpactTarget>[];

  /// whether there are some in environments they can't see
  bool others = false;

  /// what asking waits for, if anything
  Completer<void>? slow;

  /// what asking about each environment is refused with
  var refused = <String, int>{};
  final asked = <(String, Map<String, dynamic>)>[];

  /// whether a strategy's deletion affects any, as is said without an environment, or what asking is refused with
  Object affected = false;
  final askedUnseen = <String>[];

  /// what listing the environments is refused with
  int? refuseEnvironments;

  /// what was saved or deleted
  final did = <String>[];

  @override
  Future<ApiResponse> invokeAPI(
    String path,
    Iterable<QueryParam> queryParams,
    Object? body,
    List<String> authNames,
    Options options,
  ) async {
    Object json = {};
    if (path.endsWith('/scheduled-rollouts/impact')) {
      final env = path.split('/')[3];
      asked.add((env, jsonDecode(jsonEncode(body)) as Map<String, dynamic>));
      await slow?.future;
      if (refused[env] case final code?) throw ApiException(code, 'no');
      json = ScheduledRolloutImpact(targets: targets, others: others).toJson();
    } else if (path.endsWith('/scheduled-rollouts') &&
        path.contains('/rollout-strategy/')) {
      askedUnseen.add(path);
      if (affected case final int code) throw ApiException(code, 'no');
      json = ScheduledRolloutsAffected(affected: affected as bool).toJson();
    } else if (refuseEnvironments case final code?
        when options.method == 'GET' &&
            (path.endsWith('/environment') || path.endsWith('/application'))) {
      throw ApiException(code, 'no');
    } else if (options.method != 'GET') {
      did.add('${options.method} ${path.split('/').last}');
      json = options.method == 'PUT' && path.contains('/feature-environments/')
          ? []
          : _group.toJson();
    } else if (path.endsWith('/environment')) {
      json = [_environment('dev').toJson(), _environment('prod').toJson()];
    } else if (path.endsWith('/application')) {
      json = [
        Application(
          id: 'app',
          name: 'Omu&Co',
          version: 1,
          environments: [_environment('dev'), _environment('prod')],
        ).toJson(),
      ];
    } else if (path.endsWith('/permissions')) {
      json = ApplicationPermissions(
        applicationRoles: [],
        environments: [
          EnvironmentPermission(
            id: 'dev',
            name: 'dev',
            roles: [RoleType.READ, RoleType.CHANGE_VALUE],
          ),
        ],
      ).toJson();
    } else if (path.endsWith('/feature-groups')) {
      json = FeatureGroupList(count: 1, featureGroups: [_group]).toJson();
    } else if (path.endsWith('/feature-groups/g')) {
      json = FeatureGroup(
        id: 'g',
        name: 'fwend',
        description: '',
        environmentId: 'dev',
        environmentName: 'dev',
        order: 1,
        version: 1,
        features: [_member('kwong_pastry'), _member('tofu')],
      ).toJson();
    } else if (path.contains('/feature-groups/environment/')) {
      json = [];
    } else {
      throw ApiException(404, 'nothing at ${options.method} $path');
    }
    return ApiResponse(
      options.method == 'DELETE' ? 204 : 200,
      {},
      Stream.value(utf8.encode(jsonEncode(json))),
    );
  }
}

Environment _environment(String id) =>
    Environment(id: id, name: id, applicationId: 'app', version: 1);

FeatureGroupFeature _member(String key) => FeatureGroupFeature(
  id: 'id-$key',
  key: key,
  name: key,
  type: FeatureValueType.STRING,
  locked: false,
  value: 'juad',
);

final _group = FeatureGroupListGroup(
  id: 'g',
  name: 'fwend',
  description: '',
  environmentId: 'dev',
  environmentName: 'dev',
  order: 1,
  version: 1,
  hasStrategy: false,
  features: [],
);

class _Valley implements StreamValley {
  @override
  Stream<String?> get globalRefresherStream => const Stream.empty();
  @override
  Stream<String?> get currentAppIdStream => Stream.value('app');
  @override
  Stream<String?> get currentEnvIdStream => Stream.value('dev');
  @override
  Stream<String?> get currentPortfolioIdStream => Stream.value('p');
  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream =>
      Stream.value([
        Application(id: 'app', name: 'Omu&Co', version: 1, environments: []),
      ]);
  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];
  @override
  ReleasedPortfolio get currentPortfolio => ReleasedPortfolio(
    portfolio: Portfolio(id: 'p', name: 'Omu&Co', version: 1),
    currentPortfolioOrSuperAdmin: true,
    currentPortfolioFeatureCreator: true,
    currentPortfolioGroupManager: true,
    currentPortfolioStrategyEditDelete: true,
    currentPortfolioStrategyEditor: true,
  );
  @override
  Stream<ReleasedPortfolio> get currentPortfolioStream =>
      Stream.value(currentPortfolio);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  @override
  final _Server apiClient = _Server();
  @override
  final StreamValley streamValley = _Valley();
  @override
  final adminUiLevelCheck = AdminUiLevelCheck();
  final overlay = ValueNotifier<WidgetBuilder?>(null);

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;
  @override
  void removeOverlay() => overlay.value = null;
  @override
  Future<void> dialogError(
    dynamic e,
    StackTrace? s, {
    String? messageTitle,
    bool showDetails = true,
    String? messageBody,
  }) async => fail('$e $s');
  @override
  bool get userHasAppStrategyCreationRoleInCurrentApplication => true;
  @override
  bool get userHasAppStrategyEditRoleInCurrentApplication => true;
  @override
  bool get userHasAppStrategyDeleteRoleInCurrentApplication => true;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _ApplicationStrategies extends ApplicationStrategyBloc {
  _ApplicationStrategies(super.mrClient);

  @override
  Future<ApplicationRolloutStrategyList> getStrategiesData(
    String? s,
    SortOrder sortOrder, {
    required int page,
    required int pageSize,
  }) async => ApplicationRolloutStrategyList(
    max: 1,
    page: 0,
    items: [
      ListApplicationRolloutStrategyItem(
        updatedBy: ListApplicationRolloutStrategyItemUser(
          name: 'Ling',
          email: 'ling@always.wonder',
        ),
        strategy: ApplicationRolloutStrategy(
          id: 's-uni',
          name: 'uni',
          disabled: false,
          attributes: [],
        ),
        usage: [],
        whenCreated: DateTime.utc(2027),
        whenUpdated: DateTime.utc(2027),
      ),
    ],
  );
}

class _PortfolioStrategies extends PortfolioStrategyBloc {
  _PortfolioStrategies(super.mrClient);

  @override
  Future<PortfolioRolloutStrategyList> getStrategiesData(
    String? filter,
    SortOrder sortOrder, {
    required int page,
    required int pageSize,
  }) async => PortfolioRolloutStrategyList(
    max: 1,
    page: 0,
    items: [
      ListPortfolioRolloutStrategyItem(
        updatedBy: ListPortfolioRolloutStrategyItemUser(
          name: 'Ling',
          email: 'ling@always.wonder',
        ),
        strategy: PortfolioRolloutStrategy(
          id: 's-chago',
          name: 'chago',
          disabled: false,
          attributes: [],
        ),
        usage: [],
        whenCreated: DateTime.utc(2027),
        whenUpdated: DateTime.utc(2027),
      ),
    ],
  );
}

void main() {
  late _Client client;
  late _Server server;

  setUp(() {
    client = _Client();
    server = client.apiClient;
  });

  Future<void> settle(WidgetTester tester) async {
    await tester.runAsync(pumpEventQueue);
    await tester.pumpAndSettle();
  }

  Future<void> show(WidgetTester tester, Widget page) async {
    tester.view.physicalSize = const Size(2400, 1400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      BlocProvider<ManagementRepositoryClientBloc>(
        creator: (_, _) => client,
        autoDispose: false,
        child: MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(
            body: Stack(
              children: [
                page,
                ValueListenableBuilder(
                  valueListenable: client.overlay,
                  builder: (context, dialog, _) =>
                      dialog?.call(context) ?? const SizedBox(),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    await settle(tester);
  }

  Future<void> tap(WidgetTester tester, Finder what) async {
    await tester.tap(what);
    await settle(tester);
  }

  final question = find.textContaining('Saving affects');
  final unknown = find.text("Couldn't check scheduled rollouts");
  final anyway = find.text('Save anyway');

  group('a feature value', () {
    late EditingFeatureValueBloc bloc;
    late int saved;

    Future<void> open(WidgetTester tester) async {
      saved = 0;
      bloc = EditingFeatureValueBloc(
        client,
        'app',
        'p',
        Feature(
          id: 'f',
          key: 'kwong_pastry',
          name: 'Kwong Pastry',
          valueType: FeatureValueType.STRING,
          version: 1,
        ),
        FeatureValue(
          id: 'fv',
          key: 'kwong_pastry',
          locked: false,
          value: 'juad',
          rolloutStrategies: [
            RolloutStrategy(id: 's-isaan', name: 'isaan', attributes: []),
          ],
          rolloutStrategyInstances: [
            RolloutStrategyInstance(strategyId: 's-uni', name: 'uni'),
          ],
          portfolioStrategyInstances: [
            RolloutStrategyInstance(strategyId: 's-chago', name: 'chago'),
          ],
        ),
        EnvironmentFeatureValues(
          environmentId: 'dev',
          environmentName: 'dev',
          features: [],
          roles: [RoleType.READ, RoleType.CHANGE_VALUE],
        ),
      );
      addTearDown(bloc.dispose);
      await show(
        tester,
        SizedBox(
          height: 1300,
          child: EditFeatureValueWidget(
            bloc: bloc,
            onDiscard: () {},
            onSaved: () => saved++,
          ),
        ),
      );
    }

    void removeInline() =>
        bloc.removeStrategy(bloc.currentFeatureValue.rolloutStrategies!.first);

    testWidgets('that removes nothing is saved without asking the server', (
      tester,
    ) async {
      server.targets = [_target()];
      await open(tester);
      bloc.updateFeatureValueDefault('char-siu');
      await settle(tester);
      await tap(tester, find.text('Save'));
      expect(server.asked, isEmpty);
      expect(saved, 1);
    });

    testWidgets('that removes what no rollout changes is saved at once', (
      tester,
    ) async {
      await open(tester);
      removeInline();
      await settle(tester);
      await tap(tester, find.text('Save'));
      final (env, request) = server.asked.single;
      expect(env, 'dev');
      expect(request['featureValue']['rolloutStrategies'], isEmpty);
      expect(question, findsNothing);
      expect(saved, 1);
    });

    testWidgets('says which rollouts skip it, and is saved if they go ahead', (
      tester,
    ) async {
      server.targets = [
        _target(),
        // added by someone since the page was opened: this doesn't take it away
        _target(rollout: 'Keep Silent', ref: 's-orm', name: 'orm'),
      ];
      await open(tester);
      removeInline();
      await settle(tester);
      await tap(tester, find.text('Save'));
      expect(find.text('Saving affects 1 scheduled rollout'), findsOneWidget);
      expect(find.textContaining('it will skip that'), findsOneWidget);
      expect(find.text('Always Wonder'), findsOneWidget);
      expect(find.text('kwong_pastry: Strategy isaan'), findsOneWidget);
      expect(find.textContaining('Keep Silent'), findsNothing);
      expect(server.did, isEmpty);
      await tap(tester, anyway);
      expect(server.did, hasLength(1));
      expect(saved, 1);
      expect(question, findsNothing);
    });

    for (final (how, close) in [
      ('Keep editing', (WidgetTester t) => t.tap(find.text('Keep editing'))),
      ('Escape', (WidgetTester t) => t.sendKeyEvent(LogicalKeyboardKey.escape)),
    ]) {
      testWidgets('is not saved after $how, and can be saved again', (
        tester,
      ) async {
        server.targets = [_target()];
        await open(tester);
        removeInline();
        await settle(tester);
        await tap(tester, find.text('Save'));
        await close(tester);
        await settle(tester);
        expect(question, findsNothing);
        expect(server.did, isEmpty);
        expect(saved, 0);
        await tap(tester, find.text('Save'));
        await tap(tester, anyway);
        expect(saved, 1);
      });
    }

    testWidgets('an application and a portfolio strategy are looked for too', (
      tester,
    ) async {
      server.targets = [
        _target(
          type: ScheduledRolloutTargetType.FV_APP_LINK,
          ref: 's-uni',
          name: 'uni',
        ),
        _target(
          type: ScheduledRolloutTargetType.FV_PORTFOLIO_LINK,
          ref: 's-chago',
          name: 'chago',
        ),
      ];
      await open(tester);
      bloc.removeApplicationStrategy(
        bloc.currentFeatureValue.rolloutStrategyInstances!.first,
      );
      bloc.removePortfolioStrategy(
        bloc.currentFeatureValue.portfolioStrategyInstances!.first,
      );
      await settle(tester);
      await tap(tester, find.text('Save'));
      expect(
        find.text('kwong_pastry: Application strategy uni'),
        findsOneWidget,
      );
      expect(
        find.text('kwong_pastry: Portfolio strategy chago'),
        findsOneWidget,
      );
      // one scheduled rollout loses both
      expect(find.text('Always Wonder'), findsOneWidget);
      expect(find.text('Saving affects 1 scheduled rollout'), findsOneWidget);
    });

    testWidgets('says how many are affected, and each on its own', (
      tester,
    ) async {
      server.targets = [
        for (final r in ['Always Wonder', 'Keep Silent']) _target(rollout: r),
      ];
      await open(tester);
      removeInline();
      await settle(tester);
      await tap(tester, find.text('Save'));
      expect(find.text('Saving affects 2 scheduled rollouts'), findsOneWidget);
      expect(find.textContaining('they will skip those'), findsOneWidget);
      expect(find.text('Always Wonder'), findsOneWidget);
      expect(find.text('Keep Silent'), findsOneWidget);
      expect(find.text('kwong_pastry: Strategy isaan'), findsNWidgets(2));
    });

    testWidgets('a check that fails says so, and it can still be saved', (
      tester,
    ) async {
      server.refused = {'dev': 500};
      await open(tester);
      removeInline();
      await settle(tester);
      await tap(tester, find.text('Save'));
      expect(unknown, findsOneWidget);
      await tap(tester, anyway);
      expect(saved, 1);
    });
  });

  group('a feature group', () {
    testWidgets('says which rollouts skip the feature taken out of it', (
      tester,
    ) async {
      server.targets = [
        _target(
          type: ScheduledRolloutTargetType.FG_VALUE,
          ref: 'g',
          name: 'fwend',
        ),
      ];
      final groups = FeatureGroupsBloc(client);
      addTearDown(groups.dispose);
      await settle(tester);
      await show(
        tester,
        BlocProvider<FeatureGroupBloc>(
          creator: (_, _) => FeatureGroupBloc(groups, 'g', 'dev', 'app'),
          child: const FeatureGroupSettingsRoute(),
        ),
      );
      await tap(tester, find.byTooltip('Remove kwong_pastry'));
      await tap(tester, find.text('Apply all changes'));
      expect(question, findsOneWidget);
      expect(find.text('kwong_pastry: Feature group fwend'), findsOneWidget);
      expect(server.asked.single.$1, 'dev');
      expect(server.asked.single.$2['featureGroupId'], 'g');
      expect(server.asked.single.$2['featureIdsLeavingGroup'], [
        'id-kwong_pastry',
      ]);
      await tap(tester, find.text('Keep editing'));
      expect(server.did, isEmpty);

      await tap(tester, find.text('Apply all changes'));
      await tap(tester, anyway);
      expect(server.did, hasLength(1));
      // it has gone, so there is nothing to ask about the next time
      server.asked.clear();
      await tap(tester, find.text('Apply all changes'));
      expect(server.asked, isEmpty);
      expect(server.did, hasLength(2));
    });

    testWidgets('that is deleted says which rollouts skip it', (tester) async {
      server.targets = [
        _target(
          type: ScheduledRolloutTargetType.FG_VALUE,
          ref: 'g',
          name: 'fwend',
        ),
      ];
      final groups = FeatureGroupsBloc(client);
      addTearDown(groups.dispose);
      groups.envRoleTypeStream.add([RoleType.CHANGE_VALUE]);
      // the test font is wider than the real one, which the card is laid out for
      final report = FlutterError.onError;
      FlutterError.onError = (e) =>
          '${e.exception}'.contains('overflowed') ? null : report?.call(e);
      addTearDown(() => FlutterError.onError = report);
      await settle(tester);
      await show(
        tester,
        Align(
          child: SizedBox(
            width: 400,
            height: 300,
            child: FeatureGroupCard(featureGroup: _group, bloc: groups),
          ),
        ),
      );
      final slow = server.slow = Completer();
      await tap(tester, find.byIcon(Icons.more_vert));
      await tester.tap(find.text('Delete'));
      await tester.pump(const Duration(seconds: 1));
      // it says it is busy, and a second click opens nothing
      expect(find.byType(CircularProgressIndicator), findsOneWidget);
      await tester.tap(find.byTooltip('Show more'));
      await tester.pump();
      await tester.pump(const Duration(seconds: 1));
      await tester.tap(find.text('Delete'));
      await tester.pump(const Duration(seconds: 1));
      slow.complete();
      await tester.pumpAndSettle();
      expect(server.asked, hasLength(1));
      expect(find.byType(CircularProgressIndicator), findsNothing);
      // not a feature, which it used to say
      expect(find.text("Delete feature group 'fwend'?"), findsOneWidget);
      expect(find.text('This affects 1 scheduled rollout'), findsOneWidget);
      expect(find.textContaining('use this feature group'), findsOneWidget);
      expect(find.text('Always Wonder'), findsOneWidget);
      expect(find.text('kwong_pastry'), findsOneWidget);
      // all of its features go
      expect(server.asked.single.$2['featureIdsLeavingGroup'], isNull);
      expect(server.did, isEmpty);
    });
  });

  for (final (name, id, field, type, list) in [
    (
      'uni',
      's-uni',
      'applicationStrategyId',
      ScheduledRolloutTargetType.FV_APP_LINK,
      () => BlocProvider<ApplicationStrategyBloc>(
        creator: (_, _) => _ApplicationStrategies(client),
        child: const ApplicationStrategyList(),
      ),
    ),
    (
      'chago',
      's-chago',
      'portfolioStrategyId',
      ScheduledRolloutTargetType.FV_PORTFOLIO_LINK,
      () => BlocProvider<PortfolioStrategyBloc>(
        creator: (_, _) => _PortfolioStrategies(client),
        child: const PortfolioStrategyList(),
      ),
    ),
  ]) {
    group('a shared strategy that is deleted, by $field,', () {
      Future<void> delete(WidgetTester tester) async {
        await show(tester, SingleChildScrollView(child: list()));
        await tap(tester, find.byTooltip('Delete $name'));
      }

      final (words, where) = type == ScheduledRolloutTargetType.FV_APP_LINK
          ? ("application strategy '$name'", 'khon kaen')
          : ("portfolio strategy '$name'", 'Omu&Co · khon kaen');

      testWidgets('is asked about in the first environment they can see', (
        tester,
      ) async {
        server.refused = {'dev': 404};
        server.targets = [_target(type: type, ref: id, name: name)];
        await delete(tester);
        expect(server.asked.map((a) => a.$1), ['dev', 'prod']);
        expect(server.asked.last.$2[field], id);
        expect(server.askedUnseen, isEmpty);
        expect(find.text('Delete $words?'), findsOneWidget);
        expect(find.text('This affects 1 scheduled rollout'), findsOneWidget);
        expect(find.textContaining('use this strategy'), findsOneWidget);
        expect(find.text('Always Wonder'), findsOneWidget);
        expect(find.text(where), findsOneWidget);
        expect(server.did, isEmpty);
        await tap(tester, find.text('Delete'));
        expect(server.did, ['DELETE $id']);
      });

      testWidgets('can be deleted when many rollouts skip it', (tester) async {
        server.targets = [
          for (var i = 0; i < 100; i++)
            _target(rollout: 'Fwend $i', type: type, ref: id, name: name),
        ];
        await delete(tester);
        expect(
          find.text('This affects 100 scheduled rollouts'),
          findsOneWidget,
        );
        expect(find.text('Fwend 99'), findsNothing);
        await tap(tester, find.text('Show all 100'));
        expect(find.text('Fwend 99'), findsOneWidget);
        await tap(tester, find.text('Delete'));
        expect(server.did, ['DELETE $id']);
      });

      testWidgets('is only asked about once, and says it is busy', (
        tester,
      ) async {
        final slow = server.slow = Completer();
        await show(tester, SingleChildScrollView(child: list()));
        final button = find.byTooltip('Delete $name');
        final busy = find.descendant(
          of: button,
          matching: find.byType(CircularProgressIndicator),
        );
        expect(busy, findsNothing);
        await tester.tap(button);
        await tester.pump();
        expect(busy, findsOneWidget);
        await tester.tap(button);
        await tester.pump();
        slow.complete();
        await tester.pumpAndSettle();
        expect(server.asked, hasLength(1));
        expect(find.text('Delete $words?'), findsOneWidget);
        expect(busy, findsNothing);
      });

      testWidgets('says there are others that they can not see', (
        tester,
      ) async {
        server.targets = [_target(type: type, ref: id, name: name)];
        server.others = true;
        await delete(tester);
        expect(find.text('This affects 1 scheduled rollout'), findsOneWidget);
        expect(
          find.text(
            "Others, in environments you don't have access to, are affected"
            ' too.',
          ),
          findsOneWidget,
        );
      });

      testWidgets('says so if it only affects those they can not see', (
        tester,
      ) async {
        server.others = true;
        await delete(tester);
        expect(
          find.text("This affects scheduled rollouts you can't see"),
          findsOneWidget,
        );
        expect(find.textContaining('0 scheduled'), findsNothing);
      });

      for (final (how, unseen) in [
        (
          'none that they can see',
          () => server.refused = {'dev': 404, 'prod': 403},
        ),
        ('a list they can not read', () => server.refuseEnvironments = 403),
      ]) {
        testWidgets('says so if it affects some, with $how', (tester) async {
          unseen();
          server.affected = true;
          await delete(tester);
          expect(server.askedUnseen, [
            type == ScheduledRolloutTargetType.FV_APP_LINK
                ? '/mr-api/application/app/rollout-strategy/$id/scheduled-rollouts'
                : '/mr-api/portfolio/p/rollout-strategy/$id/scheduled-rollouts',
          ]);
          expect(
            find.text("This affects scheduled rollouts you can't see"),
            findsOneWidget,
          );
          await tap(tester, find.text('Delete'));
          expect(server.did, ['DELETE $id']);
        });
      }

      for (final answer in [false, 403, 404]) {
        testWidgets('has no warning for someone who sees no environment, if '
            'the answer is $answer', (tester) async {
          server.refused = {'dev': 404, 'prod': 404};
          server.affected = answer;
          await delete(tester);
          expect(server.askedUnseen, hasLength(1));
          expect(find.text('Delete'), findsOneWidget);
          expect(find.textContaining('scheduled rollout'), findsNothing);
        });
      }

      testWidgets('says so if that could not be checked either', (
        tester,
      ) async {
        server.refused = {'dev': 404, 'prod': 404};
        server.affected = 500;
        await delete(tester);
        expect(unknown, findsOneWidget);
        expect(find.text('Delete'), findsOneWidget);
      });

      testWidgets('says so if the environments could not be read', (
        tester,
      ) async {
        server.refuseEnvironments = 500;
        await delete(tester);
        expect(server.askedUnseen, isEmpty);
        expect(unknown, findsOneWidget);
      });

      testWidgets('that no rollout changes is only asked about as before', (
        tester,
      ) async {
        await delete(tester);
        expect(server.asked, hasLength(1));
        expect(find.text('Delete'), findsOneWidget);
        expect(find.textContaining('scheduled rollout'), findsNothing);
      });

      testWidgets('says so if it could not be checked', (tester) async {
        server.refused = {'dev': 500};
        await delete(tester);
        expect(unknown, findsOneWidget);
        expect(find.text('Delete'), findsOneWidget);
      });
    });
  }
}
