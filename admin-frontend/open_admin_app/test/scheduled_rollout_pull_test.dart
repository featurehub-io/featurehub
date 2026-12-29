import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_dialogs.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_links.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_match.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_pull.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_pull_plan.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

typedef _State = ScheduledRolloutPullPointState;
typedef _Change = ScheduledRolloutPullChange;

final _ten = DateTime.utc(2027, 1, 4, 10);
DateTime _at(int hours) => _ten.add(Duration(hours: hours));

OptionalAnemicPerson _person(String name) =>
    OptionalAnemicPerson(id: name, name: name, type: PersonType.person);

/// the copy, in uni, of the one in isaan
ScheduledRollout _copy({
  ScheduledRolloutStatus status = ScheduledRolloutStatus.PAUSED,
  bool canEdit = true,
  bool archived = false,
  bool? changes = true,
  bool seen = true,
  int version = 4,
  DateTime? positionAt,
  DateTime? next,
}) => ScheduledRollout(
  id: 'copy',
  version: version,
  environmentId: 'uni',
  applicationId: 'app',
  name: 'Keep Silent',
  timeZone: 'Asia/Bangkok',
  status: status,
  points: [_at(0), _at(3)],
  problems: [],
  canEdit: canEdit,
  archivedAt: archived ? _ten : null,
  positionAt: positionAt,
  nextPointAt: next,
  whenCreated: _ten,
  whenUpdated: _ten,
  featureValues: [],
  upstream: seen
      ? ScheduledRolloutLink(
          id: 'r',
          name: 'Always Wonder',
          environmentId: 'isaan',
          environmentName: 'isaan',
          changesToPull: changes,
        )
      : ScheduledRolloutLink(),
);

ScheduledRolloutLinked _linked({
  String id = 'r',
  String name = 'Always Wonder',
  String environment = 'isaan',
  ScheduledRolloutStatus status = ScheduledRolloutStatus.RUNNING,
  bool changes = true,
  bool archived = false,
  String owner = 'Lingling Kwong',
}) => ScheduledRolloutLinked(
  id: id,
  name: name,
  environmentId: environment,
  environmentName: environment,
  status: status,
  archived: archived,
  owner: _person(owner),
  changesToPull: changes,
  revision: 9,
  whoUpdated: _person('Lingling Kwong'),
  whenUpdated: _at(-5),
);

ScheduledRolloutStep _percent(int hours, int percent) => ScheduledRolloutStep(
  at: _at(hours),
  percentage: ScheduledRolloutPercentageChange(set_: percent * 10000),
);

ScheduledRolloutStep _value(int hours, String value) => ScheduledRolloutStep(
  at: _at(hours),
  value: ScheduledRolloutValueChange(set_: value),
);

ScheduledRolloutPullPoint _point(
  _State state, {
  int? theirs,
  int? at,
  int? spaced,
}) => ScheduledRolloutPullPoint(
  state: state,
  upstreamAt: theirs == null ? null : _at(theirs),
  at: at == null ? null : _at(at),
  spacedAt: at == null ? null : _at(spaced ?? at),
);

ScheduledRolloutPullStep _step(
  int point, {
  ScheduledRolloutStep? before,
  ScheduledRolloutStep? after,
  ScheduledRolloutStep? notPulled,
}) => ScheduledRolloutPullStep(
  point: point,
  before: before,
  after: after,
  notPulled: notPulled,
);

ScheduledRolloutPullTarget _target(
  String? name,
  List<ScheduledRolloutPullStep> steps, {
  _Change change = _Change.KEPT,
  ScheduledRolloutLeftOutReason? leftOut,
  List<String> candidates = const [],
  String? ref,
}) => ScheduledRolloutPullTarget(
  targetId: change == _Change.NEW_ ? null : 'mine-$name',
  upstreamTargetId: 'theirs-$name',
  type: name == null
      ? ScheduledRolloutTargetType.FV_DEFAULT
      : ScheduledRolloutTargetType.FV_INLINE,
  strategyRef: candidates.isEmpty ? ref ?? name : null,
  strategyName: name,
  change: change,
  leftOut: leftOut,
  needsMatch: candidates.isNotEmpty,
  candidates: [
    for (final c in candidates)
      ScheduledRolloutMatchCandidate(
        strategyRef: c,
        name: c,
        sameName: c == name,
        sameRules: c == name,
        rules: [ScheduledRolloutMatchRules(attributes: [])],
      ),
  ],
  rules: [],
  steps: steps,
);

ScheduledRolloutPullPreview _preview(
  List<ScheduledRolloutPullPoint> points,
  List<ScheduledRolloutPullTarget> targets, {
  int version = 4,
  int revision = 9,
  bool locked = false,
  bool covered = true,
}) => ScheduledRolloutPullPreview(
  // each is looked at later than the one before
  previewedAt: _at(-10).add(Duration(minutes: version)),
  version: version,
  upstreamRevision: revision,
  points: points,
  featureValues: [
    ScheduledRolloutPullFeatureValue(
      featureId: 'f',
      featureKey: 'kwong_pastry',
      featureName: 'Kwong Pastry',
      featureValueId: 'fv',
      locked: locked,
      covered: covered,
      targets: targets,
    ),
  ],
);

/// the second point differs, and there is a new one after it
ScheduledRolloutPullPreview _usual({int version = 4, int revision = 9}) =>
    _preview(
      [
        _point(_State.APPLIED, theirs: 0, at: 0),
        _point(_State.KEPT, theirs: 1, at: 10),
        _point(_State.NEW_, theirs: 2, at: 11),
        _point(_State.KEPT, theirs: 3, at: 20, spaced: 12),
      ],
      [
        _target('isaan', [
          _step(0, before: _percent(0, 10), after: _percent(0, 10)),
          _step(1, before: _percent(10, 25), after: _percent(10, 15)),
          _step(2, after: _percent(11, 75)),
          _step(3, before: _percent(20, 100), after: _percent(20, 100)),
        ]),
      ],
      version: version,
      revision: revision,
    );

class _Valley implements StreamValley {
  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      Stream.value([
        for (final e in ['isaan', 'uni'])
          Environment(
            id: e,
            name: e,
            description: '',
            version: 1,
            applicationId: 'app',
            production: false,
          ),
      ]);

  @override
  Stream<String?> get currentEnvIdStream => const Stream.empty();

