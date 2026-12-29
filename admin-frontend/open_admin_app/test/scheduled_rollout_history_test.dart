import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_viewer.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

final _ten = DateTime.utc(2027, 1, 4, 10);
DateTime _at(int hours) => _ten.add(Duration(hours: hours));

class _Valley implements StreamValley {
  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      const Stream.empty();

  @override
  Stream<String?> get currentEnvIdStream => const Stream.empty();

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final _valley = _Valley();

  @override
  StreamValley get streamValley => _valley;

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
  List<ScheduledRolloutLogEntry> entries;
  Object? refuse;
  int reads = 0;

  _Api(this.rollout, this.entries);

  @override
  Future<ScheduledRollout> getScheduledRollout(
    String id, {
    dynamic options,
  }) async => rollout;

  @override
  Future<ScheduledRolloutLog> getScheduledRolloutLog(
    String id, {
    dynamic options,
  }) async {
    reads++;
    if (refuse case final e?) throw e;
    return ScheduledRolloutLog(entries: entries);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

ScheduledRollout _rollout({
  ScheduledRolloutStatus status = ScheduledRolloutStatus.PAUSED,
  int version = 7,
  DateTime? archivedAt,
}) => ScheduledRollout(
  id: 'r',
  version: version,
  environmentId: 'env',
  applicationId: 'app',
  name: 'Always Wonder',
  timeZone: 'Asia/Bangkok',
  status: status,
  archivedAt: archivedAt,
  points: [_at(0), _at(1)],
  positionAt: _at(0),
  problems: [],
  canEdit: false,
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
      targets: [
        ScheduledRolloutTarget(
          id: 't',
          type: ScheduledRolloutTargetType.FV_DEFAULT,
          state: ScheduledRolloutTargetState.OK,
          steps: [],
        ),
        ScheduledRolloutTarget(
          id: 'uni',
          type: ScheduledRolloutTargetType.FV_INLINE,
          strategyRef: 'uni',
          strategyName: 'uni',
          state: ScheduledRolloutTargetState.ORPHANED,
          steps: [],
        ),
      ],
    ),
  ],
);

ScheduledRolloutLogResult _result(
  ScheduledRolloutResult result, {
  String? fv = 'fv',
  String? target,
  String? message,
}) => ScheduledRolloutLogResult(
  featureValueId: fv,
  targetId: target,
  result: result,
  message: message,
);

ScheduledRolloutLogEntry _entry({
  String id = 'e',
  ScheduledRolloutTickKind? kind = ScheduledRolloutTickKind.POINT,
  DateTime? pointAt,
  bool done = true,
  DateTime? undoneAt,
  List<ScheduledRolloutLogResult> results = const [],
}) => ScheduledRolloutLogEntry(
  id: id,
  kind: kind,
  stepBack: false,
  pointAt: pointAt ?? _at(0),
  whenDone: done ? _at(3) : null,
  undoneAt: undoneAt,
  results: results,
);

ScheduledRolloutLogEntry _back(
  List<ScheduledRolloutLogResult> results, {
  DateTime? to,
  bool incomplete = false,
}) => ScheduledRolloutLogEntry(
  id: 'back',
  incomplete: incomplete,
  stepBack: true,
  pointAt: to,
  fromAt: _at(1),
  who: OptionalAnemicPerson(id: 'p', name: 'Ormkorn', type: PersonType.person),
  whenDone: _at(4),
  results: results,
);

