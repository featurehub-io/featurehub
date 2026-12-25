import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_editor.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_player.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';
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

Widget _player(List<RolloutFrame> frames) =>
    _app(RolloutPlayer(frames: frames, features: const {'fv': 'Kwong Pastry'}));

class _Client implements ManagementRepositoryClientBloc {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Bloc implements ScheduledRolloutsBloc {
  final asked = <ScheduledRolloutPreviewRequest>[];
  RolloutDraft? saved;
  Object? refuse;

  @override
  final ManagementRepositoryClientBloc mrClient = _Client();

  @override
  Future<ScheduledRolloutPreview> preview(
    ScheduledRolloutPreviewRequest request,
  ) async {
    asked.add(request);
    if (refuse != null) throw refuse!;
    return ScheduledRolloutPreview(
      featureValues: [
        ScheduledRolloutPreviewFeatureValue(
          featureValueId: 'fv',
          featureKey: 'kwong_pastry',
          points: [
            ScheduledRolloutPreviewPoint(
              at: _at(0),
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
  Future<void> save(RolloutDraft draft) async {
    if (refuse != null) throw refuse!;
    saved = draft;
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
        RolloutAction.cancel,
      });
      expect(of(ScheduledRolloutStatus.COMPLETED), {RolloutAction.archive});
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
