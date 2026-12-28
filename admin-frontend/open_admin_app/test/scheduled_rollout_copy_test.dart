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
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_copy.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_match.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

final _ten = DateTime.utc(2027, 1, 4, 10);
DateTime _at(int hours) => _ten.add(Duration(hours: hours));

Environment _environment(String id) => Environment(
  id: id,
  name: id,
  description: '',
  version: 1,
  applicationId: 'app',
  production: false,
);

ScheduledRollout _rollout({
  String id = 'r',
  String name = 'Always Wonder',
  String environment = 'isaan',
  String feature = 'kwong_pastry',
  bool unlock = false,
}) => ScheduledRollout(
  id: id,
  version: 1,
  environmentId: environment,
  applicationId: 'app',
  name: name,
  timeZone: 'Asia/Bangkok',
  status: ScheduledRolloutStatus.COMPLETED,
  points: [_at(0), _at(3)],
  problems: [],
  canEdit: true,
  whenCreated: _ten,
  whenUpdated: _ten,
  owner: OptionalAnemicPerson(
    id: 'ling',
    name: 'Lingling Kwong',
    type: PersonType.person,
  ),
  featureValues: [
    ScheduledRolloutFeatureValue(
      featureValueId: 'fv',
      featureId: 'f',
      featureKey: feature,
      outstanding: false,
      unlock: unlock,
      relockAtEnd: false,
      targets: [],
    ),
  ],
);

ScheduledRolloutMatchRules _country(String country) =>
    ScheduledRolloutMatchRules(
      attributes: [
        RolloutStrategyAttribute(
          conditional: RolloutStrategyAttributeConditional.EQUALS,
          fieldName: 'country',
          type: RolloutStrategyFieldType.STRING,
          values: [country],
        ),
      ],
    );

ScheduledRolloutMatchCandidate _candidate(
  String name, {
  bool sameName = false,
  bool sameRules = false,
  String country = 'thailand',
}) => ScheduledRolloutMatchCandidate(
  strategyRef: 'ref-$name',
  name: name,
  sameName: sameName,
  sameRules: sameRules,
  rules: [_country(country)],
);

ScheduledRolloutStep _percent(int hours, int percent) => ScheduledRolloutStep(
  at: _at(hours),
  percentage: ScheduledRolloutPercentageChange(set_: percent * 10000),
);

ScheduledRolloutCopyTarget _asked(
  String name,
  List<ScheduledRolloutMatchCandidate> candidates, {
  int from = 0,
}) => ScheduledRolloutCopyTarget(
  targetId: 't-$name',
  type: ScheduledRolloutTargetType.FV_INLINE,
  strategyName: name,
  needsMatch: true,
  candidates: candidates,
  rules: [_country('thailand')],
  steps: [_percent(from, 25), _percent(3, 100)],
);

ScheduledRolloutCopyTarget _byDefault({
  ScheduledRolloutLeftOutReason? leftOut,
}) => ScheduledRolloutCopyTarget(
  targetId: 't-default',
  type: ScheduledRolloutTargetType.FV_DEFAULT,
  needsMatch: false,
  candidates: [],
  rules: [],
  leftOut: leftOut,
  steps: [
    ScheduledRolloutStep(
      at: _at(3),
      value: ScheduledRolloutValueChange(set_: 'char-siu'),
    ),
  ],
);

ScheduledRolloutCopyPreview _preview(
  List<ScheduledRolloutCopyTarget> targets, {
  bool locked = false,
  List<String> editors = const [],
  int revision = 7,
}) => ScheduledRolloutCopyPreview(
  revision: revision,
  points: [_at(0), _at(3)],
  editors: [
    for (final e in editors)
      AnemicPerson(id: e, name: e, email: '', type: PersonType.person),
  ],
  featureValues: [
    ScheduledRolloutCopyFeatureValue(
      featureId: 'f',
      featureKey: 'kwong_pastry',
      featureName: 'Kwong Pastry',
      featureValueId: 'there',
      locked: locked,
      targets: targets,
    ),
  ],
);

