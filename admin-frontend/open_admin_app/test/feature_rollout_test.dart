import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_badge.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_banner.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_bloc.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_actions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

// The scheduled rollout that changes a feature value, as the feature's page and the features table show it, and
// opening it from there.

final l10n = AppLocalizationsEn();
final _ten = DateTime.utc(2027, 1, 5, 3);
DateTime _at(int hours) => _ten.add(Duration(hours: hours));

ScheduledRolloutTarget _target(
  String name,
  List<int> hours, {
  ScheduledRolloutTargetState state = ScheduledRolloutTargetState.OK,
}) => ScheduledRolloutTarget(
  id: 't-$name',
  type: ScheduledRolloutTargetType.FV_INLINE,
  strategyRef: name,
  strategyName: name,
  state: state,
  steps: [
    for (final h in hours)
      ScheduledRolloutStep(
        at: _at(h),
        percentage: ScheduledRolloutPercentageChange(set_: (h + 1) * 100000),
      ),
  ],
);

ScheduledRollout _rollout(
  ScheduledRolloutStatus status, {
  List<ScheduledRolloutTarget>? targets,
  int? next = 0,
  int? position,
  bool canEdit = true,
  List<ScheduledRolloutProblem>? problems,
}) => ScheduledRollout(
  id: 'r',
  version: 7,
  environmentId: 'isaan',
  applicationId: 'app',
  name: 'Always Wonder',
  timeZone: 'Asia/Bangkok',
  status: status,
  points: [_at(0), _at(1), _at(2)],
  nextPointAt: next == null ? null : _at(next),
  positionAt: position == null ? null : _at(position),
  problems: problems ?? [],
  canEdit: canEdit,
  enabler: OptionalAnemicPerson(
    id: 'p',
    name: 'Ormkorn',
    type: PersonType.person,
  ),
  whenCreated: _ten,
  whenUpdated: _ten,
  featureValues: [
    for (final key in ['kwong_pastry', 'juad'])
      ScheduledRolloutFeatureValue(
        featureValueId: 'fv-$key',
        featureId: 'f-$key',
        featureKey: key,
        positionAt: position == null ? null : _at(position),
        outstanding: false,
        unlock: false,
        relockAtEnd: false,
        targets: key == 'juad'
            ? [
                _target('uni', [0, 1, 2]),
              ]
            : targets ??
                  [
                    _target('fiona', [1, 2]),
                    _target('chago', [1]),
                  ],
      ),
  ],
);

ScheduledRolloutProblem _problem(
  ScheduledRolloutProblemCode code, [
  String? key,
]) => ScheduledRolloutProblem(
  code: code,
  featureKey: key,
  featureValueId: key == null ? null : 'fv-$key',
  since: _ten,
);

class _Api implements ScheduledRolloutServiceApi {
  List<ScheduledRollout> rollouts;
  final answers = <Completer<ScheduledRolloutList>>[];
  var held = false;
  var failing = false;
  int asked = 0;
  final did = <String>[];

  _Api([ScheduledRollout? rollout]) : rollouts = [?rollout];

  @override
  Future<ScheduledRolloutList> listScheduledRolloutsForFeature(
    String eid,
    String key, {
    bool? includeArchived,
    dynamic options,
  }) async {
    asked++;
    if ((eid, key) != ('isaan', 'kwong_pastry')) throw ArgumentError(key);
    if (failing) throw ApiException(500, 'juad');
    if (held) return (answers..add(Completer())).last.future;
    return ScheduledRolloutList(scheduledRollouts: rollouts);
  }

  @override
  Future<ScheduledRolloutList> listScheduledRollouts(
    String id, {
    bool? includeArchived,
    dynamic options,
  }) async => ScheduledRolloutList(scheduledRollouts: rollouts);

  @override
  Future<ScheduledRollout> getScheduledRollout(
    String id, {
    dynamic options,
  }) async => rollouts.single;

