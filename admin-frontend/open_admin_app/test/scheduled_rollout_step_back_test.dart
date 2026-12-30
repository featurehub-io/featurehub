import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/scheduled_rollouts_route.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_step_back.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_track.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

final _ten = DateTime.utc(2027, 1, 4, 10);
DateTime _at(int hours) => _ten.add(Duration(hours: hours));

class _Valley implements StreamValley {
  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      Stream.value([
        Environment(
          id: 'env',
          name: 'isaan',
          description: '',
          version: 1,
          applicationId: 'app',
          production: false,
        ),
      ]);

  @override
  Stream<String?> get currentAppIdStream => Stream.value('app');

  /// no other page chooses an environment while these run
  @override
  Stream<String?> get currentEnvIdStream => const Stream.empty();

  @override
  Stream<List<Application>> get currentPortfolioApplicationsStream =>
      Stream.value([]);

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final _valley = _Valley();
  final snackbars = <Widget?>[];
  final errors = <Object?>[];
  final overlay = ValueNotifier<WidgetBuilder?>(null);

  @override
  Person get person => Person(id: PersonId(id: 'ling'));

  @override
  bool get userIsCurrentPortfolioAdmin => false;

  @override
  StreamValley get streamValley => _valley;

  @override
  void addSnackbar(Widget? content) => snackbars.add(content);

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
    features: [
      Feature(
        id: 'f',
        key: 'kwong_pastry',
        name: 'Kwong Pastry',
        valueType: FeatureValueType.STRING,
        version: 1,
      ),
    ],
    featureValues: [
      FeatureValue(id: 'fv', key: 'kwong_pastry', locked: false, value: 'juad'),
    ],
    environments: [],
    applications: [],
  );

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Groups implements FeatureGroupServiceApi {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Api implements ScheduledRolloutServiceApi {
  ScheduledRollout rollout;
  List<DateTime> positions = [_at(1), _at(0)];
  List<ScheduledRolloutStepBackFeatureValue> changes = [_changes()];
  ScheduledRolloutStatus becomes = ScheduledRolloutStatus.PAUSED;
  Object? refusePreview;
  Object? refuseStepBack;
  Object? refuseCancel;
  Completer<void>? slowStepBack;
  Completer<void>? slowRead;

  /// a preview of going back to one of these waits
  final slowPreviews = <DateTime?, Completer<void>>{};
  final previewed = <DateTime?>[];
  final asked = <ScheduledRolloutStepBack>[];
  final did = <String>[];

  _Api(this.rollout);

  @override
  Future<ScheduledRolloutList> listScheduledRollouts(
    String id, {
    bool? includeArchived,
    dynamic options,
  }) async => ScheduledRolloutList(scheduledRollouts: [rollout]);

  @override
  Future<ScheduledRollout> getScheduledRollout(
    String id, {
    dynamic options,
  }) async {
    final read = rollout;
    await slowRead?.future;
    return read;
  }

  @override
  Future<ScheduledRolloutPositions> getScheduledRolloutPositions(
    String id, {
    dynamic options,
  }) async => ScheduledRolloutPositions(
    positions: [
      for (final at in positions)
        ScheduledRolloutPosition(at: at, versions: []),
    ],
  );

  @override
  Future<ScheduledRolloutStepBackPreview> previewScheduledRolloutStepBack(
    String id,
    ScheduledRolloutStepBackTo to, {
    dynamic options,
  }) async {
    previewed.add(to.toAt);
    final (version, found) = (rollout.version, changes);
    await slowPreviews[to.toAt]?.future;
    if (refusePreview case final e?) throw e;
    return ScheduledRolloutStepBackPreview(
      version: version,
      featureValues: found,
    );
  }

  @override
  Future<ScheduledRollout> stepBackScheduledRollout(
    String id,
    ScheduledRolloutStepBack request, {
    dynamic options,
  }) async {
    asked.add(request);
    await slowStepBack?.future;
    if (refuseStepBack case final e?) throw e;
    did.add('step back');
    return rollout = _rollout(becomes);
  }

  @override
  Future<ScheduledRollout> cancelScheduledRollout(
    String id, {
    dynamic options,
  }) async {
    if (refuseCancel case final e?) throw e;
    did.add('cancel');
    return rollout;
  }

  @override
  Future<ScheduledRollout> pauseScheduledRollout(
    String id, {
    dynamic options,
  }) async {
    did.add('pause');
    return rollout = _rollout(ScheduledRolloutStatus.PAUSED, version: 8);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

ScheduledRollout _rollout(ScheduledRolloutStatus status, {int version = 7}) =>
    ScheduledRollout(
      id: 'r',
      version: version,
      environmentId: 'env',
      applicationId: 'app',
      name: 'Always Wonder',
      timeZone: 'Asia/Bangkok',
      status: status,
      points: [_at(0), _at(1), _at(2)],
      positionAt: _at(2),
      problems: [],
      canEdit: true,
      whenCreated: _ten,
      whenUpdated: _ten,
      featureValues: [
        ScheduledRolloutFeatureValue(
          featureValueId: 'fv',
          featureId: 'f',
          featureKey: 'kwong_pastry',
          outstanding: false,
          unlock: false,
          relockAtEnd: false,
          targets: [],
        ),
      ],
    );

ScheduledRolloutStepBackItem _item(
  ScheduledRolloutResult result, {
  ScheduledRolloutTargetType? type = ScheduledRolloutTargetType.FV_DEFAULT,
  String field = 'value',
  Object? current,
  Object? set,
  Object? to,
  Object? overwritten,
  String? by,
}) => ScheduledRolloutStepBackItem(
  targetId: type == null ? null : '$type',
  changedBy: by == null
      ? null
      : OptionalAnemicPerson(id: 'p', name: by, type: PersonType.person),
  changedAt: by == null ? null : _at(3),
  result: result,
  type: type,
  strategyName: type == ScheduledRolloutTargetType.FV_DEFAULT ? null : 'uni',
  field: field,
  current: current,
  set_: set,
  to: to,
  toIfOverwritten: overwritten,
);

ScheduledRolloutStepBackFeatureValue _changes({
  List<ScheduledRolloutStepBackItem>? items,
  bool needsUnlock = false,
  bool toOverwrite = false,
}) => ScheduledRolloutStepBackFeatureValue(
  featureValueId: 'fv',
  featureKey: 'kwong_pastry',
  needsUnlock: needsUnlock,
  needsUnlockToOverwrite: toOverwrite || needsUnlock,
  items:
      items ??
      [
        _item(
          ScheduledRolloutResult.UNDONE,
          current: 'juad',
          set: 'juad',
          to: 'tofu',
        ),
      ],
);

final _conflict = _item(
  ScheduledRolloutResult.UNDO_CONFLICT,
  type: ScheduledRolloutTargetType.FV_INLINE,
  field: 'percentage',
  current: 700000,
  set: 600000,
  to: 700000,
  overwritten: 300000,
  by: 'Ormkorn',
);

final _lock = _item(
  ScheduledRolloutResult.NO_CHANGE,
  type: null,
  field: 'lock',
  current: true,
  set: true,
  to: true,
);

ApiException _refused(String message) => ApiException(
  409,
  jsonEncode(
    ScheduledRolloutRefusal(
      reasons: [
        ScheduledRolloutRefusalReason(
          code: ScheduledRolloutRefusalCode.VERSION,
          message: message,
        ),
      ],
    ).toJson(),
  ),
);

Widget _app(Widget child) => MaterialApp(
  localizationsDelegates: AppLocalizations.localizationsDelegates,
  supportedLocales: AppLocalizations.supportedLocales,
  home: Scaffold(body: SingleChildScrollView(child: child)),
);

void main() {
  late _Client client;
  late _Api api;
  late ScheduledRolloutsBloc bloc;

  /// the whole page, with the rollout in the list
  Future<void> page(WidgetTester tester, ScheduledRolloutStatus status) async {
    tester.view.physicalSize = const Size(1600, 2400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    client = _Client();
    api = _Api(_rollout(status));
    bloc = ScheduledRolloutsBloc(
      client,
      api: api,
      features: _Features(),
      groups: _Groups(),
    );
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: Stack(
            children: [
              SingleChildScrollView(
                child: BlocProvider.builder(
                  creator: (_, _) => bloc,
                  builder: (_, _) => const ScheduledRolloutsRoute(),
                ),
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

  /// where on the screen a stop of the timeline is: 0 is before it started, and it is now at 3
  Offset at(WidgetTester tester, int stop) {
    final slider = tester.getRect(find.byType(Slider));
    return Offset(
      slider.left + 24 + (slider.width - 48) * stop / 3,
      slider.center.dy,
    );
  }

  Future<void> goTo(WidgetTester tester, int stop) async {
    await tester.tapAt(at(tester, stop));
    await tester.pump(RolloutStepBackScreen.settles);
    await tester.pumpAndSettle();
  }

  /// opened from the list, with the handle put at a stop
  Future<void> open(
    WidgetTester tester, {
    ScheduledRolloutStatus status = ScheduledRolloutStatus.PAUSED,
    void Function(_Api)? given,
    int? to,
  }) async {
    await page(tester, status);
    given?.call(api);
    await tester.tap(find.byTooltip('Actions for Always Wonder'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Step back'));
    await tester.pumpAndSettle();
    if (to != null) await goTo(tester, to);
  }

  final confirm = find.byType(FilledButton);
  bool canConfirm(WidgetTester tester) =>
      tester.widget<FilledButton>(confirm).onPressed != null;
  Finder button(String words) => find.widgetWithText(FilledButton, words);
  int handle(WidgetTester tester) =>
      tester.widget<RolloutTrack>(find.byType(RolloutTrack)).index;

  Future<void> tap(WidgetTester tester, Finder what) async {
    await tester.tap(what);
    await tester.pumpAndSettle();
  }

  testWidgets('it starts at now, with nothing to do until they go back', (
    tester,
  ) async {
    await open(tester);
    expect(find.text('Always Wonder'), findsOneWidget);
    expect(find.text('Paused for stepping back'), findsOneWidget);
    expect(find.text('Now'), findsOneWidget);
    expect(handle(tester), 3);
    expect(api.previewed, isEmpty);
    expect(canConfirm(tester), isFalse);

    await goTo(tester, 2);
    expect(api.previewed, [_at(1)]);
    expect(find.text('Stepping back to Point 2 changes'), findsOneWidget);
    expect(find.text('Default value'), findsOneWidget);
    expect(find.text('At Point 2'), findsOneWidget);
    expect(find.text('juad'), findsOneWidget);
    expect(find.text('Goes back to tofu'), findsOneWidget);
    expect(
      find.textContaining('isaan serves these values as soon as'),
      findsOneWidget,
    );
    expect(api.asked, isEmpty);

    await tap(tester, button('Step back to Point 2 · 1 change'));
    expect(api.asked.single.version, 7);
    expect(api.asked.single.toAt, _at(1));
    expect(api.asked.single.overwriteConflicts, isEmpty);
    expect(api.asked.single.unlock, isEmpty);
    expect(api.did, ['step back']);
    expect(find.byType(RolloutStepBackScreen), findsNothing);
  });

  testWidgets('stopping leaves it as it was, and does not resume it', (
    tester,
  ) async {
    await open(tester, to: 2);
    expect(find.textContaining('it stays paused.'), findsOneWidget);
    await tap(tester, find.text('Stop stepping back'));
    expect(find.byType(RolloutStepBackScreen), findsNothing);
    expect(find.byType(RolloutViewer), findsOneWidget);
    expect(find.text('Paused'), findsOneWidget);
    expect(api.did, isEmpty);
    expect(api.asked, isEmpty);
  });

  testWidgets('nothing can be asked of it while stopping is waited for', (
    tester,
  ) async {
    await open(tester, to: 2);
    expect(canConfirm(tester), isTrue);
    api.slowRead = Completer();
    await tester.tap(find.text('Stop stepping back'));
    await tester.pump();
    expect(canConfirm(tester), isFalse);
    expect(
      tester.widget<RolloutTrack>(find.byType(RolloutTrack)).onChanged,
      isNull,
    );
    expect(
      tester
          .widget<OutlinedButton>(
            find.widgetWithText(OutlinedButton, 'Stop stepping back'),
          )
          .onPressed,
      isNull,
    );

    api.slowRead!.complete();
    await tester.pumpAndSettle();
    expect(find.byType(RolloutViewer), findsOneWidget);
    expect(api.asked, isEmpty);
  });

  group('the handle', () {
    /// what a slider's keys are pressed in
    Future<void> focusIt(WidgetTester tester) async {
      final track = find.descendant(
        of: find.byType(Slider),
        matching: find.byType(FocusableActionDetector),
      );
      Focus.of(
        tester.element(
          find.descendant(
            of: track,
            matching: find.byType(CompositedTransformTarget),
          ),
        ),
      ).requestFocus();
      await tester.pump();
    }

    testWidgets('is moved by the arrow keys, and asks once it settles', (
      tester,
    ) async {
      await open(tester);
      await focusIt(tester);
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft);
      await tester.pump(const Duration(milliseconds: 100));
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft);
      await tester.pump(const Duration(milliseconds: 100));
      expect(handle(tester), 1);
      expect(api.previewed, isEmpty);
      expect(canConfirm(tester), isFalse);
      await tester.pump(RolloutStepBackScreen.settles);
      await tester.pumpAndSettle();
      expect(api.previewed, [_at(0)]);

      await tester.sendKeyEvent(LogicalKeyboardKey.arrowRight);
      await tester.pump(RolloutStepBackScreen.settles);
      await tester.pumpAndSettle();
      expect(handle(tester), 2);
      expect(api.previewed, [_at(0), _at(1)]);
    });

    testWidgets('moves for each key pressed, however soon after the last', (
      tester,
    ) async {
      await open(tester);
      await focusIt(tester);
      expect(handle(tester), 3);
      // both come before what the first did is drawn
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft);
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft);
      await tester.pumpAndSettle();
      expect(handle(tester), 1);

      await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft);
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowRight);
      await tester.sendKeyEvent(LogicalKeyboardKey.arrowRight);
      await tester.pumpAndSettle();
      expect(handle(tester), 2);
    });

    testWidgets('stops when a key that was held down is let go', (
      tester,
    ) async {
      await open(tester);
      await focusIt(tester);
      await tester.sendKeyDownEvent(LogicalKeyboardKey.arrowLeft);
      await tester.sendKeyRepeatEvent(LogicalKeyboardKey.arrowLeft);
      await tester.sendKeyRepeatEvent(LogicalKeyboardKey.arrowLeft);
      await tester.pump();
      expect(handle(tester), 2);
      await tester.sendKeyRepeatEvent(LogicalKeyboardKey.arrowLeft);
      await tester.sendKeyUpEvent(LogicalKeyboardKey.arrowLeft);
      await tester.pumpAndSettle();
      expect(handle(tester), 1);
    });

    testWidgets("leaves the browser its own keys", (tester) async {
      await open(tester);
      await focusIt(tester);
      // back, in most browsers
      await tester.sendKeyDownEvent(LogicalKeyboardKey.altLeft);
      expect(await tester.sendKeyEvent(LogicalKeyboardKey.arrowLeft), isFalse);
      await tester.sendKeyUpEvent(LogicalKeyboardKey.altLeft);
      await tester.pumpAndSettle();
      expect(handle(tester), 3);
    });

    testWidgets('snaps to a point when it is dragged', (tester) async {
      await open(tester);
      await tester.dragFrom(
        at(tester, 3),
        at(tester, 1) - at(tester, 3) + const Offset(20, 0),
      );
      await tester.pump(RolloutStepBackScreen.settles);
      await tester.pumpAndSettle();
      expect(handle(tester), 1);
      expect(api.previewed, [_at(0)]);
    });

    testWidgets('can not be put at a point it has not reached', (tester) async {
      await open(
        tester,
        given: (api) => api
          ..positions = [_at(0)]
          ..rollout.positionAt = _at(1),
      );
      expect(find.text('Not reached'), findsOneWidget);
      expect(handle(tester), 2);
      await goTo(tester, 1);
      await goTo(tester, 3);
      // as far on as it can go, where there is nothing to undo
      expect(handle(tester), 2);
      expect(api.previewed, [_at(0)]);
      expect(canConfirm(tester), isFalse);
    });

    testWidgets('goes past a point that it was never stopped at', (
      tester,
    ) async {
      await open(tester, given: (api) => api.positions = [_at(0)]);
      expect(find.text('Passed over'), findsOneWidget);
      await goTo(tester, 2);
      expect(handle(tester), 1);
      expect(api.previewed, [_at(0)]);
    });

    testWidgets('starts where something is left to undo', (tester) async {
      await open(tester, given: (api) => api.positions = [_at(2), _at(1)]);
      expect(api.previewed, [_at(2)]);
      expect(button('Step back to Point 3 · 1 change'), findsOneWidget);
    });
  });

  testWidgets('a change someone made is kept, unless they say otherwise', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(items: [_conflict, _lock], toOverwrite: true),
      ],
      to: 1,
    );
    expect(find.text('Strategy uni'), findsOneWidget);
    expect(find.text('70%'), findsOneWidget);
    expect(find.text('30%'), findsOneWidget);
    expect(
      find.text(
        'Changed by Ormkorn at ${pointText(_at(3))}, after this rollout set 60%',
      ),
      findsOneWidget,
    );
    expect(find.textContaining('also needs it unlocked'), findsOneWidget);
    // it is only in the way of overwriting that
    expect(find.byType(CheckboxListTile), findsNothing);
    expect(find.text('No change'), findsOneWidget);
    expect(button('Step back to Point 1 · no changes'), findsOneWidget);

    await tap(tester, find.text('Overwrite with 30%'));
    // nothing changes while it is locked
    expect(button('Step back to Point 1 · no changes'), findsOneWidget);
    await tap(tester, find.textContaining('Unlock kwong_pastry'));
    await tap(tester, button('Step back to Point 1 · 1 change'));
    final asked = api.asked.single.overwriteConflicts!.single;
    expect((asked.targetId, asked.field), (_conflict.targetId, 'percentage'));
    expect(api.asked.single.unlock, ['fv']);
  });

  testWidgets('it is not unlocked to overwrite what is no longer overwritten', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(items: [_conflict, _lock], toOverwrite: true),
      ],
      to: 1,
    );
    await tap(tester, find.text('Overwrite with 30%'));
    await tap(tester, find.textContaining('Unlock kwong_pastry'));
    await tap(tester, find.text('Keep 70%'));
    await tap(tester, confirm);
    expect(api.asked.single.overwriteConflicts, isEmpty);
    expect(api.asked.single.unlock, isEmpty);
  });

  testWidgets('each change is decided on its own, or all of them at once', (
    tester,
  ) async {
    final value = _item(
      ScheduledRolloutResult.UNDO_CONFLICT,
      current: 'tofu',
      set: 'chago',
      to: 'tofu',
      overwritten: 'juad',
    );
    await open(
      tester,
      given: (api) => api
        ..refuseStepBack = _refused('uni')
        ..changes = [
          _changes(items: [_conflict, value]),
        ],
      to: 1,
    );
    // a feature group's value has no history to say who changed it
    expect(find.text('Changed since this rollout set chago'), findsOneWidget);
    expect(find.textContaining('2 changed by someone since'), findsOneWidget);
    await tap(tester, find.text('Overwrite with juad'));
    await tap(tester, button('Step back to Point 1 · 1 change'));
    expect(api.asked.last.overwriteConflicts!.map((o) => o.targetId), [
      value.targetId,
    ]);

    await tap(tester, find.text('Overwrite all changes'));
    await tap(tester, button('Step back to Point 1 · 2 changes'));
    expect(api.asked.last.overwriteConflicts!.map((o) => o.targetId), [
      _conflict.targetId,
      value.targetId,
    ]);
  });

  testWidgets('a change made between two points is what it goes back to', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(
          items: [
            _item(
              ScheduledRolloutResult.UNDO_CONFLICT,
              current: 'juad',
              set: 'juad',
              to: 'fwend',
              overwritten: 'tofu',
              by: 'Ormkorn',
            ),
          ],
        ),
      ],
      to: 0,
    );
    expect(find.textContaining('between two points'), findsOneWidget);
    expect(find.text('Go back to fwend'), findsOneWidget);
    expect(find.text('Overwrite with tofu'), findsOneWidget);
    expect(button('Step back to the start · 1 change'), findsOneWidget);
  });

  testWidgets('there is no choice when they changed it to what it was', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(
          items: [
            _item(
              ScheduledRolloutResult.UNDO_CONFLICT,
              current: 'tofu',
              set: 'juad',
              to: 'tofu',
              overwritten: 'tofu',
              by: 'Ormkorn',
            ),
          ],
        ),
      ],
      to: 1,
    );
    expect(find.byType(SegmentedButton<bool>), findsNothing);
    expect(find.text('No change'), findsOneWidget);
    expect(find.text('Overwrite all changes'), findsNothing);
  });

  testWidgets('a locked one says what happens if it is not unlocked', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(
          needsUnlock: true,
          items: [
            _item(
              ScheduledRolloutResult.UNDONE,
              current: 'juad',
              set: 'juad',
              to: 'tofu',
            ),
            _lock,
          ],
        ),
      ],
      to: 1,
    );
    expect(find.textContaining('left incomplete'), findsOneWidget);
    expect(find.text('Not changed, as it is locked'), findsOneWidget);
    expect(button('Step back to Point 1 · no changes'), findsOneWidget);
    await tap(tester, find.textContaining('Unlock kwong_pastry'));
    expect(find.textContaining('left incomplete'), findsNothing);
    expect(find.text('Goes back to tofu'), findsOneWidget);
    await tap(tester, button('Step back to Point 1 · 1 change'));
    expect(api.asked.single.unlock, ['fv']);
  });

  testWidgets('says what can not be put back, and what the lock becomes', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(
          items: [
            _item(
              ScheduledRolloutResult.SKIPPED_ORPHANED,
              type: ScheduledRolloutTargetType.FV_INLINE,
            ),
            _item(
              ScheduledRolloutResult.UNDONE,
              type: ScheduledRolloutTargetType.FV_APP_LINK,
              field: 'percentage',
              current: 200000,
            ),
            _item(
              ScheduledRolloutResult.UNDONE,
              type: null,
              field: 'lock',
              current: false,
              set: false,
              to: true,
            ),
          ],
        ),
        _changes(
            items: [
              _item(
                ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED,
                current: 'juad',
                to: 'juad',
              ),
            ],
          )
          ..featureKey = 'chago'
          ..featureValueId = 'other',
      ],
      to: 0,
    );
    expect(find.textContaining('No longer there'), findsOneWidget);
    expect(find.text("Goes back to Strategy's own percentage"), findsOneWidget);
    expect(find.text('Goes back to Locked'), findsOneWidget);
    expect(find.text('Archived, so it stays as it is'), findsOneWidget);
    expect(find.textContaining('chago is archived'), findsOneWidget);
    expect(button('Step back to the start · 2 changes'), findsOneWidget);
  });

  group('back to the start', () {
    final andCancel = find.text('Then cancel the rollout');

    testWidgets('it can be cancelled in one go', (tester) async {
      await open(tester, to: 1);
      expect(andCancel, findsNothing);
      await goTo(tester, 0);
      await tap(tester, andCancel);
      expect(find.textContaining('is then cancelled'), findsOneWidget);
      await tap(tester, confirm);
      expect(api.asked.single.toAt, isNull);
      expect(api.did, ['step back', 'cancel']);
    });

    testWidgets('it is not cancelled unless they say so', (tester) async {
      await open(tester, to: 0);
      await tap(tester, andCancel);
      await goTo(tester, 1);
      await goTo(tester, 0);
      await tap(tester, confirm);
      expect(api.did, ['step back']);
    });

    testWidgets('it is not cancelled if some of it could not be undone', (
      tester,
    ) async {
      await open(
        tester,
        given: (api) =>
            api.becomes = ScheduledRolloutStatus.STEP_BACK_INCOMPLETE,
        to: 0,
      );
      await tap(tester, andCancel);
      await tap(tester, confirm);
      expect(api.did, ['step back']);
      expect(find.textContaining('Step back incomplete'), findsOneWidget);
    });

    testWidgets('it is not offered when something archived would be left', (
      tester,
    ) async {
      await open(
        tester,
        given: (api) => api.changes = [
          _changes(
            items: [
              _item(
                ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED,
                current: 'juad',
                set: 'juad',
                to: 'tofu',
              ),
            ],
          ),
        ],
        to: 0,
      );
      expect(andCancel, findsNothing);
      await tap(tester, confirm);
      expect(api.did, ['step back']);
    });

    testWidgets('it says so if it was stepped back but not cancelled', (
      tester,
    ) async {
      await open(
        tester,
        given: (api) => api.refuseCancel = _refused('uni did it first'),
        to: 0,
      );
      await tap(tester, andCancel);
      await tap(tester, confirm);
      expect(find.byType(RolloutStepBackScreen), findsNothing);
      await tester.pumpWidget(_app(client.snackbars.single!));
      expect(
        find.textContaining('was stepped back, but it couldn\'t be cancelled'),
        findsOneWidget,
      );
      expect(find.textContaining('uni did it first'), findsOneWidget);
    });

    testWidgets('one already cancelled is not offered it', (tester) async {
      await open(tester, status: ScheduledRolloutStatus.CANCELLED, to: 0);
      expect(find.textContaining('stays cancelled'), findsOneWidget);
      expect(find.textContaining('stays paused'), findsNothing);
      expect(andCancel, findsNothing);
    });
  });

  testWidgets('one refused because it has changed is checked again', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) {
        api.changes = [
          _changes(items: [_conflict]),
        ];
        api.refuseStepBack = _refused('It has changed since version 7');
      },
      to: 1,
    );
    await tap(tester, find.text('Overwrite with 30%'));
    api.rollout = _rollout(ScheduledRolloutStatus.PAUSED, version: 8);
    await tap(tester, confirm);
    expect(find.text('It has changed since version 7'), findsOneWidget);
    expect(api.previewed, [_at(0), _at(0)]);

    // what they chose was about how it was
    api.refuseStepBack = null;
    await tap(tester, button('Step back to Point 1 · no changes'));
    expect(api.asked.last.version, 8);
    expect(api.asked.last.overwriteConflicts, isEmpty);
    expect(api.did, ['step back']);
  });

  testWidgets('a point that has gone since has to be chosen again', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.refuseStepBack = _refused('It has changed'),
      to: 2,
    );
    api.positions = [_at(0)];
    await tap(tester, confirm);
    expect(find.text('It has changed'), findsOneWidget);
    expect(handle(tester), 3);
    expect(canConfirm(tester), isFalse);
  });

  testWidgets('one that can not be checked can not be done, and can be '
      'checked again', (tester) async {
    await open(
      tester,
      given: (api) =>
          api.refusePreview = _refused('A point is still being applied'),
      to: 1,
    );
    expect(find.text('A point is still being applied'), findsOneWidget);
    expect(canConfirm(tester), isFalse);

    api.refusePreview = null;
    await tap(tester, find.text('Check again'));
    expect(find.text('A point is still being applied'), findsNothing);
    expect(canConfirm(tester), isTrue);
  });

  testWidgets('the handle stays put while it is being read again', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.refusePreview = _refused('uni is busy'),
      to: 1,
    );
    final slow = api.slowRead = Completer();
    await tester.tap(find.text('Check again'));
    await tester.pump();
    expect(
      tester.widget<RolloutTrack>(find.byType(RolloutTrack)).onChanged,
      isNull,
    );
    api.refusePreview = null;
    slow.complete();
    await tester.pumpAndSettle();
    expect(handle(tester), 1);
    expect(canConfirm(tester), isTrue);
  });

  testWidgets('a slow answer about another point is dropped', (tester) async {
    await open(tester);
    final slow = api.slowPreviews[_at(1)] = Completer();
    await tester.tapAt(at(tester, 2));
    // it is still being asked about, so this never settles
    await tester.pump(RolloutStepBackScreen.settles);
    expect(api.previewed, [_at(1)]);
    api.changes = [];
    await tester.tapAt(at(tester, 1));
    // not even while the handle is still settling
    slow.complete();
    await tester.pump();
    expect(canConfirm(tester), isFalse);
    await tester.pump(RolloutStepBackScreen.settles);
    await tester.pumpAndSettle();
    expect(find.text('No feature value would change.'), findsOneWidget);
    expect(find.text('Goes back to tofu'), findsNothing);
  });

  testWidgets('one refused after they have left is still said', (tester) async {
    await open(tester, to: 1);
    final slow = api.slowStepBack = Completer();
    api.refuseStepBack = _refused('uni changes it');
    await tester.tap(confirm);
    await tester.pump();
    // it is only asked for once
    expect(canConfirm(tester), isFalse);
    await tap(tester, find.byTooltip('Back to scheduled rollouts'));
    slow.complete();
    await tester.pumpAndSettle();
    expect(api.asked, hasLength(1));
    await tester.pumpWidget(_app(client.snackbars.single!));
    expect(find.textContaining("couldn't be stepped back"), findsOneWidget);
    expect(find.textContaining('uni changes it'), findsOneWidget);
  });

  testWidgets('a running one is paused first, once they agree', (tester) async {
    await page(tester, ScheduledRolloutStatus.RUNNING);
    await tap(tester, find.byTooltip('Actions for Always Wonder'));
    await tap(tester, find.text('Pause and step back'));
    expect(api.did, isEmpty);
    expect(find.byType(RolloutStepBackScreen), findsNothing);

    await tap(tester, button('Pause and step back'));
    expect(api.did, ['pause']);
    expect(client.overlay.value, isNull);
    expect(find.text('Paused for stepping back'), findsOneWidget);
    expect(handle(tester), 3);
  });

  group('from looking at it', () {
    Future<void> view(
      WidgetTester tester,
      ScheduledRolloutStatus status,
    ) async {
      await page(tester, status);
      await tap(tester, find.byTooltip('View Always Wonder'));
    }

    testWidgets('it is stepped back to the point they are at', (tester) async {
      await view(tester, ScheduledRolloutStatus.RUNNING);
      expect(find.text('Step back to here'), findsNothing);
      await tester.tapAt(at(tester, 1));
      await tester.pumpAndSettle();
      expect(find.textContaining('is paused first'), findsOneWidget);

      await tap(tester, button('Step back to here'));
      expect(api.did, isEmpty);
      await tap(tester, button('Pause and step back'));
      expect(api.did, ['pause']);
      expect(handle(tester), 1);
      expect(api.previewed, [_at(0)]);

      await tap(tester, button('Step back to Point 1 · 1 change'));
      expect(api.asked.single.toAt, _at(0));
      expect(find.byType(RolloutViewer), findsOneWidget);
    });

    testWidgets('it does not go back when an older look is answered last', (
      tester,
    ) async {
      await view(tester, ScheduledRolloutStatus.RUNNING);
      // the timer's look reads it running, and is slow to answer
      final slow = api.slowRead = Completer();
      await tester.pump(RolloutViewer.idle);
      api.slowRead = null;

      await tap(tester, find.text('Pause'));
      await tap(tester, button('Pause'));
      expect(api.did, ['pause']);
      expect(find.text('Paused'), findsOneWidget);

      slow.complete();
      await tester.pumpAndSettle();
      expect(find.text('Paused'), findsOneWidget);
    });

    testWidgets('to before it started, too', (tester) async {
      await view(tester, ScheduledRolloutStatus.PAUSED);
      await tester.tapAt(at(tester, 0));
      await tester.pumpAndSettle();
      await tap(tester, button('Step back to here'));
      expect(handle(tester), 0);
      expect(api.previewed, [null]);
    });

    for (final status in [
      ScheduledRolloutStatus.PAUSED,
      ScheduledRolloutStatus.RUNNING,
    ]) {
      testWidgets('but not to a point it can not go back to, and says so, '
          'when $status', (tester) async {
        await view(tester, status);
        api.positions = [_at(1)];
        await tester.tapAt(at(tester, 1));
        await tester.pumpAndSettle();
        await tap(tester, button('Step back to here'));
        expect(
          find.text(
            "It can't be stepped back to Point 1. Choose another point, or "
            'before it started.',
          ),
          findsOneWidget,
        );
        // nothing is paused or opened for it
        expect(client.overlay.value, isNull);
        expect(api.did, isEmpty);
        expect(find.byType(RolloutStepBackScreen), findsNothing);
        expect(api.previewed, isEmpty);

        // and not about another point
        await tester.tapAt(at(tester, 0));
        await tester.pumpAndSettle();
        expect(find.textContaining("It can't be stepped back"), findsNothing);
      });
    }

    testWidgets('unless they may only look', (tester) async {
      await page(tester, ScheduledRolloutStatus.PAUSED);
      api.rollout.canEdit = false;
      await tap(tester, find.byTooltip('View Always Wonder'));
      await tester.tapAt(at(tester, 1));
      await tester.pumpAndSettle();
      expect(find.byType(FilledButton), findsNothing);
      expect(find.byType(OutlinedButton), findsOneWidget);
      await tap(tester, find.byTooltip('Actions for Always Wonder'));
      // copying it, and seeing who may edit it
      expect(find.byType(PopupMenuItem<VoidCallback>), findsNWidgets(2));
      expect(find.text('Copy'), findsOneWidget);
      expect(find.text('Editors'), findsOneWidget);
    });

    testWidgets('it can be paused, and shows that it is', (tester) async {
      await view(tester, ScheduledRolloutStatus.RUNNING);
      expect(find.text('Edit'), findsNothing);
      await tap(tester, find.text('Pause'));
      await tap(tester, button('Pause'));
      expect(api.did, ['pause']);
      expect(find.text('Paused'), findsOneWidget);
      expect(find.text('Resume'), findsOneWidget);
      expect(find.text('Edit'), findsOneWidget);
    });
  });

  testWidgets('with more points than there is room for, the ones that matter '
      'are named', (tester) async {
    tester.view.physicalSize = const Size(700, 400);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    await tester.pumpWidget(
      _app(
        RolloutTrack(
          testId: 'ling',
          stops: [for (var i = 0; i < 40; i++) RolloutStop('Kwong $i')],
          index: 20,
          now: 30,
          nowLabel: 'Now',
          says: (i) => 'Kwong $i',
          onChanged: (_) {},
        ),
      ),
    );
    for (final i in [0, 20, 30]) {
      expect(find.text('Kwong $i'), findsOneWidget);
    }
    expect(find.textContaining('Kwong'), findsNWidgets(4));
    expect(tester.takeException(), isNull);
  });
}