class _Valley implements StreamValley {
  final environments = BehaviorSubject.seeded([
    for (final e in ['isaan', 'khon kaen', 'uni']) _environment(e),
  ]);

  @override
  String? currentAppId = 'app';

  @override
  Stream<List<Environment>> get currentApplicationEnvironmentsStream =>
      environments.stream;

  @override
  Stream<String?> get currentEnvIdStream => const Stream.empty();

  @override
  Future<List<Environment>> getCurrentApplicationEnvironments() async => [];

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

class _Client implements ManagementRepositoryClientBloc {
  final chosen = <String?>[];
  int removed = 0;

  @override
  final _Valley streamValley = _Valley();

  @override
  void setCurrentEnvId(String? envId) => chosen.add(envId);

  @override
  void removeOverlay() => removed++;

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
  /// the original as it is now, if it has changed
  ScheduledRollout? original;

  /// what copying waits for
  Completer<void>? slowCopy;

  /// by environment
  final previews = <String, ScheduledRolloutCopyPreview>{};
  final slow = <String, Completer<void>>{};
  final copied = <CopyScheduledRollout>[];
  final lists = <String, Object>{};
  Object? refuse;

  @override
  Future<ScheduledRolloutCopyPreview> previewScheduledRolloutCopy(
    String id,
    ScheduledRolloutCopyTo scheduledRolloutCopyTo, {
    dynamic options,
  }) async {
    final to = scheduledRolloutCopyTo.environmentId;
    await slow[to]?.future;
    return previews[to]!;
  }

  @override
  Future<ScheduledRollout> copyScheduledRollout(
    String id,
    CopyScheduledRollout copyScheduledRollout, {
    dynamic options,
  }) async {
    copied.add(copyScheduledRollout);
    await slowCopy?.future;
    if (refuse case final e?) throw e;
    return _rollout(
      id: 'copy',
      name: copyScheduledRollout.name,
      environment: copyScheduledRollout.environmentId,
    );
  }

  @override
  Future<ScheduledRollout> getScheduledRollout(
    String id, {
    dynamic options,
  }) async => id == 'r' && original != null
      ? original!
      : _rollout(id: id, environment: id == 'r' ? 'isaan' : 'uni');