  @override
  String? get currentEnvId => 'uni';

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final overlay = ValueNotifier<Widget?>(null);
  final errors = <Object>[];

  @override
  final StreamValley streamValley = _Valley();

  @override
  void addOverlay(WidgetBuilder builder) =>
      overlay.value = Builder(key: UniqueKey(), builder: builder);

  @override
  void removeOverlay() => overlay.value = null;

  @override
  Future<void> dialogError(
    Object? e,
    StackTrace? s, {
    String? messageTitle,
    bool showDetails = true,
    String messageBody = '',
  }) async => errors.add(e!);

  @override
  Person get person => Person(
    id: PersonId(id: 'orm'),
    version: 1,
    name: 'Orm Kornaphat',
    email: 'orm@example.com',
    groups: [],
  );

  @override
  bool get userIsCurrentPortfolioAdmin => false;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Groups implements FeatureGroupServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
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

class _Api implements ScheduledRolloutServiceApi {
  ScheduledRollout copy = _copy();
  ScheduledRolloutLinks links = ScheduledRolloutLinks(
    upstream: _linked(),
    copies: [],
  );
  ScheduledRolloutPullPreview preview = _usual();

  /// what was asked for, in order
  final did = <String>[];
  final pulled = <PullScheduledRollout>[];
  Object? refuse;
  Object? refuseLinks;

  /// what pulling waits for
  Completer<void>? slow;

  /// what skipping waits for
  Completer<void>? slowSkip;
  Object? refusePreview;
  int previews = 0;

  @override
  Future<ScheduledRollout> getScheduledRollout(
    String id, {
    dynamic options,
  }) async => id == 'copy'
      ? copy
      : (ScheduledRollout.fromJson(jsonDecode(jsonEncode(copy.toJson())))
          ..id = id
          ..environmentId = 'isaan');

  @override
  Future<ScheduledRolloutLinks> getScheduledRolloutLinks(
    String id, {
    dynamic options,
  }) async => refuseLinks == null ? links : throw refuseLinks!;

  @override
  Future<ScheduledRolloutPullPreview> previewScheduledRolloutPull(
    String id, {
    dynamic options,
  }) async {
    previews++;
    if (refusePreview case final e?) throw e;
    return preview;
  }

  @override
  Future<ScheduledRollout> pullScheduledRollout(
    String id,
    PullScheduledRollout pullScheduledRollout, {
    dynamic options,
  }) async {
    did.add('pull');
    pulled.add(pullScheduledRollout);
    await slow?.future;
    if (refuse case final e?) throw e;
    return copy;
  }

  @override
  Future<ScheduledRollout> skipScheduledRolloutPull(
    String id,
    SkipScheduledRolloutPull skip, {
    dynamic options,
  }) async {
    did.add('skip ${skip.upstreamRevision}');
    await slowSkip?.future;
    if (refuse case final e?) throw e;
    return copy = _copy(changes: false);
  }

  @override
  Future<ScheduledRollout> unlinkScheduledRollout(
    String id, {
    dynamic options,
  }) async {
    did.add('unlink');
    links = ScheduledRolloutLinks(copies: []);
    return copy = _copy()..upstream = null;
  }

