import 'dart:async';
import 'dart:convert';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/scheduled_rollouts_route.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_step_back.dart';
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
  }) async => rollout;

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
    return rollout = _rollout(ScheduledRolloutStatus.PAUSED);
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
}) => ScheduledRolloutStepBackItem(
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
  String? by,
}) => ScheduledRolloutStepBackFeatureValue(
  featureValueId: 'fv',
  featureKey: 'kwong_pastry',
  needsUnlock: needsUnlock,
  needsUnlockToOverwrite: toOverwrite || needsUnlock,
  changedSinceVersion: by == null ? null : 9,
  changedSinceBy: by == null
      ? null
      : OptionalAnemicPerson(id: 'p', name: by, type: PersonType.person),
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

  Future<void> choose(WidgetTester tester, String to) async {
    await tester.tap(
      find.byType(DropdownButton<({DateTime? toAt, bool cancel})>),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text(to).last);
    await tester.pumpAndSettle();
  }

  /// opened from the list, and gone back to [to]
  Future<void> open(
    WidgetTester tester, {
    ScheduledRolloutStatus status = ScheduledRolloutStatus.PAUSED,
    void Function(_Api)? given,
    String? to,
  }) async {
    await page(tester, status);
    given?.call(api);
    await tester.tap(find.byTooltip('Actions for Always Wonder'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Step back'));
    await tester.pumpAndSettle();
    if (to != null) await choose(tester, to);
  }

  final confirm = find.byType(FilledButton);
  bool canConfirm(WidgetTester tester) =>
      tester.widget<FilledButton>(confirm).onPressed != null;

  testWidgets('nothing is chosen or done until they say where to', (
    tester,
  ) async {
    await open(tester);
    expect(find.text('Step back: Always Wonder'), findsOneWidget);
    expect(api.previewed, isEmpty);
    expect(canConfirm(tester), isFalse);

    await choose(tester, pointText(_at(1)));
    expect(api.previewed, [_at(1)]);
    expect(find.text('Default value'), findsOneWidget);
    expect(find.text('From juad to tofu'), findsOneWidget);
    expect(api.asked, isEmpty);

    await tester.tap(confirm);
    await tester.pumpAndSettle();
    expect(api.asked.single.version, 7);
    expect(api.asked.single.toAt, _at(1));
    expect(api.asked.single.overwriteConflicts, isEmpty);
    expect(api.asked.single.unlock, isEmpty);
    expect(api.did, ['step back']);
    expect(find.byType(RolloutStepBackScreen), findsNothing);
  });

  testWidgets('where it is can be chosen while something is left there', (
    tester,
  ) async {
    await open(tester, given: (api) => api.positions = [_at(2), _at(1)]);
    await choose(tester, '${pointText(_at(2))} (where it is now)');
    expect(api.previewed, [_at(2)]);
  });

  testWidgets('a change someone made is kept, unless they say otherwise', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(items: [_conflict], by: 'Ormkorn', toOverwrite: true),
      ],
      to: pointText(_at(0)),
    );
    expect(find.text('Strategy uni'), findsOneWidget);
    expect(find.text('Stays at 70%'), findsOneWidget);
    expect(
      find.text('Changed since: this rollout set it to 60%.'),
      findsOneWidget,
    );
    expect(
      find.text('Ormkorn has changed this feature since.'),
      findsOneWidget,
    );
    // it is only in the way of overwriting that
    expect(find.textContaining('Unlock kwong_pastry'), findsNothing);

    await tester.tap(find.textContaining('Overwrite the changes'));
    await tester.pumpAndSettle();
    expect(find.text('From 70% to 30%'), findsOneWidget);
    await tester.tap(find.textContaining('Unlock kwong_pastry'));
    await tester.pumpAndSettle();
    await tester.tap(confirm);
    await tester.pumpAndSettle();
    expect(api.asked.single.overwriteConflicts, ['fv']);
    expect(api.asked.single.unlock, ['fv']);
  });

  testWidgets('it is not unlocked to overwrite what is no longer overwritten', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [
        _changes(items: [_conflict], toOverwrite: true),
      ],
      to: pointText(_at(0)),
    );
    await tester.tap(find.textContaining('Overwrite the changes'));
    await tester.pumpAndSettle();
    await tester.tap(find.textContaining('Unlock kwong_pastry'));
    await tester.pumpAndSettle();
    await tester.tap(find.textContaining('Overwrite the changes'));
    await tester.pumpAndSettle();
    await tester.tap(confirm);
    await tester.pumpAndSettle();
    expect(api.asked.single.overwriteConflicts, isEmpty);
    expect(api.asked.single.unlock, isEmpty);
  });

  testWidgets('a locked one says what happens if it is not unlocked', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.changes = [_changes(needsUnlock: true)],
      to: pointText(_at(0)),
    );
    expect(find.textContaining('left incomplete'), findsOneWidget);
    await tester.tap(find.textContaining('Unlock kwong_pastry'));
    await tester.pumpAndSettle();
    expect(find.textContaining('left incomplete'), findsNothing);
    await tester.tap(confirm);
    await tester.pumpAndSettle();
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
            items: [_item(ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED)],
          )
          ..featureKey = 'chago'
          ..featureValueId = 'other',
      ],
      to: 'Before the first point',
    );
    expect(find.textContaining('No longer there'), findsOneWidget);
    expect(find.text("From 20% to Strategy's own percentage"), findsOneWidget);
    expect(find.text('From Unlocked to Locked'), findsOneWidget);
    expect(find.textContaining('chago is archived'), findsOneWidget);
    expect(find.byType(CheckboxListTile), findsNothing);
  });

  group('back to the start', () {
    const andCancel = 'Before the first point, then cancel it';

    testWidgets('it can be cancelled in one go', (tester) async {
      await open(tester, to: andCancel);
      expect(find.text('Step back and cancel'), findsOneWidget);
      expect(find.textContaining('and then cancels it'), findsOneWidget);
      await tester.tap(confirm);
      await tester.pumpAndSettle();
      expect(api.asked.single.toAt, isNull);
      expect(api.did, ['step back', 'cancel']);
    });

    testWidgets('it is not cancelled if some of it could not be undone', (
      tester,
    ) async {
      await open(
        tester,
        given: (api) =>
            api.becomes = ScheduledRolloutStatus.STEP_BACK_INCOMPLETE,
        to: andCancel,
      );
      await tester.tap(confirm);
      await tester.pumpAndSettle();
      expect(api.did, ['step back']);
      expect(find.textContaining('Step back incomplete'), findsOneWidget);
    });

    testWidgets('it says so if it was stepped back but not cancelled', (
      tester,
    ) async {
      await open(
        tester,
        given: (api) => api.refuseCancel = _refused('uni did it first'),
        to: andCancel,
      );
      await tester.tap(confirm);
      await tester.pumpAndSettle();
      expect(find.byType(RolloutStepBackScreen), findsNothing);
      await tester.pumpWidget(_app(client.snackbars.single!));
      expect(
        find.textContaining('was stepped back, but it couldn\'t be cancelled'),
        findsOneWidget,
      );
      expect(find.textContaining('uni did it first'), findsOneWidget);
    });

    testWidgets('choosing to cancel as well keeps what was ticked', (
      tester,
    ) async {
      await open(
        tester,
        given: (api) => api.changes = [_changes(needsUnlock: true)],
        to: 'Before the first point',
      );
      await tester.tap(find.textContaining('Unlock kwong_pastry'));
      await tester.pumpAndSettle();
      await choose(tester, andCancel);
      expect(api.previewed, [null]);
      await tester.tap(confirm);
      await tester.pumpAndSettle();
      expect(api.asked.single.unlock, ['fv']);
    });

    testWidgets('one already cancelled is not offered it', (tester) async {
      await open(tester, status: ScheduledRolloutStatus.CANCELLED);
      expect(find.textContaining('It stays cancelled'), findsOneWidget);
      await tester.tap(
        find.byType(DropdownButton<({DateTime? toAt, bool cancel})>),
      );
      await tester.pumpAndSettle();
      expect(find.text('Before the first point'), findsWidgets);
      expect(find.text(andCancel), findsNothing);
    });
  });

  testWidgets('one refused because it has changed is checked again', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) {
        api.changes = [_changes(needsUnlock: true)];
        api.refuseStepBack = _refused('It has changed since version 7');
      },
      to: pointText(_at(0)),
    );
    await tester.tap(find.textContaining('Unlock kwong_pastry'));
    await tester.pumpAndSettle();
    api.rollout = _rollout(ScheduledRolloutStatus.PAUSED, version: 8);
    await tester.tap(confirm);
    await tester.pumpAndSettle();
    expect(find.text('It has changed since version 7'), findsOneWidget);
    expect(api.previewed, [_at(0), _at(0)]);
    // what they agreed to was about how it was
    expect(
      tester.widget<CheckboxListTile>(find.byType(CheckboxListTile)).value,
      isFalse,
    );

    api.refuseStepBack = null;
    await tester.tap(confirm);
    await tester.pumpAndSettle();
    expect(api.asked.last.version, 8);
    expect(api.asked.last.unlock, isEmpty);
    expect(api.did, ['step back']);
  });

  testWidgets('a point that has gone since has to be chosen again', (
    tester,
  ) async {
    await open(
      tester,
      given: (api) => api.refuseStepBack = _refused('It has changed'),
      to: pointText(_at(1)),
    );
    api.positions = [_at(0)];
    await tester.tap(confirm);
    await tester.pumpAndSettle();
    expect(find.text('It has changed'), findsOneWidget);
    expect(find.text('Choose a point'), findsOneWidget);
    expect(canConfirm(tester), isFalse);
  });

  testWidgets('one that can not be checked can not be done, and can be '
      'checked again', (tester) async {
    await open(
      tester,
      given: (api) =>
          api.refusePreview = _refused('A point is still being applied'),
      to: pointText(_at(0)),
    );
    expect(find.text('A point is still being applied'), findsOneWidget);
    expect(canConfirm(tester), isFalse);

    api.refusePreview = null;
    await tester.tap(find.text('Check again'));
    await tester.pumpAndSettle();
    expect(find.text('A point is still being applied'), findsNothing);
    expect(canConfirm(tester), isTrue);
  });

  testWidgets('a slow answer about another point is dropped', (tester) async {
    await open(tester);
    final slow = api.slowPreviews[_at(1)] = Completer();
    await tester.tap(
      find.byType(DropdownButton<({DateTime? toAt, bool cancel})>),
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text(pointText(_at(1))).last);
    // it is still being asked about, so this never settles
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    api.changes = [];
    await tester.tap(
      find.byType(DropdownButton<({DateTime? toAt, bool cancel})>),
    );
    await tester.pump();
    await tester.pump(const Duration(seconds: 1));
    await tester.tap(find.text(pointText(_at(0))).last);
    await tester.pumpAndSettle();
    expect(find.text('No feature value would change.'), findsOneWidget);

    slow.complete();
    await tester.pumpAndSettle();
    expect(find.text('No feature value would change.'), findsOneWidget);
    expect(find.text('From juad to tofu'), findsNothing);
  });

  testWidgets('one refused after they have left is still said', (tester) async {
    await open(tester, to: pointText(_at(0)));
    final slow = api.slowStepBack = Completer();
    api.refuseStepBack = _refused('uni changes it');
    await tester.tap(confirm);
    await tester.pump();
    // it is only asked for once
    expect(canConfirm(tester), isFalse);
    await tester.tap(find.byTooltip('Back to scheduled rollouts'));
    await tester.pumpAndSettle();
    slow.complete();
    await tester.pumpAndSettle();
    expect(api.asked, hasLength(1));
    await tester.pumpWidget(_app(client.snackbars.single!));
    expect(find.textContaining("couldn't be stepped back"), findsOneWidget);
    expect(find.textContaining('uni changes it'), findsOneWidget);
  });

  testWidgets('a running one is paused first, once they agree', (tester) async {
    await page(tester, ScheduledRolloutStatus.RUNNING);
    await tester.tap(find.byTooltip('Actions for Always Wonder'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('Pause and step back'));
    await tester.pumpAndSettle();
    expect(api.did, isEmpty);
    expect(find.byType(RolloutStepBackScreen), findsNothing);

    await tester.tap(find.widgetWithText(FilledButton, 'Pause and step back'));
    await tester.pumpAndSettle();
    expect(api.did, ['pause']);
    expect(client.overlay.value, isNull);
    expect(find.text('Step back: Always Wonder'), findsOneWidget);
    expect(find.text('Choose a point'), findsOneWidget);
  });
}