  @override
  Future<ScheduledRolloutList> listScheduledRollouts(
    String eid, {
    bool? includeArchived,
    dynamic options,
  }) async => switch (lists[eid]) {
    final List<ScheduledRollout> l => ScheduledRolloutList(
      scheduledRollouts: l,
    ),
    null => ScheduledRolloutList(scheduledRollouts: []),
    final e => throw e,
  };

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

void main() {
  late _Client client;
  late _Api api;
  late ScheduledRolloutsBloc bloc;
  final opened = <RolloutOpen?>[];

  Future<void> start(WidgetTester tester) async {
    tester.view.physicalSize = const Size(1280, 2400);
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
    opened.clear();
    bloc.editing.listen(opened.add);
    await tester.pump();
  }

  Future<void> show(WidgetTester tester, Widget child) async {
    await tester.pumpWidget(
      MaterialApp(
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(
          // a dialog scrolls what is in it
          body: child is RolloutPickDialog
              ? child
              : SingleChildScrollView(child: child),
        ),
      ),
    );
    await tester.pumpAndSettle();
  }

  Future<void> copying(
    WidgetTester tester, {
    String to = 'uni',
    bool unlock = false,
    DateTime? now,
  }) {
    final source = api.original = _rollout(unlock: unlock);
    return show(
      tester,
      RolloutCopyScreen(
        bloc: bloc,
        copying: RolloutCopying(source, to),
        now: () => now ?? _at(100),
      ),
    );
  }

  Future<void> tap(WidgetTester tester, String id) async {
    await tester.tap(_byId(id));
    await tester.pumpAndSettle();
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

  String text(WidgetTester tester, String id) => tester
      .widget<TextField>(
        find.descendant(of: _byId(id), matching: find.byType(TextField)),
      )
      .controller!
      .text;

  group('matching', () {
    testWidgets(
      'every strategy has to be matched or left out before going on',
      (tester) async {
        await start(tester);
        api.previews['uni'] = _preview([
          _asked('isaan', [
            _candidate('isaan', sameName: true, sameRules: true),
            _candidate('fwend', country: 'japan'),
          ]),
          _asked('tofu', [
            _candidate('tofu', sameName: true, country: 'japan'),
          ]),
          _byDefault(),
        ]);
        await copying(tester);
        expect(find.text('Match strategies (2 to choose)'), findsOneWidget);
        expect(isOn(tester, 'rollout-copy-next'), isFalse);
        expect(isOn(tester, 'rollout-copy-step-review'), isFalse);
        expect(find.textContaining('The same rules: Country'), findsOneWidget);
        expect(find.textContaining('Different rules: Country'), findsOneWidget);
        expect(find.textContaining('1 change needs no choice'), findsOneWidget);
        expect(find.text('isaan: 25% → 100%'), findsNWidgets(2));

        // only the one with the same name and the same rules
        await tap(tester, 'rollout-copy-use-same');
        expect(find.text('Match strategies (1 to choose)'), findsOneWidget);
        expect(find.byType(RolloutChosenTag), findsNWidgets(2));
        expect(find.text('Chosen'), findsOneWidget);
        expect(isOn(tester, 'rollout-copy-use-same'), isFalse);
        expect(isOn(tester, 'rollout-copy-next'), isFalse);

        await tap(tester, 'rollout-match-kwong_pastry-tofu-leave-out');
        await tap(tester, 'rollout-copy-next');
        expect(find.text('1 change is left out'), findsOneWidget);
        expect(
          find.textContaining('you chose to leave it out'),
          findsOneWidget,
        );

        await tap(tester, 'rollout-copy-create');
        final sent = api.copied.single;
        expect(
          {for (final m in sent.matches!) m.targetId: m.strategyRef},
          {'t-isaan': 'ref-isaan', 't-tofu': null},
        );
        expect([sent.environmentId, sent.revision], ['uni', 7]);
      },
    );

    testWidgets('two strategies can not be the same one there', (tester) async {
      await start(tester);
      api.previews['uni'] = _preview([
        for (final name in ['isaan', 'tofu'])
          _asked(name, [
            _candidate('isaan', sameName: true, sameRules: true),
            _candidate('tofu', country: 'japan'),
          ]),
      ]);
      await copying(tester);
      // each has only the one that is the same
      await tap(tester, 'rollout-copy-use-same');
      expect(
        find.textContaining('This one is chosen for tofu as well'),
        findsOneWidget,
      );
      expect(
        find.textContaining('This one is chosen for isaan as well'),
        findsOneWidget,
      );
      expect(find.text('Chosen'), findsNothing);
      expect(isOn(tester, 'rollout-copy-next'), isFalse);
      expect(isOn(tester, 'rollout-copy-step-review'), isFalse);

      await tap(tester, 'rollout-match-kwong_pastry-tofu-tofu');
      expect(find.textContaining('as well'), findsNothing);
      expect(isOn(tester, 'rollout-copy-next'), isTrue);

      // nor are they when both are left out
      await tap(tester, 'rollout-match-kwong_pastry-tofu-leave-out');
      await tap(tester, 'rollout-match-kwong_pastry-isaan-leave-out');
      expect(find.textContaining('as well'), findsNothing);
      expect(isOn(tester, 'rollout-copy-next'), isTrue);
    });

    testWidgets('what was chosen in one environment is not used in another', (
      tester,
    ) async {
      await start(tester);
      for (final e in ['uni', 'khon kaen']) {
        api.previews[e] = _preview([
          _asked('isaan', [_candidate('isaan', sameName: true)]),
        ]);
      }
      await copying(tester);
      await tap(tester, 'rollout-match-kwong_pastry-isaan-isaan');
      expect(find.text('Chosen'), findsOneWidget);
      await tap(tester, 'rollout-copy-to-khon kaen');
      expect(find.text('Chosen'), findsNothing);
      expect(find.text('Which one is this in khon kaen?'), findsOneWidget);
    });

    testWidgets('a slow answer about another environment is dropped', (
      tester,
    ) async {
      await start(tester);
      api.previews['uni'] = _preview([
        _asked('isaan', [_candidate('isaan')]),
      ]);
      api.previews['khon kaen'] = _preview([_byDefault()]);
      final slow = api.slow['uni'] = Completer();
      await tester.pumpWidget(const SizedBox());
      await tester.pumpWidget(
        MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(
            body: SingleChildScrollView(
              child: RolloutCopyScreen(
                bloc: bloc,
                copying: RolloutCopying(_rollout(), 'uni'),
              ),
            ),
          ),
        ),
      );
      await tester.pump();
      await tester.tap(_byId('rollout-copy-to-khon kaen'));
      await tester.pumpAndSettle();
      expect(_byId('rollout-copy-create'), findsOneWidget);
      slow.complete();
      await tester.pumpAndSettle();
      expect(find.text('Which one is this in uni?'), findsNothing);
      expect(_byId('rollout-copy-create'), findsOneWidget);
    });
  });

  group('the review', () {
    testWidgets(
      'starts soon if the original has gone by, and every point moves '
      'with the first',
      (tester) async {
        await start(tester);
        api.previews['uni'] = _preview([
          _asked('isaan', [
            _candidate('isaan', sameName: true, sameRules: true),
          ]),
          _byDefault(),
        ]);
        await copying(tester);
        await tap(tester, 'rollout-copy-use-same');
        await tap(tester, 'rollout-copy-next');
        expect(text(tester, 'rollout-copy-name'), 'Always Wonder');
        expect(text(tester, 'rollout-copy-first'), pointText(_at(102)));
        expect(find.text(pointText(_at(105))), findsOneWidget);

        await tester.enterText(
          find.descendant(
            of: _byId('rollout-copy-first'),
            matching: find.byType(TextField),
          ),
          pointText(_at(200)),
        );
        await tester.pumpAndSettle();
        expect(find.text(pointText(_at(203))), findsOneWidget);
        await tap(tester, 'rollout-copy-create');
        expect(api.copied.single.firstPointAt, _at(200));
      },
    );

    testWidgets('starts at the first of what is left, if it is still to come', (
      tester,
    ) async {
      await start(tester);
      api.previews['uni'] = _preview([
        _asked('isaan', [_candidate('isaan')]),
        _byDefault(),
      ]);
      await copying(tester, now: _at(-5));
      await tap(tester, 'rollout-match-kwong_pastry-isaan-leave-out');
      await tap(tester, 'rollout-copy-next');
      expect(text(tester, 'rollout-copy-first'), pointText(_at(3)));
      expect(find.text(pointText(_at(0))), findsNothing);
    });

    testWidgets('a time or a name that will not do is not sent', (
      tester,
    ) async {
      await start(tester);
      api.previews['uni'] = _preview([_byDefault()]);
      await copying(tester);
      // nothing has to be asked
      expect(_byId('rollout-copy-step-match'), findsNothing);
      for (final (field, wrong, right) in [
        ('rollout-copy-first', 'tomorrow', '2027-02-01 09:00'),
        ('rollout-copy-name', '  ', 'Keep Silent'),
      ]) {
        final at = find.descendant(
          of: _byId(field),
          matching: find.byType(TextField),
        );
        await tester.enterText(at, wrong);
        await tester.pumpAndSettle();
        expect(isOn(tester, 'rollout-copy-create'), isFalse);
        await tester.enterText(at, right);
        await tester.pumpAndSettle();
        expect(isOn(tester, 'rollout-copy-create'), isTrue);
      }
    });

    testWidgets('keeps the name and time they typed in another environment', (
      tester,
    ) async {
      await start(tester);
      api.previews['uni'] = _preview([_byDefault()]);
      api.previews['khon kaen'] = _preview([_byDefault()]);
      await copying(tester);
      for (final (field, typed) in [
        ('rollout-copy-name', 'Keep Silent'),
        ('rollout-copy-first', '2027-02-01 09:00'),
      ]) {
        await tester.enterText(
          find.descendant(of: _byId(field), matching: find.byType(TextField)),
          typed,
        );
      }
      await tap(tester, 'rollout-copy-to-khon kaen');
      expect(text(tester, 'rollout-copy-name'), 'Keep Silent');
      expect(text(tester, 'rollout-copy-first'), '2027-02-01 09:00');
    });

    testWidgets('says who can edit it, and what is locked there', (
      tester,
    ) async {
      await start(tester);
      api.previews['uni'] = _preview(
        [_byDefault()],
        locked: true,
        editors: ['Ormkorn', 'Fiona'],
      );
      await copying(tester);
      expect(
        find.textContaining('Ormkorn and Fiona can edit it too'),
        findsOneWidget,
      );
      expect(
        find.textContaining('Kwong Pastry is locked in uni'),
        findsOneWidget,
      );
    });

    testWidgets('a second one beside it has another name, and unlocks what it '
        'does', (tester) async {
      await start(tester);
      api.previews['isaan'] = _preview([_byDefault()], locked: true);
      await copying(tester, to: 'isaan', unlock: true);
      expect(text(tester, 'rollout-copy-name'), 'Copy of Always Wonder');
      expect(find.textContaining('is locked in'), findsNothing);
      expect(find.textContaining('can edit it too'), findsNothing);
    });

    testWidgets('nothing can be created when nothing can be copied', (
      tester,
    ) async {
      await start(tester);
      api.previews['uni'] = _preview([
        _byDefault(leftOut: ScheduledRolloutLeftOutReason.FEATURE_ARCHIVED),
      ]);
      await copying(tester);
      expect(find.text('Nothing can be copied to uni'), findsOneWidget);
      expect(find.textContaining('the feature is archived'), findsOneWidget);
      expect(isOn(tester, 'rollout-copy-create'), isFalse);
    });
  });

  group('creating it', () {
    testWidgets('shows it where it was made', (tester) async {
      await start(tester);
      api.previews['uni'] = _preview([_byDefault()]);
      await bloc.copy(_rollout(), to: 'uni');
      await tester.pump();
      final copying = opened.last! as RolloutCopying;
      expect([copying.source.id, copying.toEnvironmentId], ['r', 'uni']);
      await show(tester, RolloutCopyScreen(bloc: bloc, copying: copying));
      await tap(tester, 'rollout-copy-create');
      expect(client.chosen, ['uni']);
      expect(bloc.environmentId, 'uni');
      final edit = opened.last! as RolloutEdit;
      expect([edit.viewing, edit.draft.existing!.id], [true, 'copy']);
    });

    testWidgets('does not take them away from what they opened meanwhile', (
      tester,
    ) async {
      await start(tester);
      final making = bloc.createCopy(
        _rollout(),
        CopyScheduledRollout(environmentId: 'uni', revision: 1, name: 'Uni'),
      );
      bloc.close();
      await making;
      await tester.pump();
      expect(client.chosen, isEmpty);
      expect(opened.last, isNull);
    });

    testWidgets('shows how it is now if it changed, and what they chose that '
        'is still there', (tester) async {
      await start(tester);
      api.previews['uni'] = _preview([
        _asked('isaan', [_candidate('isaan', sameName: true)]),
      ]);
      await copying(tester);
      await tap(tester, 'rollout-match-kwong_pastry-isaan-isaan');
      await tap(tester, 'rollout-copy-next');

      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'changed');
      api.previews['uni'] = _preview([
        _asked('isaan', [_candidate('isaan', sameName: true)]),
        _asked('tofu', [_candidate('tofu')]),
      ], revision: 8);
      await tap(tester, 'rollout-copy-create');
      expect(find.text('The original has changed'), findsOneWidget);
      expect(find.text('Match strategies (1 to choose)'), findsOneWidget);
      expect(find.text('Chosen'), findsOneWidget);

      api.refuse = null;
      await tap(tester, 'rollout-match-kwong_pastry-tofu-tofu');
      await tap(tester, 'rollout-copy-next');
      await tap(tester, 'rollout-copy-create');
      expect(api.copied.last.revision, 8);
    });

    testWidgets('copies the original as it is now, if it had changed', (
      tester,
    ) async {
      await start(tester);
      api.previews['isaan'] = _preview([_byDefault()], locked: true);
      await copying(tester, to: 'isaan', unlock: true);
      expect(find.textContaining('is locked in'), findsNothing);

      api.refuse = _refused(ScheduledRolloutRefusalCode.VERSION, 'changed');
      // it doesn't unlock it any more
      api.original = _rollout(name: 'Keep Silent')..description = 'for uni';
      await tap(tester, 'rollout-copy-create');
      expect(find.text('The original has changed'), findsOneWidget);
      expect(find.text('Keep Silent'), findsOneWidget);
      expect(text(tester, 'rollout-copy-name'), 'Copy of Keep Silent');
      expect(find.textContaining('Kwong Pastry is locked in'), findsOneWidget);

      api.refuse = null;
      await tap(tester, 'rollout-copy-create');
      expect(
        [api.copied.last.name, api.copied.last.description],
        ['Copy of Keep Silent', 'for uni'],
      );
    });

    testWidgets('copies the original as it is when they choose where to', (
      tester,
    ) async {
      await start(tester);
      api.previews['uni'] = _preview([_byDefault()]);
      api.previews['khon kaen'] = _preview([_byDefault()], revision: 8);
      await copying(tester);
      api.original = _rollout(name: 'Keep Silent')..description = 'for uni';
      await tap(tester, 'rollout-copy-to-khon kaen');
      await tap(tester, 'rollout-copy-create');
      final sent = api.copied.single;
      expect(
        [sent.name, sent.description, sent.revision],
        ['Keep Silent', 'for uni', 8],
      );
    });

    testWidgets('leaves alone someone who has gone to another application', (
      tester,
    ) async {
      await start(tester);
      final slow = api.slowCopy = Completer();
      final making = bloc.createCopy(
        _rollout(),
        CopyScheduledRollout(environmentId: 'uni', revision: 1, name: 'Uni'),
      );
      // its environments haven't been loaded yet
      client.streamValley.currentAppId = 'chago';
      slow.complete();
      await making;
      await tester.pump();
      expect(client.chosen, isEmpty);
      expect(bloc.environmentId, 'isaan');
      expect(opened.last, isNull);
    });

    testWidgets('says why it was refused', (tester) async {
      await start(tester);
      api.previews['uni'] = _preview([_byDefault()]);
      api.refuse = _refused(ScheduledRolloutRefusalCode.LIMIT, 'too many');
      await copying(tester);
      await tap(tester, 'rollout-copy-create');
      expect(find.text('too many'), findsOneWidget);
      expect(isOn(tester, 'rollout-copy-create'), isTrue);
    });
  });

