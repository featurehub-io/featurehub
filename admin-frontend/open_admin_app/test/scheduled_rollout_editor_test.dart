import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_actions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_editor.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_dialogs.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_player.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_track.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

final _ten = DateTime.utc(2027, 1, 4, 10);
DateTime _at(int hours) => _ten.add(Duration(hours: hours));

FeatureState _state(String value, int percentage) => FeatureState(value, [
  StrategyState(
    ScheduledRolloutTargetType.FV_INLINE,
    'isaan',
    name: 'isaan',
    percentage: percentage,
    value: 'char-siu',
  ),
]);

List<RolloutFrame> _frames(int points) {
  final frames = [
    RolloutFrame(null, {'fv': _state('tofu', 100000)}, const {}, const []),
  ];
  for (var i = 1; i <= points; i++) {
    frames.add(
      RolloutFrame(
        _at(i),
        {'fv': _state(i == points ? 'juad' : 'tofu', 100000 * (i + 1))},
        frames.last.states,
        const [],
      ),
    );
  }
  return frames;
}

Widget _app(Widget child) => MaterialApp(
  localizationsDelegates: AppLocalizations.localizationsDelegates,
  supportedLocales: AppLocalizations.supportedLocales,
  home: Scaffold(body: SingleChildScrollView(child: child)),
);

Widget _dialog(Widget child) => MaterialApp(
  localizationsDelegates: AppLocalizations.localizationsDelegates,
  supportedLocales: AppLocalizations.supportedLocales,
  home: Scaffold(body: child),
);

Widget _player(List<RolloutFrame> frames) =>
    _app(RolloutPlayer(frames: frames, features: const {'fv': 'Kwong Pastry'}));

class _Client implements ManagementRepositoryClientBloc {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

Environment _environment(String id, String name) => Environment(
  id: id,
  name: name,
  description: '',
  version: 1,
  applicationId: 'app',
  production: false,
);

class _Valley implements StreamValley {
  List<Environment> environments = [_environment('env', 'isaan')];
  final chosen = StreamController<String?>.broadcast();

  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      Stream.value(environments);

  @override
  Stream<String?> get currentEnvIdStream => chosen.stream;

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _ListClient extends _Client {
  final _valley = _Valley();
  final snackbars = <Widget?>[];

  @override
  void addSnackbar(Widget? content) => snackbars.add(content);

  @override
  StreamValley get streamValley => _valley;
}

class _ValleyClient extends _Client {
  final _Valley valley;

  _ValleyClient(this.valley);