  @override
  Future<ScheduledRolloutList> listScheduledRollouts(
    String id, {
    bool? includeArchived,
    dynamic options,
  }) async => ScheduledRolloutList(scheduledRollouts: []);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

ApiException _refused(ScheduledRolloutRefusalCode code, String message) =>
    ApiException(
      409,
      jsonEncode(
        ScheduledRolloutRefusal(
          reasons: [
            ScheduledRolloutRefusalReason(code: code, message: message),
          ],
        ).toJson(),
      ),
    );

Finder _byId(String id) =>
    find.byWidgetPredicate((w) => w is FHTestId && w.id == id);

/// what a cell or a heading says to a screen reader
Finder _said(String label) => find.byWidgetPredicate(
  (w) => w is Semantics && w.properties.label == label,
);

void main() {
  late _Client client;
  late _Api api;
  late ScheduledRolloutsBloc bloc;
  RolloutOpen? opened;

  Future<void> start(WidgetTester tester) async {
    tester.view.physicalSize = const Size(1600, 3000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    client = _Client();
    api = _Api();
    bloc = ScheduledRolloutsBloc(
      client,
      api: api,
      features: _Features(),
      groups: _Groups(),
    );
    addTearDown(bloc.dispose);
    opened = null;
    bloc.editing.listen((o) => opened = o);
    await tester.pump();
  }

  Future<void> show(WidgetTester tester, Widget child) async {
    await tester.pumpWidget(
      MaterialApp(
        key: UniqueKey(),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: Stack(
            children: [
              SingleChildScrollView(child: child),
              // over the page, as it is in the app
              ValueListenableBuilder(
                valueListenable: client.overlay,
                builder: (_, overlay, _) => overlay ?? const SizedBox(),
              ),
            ],
          ),
        ),
      ),
    );
    await tester.pump();
    await tester.pump();
  }

  Future<void> review(WidgetTester tester, {DateTime? now}) async {
    await bloc.reviewPull(api.copy);
    await tester.pump();
    await show(
      tester,
      RolloutPullScreen(
        bloc: bloc,
        pulling: opened! as RolloutPulling,
        now: () => now ?? _at(1),
      ),
    );
  }

  Future<void> tap(WidgetTester tester, Finder what) async {
    await tester.tap(what);
    await tester.pump();
    await tester.pump();
  }

  Future<void> confirm(WidgetTester tester) async {
    await tap(tester, _byId('rollout-confirm-ok'));
    await tester.pump();
    await tester.pump();
  }

  bool isOn(WidgetTester tester, String id) =>
      tester
          .widget<ButtonStyleButton>(
            find.descendant(
              of: _byId(id),
              matching: find.byWidgetPredicate((w) => w is ButtonStyleButton),
            ),
          )
          .onPressed !=
      null;

  group('what a pull does', () {
    test('a point is only there for what is pulled', () {
      final preview = _preview(
        [
          _point(_State.KEPT, theirs: 0, at: 0),
          _point(_State.NEW_, theirs: 1, at: 1),
          _point(_State.KEPT, theirs: 2, at: 2),
        ],
        [
          _target('isaan', [
            _step(0, before: _percent(0, 10), after: _percent(0, 10)),
          ]),
          _target(
            'tofu',
            [
              _step(1, after: _percent(1, 20)),
              _step(2, after: _percent(2, 30)),
            ],
            change: _Change.NEW_,
            candidates: ['tofu'],
          ),
          _target(null, [
            _step(2, before: _value(2, 'char-siu')),
          ], change: _Change.REMOVED),
        ],
      );
      List<(int, _State, int?, int?)> points(PullPlan p) => [
        for (final x in p.points) (x.index, x.state, x.numberWas, x.number),
      ];
      expect(points(PullPlan(preview, matches: {'theirs-tofu': 'tofu'})), [
        (0, _State.KEPT, 1, 1),
        (1, _State.NEW_, null, 2),
        (2, _State.KEPT, 2, 3),
      ]);
      final without = PullPlan(preview, matches: {'theirs-tofu': null});
      expect(points(without), [
        (0, _State.KEPT, 1, 1),
        (2, _State.REMOVED, 2, null),
      ]);
      expect(without.toChoose, 0);
      expect(PullPlan(preview).toChoose, 1);
    });

    test(
      'a strategy they gave the copy themselves is the one that changes',
      () {
        final preview = _preview(
          [
            _point(_State.APPLIED, at: 0),
            _point(_State.KEPT, theirs: 2, at: 2),
          ],
          [
            _target(
              'uni',
              [_step(1, after: _percent(2, 30))],
              change: _Change.NEW_,
              candidates: ['mine', 'other'],
            ),
            _target('mine', [
              _step(0, before: _percent(0, 5), after: _percent(0, 5)),
              _step(1, before: _percent(2, 20)),
            ], change: _Change.REMOVED),
          ],
        );
        final same = PullPlan(preview, matches: {'theirs-uni': 'mine'});
        expect(same.rows, hasLength(1));
        expect(same.rows.single.change, _Change.KEPT);
        expect(same.rows.single.name, 'mine');
        expect(same.rows.single.cells, {
          0: (before: _percent(0, 5), after: _percent(0, 5)),
          1: (before: _percent(2, 20), after: _percent(2, 30)),
        });
        final other = PullPlan(preview, matches: {'theirs-uni': 'other'});
        expect(
          [for (final r in other.rows) (r.name, r.change)],
          [('other', _Change.NEW_), ('mine', _Change.REMOVED)],
        );
      },
    );

    test('only times that differ from the usual are sent', () {
      List<(DateTime, DateTime)> times(PullPlan p) => [
        for (final t in p.request({}).times!) (t.upstreamAt, t.at),
      ];
      expect(times(PullPlan(_usual())), isEmpty);
      expect(times(PullPlan(_usual(), spaced: true)), [(_at(3), _at(12))]);
      expect(times(PullPlan(_usual(), times: {_at(1): _at(9)})), [
        (_at(1), _at(9)),
      ]);
    });

    test('a point can be moved to anywhere after those applied', () {
      final plan = PullPlan(_usual());
      final second = plan.points[1];
      expect(plan.canBeAt(second, _at(15)), isTrue);
      // it is there already
      expect(plan.canBeAt(second, _at(10)), isTrue);
      expect(plan.canBeAt(second, _at(11)), isFalse);
      expect(plan.canBeAt(second, _at(0)), isFalse);
      expect(plan.canBeAt(second, _at(-1)), isFalse);
      // and then it comes after the others
      final moved = PullPlan(_usual(), times: {_at(1): _at(30)});
      expect([for (final p in moved.points) p.index], [0, 2, 3, 1]);
      expect([for (final p in moved.points) p.number], [1, 2, 3, 4]);
    });

    test('only the same kind of thing can be chosen twice', () {
      ScheduledRolloutPullTarget added(String name) => _target(
        name,
        [_step(0, after: _percent(0, 5))],
        change: _Change.NEW_,
        candidates: ['chago'],
      );
      final preview = _preview(
        [_point(_State.KEPT, theirs: 0, at: 0)],
        [added('chago'), added('fiona')],
      );
      final matches = {'theirs-chago': 'chago', 'theirs-fiona': 'chago'};
      expect(PullPlan(preview, matches: matches).hasClash, isTrue);
      preview.featureValues.single.targets.first.type =
          ScheduledRolloutTargetType.FG_VALUE;
      expect(PullPlan(preview, matches: matches).hasClash, isFalse);
    });

    test('what differs is counted', () {
      final l10n = AppLocalizationsEn();
      expect(differsWords(l10n, _usual()), '1 percentage and 1 new point');
      expect(
        differsWords(
          l10n,
          _preview(
            [
              _point(_State.KEPT, theirs: 0, at: 0),
              _point(_State.REMOVED, at: 1),
            ],
            [
              _target(null, [
                _step(0, before: _value(0, 'tofu'), after: _value(0, 'uni')),
              ]),
              _target(
                'chago',
                [_step(0, after: _percent(0, 5))],
                change: _Change.NEW_,
                candidates: ['chago'],
              ),
              _target('fiona', [
                _step(1, before: _percent(1, 5)),
              ], change: _Change.REMOVED),
            ],
          ),
        ),
        '1 value, 1 new strategy, 1 point removed and 1 strategy removed',
      );
      final onlyTimes = _preview(
        [
          _point(_State.KEPT, theirs: 0, at: 0),
          _point(_State.KEPT, theirs: 1, at: 1, spaced: 2),
        ],
        [
          _target('isaan', [
            for (final i in [0, 1])
              _step(i, before: _percent(i, i), after: _percent(i, i)),
          ]),
        ],
      );
      expect(differsWords(l10n, onlyTimes), 'the times of its points');
      expect(PullPlan(onlyTimes).changesNothing, isTrue);
      expect(PullPlan(onlyTimes, spaced: true).changesNothing, isFalse);
      expect(PullPlan(_usual()).changesNothing, isFalse);
    });
  });

  group('the review', () {
    Future<void> move(WidgetTester tester, String point, int to) async {
      await tap(
        tester,
        find.descendant(
          of: find
              .ancestor(
                of: find.textContaining(point),
                matching: find.byType(Column),
              )
              .first,
          matching: find.text('Change time'),
        ),
      );
      final dialog = (client.overlay.value! as Builder).builder(
        tester.element(find.byType(RolloutPullScreen)),
      ) as PointDialog;
      expect(dialog.onPoint(_at(to)), isNull);
      client.removeOverlay();
      await tester.pump();
    }

    testWidgets('it says what changes, and pulls it', (tester) async {
      await start(tester);
      await review(tester);
      expect(_said('15%, was 25%'), findsOneWidget);
      expect(_said('New: 75%'), findsOneWidget);
      expect(find.text('100%'), findsOneWidget);
      expect(find.text('Point 1, already applied'), findsOneWidget);
      expect(find.text('Point 2'), findsOneWidget);
      expect(find.text('New point'), findsOneWidget);
      expect(find.text('Point 4, was point 3'), findsOneWidget);
      expect(find.text('Change time'), findsNWidgets(3));
      expect(find.textContaining('It stays paused until'), findsOneWidget);
      expect(find.textContaining("can't be pulled"), findsNothing);
      expect(find.text('Nothing this rollout does would change'), findsNothing);

      await tap(tester, _byId('rollout-pull-ok'));
      final sent = api.pulled.single;
      expect([sent.version, sent.upstreamRevision], [4, 9]);
      expect([sent.matches, sent.times, sent.unlock], [[], [], []]);
      expect(opened, isA<RolloutEdit>());
    });

    testWidgets('the points can be spaced as they are in the original', (
      tester,
    ) async {
      await start(tester);
      await review(tester);
      await tap(tester, _byId('rollout-pull-times-space'));
      final (was, now) = (pointText(_at(20)), pointText(_at(12)));
      expect(_said('$now, was $was'), findsOneWidget);
      await tap(tester, _byId('rollout-pull-ok'));
      final time = api.pulled.single.times!.single;
      expect([time.upstreamAt, time.at], [_at(3), _at(12)]);
    });

    testWidgets('they aren\'t asked how to space points when it is the same', (
      tester,
    ) async {
      await start(tester);
      api.preview = _preview(
        [_point(_State.KEPT, theirs: 1, at: 10)],
        [
          _target('isaan', [
            _step(0, before: _percent(10, 5), after: _percent(10, 6)),
          ]),
        ],
      );
      await review(tester);
      expect(_byId('rollout-pull-times-space'), findsNothing);
    });

    testWidgets('a point whose time has gone by says so, and can be moved', (
      tester,
    ) async {
      await start(tester);
      await review(tester, now: _at(10));
      expect(find.text('This time has gone by'), findsOneWidget);
      await tap(tester, find.text('Change time').first);
      final dialog = (client.overlay.value! as Builder).builder(
        tester.element(find.byType(RolloutPullScreen)),
      ) as PointDialog;
      expect(dialog.title, 'Change the time of point 2');
      expect(dialog.initial, _at(10));
      expect(dialog.onPoint(_at(11)), contains('already a point'));
      expect(dialog.onPoint(_at(15)), isNull);
      client.removeOverlay();
      await tester.pump();
      expect(find.text('This time has gone by'), findsNothing);
      await tap(tester, _byId('rollout-pull-ok'));
      final time = api.pulled.single.times!.single;
      expect([time.upstreamAt, time.at], [_at(1), _at(15)]);

      // choosing how they are spaced starts again
      await tap(tester, _byId('rollout-pull-times-space'));
      await tap(tester, _byId('rollout-pull-times-keep'));
      expect(find.text('This time has gone by'), findsOneWidget);
    });

    testWidgets('what can\'t be pulled says why', (tester) async {
      await start(tester);
      api.preview = _preview(
        [
          _point(_State.TOO_LATE, theirs: -1),
          _point(_State.APPLIED, theirs: 0, at: 0),
          _point(_State.KEPT, theirs: 1, at: 10),
        ],
        [
          _target('isaan', [
            _step(0, notPulled: _percent(-1, 1)),
            _step(
              1,
              before: _percent(0, 10),
              after: _percent(0, 10),
              notPulled: _percent(0, 5),
            ),
            _step(2, before: _percent(10, 25), after: _percent(10, 25)),
          ]),
          _target(
            null,
            [_step(1, notPulled: _value(0, 'juad'))],
            change: _Change.NEW_,
            leftOut: ScheduledRolloutLeftOutReason.ALREADY_APPLIED,
          ),
          _target(
            'fwend',
            [_step(1, notPulled: _percent(0, 5))],
            change: _Change.NEW_,
            leftOut: ScheduledRolloutLeftOutReason.NOT_THERE,
          ),
        ],
      );
      await review(tester);
      expect(
        find.text("4 changes can't be pulled as they are"),
        findsOneWidget,
      );
      expect(
        find.textContaining(
          'isaan has 1% at a new point, and a later point has already been',
        ),
        findsOneWidget,
      );
      expect(
        find.textContaining(
          'point 1 has already been applied here, with 10%. In isaan it now has '
          '5%. To use that, step back to before point 1',
        ),
        findsOneWidget,
      );
      expect(
        find.textContaining('In isaan it now also has juad'),
        findsOneWidget,
      );
      expect(
        find.textContaining('Kwong Pastry has no strategies of its own in uni'),
        findsOneWidget,
      );
      expect(
        find.text('Nothing this rollout does would change'),
        findsOneWidget,
      );
    });

    testWidgets('a new strategy has to be matched or left out', (tester) async {
      await start(tester);
      api.preview = _preview(
        [_point(_State.KEPT, theirs: 1, at: 10)],
        [
          _target('isaan', [
            _step(0, before: _percent(10, 5), after: _percent(10, 6)),
          ]),
          _target(
            'khon kaen',
            [_step(0, after: _percent(10, 50), notPulled: null)],
            change: _Change.NEW_,
            candidates: ['khon kaen', 'tofu'],
          ),
        ],
      );
      await review(tester);
      expect(find.byType(RolloutChosenTag), findsOneWidget);
      expect(find.text('isaan: 50%'), findsOneWidget);
      expect(find.text("This change isn't pulled"), findsOneWidget);
      expect(find.text('1 strategy still needs a choice.'), findsOneWidget);
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);
      expect(find.text('New in this rollout'), findsNothing);

      await tap(tester, _byId('rollout-match-kwong_pastry-khon kaen-tofu'));
      expect(find.text('New in this rollout'), findsOneWidget);
      expect(_said('New: 50%'), findsOneWidget);
      await tap(tester, _byId('rollout-pull-ok'));
      final match = api.pulled.single.matches!.single;
      expect([match.targetId, match.strategyRef], ['theirs-khon kaen', 'tofu']);
    });

    testWidgets('a locked feature that is new here can be unlocked', (
      tester,
    ) async {
      await start(tester);
      final target = _target('isaan', [
        _step(0, after: _percent(10, 6)),
      ], change: _Change.NEW_);
      final point = [_point(_State.NEW_, theirs: 1, at: 10)];
      api.preview = _preview(point, [target], locked: true);
      await review(tester);
      expect(find.text('Locked features'), findsNothing);

      api.preview = _preview(point, [target], covered: false);
      await review(tester);
      expect(find.text('Locked features'), findsNothing);

      api.preview = _preview(point, [target], locked: true, covered: false);
      await review(tester);
      expect(find.text('Lock it again when this ends'), findsNothing);
      await tap(tester, find.text('Unlock Kwong Pastry when this starts'));
      await tap(tester, _byId('rollout-pull-ok'));
      var unlock = api.pulled.single.unlock!.single;
      expect([unlock.featureValueId, unlock.relockAtEnd], ['fv', true]);

      await tap(tester, find.text('Lock it again when this ends'));
      await tap(tester, _byId('rollout-pull-ok'));
      unlock = api.pulled.last.unlock!.single;
      expect([unlock.featureValueId, unlock.relockAtEnd], ['fv', false]);

      await tap(tester, find.text('Unlock Kwong Pastry when this starts'));
      await tap(tester, _byId('rollout-pull-ok'));
      expect(api.pulled.last.unlock, isEmpty);
    });

    testWidgets('one that has changed since is shown again, and not pulled', (
      tester,
    ) async {
      await start(tester);
      await review(tester);
      await tap(tester, _byId('rollout-pull-times-space'));
      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      api.preview = _usual(version: 5, revision: 10);
      await tap(tester, _byId('rollout-pull-ok'));
      await tester.pump();
      expect(find.text('Something has changed'), findsOneWidget);
      expect(find.text('too old'), findsNothing);
      api.refuse = null;
      await tap(tester, _byId('rollout-pull-ok'));
      final sent = api.pulled.last;
      expect([sent.version, sent.upstreamRevision], [5, 10]);
      expect(sent.previewedAt, api.preview.previewedAt);
      expect(sent.pause, isNull);
      expect(sent.times, hasLength(1));
    });

    testWidgets('a choice that has gone since has to be made again', (
      tester,
    ) async {
      await start(tester);
      ScheduledRolloutPullPreview asking(List<String> candidates) => _preview(
        [
          _point(_State.APPLIED, theirs: 0, at: 0),
          _point(_State.KEPT, theirs: 1, at: 10),
        ],
        [
          _target(
            'tofu',
            [
              _step(0, notPulled: _percent(0, 5)),
              _step(1, after: _percent(10, 50)),
            ],
            change: _Change.NEW_,
            candidates: candidates,
          ),
          _target('isaan', [
            _step(1, before: _percent(10, 5), after: _percent(10, 6)),
          ]),
        ],
      );
      api.preview = asking(['tofu', 'uni']);
      await review(tester);
      expect(find.text("1 change can't be pulled as it is"), findsOneWidget);
      // there is no point in saying so about what they don't want
      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-leave-out'));
      expect(find.text("1 change can't be pulled as it is"), findsNothing);

      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-tofu'));
      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      api.preview = asking(['uni']);
      await tap(tester, _byId('rollout-pull-ok'));
      await tester.pump();
      expect(find.text('1 strategy still needs a choice.'), findsOneWidget);
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);
    });

    testWidgets('two new strategies can\'t be the same one here', (
      tester,
    ) async {
      await start(tester);
      ScheduledRolloutPullTarget added(String name) => _target(
        name,
        [_step(0, after: _percent(10, 20))],
        change: _Change.NEW_,
        candidates: ['tofu', 'uni'],
      );
      api.preview = _preview(
        [_point(_State.KEPT, theirs: 1, at: 10)],
        [added('tofu'), added('uni')],
      );
      await review(tester);
      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-tofu'));
      await tap(tester, _byId('rollout-match-kwong_pastry-uni-tofu'));
      expect(
        find.textContaining('This one is chosen for uni as well'),
        findsOneWidget,
      );
      expect(
        find.textContaining('This one is chosen for tofu as well'),
        findsOneWidget,
      );
      expect(find.text('Chosen'), findsNothing);
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);

      // leaving both out isn't choosing the same one
      await tap(tester, _byId('rollout-match-kwong_pastry-uni-leave-out'));
      expect(isOn(tester, 'rollout-pull-ok'), isTrue);
      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-leave-out'));
      expect(find.textContaining('as well'), findsNothing);
      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-tofu'));
      await tap(tester, _byId('rollout-match-kwong_pastry-uni-uni'));
      expect(find.textContaining('as well'), findsNothing);
      expect(isOn(tester, 'rollout-pull-ok'), isTrue);
    });