  group('choosing one from another environment', () {
    testWidgets('is offered as soon as there is another environment', (
      tester,
    ) async {
      await start(tester);
      final environments = client.streamValley.environments;
      environments.add([_environment('isaan')]);
      await show(
        tester,
        BlocProvider.builder(
          creator: (_, _) => bloc,
          autoDispose: false,
          builder: (_, _) => const ScheduledRolloutsRoute(),
        ),
      );
      expect(_byId('rollout-new'), findsOneWidget);
      expect(_byId('rollout-copy-from'), findsNothing);

      environments.add([_environment('isaan'), _environment('uni')]);
      await tester.pumpAndSettle();
      expect(_byId('rollout-copy-from'), findsOneWidget);

      environments.add([_environment('isaan')]);
      await tester.pumpAndSettle();
      expect(_byId('rollout-copy-from'), findsNothing);
    });

    testWidgets('finds by name or feature, and starts copying it here', (
      tester,
    ) async {
      await start(tester);
      api.lists['isaan'] = [_rollout(id: 'here', name: 'Here already')];
      api.lists['uni'] = [
        _rollout(id: 'a', name: 'Keep Silent', environment: 'uni'),
        _rollout(id: 'b', name: 'Chago', environment: 'uni', feature: 'silent'),
        _rollout(id: 'c', name: 'Juad', environment: 'uni'),
      ];
      // they can't see into this one
      api.lists['khon kaen'] = ApiException(404, '');
      await show(tester, RolloutPickDialog(bloc: bloc));
      expect(_byId('rollout-pick-Here already'), findsNothing);
      expect(_byId('rollout-pick-Juad'), findsOneWidget);
      expect(isOn(tester, 'rollout-pick-ok'), isFalse);

      await tap(tester, 'rollout-pick-Juad');
      expect(isOn(tester, 'rollout-pick-ok'), isTrue);
      await tester.enterText(find.byType(TextField), 'SILENT');
      await tester.pumpAndSettle();
      expect(_byId('rollout-pick-Keep Silent'), findsOneWidget);
      expect(_byId('rollout-pick-Chago'), findsOneWidget);
      expect(
        isOn(tester, 'rollout-pick-ok'),
        isFalse,
        reason: 'what they chose is not shown any more',
      );

      await tap(tester, 'rollout-pick-Chago');
      await tap(tester, 'rollout-pick-ok');
      expect(client.removed, 1);
      final copying = opened.last! as RolloutCopying;
      expect([copying.source.id, copying.toEnvironmentId], ['b', 'isaan']);
    });

    testWidgets(
      'says that it could not look, rather than that there are none',
      (tester) async {
        await start(tester);
        api.lists['uni'] = ApiException(500, 'oh no');
        await show(tester, RolloutPickDialog(bloc: bloc));
        expect(
          find.textContaining('There are no scheduled rollouts'),
          findsNothing,
        );
        expect(_byId('rollout-pick-find'), findsNothing);
        api.lists.remove('uni');
        await tester.tap(find.text('Retry'));
        await tester.pumpAndSettle();
        expect(
          find.textContaining('There are no scheduled rollouts'),
          findsOneWidget,
        );
      },
    );
  });

  testWidgets(
    'one says what it was copied from, but not what they can not see',
    (tester) async {
      await show(
        tester,
        Column(
          children: [
            RolloutCopiedFrom(
              _rollout()
                ..upstream = ScheduledRolloutLink(
                  id: 'x',
                  name: 'Keep Silent',
                  environmentId: 'uni',
                  environmentName: 'uni',
                ),
            ),
            RolloutCopiedFrom(
              _rollout()
                ..upstream = ScheduledRolloutLink(
                  id: 'x',
                  name: 'Keep Silent',
                  environmentId: 'isaan',
                  environmentName: 'isaan',
                ),
            ),
            RolloutCopiedFrom(_rollout()..upstream = ScheduledRolloutLink()),
            RolloutCopiedFrom(_rollout()),
          ],
        ),
      );
      expect(find.text('Copied from uni'), findsOneWidget);
      expect(find.text('Copied from Keep Silent'), findsOneWidget);
      expect(find.text('Copied from another environment'), findsOneWidget);
      expect(find.byType(RolloutTag), findsNWidgets(3));
    },
  );
}