void main() {
  late _Api api;

  /// the viewer, with [entries] as its history
  Future<void> view(
    WidgetTester tester,
    List<ScheduledRolloutLogEntry> entries, {
    ScheduledRollout? rollout,
    Object? refuse,
    bool open = true,
  }) async {
    tester.view.physicalSize = const Size(1600, 6000);
    tester.view.devicePixelRatio = 1;
    addTearDown(tester.view.reset);
    api = _Api(rollout ?? _rollout(), entries)..refuse = refuse;
    final bloc = ScheduledRolloutsBloc(
      _Client(),
      api: api,
      features: _Features(),
      groups: _Groups(),
    );
    addTearDown(bloc.dispose);
    final edit = await bloc.latest('r');
    await tester.pumpWidget(
      MaterialApp(
        key: UniqueKey(),
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          body: SingleChildScrollView(
            child: RolloutViewer(bloc: bloc, edit: edit, now: () => _at(5)),
          ),
        ),
      ),
    );
    await tester.pump();
    if (open) {
      await tester.tap(find.text('Show history'));
      await tester.pumpAndSettle();
    }
  }

  testWidgets('it is only read once it is opened, and can be closed again', (
    tester,
  ) async {
    await view(tester, [_entry()], open: false);
    expect(find.text('History'), findsOneWidget);
    expect(api.reads, 0);
    await tester.tap(find.text('Show history'));
    await tester.pumpAndSettle();
    expect(api.reads, 1);
    expect(find.text('Point 1 · ${pointText(_at(0))}'), findsOneWidget);
    await tester.tap(find.text('Hide history'));
    await tester.pumpAndSettle();
    expect(find.text('Point 1 · ${pointText(_at(0))}'), findsNothing);
  });

  testWidgets('a draft has none, and one that has yet to start says so', (
    tester,
  ) async {
    await view(
      tester,
      [],
      rollout: _rollout(status: ScheduledRolloutStatus.DRAFT),
      open: false,
    );
    expect(find.text('Show history'), findsNothing);
    await view(
      tester,
      [],
      rollout: _rollout(status: ScheduledRolloutStatus.SCHEDULED),
    );
    expect(find.text('Nothing has run yet.'), findsOneWidget);
  });

  testWidgets('an archived one still has it', (tester) async {
    await view(tester, [_entry()], rollout: _rollout(archivedAt: _at(4)));
    expect(find.text('Point 1 · ${pointText(_at(0))}'), findsOneWidget);
  });

  testWidgets('it says what was done to each part, and why something was not', (
    tester,
  ) async {
    await view(tester, [
      _entry(
        results: [
          _result(ScheduledRolloutResult.APPLIED, target: 't'),
          _result(ScheduledRolloutResult.SKIPPED_ORPHANED, target: 'uni'),
          _result(ScheduledRolloutResult.NO_CHANGE, target: 'chago'),
          _result(ScheduledRolloutResult.APPLIED, fv: 'tofu', target: 'juad'),
          _result(
            ScheduledRolloutResult.SKIPPED_NO_PERMISSION,
            fv: null,
            message: 'Ling needs the UNLOCK permission in the environment',
          ),
        ],
      ),
    ]);
    for (final line in [
      'kwong_pastry · Default value · Changed',
      'kwong_pastry · Strategy uni · Skipped, as it was no longer there',
      'kwong_pastry · Something it no longer changes · Already as it should be',
      'A feature it no longer covers · Changed',
      'Not run, as whoever enabled it lacked a permission. '
          'Ling needs the UNLOCK permission in the environment',
    ]) {
      expect(find.text(line), findsOneWidget, reason: line);
    }
    // not by colour alone
    expect(find.byIcon(Icons.check), findsNWidgets(3));
    expect(find.byIcon(Icons.error_outline), findsNWidgets(2));
  });

  testWidgets('it says what kind of run each was, and which was undone', (
    tester,
  ) async {
    await view(tester, [
      _entry(id: 'a', kind: ScheduledRolloutTickKind.RETRY, done: false),
      _entry(id: 'b', kind: ScheduledRolloutTickKind.FINISH_NOW),
      _entry(id: 'c', kind: ScheduledRolloutTickKind.CATCH_UP),
      _entry(id: 'd', pointAt: _at(1), undoneAt: _at(4)),
      // a point that was since edited away
      _entry(id: 'e', pointAt: _at(9)),
    ]);
    final first = 'Point 1 · ${pointText(_at(0))}';
    expect(find.text('Retry of $first'), findsOneWidget);
    expect(find.text('Not finished yet'), findsOneWidget);
    expect(find.text('Finish now, to $first'), findsOneWidget);
    expect(find.text('Catch up to $first'), findsOneWidget);
    expect(find.text('Point 2 · ${pointText(_at(1))}'), findsOneWidget);
    expect(
      find.text('Finished ${pointText(_at(3))} · Undone ${pointText(_at(4))}'),
      findsOneWidget,
    );
    expect(find.text(pointText(_at(9))), findsOneWidget);
    // all but the one that is still being done
    expect(find.text('Nothing was recorded for it.'), findsNWidgets(4));
  });

  testWidgets('a step back says who did it, and what it undid or kept', (
    tester,
  ) async {
    await view(tester, [
      _back([
        _result(ScheduledRolloutResult.UNDONE, message: 'lock: locked'),
        _result(ScheduledRolloutResult.UNDONE, message: 'default value'),
        _result(
          ScheduledRolloutResult.UNDO_CONFLICT,
          message: 'uni percentage',
        ),
        _result(
          ScheduledRolloutResult.UNDO_OVERWRITTEN,
          message: 'char-siu value',
        ),
        _result(ScheduledRolloutResult.FAILED, message: 'It is locked'),
      ]),
    ]);
    expect(find.text('Step back to before it started'), findsOneWidget);
    for (final line in [
      'Finished ${pointText(_at(4))} · By Ormkorn',
      'kwong_pastry · Lock · Locked · Undone',
      'kwong_pastry · Default value · Undone',
      'kwong_pastry · Percentage of uni · Kept, as it had been changed since',
      'kwong_pastry · Value of char-siu · Undone, overwriting a change made since',
      'kwong_pastry · Failed. It is locked',
    ]) {
      expect(find.text(line), findsOneWidget, reason: line);
    }

    await view(tester, [_back([], to: _at(0))]);
    expect(
      find.text('Step back to Point 1 · ${pointText(_at(0))}'),
      findsOneWidget,
    );
  });

  testWidgets('a step back that failed or stopped does not say it finished', (
    tester,
  ) async {
    await view(tester, [_back([], incomplete: true)]);
    expect(
      find.text(
        'Ended ${pointText(_at(4))}, but not everything was undone'
        ' · By Ormkorn',
      ),
      findsOneWidget,
    );
    expect(find.textContaining('Finished'), findsNothing);
  });

  testWidgets('older entries are shown when they are asked for', (
    tester,
  ) async {
    await view(tester, [
      for (var i = 0; i < 25; i++) _entry(id: '$i', pointAt: _at(10 + i)),
    ]);
    expect(find.text(pointText(_at(29))), findsOneWidget);
    expect(find.text(pointText(_at(30))), findsNothing);
    await tester.tap(find.text('Show more'));
    await tester.pumpAndSettle();
    expect(find.text(pointText(_at(34))), findsOneWidget);
    expect(find.text('Show more'), findsNothing);
  });

  testWidgets('it is read again though the rollout has not changed', (
    tester,
  ) async {
    await view(tester, [_entry(done: false)]);
    expect(find.text('Not finished yet'), findsOneWidget);
    api.entries = [_entry()];
    await tester.pump(RolloutViewer.idle);
    await tester.pumpAndSettle();
    expect(find.text('Not finished yet'), findsNothing);
    expect(find.text('Finished ${pointText(_at(3))}'), findsOneWidget);
    // a retry that changes nothing is only in the history
    api.entries = [
      _entry(id: 'n', kind: ScheduledRolloutTickKind.RETRY),
      _entry(),
    ];
    await tester.pump(RolloutViewer.idle);
    await tester.pumpAndSettle();
    expect(
      find.text('Retry of Point 1 · ${pointText(_at(0))}'),
      findsOneWidget,
    );
    // nothing is read for one that is closed
    await tester.tap(find.text('Hide history'));
    await tester.pumpAndSettle();
    final reads = api.reads;
    await tester.pump(RolloutViewer.idle);
    await tester.pumpAndSettle();
    expect(api.reads, reads);
  });

  testWidgets('it is read again when the rollout has changed', (tester) async {
    await view(tester, [_entry()]);
    api.rollout = _rollout(version: 8);
    api.entries = [_entry(id: 'n', pointAt: _at(1)), _entry()];
    await tester.pump(RolloutViewer.idle);
    await tester.pumpAndSettle();
    // once, not once for the look and again for the change
    expect(api.reads, 2);
    expect(find.text('Point 2 · ${pointText(_at(1))}'), findsOneWidget);
  });

  testWidgets('one that could not be read says so, and is tried again', (
    tester,
  ) async {
    await view(tester, [_entry()], refuse: ApiException(500, 'Keep Silent'));
    expect(find.text('Nothing has run yet.'), findsNothing);
    api.refuse = null;
    await tester.tap(find.byIcon(Icons.refresh));
    await tester.pumpAndSettle();
    expect(find.text('Point 1 · ${pointText(_at(0))}'), findsOneWidget);
    expect(find.byIcon(Icons.refresh), findsNothing);
  });
}