  @override
  Future<ScheduledRollout> pauseScheduledRollout(
    String id, {
    dynamic options,
  }) async {
    did.add('pause');
    rollouts = [_rollout(ScheduledRolloutStatus.PAUSED)];
    return rollouts.single;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Valley implements StreamValley {
  final environments = BehaviorSubject<List<Environment>>();
  // as the real one does, a new listener is told the one last chosen
  final chosen = BehaviorSubject<String?>.seeded('khon-kaen');

  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      environments.stream;

  @override
  Stream<String?> get currentEnvIdStream => chosen.stream;

  @override
  String? get currentEnvId => chosen.value;

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<WidgetBuilder?>(null);
  final routes = <RouteChange>[];
  final errors = <Object?>[];

  @override
  final _Valley streamValley = _Valley();

  @override
  void setCurrentEnvId(String? id) => streamValley.chosen.add(id);

  @override
  void swapRoutes(RouteChange route) => routes.add(route);

  @override
  void addOverlay(WidgetBuilder builder) => overlay.value = builder;

  @override
  void removeOverlay() => overlay.value = null;

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #dialogError) {
      errors.add(invocation.positionalArguments.first);
    }
    return null;
  }
}

class _Features implements EnvironmentFeatureServiceApi {
  @override
  Future<EnvironmentFeaturesResult> getFeaturesForEnvironment(
    String id, {
    String? filter,
    bool? includeFeatures,
    dynamic options,
  }) async => EnvironmentFeaturesResult(
    features: [],
    featureValues: [],
    environments: [],
    applications: [],
  );

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Groups implements FeatureGroupServiceApi {
  @override
  Future<FeatureGroupList> listFeatureGroups(
    String appId, {
    dynamic options,
    String? filter,
    int? max,
    int? page,
    SortOrder? sortOrder,
    String? environmentId,
  }) async => FeatureGroupList(count: 0, featureGroups: []);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Environment _environment(String id) => Environment(
  id: id,
  name: id,
  description: '',
  version: 1,
  applicationId: 'app',
);

void main() {
  late _Client client;

  setUp(() {
    client = _Client();
    ManagementRepositoryClientBloc.router = FHRouter(
      mrBloc: client,
      notFoundHandler: Handler(handlerFunc: (c, p) => const SizedBox()),
    );
    permissionCheckHandler = (route, bloc, {autoFailPermissions = const []}) =>
        true;
  });

  group('the next change to a feature', () {
    List<String>? next(ScheduledRollout r) => nextFeatureChange(
      r,
      'fv-kwong_pastry',
    )?.changes.map((c) => featureChangeText(l10n, c)).toList();

    test('is its own, and all of it at that time', () {
      // the rollout's next point only changes the other feature
      final r = _rollout(ScheduledRolloutStatus.RUNNING);
      expect(nextFeatureChange(r, 'fv-kwong_pastry')!.at, _at(1));
      expect(next(r), hasLength(2));
      expect(next(r)!.first, allOf(contains('fiona'), contains('20%')));
    });

    test('leaves out what can no longer be changed, and what is done', () {
      expect(
        next(
          _rollout(
            ScheduledRolloutStatus.RUNNING,
            targets: [
              _target('fiona', [
                1,
              ], state: ScheduledRolloutTargetState.ORPHANED),
              _target('chago', [0, 2]),
            ],
            next: 1,
          ),
        )!.single,
        allOf(contains('chago'), contains('30%')),
      );
      expect(
        next(
          _rollout(
            ScheduledRolloutStatus.RUNNING,
            targets: [
              _target('chago', [0]),
            ],
            next: 1,
          ),
        ),
        isNull,
      );
      expect(next(_rollout(ScheduledRolloutStatus.RUNNING, next: null)), isNull);
    });
  });

  test('only one that can still change something is live', () {
    final live = {
      for (final s in ScheduledRolloutStatus.values)
        if (isLive(_rollout(s))) s,
    };
    expect(live, {
      ScheduledRolloutStatus.SCHEDULED,
      ScheduledRolloutStatus.RUNNING,
      ScheduledRolloutStatus.PAUSED,
      ScheduledRolloutStatus.STEPPING_BACK,
      ScheduledRolloutStatus.STEP_BACK_INCOMPLETE,
    });
    expect(
      isLive(_rollout(ScheduledRolloutStatus.PAUSED)..archivedAt = _ten),
      isFalse,
    );
    expect(
      isLive(
        _rollout(ScheduledRolloutStatus.STEPPING_BACK)..cancelledAt = _ten,
      ),
      isFalse,
    );
  });

  group('on the page of a feature value', () {
    late _Api api;
    late FeatureRolloutBloc bloc;
    late int changed;

    Future<void> show(WidgetTester tester, [ScheduledRollout? rollout]) async {
      tester.view.physicalSize = const Size(1400, 1000);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      api = _Api(rollout);
      changed = 0;
      bloc = FeatureRolloutBloc(
        client,
        environmentId: 'isaan',
        featureKey: 'kwong_pastry',
        onChanged: () => changed++,
        api: api,
        now: () => _at(-10),
      );
      addTearDown(bloc.dispose);
      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(
            body: Stack(
              children: [
                FeatureRolloutBanner(
                  bloc: bloc,
                  featureValueId: 'fv-kwong_pastry',
                  onReload: () {},
                ),
                ValueListenableBuilder(
                  valueListenable: client.overlay,
                  builder: (context, dialog, _) =>
                      dialog?.call(context) ?? const SizedBox(),
                ),
              ],
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
    }

    Finder banner() => find.bySemanticsIdentifier('feature-rollout-banner');
    Finder button(String id) => find.bySemanticsIdentifier(
      'feature-rollout-$id',
    );

    testWidgets('says who enabled it and only the problems of this feature', (
      tester,
    ) async {
      final r = _rollout(
        ScheduledRolloutStatus.RUNNING,
        problems: [
          _problem(ScheduledRolloutProblemCode.TARGET_LOCKED, 'kwong_pastry'),
          _problem(ScheduledRolloutProblemCode.TARGET_LOCKED, 'juad'),
          _problem(ScheduledRolloutProblemCode.NO_PERMISSION),
        ],
      );
      await show(tester, r);
      expect(
        find.textContaining(l10n.featureRolloutEnabledBy('Ormkorn')),
        findsOneWidget,
      );
      expect(find.text(l10n.featureRolloutOverwrites), findsOneWidget);
      expect(
        find.textContaining(l10n.rolloutProblemLocked('kwong_pastry')),
        findsOneWidget,
      );
      expect(
        find.textContaining(l10n.rolloutProblemLocked('juad')),
        findsNothing,
      );
      expect(find.textContaining(l10n.rolloutProblemNoPermission), findsOneWidget);
    });

    testWidgets('one paused says so, and can be resumed', (tester) async {
      await show(tester, _rollout(ScheduledRolloutStatus.PAUSED));
      expect(find.textContaining('once it is resumed'), findsOneWidget);
      expect(button('resume'), findsOneWidget);
      expect(button('pause'), findsNothing);
    });

    testWidgets('pausing it asks first, and then shows it paused', (
      tester,
    ) async {
      await show(tester, _rollout(ScheduledRolloutStatus.RUNNING));
      await tester.tap(button('pause'));
      await tester.pumpAndSettle();
      expect(api.did, isEmpty);
      await tester.tap(
        find.descendant(
          of: find.byType(AlertDialog),
          matching: find.widgetWithText(
            FilledButton,
            actionText(
              l10n,
              _rollout(ScheduledRolloutStatus.RUNNING),
              RolloutAction.pause,
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(api.did, ['pause']);
      expect(button('resume'), findsOneWidget);
      expect(client.errors, isEmpty);
    });

    testWidgets('its menu opens it to edit', (tester) async {
      await show(tester, _rollout(ScheduledRolloutStatus.PAUSED));
      await tester.tap(button('more'));
      await tester.pumpAndSettle();
      await tester.tap(find.text(l10n.edit));
      await tester.pumpAndSettle();
      expect(client.routes.single.params, {
        'envid': ['isaan'],
        'id': ['r'],
        'as': ['edit'],
      });
    });

    testWidgets('someone who can not change it can only look at it', (
      tester,
    ) async {
      await show(
        tester,
        _rollout(ScheduledRolloutStatus.RUNNING, canEdit: false),
      );
      expect(button('open'), findsOneWidget);
      expect(button('pause'), findsNothing);
      expect(button('more'), findsNothing);
    });

    testWidgets('says when it has changed the value, and when it has ended', (
      tester,
    ) async {
      await show(tester, _rollout(ScheduledRolloutStatus.RUNNING));
      await tester.pump(RolloutViewer.idle);
      expect((api.asked, changed), (2, 0));

      api.rollouts = [_rollout(ScheduledRolloutStatus.RUNNING, position: 1)];
      await tester.pump(RolloutViewer.idle);
      await tester.pumpAndSettle();
      expect(changed, 1);

      api.rollouts = [_rollout(ScheduledRolloutStatus.COMPLETED, position: 2)];
      await tester.pump(RolloutViewer.idle);
      await tester.pumpAndSettle();
      expect(changed, 2);
      expect(banner(), findsNothing);
    });

    testWidgets('one that is enabled while it is open appears', (tester) async {
      await show(tester);
      expect(banner(), findsNothing);
      api.rollouts = [_rollout(ScheduledRolloutStatus.SCHEDULED)];
      await tester.pump(RolloutViewer.idle);
      await tester.pumpAndSettle();
      expect(banner(), findsOneWidget);
      expect(changed, 0);
    });

    for (final status in [
      ScheduledRolloutStatus.RUNNING,
      ScheduledRolloutStatus.COMPLETED,
    ]) {
      testWidgets('one that starts between two looks, and is then $status, '
          'says it has changed the value', (tester) async {
        await show(tester);
        api.rollouts = [_rollout(status, position: 1)];
        await tester.pump(RolloutViewer.idle);
        await tester.pumpAndSettle();
        expect(changed, 1);

        await tester.pump(RolloutViewer.idle);
        await tester.pumpAndSettle();
        expect((api.asked, changed), (3, 1));
      });
    }

    testWidgets('one already under way may have changed it since it was read', (
      tester,
    ) async {
      await show(tester, _rollout(ScheduledRolloutStatus.RUNNING, position: 1));
      expect(changed, 1);
    });

    testWidgets('one that ended before it was opened has not', (tester) async {
      await show(
        tester,
        _rollout(ScheduledRolloutStatus.COMPLETED, position: 2),
      );
      await tester.pump(RolloutViewer.idle);
      await tester.pumpAndSettle();
      expect((api.asked, changed), (2, 0));
    });

    testWidgets('stays when looking again fails, and keeps trying', (
      tester,
    ) async {
      await show(tester, _rollout(ScheduledRolloutStatus.RUNNING));
      api.failing = true;
      await tester.pump(RolloutViewer.idle);
      await tester.pumpAndSettle();
      expect(banner(), findsOneWidget);
      expect((changed, client.errors.length), (0, 0));

      api
        ..failing = false
        ..rollouts = [];
      await tester.pump(RolloutViewer.idle);
      await tester.pumpAndSettle();
      expect(banner(), findsNothing);
    });

    testWidgets('an older answer does not replace a newer one', (tester) async {
      await show(tester);
      api.held = true;
      unawaited(bloc.look());
      unawaited(bloc.look());
      ScheduledRolloutList list(ScheduledRolloutStatus s) =>
          ScheduledRolloutList(scheduledRollouts: [_rollout(s)]);
      api.answers[1].complete(list(ScheduledRolloutStatus.PAUSED));
      await tester.pump();
      api.answers[0].complete(list(ScheduledRolloutStatus.RUNNING));
      await tester.pump();
      expect(bloc.current!.status, ScheduledRolloutStatus.PAUSED);
    });
  });

  group('the badge', () {
    Future<void> show(WidgetTester tester, ScheduledRollout r) =>
        tester.pumpWidget(
          MaterialApp(
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: Scaffold(
              body: FeatureRolloutBadge(
                rollout: r,
                featureValueId: 'fv-kwong_pastry',
              ),
            ),
          ),
        );

    for (final (what, rollout, text) in [
      (
        'when it next changes this one',
        _rollout(ScheduledRolloutStatus.RUNNING),
        l10n.featureRolloutBadgeNext(pointText(_at(1))),
      ),
      (
        'there is one, with nothing left to change here',
        _rollout(ScheduledRolloutStatus.RUNNING, next: null),
        l10n.featureRolloutBadge,
      ),
      (
        'it is paused',
        _rollout(ScheduledRolloutStatus.PAUSED),
        l10n.featureRolloutBadgePaused,
      ),
      (
        'this one has a problem, paused or not',
        _rollout(
          ScheduledRolloutStatus.PAUSED,
          problems: [
            _problem(ScheduledRolloutProblemCode.TARGET_LOCKED, 'kwong_pastry'),
          ],
        ),
        l10n.featureRolloutBadgeProblem,
      ),
      (
        'nothing of a problem that another feature has',
        _rollout(
          ScheduledRolloutStatus.PAUSED,
          problems: [
            _problem(ScheduledRolloutProblemCode.TARGET_LOCKED, 'juad'),
          ],
        ),
        l10n.featureRolloutBadgePaused,
      ),
    ]) {
      testWidgets('says $what', (tester) async {
        await show(tester, rollout);
        expect(find.text(text), findsOneWidget);
      });
    }
  });

  group('opened from its address', () {
    late _Api api;
    late ScheduledRolloutsBloc bloc;
    Object? open;

    test('which says how', () {
      expect(rolloutAsked({}), isNull);
      expect(
        rolloutAsked({
          'id': ['r'],
        }),
        isNull,
      );
      Map<String, List<String>> as(String s) => {
        'id': ['r'],
        'envid': ['isaan'],
        'as': [s],
      };
      expect(rolloutAsked(as('edit'))!.as, RolloutOpenAs.edit);
      expect(rolloutAsked(as('fried'))!.as, RolloutOpenAs.view);
    });

    Future<void> start(
      WidgetTester tester,
      ScheduledRolloutStatus status,
      RolloutOpenAs as,
    ) async {
      api = _Api(_rollout(status));
      open = null;
      bloc = ScheduledRolloutsBloc(
        client,
        open: (id: 'r', environmentId: 'isaan', as: as),
        api: api,
        features: _Features(),
        groups: _Groups(),
      );
      addTearDown(bloc.dispose);
      bloc.editing.listen((e) => open = e);
      // the application being left is told first
      client.streamValley.environments.add([_environment('tofu')]);
      await tester.pump();
      expect(open, isNull);
      client.streamValley.environments.add([
        _environment('khon-kaen'),
        _environment('isaan'),
      ]);
      await tester.pump();
      await tester.pump();
      expect(bloc.environmentId, 'isaan');
      expect(client.errors, isEmpty);
    }

    testWidgets('to look at, in its environment and not the one last chosen', (
      tester,
    ) async {
      await start(tester, ScheduledRolloutStatus.RUNNING, RolloutOpenAs.view);
      expect(open, isA<RolloutEdit>());
      expect((open as RolloutEdit).viewing, isTrue);

      // closed, it isn't opened again when the environments are told again
      bloc.close();
      await tester.pump();
      client.streamValley.environments.add([_environment('isaan')]);
      await tester.pump();
      await tester.pump();
      expect(open, isNull);
    });

    testWidgets('in its environment, when the environments are known already', (
      tester,
    ) async {
      client.streamValley.environments.add([
        _environment('khon-kaen'),
        _environment('isaan'),
      ]);
      await tester.pump();
      api = _Api(_rollout(ScheduledRolloutStatus.RUNNING));
      open = null;
      bloc = ScheduledRolloutsBloc(
        client,
        open: (id: 'r', environmentId: 'isaan', as: RolloutOpenAs.view),
        api: api,
        features: _Features(),
        groups: _Groups(),
      );
      addTearDown(bloc.dispose);
      bloc.editing.listen((e) => open = e);
      await tester.pump();
      await tester.pump();
      expect(bloc.environmentId, 'isaan');
      expect(client.streamValley.currentEnvId, 'isaan');
      expect((open as RolloutEdit).viewing, isTrue);
    });

    testWidgets('to edit', (tester) async {
      await start(tester, ScheduledRolloutStatus.PAUSED, RolloutOpenAs.edit);
      expect((open as RolloutEdit).viewing, isFalse);
    });

    testWidgets('to edit, once it is running, is to look at', (tester) async {
      await start(tester, ScheduledRolloutStatus.RUNNING, RolloutOpenAs.edit);
      expect((open as RolloutEdit).viewing, isTrue);
    });

    testWidgets('to step back, while it is running, is to look at', (
      tester,
    ) async {
      await start(
        tester,
        ScheduledRolloutStatus.RUNNING,
        RolloutOpenAs.stepBack,
      );
      expect((open as RolloutEdit).viewing, isTrue);
    });
  });
}