  @override
  StreamValley get streamValley => valley;
}

class _Features implements EnvironmentFeatureServiceApi {
  @override
  Future<EnvironmentFeaturesResult> getFeaturesForEnvironment(
    String id, {
    String? filter,
    bool? includeFeatures,
    dynamic options,
  }) async => _edit().environment;

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Rollouts implements ScheduledRolloutServiceApi {
  ScheduledRollout rollout;
  int lists = 0;

  _Rollouts(this.rollout);

  int created = 0;
  int updated = 0;

  /// what is asked about one of these, or listed for that environment, waits
  final slow = <String, Completer<void>>{};

  /// the ones other than [rollout]
  final others = <String, ScheduledRollout>{};
  Object? refuseToEnable;
  final previewed = <ScheduledRolloutPreviewRequest>[];

  @override
  Future<ScheduledRolloutPreview> previewScheduledRollout(
    ScheduledRolloutPreviewRequest request, {
    dynamic options,
  }) async {
    previewed.add(request);
    return ScheduledRolloutPreview(
      featureValues: [
        for (final f in request.featureValues)
          ScheduledRolloutPreviewFeatureValue(
            featureValueId: f.featureValueId,
            featureKey: 'kwong_pastry',
            points: [
              for (final t in f.targets)
                for (final step in t.steps)
                  ScheduledRolloutPreviewPoint(
                    at: step.at,
                    value: 'juad',
                    strategies: [],
                    problems: [],
                  ),
            ],
          ),
      ],
    );
  }

  @override
  Future<ScheduledRollout> createScheduledRollout(
    String id,
    CreateScheduledRollout create, {
    dynamic options,
  }) async {
    created++;
    return rollout;
  }

  @override
  Future<ScheduledRollout> updateScheduledRollout(
    String id,
    UpdateScheduledRollout update, {
    dynamic options,
  }) async {
    updated++;
    await slow['save']?.future;
    return rollout;
  }

  @override
  Future<ScheduledRollout> enableScheduledRollout(
    String id,
    ScheduledRolloutVersion version, {
    dynamic options,
  }) async {
    await slow['enable']?.future;
    if (refuseToEnable != null) throw refuseToEnable!;
    return rollout;
  }

  @override
  Future<ScheduledRolloutList> listScheduledRollouts(
    String id, {
    bool? includeArchived,
    dynamic options,
  }) async {
    lists++;
    await slow[id]?.future;
    return ScheduledRolloutList(scheduledRollouts: [rollout]);
  }

  @override
  Future<ScheduledRollout> getScheduledRollout(
    String id, {
    dynamic options,
  }) async {
    await slow[id]?.future;
    return others[id] ?? rollout;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Groups implements FeatureGroupServiceApi {
  final List<FeatureGroupListGroup> groups;
  final pages = <int?>[];

  _Groups(this.groups);

  @override
  Future<FeatureGroupList> listFeatureGroups(
    String appId, {
    dynamic options,
    String? filter,
    int? max,
    int? page,
    SortOrder? sortOrder,
    String? environmentId,
  }) async {
    pages.add(page);
    return FeatureGroupList(
      count: groups.length,
      featureGroups: groups.skip(page! * max!).take(max).toList(),
    );
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

/// keeps the dialog it is given, to be shown on its own
class _Overlays extends _Client {
  WidgetBuilder? shown;
  int removed = 0;

  @override
  void removeOverlay() => removed++;

  @override
  void addOverlay(WidgetBuilder builder) => shown = builder;
}

class _Bloc implements ScheduledRolloutsBloc {
  _Bloc([ManagementRepositoryClientBloc? client])
    : mrClient = client ?? _Client();

  final asked = <ScheduledRolloutPreviewRequest>[];
  RolloutDraft? saved;
  bool? enabled;
  Object? refuse;
  Object? refusePreview;
  final caughtUp = <bool>[];

  /// what [latest] says, if not that it is as it was
  RolloutEdit? moved;

  /// The next preview waits for this.
  Completer<void>? slow;
  int looked = 0;

  @override
  Future<RolloutEdit> latest(String id) async {
    looked++;
    if (refuse != null) throw refuse!;
    return moved ?? _viewing(1);
  }

  @override
  Future<void> run(
    RolloutAction action,
    ScheduledRollout rollout, {
    bool catchUp = false,
  }) async {
    caughtUp.add(catchUp);
    await slow?.future;
    if (refuse != null) throw refuse!;
  }

  @override
  final ManagementRepositoryClientBloc mrClient;

  @override
  Future<ScheduledRolloutPreview> preview(
    ScheduledRolloutPreviewRequest request,
  ) async {
    asked.add(request);
    final wait = slow;
    slow = null;
    if (wait != null) await wait.future;
    if ((refusePreview ?? refuse) case final e?) throw e;
    return ScheduledRolloutPreview(
      featureValues: [
        ScheduledRolloutPreviewFeatureValue(
          featureValueId: 'fv',
          featureKey: 'kwong_pastry',
          points: [
            for (final step in request.featureValues.first.targets.first.steps)
              ScheduledRolloutPreviewPoint(
                at: step.at,
                value: 'juad',
                strategies: [],
                problems: [],
              ),
          ],
        ),
      ],
    );
  }

  @override
  Future<void> save(RolloutDraft draft, {bool enable = false}) async {
    if (refuse != null) throw refuse!;
    saved = draft;
    enabled = enable;
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

RolloutEdit _edit() {
  final feature = Feature(
    id: 'f',
    key: 'kwong_pastry',
    name: 'Kwong Pastry',
    valueType: FeatureValueType.STRING,
    version: 1,
  );
  final fv = FeatureValue(
    id: 'fv',
    key: 'kwong_pastry',
    locked: true,
    value: 'tofu',
  );
  final draft = RolloutDraft.create('env');
  draft.featureValues.add(DraftFeatureValue.from(fv, feature));
  draft.setStep(
    draft.featureValues.single.targets.first,
    _at(0),
    const DraftStep(setsValue: true, value: 'juad'),
  );
  return RolloutEdit(
    draft,
    EnvironmentFeaturesResult(
      features: [feature],
      featureValues: [fv],
      environments: [],
      applications: [],
    ),
  );
}

/// one that sets a value at each of three points, and has applied [applied] of them
RolloutEdit _viewing(
  int applied, {
  String? value,
  void Function(ScheduledRollout)? also,
}) {
  final feature = Feature(
    id: 'f',
    key: 'kwong_pastry',
    name: 'Kwong Pastry',
    valueType: FeatureValueType.STRING,
    version: 1,
  );
  const values = ['tofu', 'char-siu', 'isaan', 'juad'];
  final environment = EnvironmentFeaturesResult(
    features: [feature],
    featureValues: [
      FeatureValue(
        id: 'fv',
        key: 'kwong_pastry',
        locked: false,
        value: value ?? values[applied],
      ),
    ],
    environments: [],
    applications: [],
  );
  final rollout =
      _rollout(
          ScheduledRolloutStatus.RUNNING,
          positionAt: applied == 0 ? null : _at(applied - 1),
          nextPointAt: _at(applied),
        )
        ..version = applied
        ..points = [_at(0), _at(1), _at(2)]
        ..problems = [
          ScheduledRolloutProblem(
            code: ScheduledRolloutProblemCode.TARGET_LOCKED,
            featureKey: 'kwong_pastry',
            since: _ten,
          ),
        ];
  rollout.featureValues.single.targets = [
    ScheduledRolloutTarget(
      id: 't',
      type: ScheduledRolloutTargetType.FV_DEFAULT,
      state: ScheduledRolloutTargetState.OK,
      steps: [
        for (var i = 0; i < 3; i++)
          ScheduledRolloutStep(
            at: _at(i),
            value: ScheduledRolloutValueChange(set_: values[i + 1]),
          ),
      ],
    ),
  ];
  also?.call(rollout);
  return RolloutEdit(
    RolloutDraft.edit(rollout, environment),
    environment,
    viewing: true,
    environmentName: 'khon kaen',
  );
}

FeatureGroupListGroup _group(String id, String feature) =>
    FeatureGroupListGroup(
      id: id,
      order: 1,
      name: id,
      description: '',
      environmentName: 'isaan',
      environmentId: 'env',
      version: 1,
      hasStrategy: false,
      features: [FeatureGroupListFeature(key: feature)],
    );

/// sets the value a feature group gives the feature
ScheduledRolloutTarget _groupTarget(String id, String name) =>
    ScheduledRolloutTarget(
      id: 't-$id',
      type: ScheduledRolloutTargetType.FG_VALUE,
      strategyRef: id,
      strategyName: name,
      state: ScheduledRolloutTargetState.OK,
      steps: [
        ScheduledRolloutStep(
          at: _at(0),
          value: ScheduledRolloutValueChange(set_: 'juad'),
        ),
      ],
    );

ApiException _refused(int code, String message) => ApiException(
  code,
  jsonEncode(
    ScheduledRolloutRefusal(
      reasons: [
        ScheduledRolloutRefusalReason(
          code: ScheduledRolloutRefusalCode.INVALID,
          message: message,
        ),
      ],
    ).toJson(),
  ),
);

ScheduledRollout _rollout(
  ScheduledRolloutStatus status, {
  bool canEdit = true,
  bool outstanding = false,
  DateTime? archivedAt,
  DateTime? positionAt,
  DateTime? nextPointAt,
}) => ScheduledRollout(
  id: 'r',
  version: 1,
  environmentId: 'env',
  applicationId: 'app',
  name: 'Always Wonder',
  timeZone: 'Asia/Bangkok',
  status: status,
  points: [_at(0), _at(1)],
  positionAt: positionAt,
  nextPointAt: nextPointAt,
  archivedAt: archivedAt,
  problems: [],
  canEdit: canEdit,
  whenCreated: _ten,
  whenUpdated: _ten,
  featureValues: [
    ScheduledRolloutFeatureValue(
      featureValueId: 'fv',
      featureId: 'f',
      featureKey: 'kwong_pastry',
      outstanding: outstanding,
      unlock: false,
      relockAtEnd: false,
      targets: [],
    ),
  ],
);

void main() {
  group('the player', () {
    testWidgets('scrubbing shows what is served at each point', (tester) async {
      await tester.pumpWidget(_player(_frames(3)));
      expect(find.text('Now'), findsOneWidget);
      expect(find.text('10%'), findsOneWidget);
      expect(find.text('tofu'), findsOneWidget);

      final slider = tester.getRect(find.byType(Slider));
      await tester.dragFrom(
        slider.centerLeft + const Offset(24, 0),
        Offset(slider.width, 0),
      );
      await tester.pumpAndSettle();
      expect(find.text('40%'), findsOneWidget);
      expect(find.text('juad'), findsOneWidget);
      expect(find.textContaining('Point 3 of 3'), findsOneWidget);
    });

    testWidgets('marks only what a point changes', (tester) async {
      await tester.pumpWidget(_player(_frames(2)));
      expect(find.byIcon(Icons.change_circle_outlined), findsNothing);
      await tester.tap(find.byTooltip('Next point'));
      await tester.pumpAndSettle();
      expect(find.byIcon(Icons.change_circle_outlined), findsOneWidget);
      await tester.tap(find.byTooltip('Next point'));
      await tester.pumpAndSettle();
      expect(find.byIcon(Icons.change_circle_outlined), findsNWidgets(2));
    });

    testWidgets('plays to the end, stops, and plays again from the start', (
      tester,
    ) async {
      await tester.pumpWidget(_player(_frames(2)));
      await tester.tap(find.byTooltip('Play'));
      await tester.pump(RolloutPlayer.pace);
      expect(find.textContaining('Point 1 of 2'), findsOneWidget);
      await tester.pump(RolloutPlayer.pace);
      expect(find.textContaining('Point 2 of 2'), findsOneWidget);
      expect(find.byTooltip('Play'), findsOneWidget);

      await tester.tap(find.byTooltip('Play'));
      await tester.pump();
      expect(find.text('Now'), findsOneWidget);
      await tester.tap(find.byTooltip('Stop playing'));
      await tester.pump(RolloutPlayer.pace * 3);
      expect(find.text('Now'), findsOneWidget);
    });

    testWidgets('the bar moves to its new percentage, and the text is never '
        'in between', (tester) async {
      await tester.pumpWidget(_player(_frames(1)));
      double share() => tester
          .widget<LinearProgressIndicator>(find.byType(LinearProgressIndicator))
          .value!;
      expect(share(), 0.1);
      await tester.tap(find.byTooltip('Next point'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 200));
      expect(share(), allOf(greaterThan(0.1), lessThan(0.2)));
      expect(find.text('20%'), findsOneWidget);
      await tester.pumpAndSettle();
      expect(share(), 0.2);
    });

    testWidgets('nothing is animated for someone who has asked for that', (
      tester,
    ) async {
      await tester.pumpWidget(
        MediaQuery(
          data: const MediaQueryData(
            disableAnimations: true,
            size: Size(800, 600),
          ),
          child: _player(_frames(1)),
        ),
      );
      await tester.tap(find.byTooltip('Next point'));
      await tester.pump();
      await tester.pump();
      expect(
        tester
            .widget<LinearProgressIndicator>(
              find.byType(LinearProgressIndicator),
            )
            .value,
        0.2,
      );
    });

    testWidgets(
      'taking away the point being looked at shows the last one left',
      (tester) async {
        await tester.pumpWidget(_player(_frames(3)));
        for (var i = 0; i < 3; i++) {
          await tester.tap(find.byTooltip('Next point'));
          await tester.pump();
        }
        await tester.pumpWidget(_player(_frames(1)));
        expect(tester.takeException(), isNull);
        expect(find.textContaining('Point 1 of 1'), findsOneWidget);
        await tester.pumpWidget(_player(_frames(0)));
        expect(find.text('Now'), findsOneWidget);
        expect(tester.widget<Slider>(find.byType(Slider)).onChanged, isNull);
      },
    );

    testWidgets('a screen reader hears the point, not a number', (
      tester,
    ) async {
      final semantics = tester.ensureSemantics();
      await tester.pumpWidget(_player(_frames(2)));
      expect(
        tester.getSemantics(find.byType(Slider)),
        isSemantics(
          isSlider: true,
          value: 'Now',
          identifier: 'rollout-scrubber',
          hasIncreaseAction: true,
        ),
      );
      semantics.dispose();
    });
  });

  group('looking at one', () {
    RolloutTrack track(WidgetTester tester) =>
        tester.widget<RolloutTrack>(find.byType(RolloutTrack));
    int handle(WidgetTester tester) => track(tester).index;

    Future<void> goTo(WidgetTester tester, int stop) async {
      track(tester).onChanged!(stop);
      await tester.pumpAndSettle();
    }

    Future<void> show(
      WidgetTester tester,
      _Bloc bloc,
      RolloutEdit edit, {
      DateTime Function()? now,
      bool still = false,
    }) async {
      tester.view.physicalSize = const Size(1600, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      await tester.pumpWidget(
        _app(
          MediaQuery(
            data: MediaQueryData(disableAnimations: still),
            child: RolloutViewer(
              bloc: bloc,
              edit: edit,
              now: now ?? DateTime.now,
            ),
          ),
        ),
      );
    }

    Future<void> look(WidgetTester tester) async {
      await tester.pump(RolloutViewer.idle);
      await tester.pumpAndSettle();
    }

    /// what the row of the table that starts with [what] says, after that
    List<String> row(WidgetTester tester, String what) {
      final table = tester.widget<Table>(find.byType(Table));
      for (final r in table.children) {
        final texts = [
          for (final cell in r.children)
            tester
                .widgetList<Text>(
                  find.descendant(
                    of: find.byWidget(cell),
                    matching: find.byType(Text),
                  ),
                )
                .map((t) => t.data!)
                .join(),
        ];
        if (texts[1] == what) return texts.sublist(2);
      }
      throw StateError('no $what');
    }

    final marks = find.byIcon(Icons.change_circle_outlined);

    testWidgets('starts at the point it is at, and compares others with now', (
      tester,
    ) async {
      await show(tester, _Bloc(), _viewing(2));
      await tester.pumpAndSettle();
      expect(handle(tester), 2);
      expect(track(tester).says(2), contains('Point 2 of 3'));
      expect(track(tester).says(2), contains('(now)'));
      expect(row(tester, 'Default value'), ['isaan', 'isaan']);
      expect(marks, findsNothing);
      expect(find.text('Running'), findsOneWidget);
      expect(find.textContaining('kwong_pastry is locked'), findsOneWidget);
      expect(find.byType(TextField), findsNothing);

      await goTo(tester, 1);
      expect(
        find.text('At Point 1, khon kaen was due to serve'),
        findsOneWidget,
      );
      expect(row(tester, 'Default value'), ['isaan', 'char-siu']);
      expect(marks, findsOneWidget);

      await goTo(tester, 3);
      expect(find.text('At Point 3, khon kaen will serve'), findsOneWidget);
      expect(row(tester, 'Default value'), ['isaan', 'juad']);

      // nothing says what it was, so it isn't said to differ
      await goTo(tester, 0);
      expect(row(tester, 'Default value'), ['isaan', 'Not known']);
      expect(marks, findsNothing);

      await tester.tap(find.text('Back to now'));
      await tester.pumpAndSettle();
      expect(handle(tester), 2);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('starts with how things are when nothing has been applied', (
      tester,
    ) async {
      await show(tester, _Bloc(), _viewing(0));
      await tester.pumpAndSettle();
      expect(handle(tester), 0);
      expect(row(tester, 'Default value'), ['tofu', 'tofu']);
      expect(find.text('Now, khon kaen serves'), findsOneWidget);
      await goTo(tester, 1);
      expect(row(tester, 'Default value'), ['tofu', 'juad']);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('shows two strategies with the same name', (tester) async {
      final edit = _viewing(1);
      final fv = edit.draft.featureValues.single;
      const ling = ScheduledRolloutTargetType.FV_INLINE;
      final draft = edit.draft.featureValues
        ..[0] = DraftFeatureValue(
          id: fv.id,
          key: fv.key,
          name: fv.name,
          type: fv.type,
          locked: false,
          now: const FeatureState('tofu', [
            StrategyState(ling, 'a', name: 'ling', percentage: 250000),
            StrategyState(ling, 'b', name: 'ling', percentage: 500000),
          ]),
          targets: fv.targets,
        );
      expect(draft, hasLength(1));
      await show(tester, _Bloc(), edit);
      await tester.pumpAndSettle();
      expect(find.text('Strategy ling'), findsNWidgets(2));
      expect(tester.takeException(), isNull);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('plays through to the end', (tester) async {
      await show(tester, _Bloc(), _viewing(1));
      await tester.pumpAndSettle();
      await tester.tap(find.byTooltip('Play'));
      await tester.pump(RolloutPlayer.pace);
      expect(handle(tester), 2);
      await tester.pump(RolloutPlayer.pace);
      expect(handle(tester), 3);
      expect(find.byTooltip('Play'), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('moves on by itself when the next point is applied', (
      tester,
    ) async {
      final bloc = _Bloc();
      await show(tester, bloc, _viewing(1));
      await tester.pumpAndSettle();
      expect(handle(tester), 1);

      bloc.moved = _viewing(2);
      await look(tester);
      expect(bloc.looked, 1);
      expect(handle(tester), 2);
      expect(row(tester, 'Default value').first, 'isaan');

      // someone looking at another point is left there
      await goTo(tester, 1);
      bloc.moved = _viewing(3);
      await look(tester);
      expect(handle(tester), 1);
      expect(track(tester).now, 3);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('does not go back when an older preview is answered last', (
      tester,
    ) async {
      final first = Completer<void>();
      final bloc = _Bloc()..slow = first;
      await show(tester, bloc, _viewing(1));
      bloc.moved = _viewing(2);
      await look(tester);
      expect(handle(tester), 2);

      first.complete();
      await tester.pumpAndSettle();
      expect(bloc.asked, hasLength(2));
      expect(handle(tester), 2);
      expect(row(tester, 'Default value').first, 'isaan');
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('keeps what it has when it can not be refreshed, and stops '
        'looking once it is closed', (tester) async {
      final bloc = _Bloc();
      await show(tester, bloc, _viewing(1));
      await tester.pumpAndSettle();
      bloc.refuse = ApiException(503, 'gone');
      await look(tester);
      expect(find.textContaining('may be out of date'), findsOneWidget);
      expect(handle(tester), 1);

      bloc.refuse = null;
      await look(tester);
      expect(find.textContaining('may be out of date'), findsNothing);

      await tester.pumpWidget(const SizedBox());
      final looked = bloc.looked;
      await tester.pump(RolloutViewer.idle * 3);
      expect(bloc.looked, looked);
    });

    testWidgets('does not make up a point that can not be previewed, and asks '
        'again', (tester) async {
      final bloc = _Bloc()..refusePreview = ApiException(503, 'gone');
      await show(tester, bloc, _viewing(1));
      await tester.pumpAndSettle();
      await goTo(tester, 2);
      expect(row(tester, 'Default value'), ['char-siu', 'Not known']);

      bloc.refusePreview = null;
      await look(tester);
      expect(row(tester, 'Default value'), ['char-siu', 'juad']);

      // and not once it is known
      final asked = bloc.asked.length;
      await look(tester);
      expect(bloc.asked, hasLength(asked));
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('says what something else has changed since', (tester) async {
      final bloc = _Bloc();
      await show(tester, bloc, _viewing(1));
      await tester.pumpAndSettle();
      expect(find.textContaining('has been changed since'), findsNothing);

      bloc.moved = _viewing(1, value: 'abu chicken kwong');
      await look(tester);
      expect(row(tester, 'Default value'), ['abu chicken kwong', 'char-siu']);
      expect(
        find.text(
          'kwong_pastry: Default value has been changed since this rollout '
          'set it to char-siu. Point 2 changes it again.',
        ),
        findsOneWidget,
      );

      bloc.moved = _viewing(3, value: 'abu chicken kwong');
      await look(tester);
      expect(find.textContaining('No later point changes it'), findsOneWidget);

      // it isn't someone's change when it is this that has still to make it
      bloc.moved = _viewing(
        2,
        value: 'tofu',
        also: (r) => r.featureValues.single.outstanding = true,
      );
      await look(tester);
      expect(find.textContaining('has been changed since'), findsNothing);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('says a later point changes it again only if it will', (
      tester,
    ) async {
      final bloc = _Bloc();
      await show(tester, bloc, _viewing(1));
      await tester.pumpAndSettle();
      String said() => tester
          .widget<Text>(find.textContaining('has been changed since'))
          .data!;

      for (final status in [
        ScheduledRolloutStatus.PAUSED,
        ScheduledRolloutStatus.CANCELLED,
      ]) {
        bloc.moved = _viewing(
          1,
          value: 'abu chicken kwong',
          // a new version each time, so it is shown
          also: (r) => r
            ..status = status
            ..version = 3 + status.index,
        );
        await look(tester);
        expect(
          said(),
          endsWith(
            'Point 2 would change it again if the rollout is resumed.',
          ),
          reason: '$status',
        );
      }

      bloc.moved = _viewing(
        1,
        value: 'abu chicken kwong',
        // a new version, as archiving it is a change to it
        also: (r) => r
          ..status = ScheduledRolloutStatus.CANCELLED
          ..archivedAt = _at(3)
          ..version = 5,
      );
      await look(tester);
      expect(
        said(),
        endsWith("The rollout won't change it again, so it stays as it is."),
      );
      await tester.pumpWidget(const SizedBox());
    });

    /// at point 1 of 3, with a strategy that is to [set] to 20% serving tofu there, and is as [now] now
    RolloutEdit strategy(
      StrategyState now, {
      required Map<DateTime, DraftStep> steps,
    }) {
      final edit = _viewing(1);
      final was = edit.draft.featureValues.single;
      edit.draft.featureValues[0] = DraftFeatureValue(
        id: was.id,
        key: was.key,
        name: was.name,
        type: was.type,
        locked: false,
        now: FeatureState('char-siu', [now]),
        targets: [...was.targets, DraftTarget(now.type, now.ref, name: 'ling', steps: steps)],
      );
      return edit;
    }

    testWidgets('says a later point changes again only what that point sets', (
      tester,
    ) async {
      const twenty = DraftStep(
        setsValue: true,
        value: 'juad',
        setsPercentage: true,
        percentage: 200000,
      );
      const inline = ScheduledRolloutTargetType.FV_INLINE;
      String said() => tester
          .widget<Text>(find.textContaining('has been changed since'))
          .data!;

      // only the value is something else's, and point 2 sets only the percentage
      await show(
        tester,
        _Bloc(),
        strategy(
          const StrategyState(inline, 'ling', name: 'ling', percentage: 200000, value: 'tofu'),
          steps: {
            _at(0): twenty,
            _at(1): const DraftStep(setsPercentage: true, percentage: 400000),
          },
        ),
      );
      await tester.pumpAndSettle();
      expect(said(), contains('set it to juad. No later point changes it'));
      await tester.pumpWidget(const SizedBox());

      // point 3 does set the value
      await show(
        tester,
        _Bloc(),
        strategy(
          const StrategyState(inline, 'ling', name: 'ling', percentage: 200000, value: 'tofu'),
          steps: {
            _at(0): twenty,
            _at(1): const DraftStep(setsPercentage: true, percentage: 400000),
            _at(2): const DraftStep(setsValue: true, value: 'uni'),
          },
        ),
      );
      await tester.pumpAndSettle();
      expect(said(), endsWith('set it to juad. Point 3 changes it again.'));
      await tester.pumpWidget(const SizedBox());

      // both are something else's, and each is changed again at its own point
      await show(
        tester,
        _Bloc(),
        strategy(
          const StrategyState(inline, 'ling', name: 'ling', percentage: 500000, value: 'tofu'),
          steps: {
            _at(0): twenty,
            _at(1): const DraftStep(setsPercentage: true, percentage: 400000),
          },
        ),
      );
      await tester.pumpAndSettle();
      expect(find.textContaining('has been changed since'), findsNWidgets(2));
      expect(
        find.textContaining('set it to 20%. Point 2 changes it again.'),
        findsOneWidget,
      );
      expect(
        find.textContaining('set it to juad. No later point changes it'),
        findsOneWidget,
      );
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('two values shown in the same words are still different', (
      tester,
    ) async {
      // point 1 set an empty text, and it has been set since to the words that shows as
      final bloc = _Bloc();
      final edit = _viewing(1, value: '(empty)');
      final steps = edit.draft.featureValues.single.targets.first.steps;
      steps[_at(0)] = const DraftStep(setsValue: true, value: '');
      await show(tester, bloc, edit);
      await tester.pumpAndSettle();
      expect(row(tester, 'Default value'), ['(empty)', '(empty)']);
      expect(marks, findsOneWidget);
      expect(find.textContaining('has been changed since'), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('a value a step back left as a later point set it has not '
        'been changed since', (tester) async {
      final bloc = _Bloc();
      // stepped back to point 1 from point 2, which set isaan: a step back that kept it (it was locked, say)
      void paused(ScheduledRollout r) => r
        ..status = ScheduledRolloutStatus.PAUSED
        ..pauseReason = ScheduledRolloutPauseReason.STEPPED_BACK;
      final now = _at(1).add(const Duration(minutes: 30));
      await show(
        tester,
        bloc,
        _viewing(1, value: 'isaan', also: paused),
        now: () => now,
      );
      await tester.pumpAndSettle();
      expect(row(tester, 'Default value').first, 'isaan');
      expect(find.textContaining('has been changed since'), findsNothing);

      // something else that changed it still is
      bloc.moved = _viewing(1, value: 'abu chicken kwong', also: paused);
      await look(tester);
      expect(find.textContaining('has been changed since'), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('a value someone set to what a point it was paused before sets '
        'has been changed since', (tester) async {
      final bloc = _Bloc();
      // paused by a person after point 1, and point 2, which sets isaan, has gone by: no step back left it
      await show(
        tester,
        bloc,
        _viewing(
          1,
          value: 'isaan',
          also: (r) => r
            ..status = ScheduledRolloutStatus.PAUSED
            ..pauseReason = ScheduledRolloutPauseReason.USER,
        ),
        now: () => _at(1).add(const Duration(minutes: 30)),
      );
      await tester.pumpAndSettle();
      expect(find.textContaining('has been changed since'), findsOneWidget);
      await tester.pumpWidget(const SizedBox());
    });

    test('says how long ago it was checked in seconds, then minutes, then '
        'hours', () {
      final l10n = lookupAppLocalizations(const Locale('en'));
      String said(Duration ago) => checkedText(l10n, ago);
      expect(said(const Duration(seconds: 5)), 'Checked with the server just now');
      expect(
        said(const Duration(seconds: 47)),
        'Checked with the server 40 seconds ago',
      );
      expect(
        said(const Duration(seconds: 90)),
        'Checked with the server a minute ago',
      );
      expect(
        said(const Duration(minutes: 59, seconds: 59)),
        'Checked with the server 59 minutes ago',
      );
      expect(
        said(const Duration(hours: 1)),
        'Checked with the server an hour ago',
      );
      expect(
        said(const Duration(hours: 3, minutes: 20)),
        'Checked with the server 3 hours ago',
      );
    });

    testWidgets('now moves along in real time, without asking the server', (
      tester,
    ) async {
      final bloc = _Bloc();
      var now = _at(0).add(const Duration(minutes: 15));
      await show(tester, bloc, _viewing(1), now: () => now);
      await tester.pumpAndSettle();
      expect(track(tester).now, 1.25);
      expect(find.text('In 45 minutes'), findsOneWidget);
      expect(find.text('Checked with the server just now'), findsOneWidget);

      now = _at(0).add(const Duration(minutes: 30));
      await tester.pump(RolloutViewer.moves);
      await tester.pump(const Duration(seconds: 1));
      expect(track(tester).now, inExclusiveRange(1.25, 1.5));
      await tester.pumpAndSettle();
      expect(track(tester).now, 1.5);
      expect(handle(tester), 1);
      expect(bloc.looked, 0);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('now moves without animating for those who ask for that', (
      tester,
    ) async {
      var now = _at(0).add(const Duration(minutes: 15));
      await show(tester, _Bloc(), _viewing(1), now: () => now, still: true);
      await tester.pumpAndSettle();
      now = _at(0).add(const Duration(minutes: 30));
      await tester.pump(RolloutViewer.moves);
      await tester.pump();
      expect(track(tester).now, 1.5);
      await tester.pumpWidget(const SizedBox());
    });

    testWidgets('previews a group without a strategy, until it goes', (
      tester,
    ) async {
      final api = _Rollouts(
        _rollout(ScheduledRolloutStatus.RUNNING, nextPointAt: _at(0)),
      );
      api.rollout.points = [_at(0)];
      api.rollout.featureValues.single.targets = [
        _groupTarget('omu', 'omu&co'),
      ];
      final groups = _Groups([_group('omu', 'kwong_pastry')]);
      final bloc = ScheduledRolloutsBloc(
        _ListClient(),
        api: api,
        features: _Features(),
        groups: groups,
      );
      addTearDown(bloc.dispose);
      await tester.pump();
      RolloutEdit? edit;
      bloc.editing.listen((e) => edit = e as RolloutEdit?);
      await bloc.view(api.rollout);
      await tester.pump();

      List<String?> previewed() => [
        for (final f in api.previewed.last.featureValues)
          for (final t in f.targets) t.strategyRef,
      ];
      await tester.pumpWidget(_app(RolloutViewer(bloc: bloc, edit: edit!)));
      await tester.pumpAndSettle();
      expect(api.previewed, hasLength(1));
      expect(previewed(), ['omu']);

      // looking again, once it has changed
      api.rollout = ScheduledRollout.fromJson(api.rollout.toJson())
        ..version = 2;
      await look(tester);
      expect(api.previewed, hasLength(2));
      expect(previewed(), ['omu']);

      // the group can go without anything else changing
      await goTo(tester, 1);
      expect(row(tester, 'Default value').last, 'juad');
      groups.groups.clear();
      await look(tester);
      expect(row(tester, 'Default value').last, 'tofu');
      await tester.pumpWidget(const SizedBox());
    });

    test('is between the points it has applied and the next', () {
      final points = [_at(0), _at(2), _at(4)];
      double place(
        ScheduledRolloutStatus status,
        DateTime now, {
        DateTime? positionAt,
        DateTime? enabledAt,
        DateTime? pausedAt,
        DateTime? archivedAt,
      }) => placeOf(
        _rollout(status, positionAt: positionAt, archivedAt: archivedAt)
          ..enabledAt = enabledAt
          ..pausedAt = pausedAt,
        points,
        now,
      );
      const running = ScheduledRolloutStatus.RUNNING;
      const paused = ScheduledRolloutStatus.PAUSED;
      expect(place(running, _at(1), positionAt: _at(0)), 1.5);
      expect(
        place(running, _at(3), positionAt: _at(0)),
        inExclusiveRange(1.9, 2),
        reason: 'it is due, and has not been applied',
      );
      expect(place(running, _at(9), positionAt: _at(4)), 3);
      expect(
        place(ScheduledRolloutStatus.SCHEDULED, _at(-1), enabledAt: _at(-2)),
        0.5,
      );
      expect(place(ScheduledRolloutStatus.DRAFT, _at(-1)), 0);
      expect(
        place(paused, _at(9), positionAt: _at(0), pausedAt: _at(1)),
        1.5,
        reason: 'it stays where it was paused',
      );
      expect(
        place(paused, _at(9), positionAt: _at(0), pausedAt: _at(3)),
        1,
        reason: 'it was stepped back',
      );
      expect(place(running, _at(1), positionAt: _at(0), archivedAt: _at(1)), 1);
    });

    test('looks again as its next point comes due', () {
      final r = _rollout(ScheduledRolloutStatus.RUNNING, nextPointAt: _at(1));
      Duration at(Duration before) => untilNextLook(r, _at(1).subtract(before));
      expect(at(const Duration(hours: 1)), RolloutViewer.idle);
      expect(at(const Duration(seconds: 10)), const Duration(seconds: 11));
      expect(at(const Duration(seconds: -20)), RolloutViewer.due);
      r.status = ScheduledRolloutStatus.PAUSED;
      expect(at(const Duration(seconds: -20)), RolloutViewer.idle);
    });
  });

  group('setting a change', () {
    Future<void> open(WidgetTester tester, FeatureValueType type) async {
      await tester.pumpWidget(
        _dialog(
          StepDialog(
            client: _Client(),
            onStep: (_) {},
            title: 'Kwong Pastry',
            type: type,
            target: DraftTarget(ScheduledRolloutTargetType.FV_DEFAULT, null),
            step: const DraftStep(),
          ),
        ),
      );
      await tester.pumpAndSettle();
      await tester.tap(find.text('Change the value'));
      await tester.pumpAndSettle();
    }

    testWidgets('a boolean is on or off, never cleared', (tester) async {
      await open(tester, FeatureValueType.BOOLEAN);
      expect(find.textContaining('Clear the value'), findsNothing);
    });

    testWidgets('anything else can be cleared', (tester) async {
      await open(tester, FeatureValueType.STRING);
      expect(find.textContaining('Clear the value'), findsOneWidget);
    });
  });

  testWidgets('an empty cell asks for the percentage or value to set', (
    tester,
  ) async {
    tester.view.physicalSize = const Size(1600, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    for (final type in [
      ScheduledRolloutTargetType.FV_INLINE,
      ScheduledRolloutTargetType.FV_APP_LINK,
      ScheduledRolloutTargetType.FV_DEFAULT,
    ]) {
      final client = _Overlays();
      final edit = _edit()..draft.name = 'fiona';
      final target = DraftTarget(type, 'isaan', name: 'isaan');
      edit.draft.featureValues.single.targets
        ..removeWhere((t) => t.type == type)
        ..add(target);
      edit.draft.addPoint(_at(0));
      Widget page([Widget? dialog]) => _dialog(
        Stack(
          children: [
            SingleChildScrollView(
              child: RolloutEditor(
                key: ValueKey(type),
                bloc: _Bloc(client),
                edit: edit,
              ),
            ),
            ?dialog,
          ],
        ),
      );
      await tester.pumpWidget(page());
      await tester.pumpAndSettle();
      await tester.tap(find.byIcon(Icons.add).last);
      await tester.pumpWidget(page(Builder(builder: client.shown!)));
      await tester.pumpAndSettle();
      final field = find.descendant(
        of: find.byType(StepDialog),
        matching: find.byType(TextField),
      );
      expect(field, findsOneWidget, reason: '$type');
      await tester.enterText(field, '35');
      await tester.tap(find.text('Set change'));
      await tester.pumpAndSettle();
      final step = target.steps[_at(0)]!;
      type == ScheduledRolloutTargetType.FV_DEFAULT
          ? expect(step.value, '35')
          : expect(step.percentage, 350000);
    }
  });

  group('saving and enabling', () {
    testWidgets('only a draft can be enabled as it is saved', (tester) async {
      tester.view.physicalSize = const Size(1600, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final bloc = _Bloc();
      final edit = _edit()..draft.name = 'fiona';
      await tester.pumpWidget(_app(RolloutEditor(bloc: bloc, edit: edit)));
      await tester.pumpAndSettle();
      await tester.tap(find.text('Save and enable'));
      await tester.pumpAndSettle();
      expect([bloc.saved, bloc.enabled], [edit.draft, true]);

      final paused = _rollout(ScheduledRolloutStatus.PAUSED);
      await tester.pumpWidget(
        _app(
          RolloutEditor(
            key: UniqueKey(),
            bloc: bloc,
            edit: RolloutEdit(
              RolloutDraft.edit(paused, edit.environment),
              edit.environment,
            ),
          ),
        ),
      );
      await tester.pumpAndSettle();
      expect(find.text('Save'), findsOneWidget);
      expect(find.text('Save and enable'), findsNothing);
    });

    testWidgets('one that can not be enabled is still saved, and only once', (
      tester,
    ) async {
      tester.view.physicalSize = const Size(1600, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final api = _Rollouts(_rollout(ScheduledRolloutStatus.DRAFT))
        ..refuseToEnable = _refused(409, 'uni is changing it then');
      final bloc = ScheduledRolloutsBloc(
        _ListClient(),
        api: api,
        features: _Features(),
        groups: _Groups(const []),
      );
      await tester.pump();
      RolloutEdit? edit;
      bloc.editing.listen((e) => edit = e as RolloutEdit?);
      await bloc.create();
      await tester.pump();
      await bloc.save(edit!.draft, enable: true);
      await tester.pump();
      expect(edit!.draft.existing, same(api.rollout));

      await tester.pumpWidget(_app(RolloutEditor(bloc: bloc, edit: edit!)));
      await tester.pump();
      expect(find.textContaining('saved as a draft, but'), findsOneWidget);
      expect(find.text('uni is changing it then'), findsOneWidget);

      api.refuseToEnable = null;
      await bloc.save(edit!.draft, enable: true);
      await tester.pump();
      expect([api.created, api.updated, edit], [1, 1, null]);
      await tester.pumpWidget(const SizedBox());
      await tester.pump(const Duration(seconds: 1));
      bloc.dispose();
    });
  });

  group('what is answered late', () {
    late _Rollouts api;
    late _ListClient client;
    late ScheduledRolloutsBloc bloc;
    final edits = <RolloutEdit?>[];
    ScheduledRollout other() => _rollout(ScheduledRolloutStatus.DRAFT)
      ..id = 'other'
      ..name = 'Keep Silent';

    Future<void> start(WidgetTester tester) async {
      api = _Rollouts(_rollout(ScheduledRolloutStatus.DRAFT));
      api.others['other'] = other();
      bloc = ScheduledRolloutsBloc(
        client = _ListClient(),
        api: api,
        features: _Features(),
        groups: _Groups(const []),
      );
      edits.clear();
      bloc.editing.listen((e) => edits.add(e as RolloutEdit?));
      await tester.pump();
      addTearDown(bloc.dispose);
    }

    for (final (what, open) in [
      ('editing', (ScheduledRolloutsBloc b, ScheduledRollout r) => b.edit(r)),
      ('copying', (b, r) => b.copy(r)),
      ('viewing', (b, r) => b.view(r)),
    ]) {
      testWidgets('$what one does not replace what was opened after it', (
        tester,
      ) async {
        await start(tester);
        final slow = api.slow['r'] = Completer();
        final first = open(bloc, api.rollout);
        await bloc.edit(other());
        await tester.pump();
        expect(edits.last!.draft.name, 'Keep Silent');

        slow.complete();
        await first;
        await tester.pump();
        expect(edits.last!.draft.name, 'Keep Silent');
      });
    }

    testWidgets('an environment chosen elsewhere while they are shown, such '
        'as by a rollout opened from the search, shows that one\'s', (
      tester,
    ) async {
      final valley = _Valley()
        ..environments = [_environment('env', 'isaan'), _environment('uni', 'khon kaen')];
      final mrClient = _ValleyClient(valley);
      final shown = ScheduledRolloutsBloc(
        mrClient,
        api: _Rollouts(_rollout(ScheduledRolloutStatus.DRAFT)),
        features: _Features(),
        groups: _Groups(const []),
      );
      addTearDown(shown.dispose);
      await tester.pump();
      expect(shown.environmentId, 'env');

      valley.chosen.add('uni');
      await tester.pump();
      expect(shown.environmentId, 'uni');

      // one that isn't the application's is left alone
      valley.chosen.add('chago');
      await tester.pump();
      expect(shown.environmentId, 'uni');
    });

    testWidgets('one is not opened in an environment chosen since, or once '
        'left', (tester) async {
      await start(tester);
      final slow = api.slow['r'] = Completer();
      final first = bloc.edit(api.rollout);
      bloc.selectEnvironment('uni');
      final second = bloc.edit(api.rollout);
      bloc.close();
      slow.complete();
      await Future.wait([first, second]);
      await tester.pump();
      expect(edits, everyElement(isNull));
    });

    testWidgets('a save leaves alone what was opened after it', (tester) async {
      await start(tester);
      final slow = api.slow['save'] = Completer();
      await bloc.edit(api.rollout);
      await tester.pump();
      final saving = bloc.save(edits.last!.draft);
      bloc.close();
      await bloc.edit(other());
      await tester.pump();
      final lists = api.lists;

      slow.complete();
      await saving;
      await tester.pump();
      expect(edits.last?.draft.name, 'Keep Silent');
      expect(api.lists, lists + 1, reason: 'the list has to have it');
    });

    for (final (what, opensAnother, refusal, said) in [
      ('left', false, _refused(409, 'uni changes it'), 'uni changes it'),
      (
        'left for another',
        true,
        _refused(409, 'uni changes it'),
        'uni changes it',
      ),
      ('left', false, ApiException(503, 'gone'), 'Try again later'),
    ]) {
      testWidgets('one that is $what still says it was not enabled: $said', (
        tester,
      ) async {
        await start(tester);
        api.refuseToEnable = refusal;
        final slow = api.slow['enable'] = Completer();
        await bloc.edit(api.rollout);
        await tester.pump();
        final saving = bloc.save(edits.last!.draft, enable: true);
        bloc.close();
        if (opensAnother) await bloc.edit(other());
        await tester.pump();
        final lists = api.lists;

        slow.complete();
        await saving;
        await tester.pump();
        expect(edits.last?.draft.name, opensAnother ? 'Keep Silent' : null);
        expect(edits.last?.notEnabled, isNull);
        expect(api.lists, lists + 1);
        await tester.pumpWidget(_app(client.snackbars.single!));
        expect(find.textContaining('Always Wonder'), findsOneWidget);
        expect(find.textContaining(said), findsOneWidget);
      });
    }

    testWidgets('sorting does not bring back another environment\'s', (
      tester,
    ) async {
      await start(tester);
      final shown = <int?>[];
      bloc.rollouts.listen((r) => shown.add(r?.length), onError: (_) {});
      await tester.pump();
      expect(shown.last, 1);

      final slow = api.slow['uni'] = Completer();
      bloc.selectEnvironment('uni');
      bloc.sortBy(RolloutOrder.name);
      bloc.reverse();
      await tester.pump();
      expect(shown.last, isNull);

      slow.complete();
      await tester.pump();
      expect(shown.last, 1);
    });

    testWidgets('sorting after a failed load still shows that it failed', (
      tester,
    ) async {
      await start(tester);
      final shown = <Object?>[];
      bloc.rollouts.listen(
        (r) => shown.add(r?.length),
        onError: (_) => shown.add('failed'),
      );
      api.slow['uni'] = Completer()..completeError(ApiException(503, 'gone'));
      await bloc.selectEnvironment('uni');
      bloc.sortBy(RolloutOrder.name);
      await tester.pump();
      expect(shown.last, 'failed');

      // once it has loaded, the old failure doesn't come back
      api.slow.clear();
      await bloc.load();
      bloc.reverse();
      await tester.pump();
      expect(shown.last, 1);
      final slow = api.slow['uni'] = Completer();
      final loading = bloc.load();
      bloc.reverse();
      await tester.pump();
      expect(shown.last, isNull);
      slow.complete();
      await loading;
    });
  });

  group('an action', () {
    Widget dialog(_Bloc bloc, DateTime Function() now) => _dialog(
      RolloutActionDialog(
        bloc: bloc,
        rollout: _rollout(
          ScheduledRolloutStatus.PAUSED,
          positionAt: _at(0),
          nextPointAt: _at(1),
        ),
        action: RolloutAction.resume,
        now: now,
      ),
    );

    testWidgets('that has come to mean catching up says so first', (
      tester,
    ) async {
      final overlays = _Overlays();
      final bloc = _Bloc(overlays);
      var now = _at(0);
      await tester.pumpWidget(dialog(bloc, () => now));
      expect(find.textContaining('Points have passed'), findsNothing);

      now = _at(1);
      await tester.tap(find.byType(FilledButton));
      await tester.pumpAndSettle();
      expect(bloc.caughtUp, isEmpty);
      expect(find.textContaining('Points have passed'), findsOneWidget);

      await tester.tap(find.byType(FilledButton));
      await tester.pumpAndSettle();
      expect(bloc.caughtUp, [true]);
      expect(overlays.removed, 1);
    });

    Widget asking(
      RolloutAction action, {
      _Bloc? bloc,
      ScheduledRollout? rollout,
    }) => _dialog(
      RolloutActionDialog(
        bloc: bloc ?? _Bloc(),
        rollout: rollout ?? _rollout(ScheduledRolloutStatus.PAUSED),
        action: action,
        now: () => _at(0),
      ),
    );

    testWidgets('that is refused says why in a box in the dialog', (
      tester,
    ) async {
      final overlays = _Overlays();
      final bloc = _Bloc(overlays)
        ..refuse = ApiException(
          409,
          jsonEncode({
            'reasons': [
              {'code': 'LOCKED', 'message': 'Kwong Pastry is locked'},
            ],
          }),
        );
      await tester.pumpWidget(asking(RolloutAction.retry, bloc: bloc));
      final box = find.byType(FHNotice);
      expect(box, findsNothing);
      await tester.tap(find.byType(FilledButton));
      await tester.pumpAndSettle();
      expect(tester.widget<FHNotice>(box).kind, FHNoticeKind.error);
      for (final words in ["This couldn't be done", 'Kwong Pastry is locked']) {
        expect(
          find.descendant(of: box, matching: find.text(words)),
          findsOneWidget,
        );
      }
      expect(overlays.removed, 0);

      // and what it said goes once it is tried again
      final slow = bloc.slow = Completer();
      await tester.tap(find.byType(FilledButton));
      await tester.pump();
      expect(box, findsNothing);
      bloc.refuse = null;
      slow.complete();
      await tester.pumpAndSettle();
      expect(overlays.removed, 1);
    });

    testWidgets('that fails without a reason says so there too', (
      tester,
    ) async {
      final bloc = _Bloc()..refuse = ApiException(500, '');
      await tester.pumpWidget(asking(RolloutAction.retry, bloc: bloc));
      await tester.tap(find.byType(FilledButton));
      await tester.pumpAndSettle();
      expect(
        find.descendant(
          of: find.byType(FHNotice),
          matching: find.text("That didn't work. Try again later."),
        ),
        findsOneWidget,
      );
    });

    testWidgets('of cancelling can be left by keeping the rollout', (
      tester,
    ) async {
      await tester.pumpWidget(asking(RolloutAction.cancel));
      expect(find.text('Keep rollout'), findsOneWidget);
      expect(find.text('Close'), findsNothing);
      await tester.pumpWidget(asking(RolloutAction.retry));
      expect(find.text('Close'), findsOneWidget);
    });

    testWidgets('names whoever it is about, if they are known', (tester) async {
      // none of its points has been missed
      ScheduledRollout paused() =>
          _rollout(ScheduledRolloutStatus.PAUSED, positionAt: _at(0));
      ScheduledRollout known() => paused()
        ..enabler = OptionalAnemicPerson(
          id: 'orm',
          name: 'Orm Kornnaphat',
          type: PersonType.person,
        )
        ..owner = OptionalAnemicPerson(
          id: 'ling',
          name: 'Ling Kwong',
          type: PersonType.person,
        );
      for (final (action, name, unknown) in [
        (RolloutAction.resume, 'Orm Kornnaphat', 'whoever enabled it'),
        (RolloutAction.finishNow, 'Orm Kornnaphat', 'whoever enabled it'),
        (RolloutAction.takeOver, 'Orm Kornnaphat', 'whoever enabled it'),
        (RolloutAction.takeOwnership, 'Ling Kwong', 'its owner'),
      ]) {
        await tester.pumpWidget(asking(action, rollout: known()));
        expect(find.textContaining(name), findsOneWidget, reason: '$action');
        expect(find.textContaining(unknown), findsNothing);
        await tester.pumpWidget(asking(action, rollout: paused()));
        expect(find.textContaining(unknown), findsOneWidget);
      }
    });

    testWidgets('does not close a dialog opened after its own', (tester) async {
      final overlays = _Overlays();
      final slow = Completer<void>();
      final bloc = _Bloc(overlays)..slow = slow;
      await tester.pumpWidget(dialog(bloc, () => _at(0)));
      await tester.tap(find.byType(FilledButton));
      await tester.pump();
      await tester.pumpWidget(const SizedBox());

      slow.complete();
      await tester.pump();
      expect(bloc.caughtUp, [false]);
      expect(overlays.removed, 0);
    });
  });

  testWidgets('a group without a strategy is still there to change', (
    tester,
  ) async {
    final api = _Rollouts(_rollout(ScheduledRolloutStatus.DRAFT));
    api.rollout.featureValues.single.targets = [
      _groupTarget('omu', 'omu&co'),
      _groupTarget('gone', 'chago'),
    ];
    final groups = _Groups([
      for (var i = 0; i < 100; i++) _group('fwend-$i', 'char_siu'),
      _group('omu', 'kwong_pastry'),
    ]);
    final bloc = ScheduledRolloutsBloc(
      _ListClient(),
      api: api,
      features: _Features(),
      groups: groups,
    );
    await tester.pump();
    RolloutEdit? edit;
    bloc.editing.listen((e) => edit = e as RolloutEdit?);
    await bloc.edit(api.rollout);
    await tester.pump();
    expect(groups.pages, [0, 1]);
    Iterable<(String?, bool)> targets() => edit!
        .draft
        .featureValues
        .single
        .targets
        .where((t) => t.type == ScheduledRolloutTargetType.FG_VALUE)
        .map((t) => (t.name, t.missing));
    expect(targets(), [('omu&co', false), ('chago', true)]);

    bloc.dispose();
  });

  group('as time goes by', () {
    ScheduledRollout scheduled() =>
        _rollout(ScheduledRolloutStatus.SCHEDULED, nextPointAt: _at(0));

    test('one starts, moves on, and completes', () {
      final r = scheduled();
      expect(asOf(r, _at(0)), same(r), reason: 'it may not be applied yet');
      final started = asOf(r, _at(0).add(applyingTakes));
      expect(
        [started.status, started.positionAt, started.nextPointAt],
        [ScheduledRolloutStatus.RUNNING, _at(0), _at(1)],
      );
      expect(r.status, ScheduledRolloutStatus.SCHEDULED);
      final ended = asOf(r, _at(2));
      expect(
        [ended.status, ended.nextPointAt],
        [ScheduledRolloutStatus.COMPLETED, null],
      );
    });

    test('one with something wrong is not said to have completed', () {
      final r = scheduled()..featureValues.single.outstanding = true;
      expect(asOf(r, _at(2)).status, ScheduledRolloutStatus.RUNNING);
    });

    test('nothing moves one that is paused, a draft or archived', () {
      for (final r in [
        _rollout(ScheduledRolloutStatus.PAUSED, nextPointAt: _at(0)),
        _rollout(ScheduledRolloutStatus.DRAFT, nextPointAt: _at(0)),
        scheduled()..archivedAt = _ten,
      ]) {
        expect(asOf(r, _at(5)), same(r));
      }
    });

    testWidgets('the list moves on without asking the server', (tester) async {
      final api = _Rollouts(scheduled());
      var now = _at(0).subtract(const Duration(seconds: 5));
      final bloc = ScheduledRolloutsBloc(
        _ListClient(),
        api: api,
        features: _Features(),
        groups: _Groups(const []),
        now: () => now,
      );
      Iterable<ScheduledRolloutStatus>? shown;
      bloc.rollouts.listen((r) => shown = r?.map((r) => r.status));
      await tester.pump();
      expect(shown, [ScheduledRolloutStatus.SCHEDULED]);
      now = _at(0).add(applyingTakes);
      await tester.pump(const Duration(seconds: 20));
      expect(shown, [ScheduledRolloutStatus.RUNNING]);
      expect(api.lists, 1);

      // it was in fact paused, so it can't be, and the list says so
      api.rollout = _rollout(ScheduledRolloutStatus.PAUSED);
      expect(await bloc.readyFor(RolloutAction.pause, scheduled()), isNull);
      await tester.pump();
      expect(shown, [ScheduledRolloutStatus.PAUSED]);
      expect(
        await bloc.readyFor(RolloutAction.resume, scheduled()),
        same(api.rollout),
      );
      bloc.dispose();
    });
  });

  group('the order of the list', () {
    ScheduledRollout named(
      String name,
      ScheduledRolloutStatus status, {
      int updated = 0,
      int? next,
    }) => _rollout(status, nextPointAt: next == null ? null : _at(next))
      ..name = name
      ..whenUpdated = _at(updated);
    final all = [
      named('tofu', ScheduledRolloutStatus.RUNNING, updated: 3, next: 5),
      named('Isaan', ScheduledRolloutStatus.PAUSED, updated: 1, next: 2),
      // it still has a next point, but won't get to it
      named('fiona', ScheduledRolloutStatus.CANCELLED, updated: 2, next: 1),
    ];
    List<String> by(RolloutOrder order, {bool descending = false}) => [
      for (final r in sortRollouts(all, order, descending: descending)) r.name,
    ];

    test('can be any of them, either way round', () {
      expect(by(RolloutOrder.name), ['fiona', 'Isaan', 'tofu']);
      expect(by(RolloutOrder.name, descending: true), [
        'tofu',
        'Isaan',
        'fiona',
      ]);
      expect(by(RolloutOrder.status), ['tofu', 'Isaan', 'fiona']);
      expect(by(RolloutOrder.updated, descending: true), [
        'tofu',
        'fiona',
        'Isaan',
      ]);
    });

    test('has those with nothing to come last, either way round', () {
      expect(by(RolloutOrder.next), ['Isaan', 'tofu', 'fiona']);
      expect(by(RolloutOrder.next, descending: true), [
        'tofu',
        'Isaan',
        'fiona',
      ]);
    });
  });

  group('the editor', () {
    testWidgets('previews the draft it opens with, and saves it once named', (
      tester,
    ) async {
      tester.view.physicalSize = const Size(1600, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final bloc = _Bloc();
      final edit = _edit();
      await tester.pumpWidget(_app(RolloutEditor(bloc: bloc, edit: edit)));
      await tester.pumpAndSettle();
      expect(bloc.asked, hasLength(1));

      await tester.tap(find.byTooltip('Next point'));
      await tester.pumpAndSettle();
      expect(
        find.descendant(
          of: find.byType(RolloutPlayer),
          matching: find.text('juad'),
        ),
        findsOneWidget,
      );

      await tester.tap(find.text('Save as a draft'));
      await tester.pumpAndSettle();
      expect(bloc.saved, isNull, reason: 'it has no name');

      await tester.enterText(find.widgetWithText(TextField, 'Name'), 'fiona');
      await tester.tap(find.text('Unlock Kwong Pastry when this starts'));
      await tester.pump();
      await tester.tap(find.text('Lock it again when this ends'));
      await tester.pump();
      await tester.tap(find.text('Save as a draft'));
      await tester.pumpAndSettle();
      final sent = bloc.saved!.toCreate();
      expect(sent.name, 'fiona');
      expect(
        [
          sent.featureValues.single.unlock,
          sent.featureValues.single.relockAtEnd,
        ],
        [true, true],
      );
    });

    testWidgets('a strategy that has gone can be taken out of the grid', (
      tester,
    ) async {
      tester.view.physicalSize = const Size(1600, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final bloc = _Bloc();
      final edit = _edit()..draft.name = 'fiona';
      final fv = edit.draft.featureValues.single;
      fv.targets.add(
        DraftTarget(
          ScheduledRolloutTargetType.FV_INLINE,
          'deleted',
          id: 't-uni',
          name: 'uni',
          missing: true,
          steps: {_at(0): const DraftStep(setsValue: true, value: 'uni')},
        ),
      );
      await tester.pumpWidget(_app(RolloutEditor(bloc: bloc, edit: edit)));
      await tester.pumpAndSettle();
      expect(find.text('Strategy uni (no longer there)'), findsOneWidget);

      await tester.tap(find.byTooltip('Remove Strategy uni'));
      await tester.pumpAndSettle();
      expect(find.text('Strategy uni (no longer there)'), findsNothing);

      await tester.tap(find.text('Save as a draft'));
      await tester.pumpAndSettle();
      expect(
        bloc.saved!.toCreate().featureValues.single.targets.map(
          (t) => t.strategyRef,
        ),
        [null],
      );
    });

    testWidgets('says why the server refused', (tester) async {
      tester.view.physicalSize = const Size(1600, 2400);
      tester.view.devicePixelRatio = 1;
      addTearDown(tester.view.reset);
      final bloc = _Bloc()..refuse = _refused(400, 'uni is not there');
      final edit = _edit()..draft.name = 'fiona';
      await tester.pumpWidget(_app(RolloutEditor(bloc: bloc, edit: edit)));
      await tester.pumpAndSettle();
      expect(find.text('uni is not there'), findsOneWidget);

      bloc.refuse = _refused(409, 'Someone else was changing it');
      await tester.tap(find.text('Save as a draft'));
      await tester.pumpAndSettle();
      expect(find.text('Someone else was changing it'), findsOneWidget);
      expect(bloc.saved, isNull);
    });
  });

  group('what can be done', () {
    test('follows the state it is in', () {
      Set<RolloutAction> of(ScheduledRolloutStatus s) =>
          actionsFor(_rollout(s));
      expect(of(ScheduledRolloutStatus.DRAFT), {RolloutAction.enable});
      expect(of(ScheduledRolloutStatus.RUNNING), {
        RolloutAction.pause,
        RolloutAction.stepBack,
        RolloutAction.cancel,
      });
      expect(of(ScheduledRolloutStatus.COMPLETED), {
        RolloutAction.stepBack,
        RolloutAction.archive,
      });
      expect(of(ScheduledRolloutStatus.CANCELLED), {
        RolloutAction.resume,
        RolloutAction.stepBack,
        RolloutAction.archive,
      });
      expect(of(ScheduledRolloutStatus.STEP_BACK_INCOMPLETE), {
        RolloutAction.stepBack,
        RolloutAction.cancel,
      });
      // nothing has been done yet to undo
      expect(of(ScheduledRolloutStatus.SCHEDULED), {
        RolloutAction.disable,
        RolloutAction.cancel,
      });
      expect(of(ScheduledRolloutStatus.STEPPING_BACK), isEmpty);
      expect(
        actionsFor(
          _rollout(
            ScheduledRolloutStatus.PAUSED,
            outstanding: true,
            nextPointAt: _at(1),
          ),
        ),
        {
          RolloutAction.resume,
          RolloutAction.retry,
          RolloutAction.finishNow,
          RolloutAction.stepBack,
          RolloutAction.cancel,
        },
      );
    });

    test('is nothing for someone who only sees it', () {
      final r = _rollout(ScheduledRolloutStatus.PAUSED, canEdit: false);
      expect(actionsFor(r), isEmpty);
      expect(canChange(r), isFalse);
    });

    test('an archived one can only be brought back', () {
      final r = _rollout(ScheduledRolloutStatus.CANCELLED, archivedAt: _ten);
      expect(actionsFor(r), {RolloutAction.unarchive});
      expect(canChange(r), isFalse);
    });

    test('only points not yet applied can be overdue', () {
      final r = _rollout(ScheduledRolloutStatus.PAUSED, positionAt: _at(0));
      expect(isOverdue(r, _at(0)), isFalse);
      expect(isOverdue(r, _at(1)), isTrue);
    });
  });

  test('a refusal without reasons is not mistaken for one', () {
    expect(refusalReasons(ApiException(409, 'proxy error')), isEmpty);
    expect(refusalReasons(ApiException(500, '{"reasons":[]}')), isEmpty);
  });
}