    testWidgets('points that have been applied are not in the way', (
      tester,
    ) async {
      await start(tester);
      api.preview = _preview(
        [
          _point(_State.APPLIED, theirs: 0, at: 0),
          _point(_State.APPLIED, theirs: 1, at: 1),
          _point(_State.KEPT, theirs: 2, at: 10),
        ],
        [
          _target('isaan', [
            _step(0, before: _percent(0, 5), after: _percent(0, 5)),
            _step(1, before: _percent(1, 10), after: _percent(1, 10)),
            _step(2, before: _percent(10, 20), after: _percent(10, 30)),
          ]),
        ],
      );
      await review(tester);
      expect(find.text('Another point is at this time'), findsNothing);
      expect(isOn(tester, 'rollout-pull-ok'), isTrue);
    });

    testWidgets('a point before one that has been applied says that it is', (
      tester,
    ) async {
      await start(tester);
      api.preview = _preview(
        [
          _point(_State.APPLIED, theirs: 0, at: 0),
          _point(_State.KEPT, theirs: 1, at: 5),
          _point(_State.APPLIED, theirs: 2, at: 8),
          _point(_State.KEPT, theirs: 3, at: 10),
        ],
        [
          _target('isaan', [
            _step(0, before: _percent(0, 5), after: _percent(0, 5)),
            _step(1, before: _percent(5, 10), after: _percent(5, 15)),
            _step(2, before: _percent(8, 20), after: _percent(8, 20)),
            _step(3, before: _percent(10, 30), after: _percent(10, 40)),
          ]),
        ],
      );
      await review(tester);
      expect(
        find.text('This is before a point that has been applied'),
        findsOneWidget,
      );
      expect(find.text('Another point is at this time'), findsNothing);
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);

      await move(tester, 'Point 2', 9);
      expect(
        find.text('This is before a point that has been applied'),
        findsNothing,
      );
      expect(isOn(tester, 'rollout-pull-ok'), isTrue);
    });

    testWidgets('a match can bring a point to a time they chose', (
      tester,
    ) async {
      await start(tester);
      api.preview = _preview(
        [
          _point(_State.APPLIED, theirs: 0, at: 0),
          _point(_State.KEPT, theirs: 1, at: 10),
          _point(_State.NEW_, theirs: 2, at: 11),
        ],
        [
          _target('isaan', [
            _step(0, before: _percent(0, 5), after: _percent(0, 5)),
            _step(1, before: _percent(10, 5), after: _percent(10, 6)),
          ]),
          _target(
            'tofu',
            [_step(2, after: _percent(11, 50))],
            change: _Change.NEW_,
            candidates: ['tofu'],
          ),
        ],
      );
      await review(tester);
      await move(tester, 'Point 2', 11);
      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-tofu'));
      // each of the two says so, and what they chose is still there
      expect(find.text('Another point is at this time'), findsNWidgets(2));
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);

      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-leave-out'));
      expect(find.text('Another point is at this time'), findsNothing);
      expect(isOn(tester, 'rollout-pull-ok'), isTrue);

      await tap(tester, _byId('rollout-match-kwong_pastry-tofu-tofu'));
      await move(tester, 'Point 3', 14);
      expect(find.text('Another point is at this time'), findsNothing);
      await tap(tester, _byId('rollout-pull-ok'));
      expect(
        {for (final t in api.pulled.single.times!) t.at},
        {_at(11), _at(14)},
      );
    });

    testWidgets('times that can\'t be used any more are forgotten', (
      tester,
    ) async {
      await start(tester);
      await review(tester);
      await move(tester, 'Point 2', 12);
      await move(tester, 'Point 3', 15);
      await move(tester, 'Point 4', 25);
      ScheduledRolloutPullPreview now(int version) => _preview(
        [
          // the first has been applied, and there is something else where the second was put
          _point(_State.APPLIED, theirs: 1, at: 10),
          _point(_State.NEW_, theirs: 2, at: 11),
          _point(_State.KEPT, theirs: 4, at: 15),
          _point(_State.KEPT, theirs: 3, at: 20),
        ],
        [
          _target('isaan', [
            _step(0, before: _percent(10, 25), after: _percent(10, 25)),
            _step(1, after: _percent(11, 75)),
            _step(2, before: _percent(15, 80), after: _percent(15, 85)),
            _step(3, before: _percent(20, 100), after: _percent(20, 100)),
          ]),
        ],
        version: version,
      );
      api.preview = now(5);
      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      await tap(tester, _byId('rollout-pull-ok'));
      await tester.pump();
      api.refuse = null;
      await tap(tester, _byId('rollout-pull-ok'));
      expect(
        [for (final t in api.pulled.last.times!) (t.upstreamAt, t.at)],
        [(_at(3), _at(25))],
      );
      // and the one that was applied isn't brought back if it is to come again
      api.preview = _usual(version: 6);
      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      await tap(tester, _byId('rollout-pull-ok'));
      await tester.pump();
      api.refuse = null;
      await tap(tester, _byId('rollout-pull-ok'));
      expect(
        [for (final t in api.pulled.last.times!) (t.upstreamAt, t.at)],
        [(_at(3), _at(25))],
      );
    });

    testWidgets('a time is forgotten if another goes back to it', (
      tester,
    ) async {
      await start(tester);
      ScheduledRolloutPullPreview two({bool more = false}) => _preview(
        [
          _point(_State.KEPT, theirs: 1, at: 10),
          if (more) _point(_State.NEW_, theirs: 2, at: 12),
          _point(_State.KEPT, theirs: 3, at: 20),
        ],
        [
          _target('isaan', [
            for (final i in [0, 1, if (more) 2])
              _step(i, after: _percent(i, i)),
          ]),
        ],
        version: more ? 5 : 4,
      );
      api.preview = two();
      await review(tester);
      await move(tester, 'Point 2', 12);
      await move(tester, 'Point 1', 20);
      api.preview = two(more: true);
      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      await tap(tester, _byId('rollout-pull-ok'));
      await tester.pump();
      expect(api.pulled.single.times, hasLength(2));
      api.refuse = null;
      await tap(tester, _byId('rollout-pull-ok'));
      expect(api.pulled.last.times, isEmpty);
    });

    testWidgets('one that was unlinked meanwhile is only looked at', (
      tester,
    ) async {
      await start(tester);
      await review(tester);
      api.refuse = ApiException(404, '');
      api.links = ScheduledRolloutLinks(copies: []);
      await tap(tester, _byId('rollout-pull-ok'));
      await tester.pump();
      expect(opened, isA<RolloutEdit>());
      expect(client.errors, isEmpty);
    });

    testWidgets('someone who has left while it is pulled is left alone', (
      tester,
    ) async {
      await start(tester);
      await review(tester);
      final slow = api.slow = Completer();
      await tap(tester, _byId('rollout-pull-ok'));
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);
      bloc.close();
      slow.complete();
      await tester.pump();
      await tester.pump();
      expect(opened, isNull);
    });

    testWidgets('why it was refused is said', (tester) async {
      await start(tester);
      await review(tester);
      api.refuse = _refused(
        ScheduledRolloutRefusalCode.POINT_IN_PAST,
        'Point 2 has gone by',
      );
      await tap(tester, _byId('rollout-pull-ok'));
      expect(find.text('Point 2 has gone by'), findsOneWidget);
      expect(find.text('Something has changed'), findsNothing);
      expect(isOn(tester, 'rollout-pull-ok'), isTrue);
    });

    testWidgets('nothing can be pulled to one that has completed since', (
      tester,
    ) async {
      await start(tester);
      api.copy = _copy(status: ScheduledRolloutStatus.COMPLETED);
      await review(tester);
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);
      expect(find.textContaining("can't be changed now"), findsOneWidget);
    });

    testWidgets('there has to be something left for it to do', (tester) async {
      await start(tester);
      api.preview = _preview(
        [_point(_State.REMOVED, at: 1)],
        [
          _target('isaan', [
            _step(0, before: _percent(1, 5)),
          ], change: _Change.REMOVED),
        ],
      );
      await review(tester);
      expect(_said('Removed, was 5%'), findsOneWidget);
      expect(find.text('Removed, was point 1'), findsOneWidget);
      expect(find.text('No longer changed'), findsOneWidget);
      expect(isOn(tester, 'rollout-pull-ok'), isFalse);
    });

    testWidgets('one it can\'t see the original of is only looked at', (
      tester,
    ) async {
      await start(tester);
      api.links = ScheduledRolloutLinks(
        upstream: ScheduledRolloutLinked(),
        copies: [],
      );
      await bloc.reviewPull(api.copy);
      await tester.pump();
      expect(opened, isA<RolloutEdit>());
      expect(api.previews, 0);
    });

    testWidgets('the changes can be skipped', (tester) async {
      await start(tester);
      await review(tester);
      await tap(tester, _byId('rollout-pull-skip'));

      expect(find.textContaining('uni keeps its own version'), findsOneWidget);
      await confirm(tester);
      expect(api.did, ['skip 9']);
      expect(client.overlay.value, isNull);
      expect(opened, isA<RolloutEdit>());
    });

    testWidgets('a refused skip stays on the review, as it is now', (
      tester,
    ) async {
      await start(tester);
      await review(tester);
      await tap(tester, _byId('rollout-pull-skip'));
      api.refuse = _refused(ScheduledRolloutRefusalCode.STATUS, 'no');
      await confirm(tester);
      expect(find.text('no'), findsOneWidget);
      expect(opened, isA<RolloutPulling>());
      expect(find.text('Something has changed'), findsNothing);

      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      api.preview = _usual(revision: 10);
      await confirm(tester);
      expect(opened, isA<RolloutPulling>());
      expect(find.text('Something has changed'), findsOneWidget);
      // it was about skipping what they had been shown, so it has gone
      expect(client.overlay.value, isNull);
      api.refuse = null;
      await tap(tester, _byId('rollout-pull-skip'));
      await confirm(tester);
      expect(api.did.last, 'skip 10');
      expect(opened, isA<RolloutEdit>());
    });

    testWidgets('someone who has left while it is skipped is left alone', (
      tester,
    ) async {
      await start(tester);
      for (final refused in [false, true]) {
        await review(tester);
        await tap(tester, _byId('rollout-pull-skip'));
        final slow = api.slowSkip = Completer();
        await confirm(tester);
        client.removeOverlay();
        bloc.close();
        await tester.pumpWidget(const SizedBox());
        final looked = api.previews;
        if (refused) api.refuse = ApiException(404, '');
        slow.complete();
        await tester.pump();
        await tester.pump();
        expect(opened, isNull);
        expect(api.previews, looked);
      }
    });
  });

  group('one that is running', () {
    Future<void> running(WidgetTester tester) async {
      await start(tester);
      api.copy = _copy(
        status: ScheduledRolloutStatus.RUNNING,
        positionAt: _at(0),
        next: _at(10),
      );
      await review(tester);
      expect(find.textContaining('so it is paused first'), findsOneWidget);
      await tap(tester, _byId('rollout-pull-ok'));
      expect(api.did, isEmpty);
    }

    testWidgets('it is paused with the pull, as it was reviewed', (
      tester,
    ) async {
      await running(tester);
      expect(find.textContaining(pointText(_at(10))), findsWidgets);
      await confirm(tester);
      expect(client.overlay.value, isNull);
      // the server does both or neither, so that nobody can change it in between
      expect(api.did, ['pull']);
      expect([api.pulled.single.pause, api.pulled.single.version], [true, 4]);
    });

    testWidgets('it is looked at again if it has changed since', (
      tester,
    ) async {
      await running(tester);
      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      api.preview = _usual(version: 5);
      await confirm(tester);
      await tester.pump();
      expect(find.text('Something has changed'), findsOneWidget);
      expect(find.text('Pause and pull'), findsOneWidget);
      api.refuse = null;
      await tap(tester, _byId('rollout-pull-ok'));
      await confirm(tester);
      expect(api.pulled.last.version, 5);
    });

    testWidgets('it says why it couldn\'t be pulled to, and is still running', (
      tester,
    ) async {
      await running(tester);
      api.refuse = _refused(ScheduledRolloutRefusalCode.POINT_IN_PAST, 'gone');
      await confirm(tester);
      expect(find.text('gone'), findsOneWidget);
      expect(find.text('Pause and pull'), findsOneWidget);
      expect(find.text('Something has changed'), findsNothing);
    });
  });

  group('its page', () {
    Future<void> view(WidgetTester tester) async {
      final edit = await bloc.latest('copy');
      await show(
        tester,
        RolloutViewer(bloc: bloc, edit: edit, now: () => _at(1)),
      );
      await tester.pump();
      addTearDown(() => tester.pumpWidget(const SizedBox()));
    }

    testWidgets('a copy says that its original has changed', (tester) async {
      await start(tester);
      await view(tester);
      expect(find.text('The original in isaan has changed'), findsOneWidget);
      expect(
        find.textContaining(
          'Last updated by Lingling Kwong, ${pointText(_at(-5))}. '
          'What differs: 1 percentage and 1 new point.',
        ),
        findsOneWidget,
      );
      expect(find.text('Changes to pull'), findsOneWidget);
      await tap(tester, _byId('rollout-pull-review'));
      expect(opened, isA<RolloutPulling>());
    });

    testWidgets('skipping goes on looking at it, with nothing to pull', (
      tester,
    ) async {
      await start(tester);
      await view(tester);
      await tap(tester, _byId('rollout-pull-skip'));
      api.links = ScheduledRolloutLinks(
        upstream: _linked(changes: false),
        copies: [],
      );
      await confirm(tester);
      await tester.pump();
      await tester.pump();
      expect(api.did, ['skip 9']);
      expect(find.text('The original in isaan has changed'), findsNothing);
      expect(find.text('Up to date'), findsOneWidget);
    });

    testWidgets('a refusal to skip is said in the dialog', (tester) async {
      await start(tester);
      await view(tester);
      await tap(tester, _byId('rollout-pull-skip'));
      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'too old');
      await confirm(tester);
      expect(find.text('too old'), findsOneWidget);
      expect(client.overlay.value, isNotNull);
    });

    testWidgets('only the differences that are shown can be skipped', (
      tester,
    ) async {
      await start(tester);
      await view(tester);
      expect(find.textContaining('What differs'), findsOneWidget);
      // the original changes again, and what differs can't be read
      api.links = ScheduledRolloutLinks(
        upstream: _linked()..revision = 10,
        copies: [],
      );
      api.refusePreview = Exception('chago');
      await tester.pump(RolloutViewer.idle);
      await tester.pump();
      await tester.pump();
      expect(find.byType(RolloutPullBanner), findsOneWidget);
      expect(find.textContaining('What differs'), findsNothing);
      expect(isOn(tester, 'rollout-pull-skip'), isFalse);

      api.refusePreview = null;
      // it changes once more after the links are read
      api.preview = _usual(revision: 11);
      await tester.pump(RolloutViewer.idle);
      await tester.pump();
      await tester.pump();
      expect(find.textContaining('What differs'), findsOneWidget);
      await tap(tester, _byId('rollout-pull-skip'));
      await confirm(tester);
      expect(api.did, ['skip 11']);
    });

    testWidgets('what differs is only read again when something changes', (
      tester,
    ) async {
      await start(tester);
      await view(tester);
      Future<void> look() async {
        await tester.pump(RolloutViewer.idle);
        await tester.pump();
        await tester.pump();
      }

      expect(api.previews, 1);
      await look();
      expect(api.previews, 1);
      expect(find.textContaining('What differs'), findsOneWidget);
      // the original changes
      api.links = ScheduledRolloutLinks(
        upstream: _linked()..revision = 10,
        copies: [],
      );
      api.preview = _usual(revision: 10);
      await look();
      expect(api.previews, 2);
      // the copy does
      api.copy = _copy(version: 5);
      api.preview = _usual(version: 5, revision: 10);
      await look();
      expect(api.previews, 3);
      await look();
      expect(api.previews, 3);
    });

    testWidgets('someone who can only look is told, and not asked', (
      tester,
    ) async {
      await start(tester);
      api.copy = _copy(canEdit: false);
      await view(tester);
      expect(find.textContaining('Someone who can edit this'), findsOneWidget);
      expect(_byId('rollout-pull-review'), findsNothing);
      expect(_byId('rollout-pull-skip'), findsNothing);
      expect(_byId('rollout-unlink'), findsNothing);
      expect(api.previews, 0);
    });

    testWidgets('one that can\'t take changes any more isn\'t offered them', (
      tester,
    ) async {
      await start(tester);
      for (final copy in [
        _copy(status: ScheduledRolloutStatus.COMPLETED),
        _copy(archived: true),
      ]) {
        api.copy = copy;
        await view(tester);
        expect(find.text('Always Wonder'), findsOneWidget);
        expect(find.byType(RolloutPullBanner), findsNothing);
        expect(find.byType(RolloutPullTag), findsNothing);
      }
      // what is archived is history
      expect(_byId('rollout-unlink'), findsNothing);
    });

    testWidgets('it can be unlinked', (tester) async {
      await start(tester);
      await view(tester);
      await tap(tester, _byId('rollout-unlink'));

      expect(find.text('Unlink from isaan?'), findsOneWidget);
      expect(find.text('Keep the link'), findsOneWidget);
      expect(
        find.textContaining("can't pull changes from Always Wonder in isaan"),
        findsOneWidget,
      );
      await confirm(tester);
      await tester.pump();
      await tester.pump();
      expect(api.did, ['unlink']);
      expect(find.text('Linked rollouts'), findsNothing);
      expect(find.byType(RolloutPullBanner), findsNothing);
    });

    testWidgets('an original they can\'t see is not described', (tester) async {
      await start(tester);
      api.copy = _copy(seen: false);
      api.links = ScheduledRolloutLinks(
        upstream: ScheduledRolloutLinked(),
        copies: [],
      );
      await view(tester);
      expect(
        find.textContaining("in an environment you can't see"),
        findsOneWidget,
      );
      expect(find.byType(RolloutPullTag), findsNothing);
      await tap(tester, _byId('rollout-unlink'));

      expect(find.text('Unlink from the original?'), findsOneWidget);
      await confirm(tester);
      expect(api.did, ['unlink']);
    });

    testWidgets('an original lists its copies, and opens them', (tester) async {
      await start(tester);
      api.copy = _copy()..upstream = null;
      api.links = ScheduledRolloutLinks(
        copies: [
          _linked(id: 'a', name: 'Chago', owner: 'Orm Kornaphat'),
          _linked(id: 'b', name: 'Fiona', environment: 'uni', changes: false),
          _linked(
            id: 'c',
            name: 'Uni',
            status: ScheduledRolloutStatus.COMPLETED,
          ),
        ],
      );
      await view(tester);
      expect(find.textContaining('3 copies were made'), findsOneWidget);
      expect(find.text('Owner: Orm Kornaphat'), findsOneWidget);
      expect(find.text('Changes to pull'), findsOneWidget);
      expect(find.text('Up to date'), findsOneWidget);
      expect(find.text('Completed'), findsOneWidget);
      expect(_byId('rollout-unlink'), findsNothing);
      await tap(tester, find.text('Chago'));
      expect((opened! as RolloutEdit).draft.existing!.id, 'a');
      expect(bloc.environmentId, 'isaan');
    });

    testWidgets('its links are read again, and stay if they can\'t be', (
      tester,
    ) async {
      await start(tester);
      api.copy = _copy(changes: false);
      api.links = ScheduledRolloutLinks(
        upstream: _linked(changes: false),
        copies: [],
      );
      await view(tester);
      expect(find.byType(RolloutPullBanner), findsNothing);
      // the original changes, which doesn't change the copy's version
      api.copy = _copy();
      api.links = ScheduledRolloutLinks(upstream: _linked(), copies: []);
      await tester.pump(RolloutViewer.idle);
      await tester.pump();
      await tester.pump();
      expect(find.byType(RolloutPullBanner), findsOneWidget);
      expect(find.textContaining('What differs'), findsOneWidget);
      api.refuseLinks = Exception('chago');
      await tester.pump(RolloutViewer.idle);
      await tester.pump();
      expect(find.text('Linked rollouts'), findsOneWidget);
      expect(find.textContaining("couldn't be loaded"), findsNothing);
    });

    testWidgets('it says if its links can\'t be read', (tester) async {
      await start(tester);
      api.refuseLinks = Exception('chago');
      await view(tester);
      expect(find.textContaining("couldn't be loaded"), findsOneWidget);
    });
  });
}
