import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';

final _ten = DateTime.utc(2027, 1, 4, 10);
DateTime _at(int hours) => _ten.add(Duration(hours: hours));

final _pastry = Feature(
  id: 'f-pastry',
  key: 'kwong_pastry',
  name: 'Kwong Pastry',
  valueType: FeatureValueType.STRING,
  version: 1,
);

FeatureValue _value({bool locked = false}) => FeatureValue(
  id: 'fv-pastry',
  key: 'kwong_pastry',
  locked: locked,
  value: 'tofu',
  rolloutStrategies: [
    RolloutStrategy(
      id: 'isaan',
      name: 'isaan',
      percentage: 100000,
      value: 'char-siu',
    ),
  ],
  rolloutStrategyInstances: [
    RolloutStrategyInstance(strategyId: 'app', name: 'omu&co', value: 'juad'),
  ],
  featureGroupStrategies: [
    ThinGroupRolloutStrategy(
      name: 'fwend',
      value: 'chago',
      featureGroupId: 'group',
    ),
  ],
);

RolloutDraft _draft() {
  final draft = RolloutDraft.create('env', timeZone: 'Asia/Bangkok')
    ..name = 'Always Wonder';
  draft.featureValues.add(DraftFeatureValue.from(_value(), _pastry));
  return draft;
}

DraftTarget _target(RolloutDraft draft, ScheduledRolloutTargetType type) =>
    draft.featureValues.single.targets.firstWhere((t) => t.type == type);

ScheduledRollout _existing({DateTime? positionAt}) => ScheduledRollout(
  id: 'r',
  version: 4,
  environmentId: 'env',
  applicationId: 'app',
  name: 'Keep Silent',
  timeZone: 'Asia/Bangkok',
  status: ScheduledRolloutStatus.PAUSED,
  positionAt: positionAt,
  points: [_at(0), _at(1), _at(2)],
  problems: [],
  canEdit: true,
  whenCreated: _ten,
  whenUpdated: _ten,
  featureValues: [
    ScheduledRolloutFeatureValue(
      featureValueId: 'fv-pastry',
      featureId: 'f-pastry',
      featureKey: 'kwong_pastry',
      outstanding: false,
      unlock: true,
      relockAtEnd: true,
      targets: [
        ScheduledRolloutTarget(
          id: 't1',
          type: ScheduledRolloutTargetType.FV_INLINE,
          strategyRef: 'isaan',
          state: ScheduledRolloutTargetState.OK,
          steps: [
            for (var i = 0; i < 3; i++)
              ScheduledRolloutStep(
                at: _at(i),
                percentage: ScheduledRolloutPercentageChange(
                  set_: 200000 * (i + 1),
                ),
              ),
          ],
        ),
        ScheduledRolloutTarget(
          id: 't2',
          type: ScheduledRolloutTargetType.FV_INLINE,
          strategyRef: 'deleted',
          strategyName: 'uni',
          state: ScheduledRolloutTargetState.ORPHANED,
          steps: [
            ScheduledRolloutStep(
              at: _at(2),
              value: ScheduledRolloutValueChange(set_: 'uni'),
            ),
          ],
        ),
      ],
    ),
  ],
);

EnvironmentFeaturesResult _environment({
  List<Feature>? features,
  List<FeatureValue>? values,
}) => EnvironmentFeaturesResult(
  features: features ?? [_pastry],
  featureValues: values ?? [_value()],
  environments: [],
  applications: [],
);

void main() {
  group('a draft', () {
    test('offers the default value and each kind of strategy', () {
      expect(_draft().featureValues.single.targets.map((t) => t.type), [
        ScheduledRolloutTargetType.FV_DEFAULT,
        ScheduledRolloutTargetType.FV_INLINE,
        ScheduledRolloutTargetType.FV_APP_LINK,
        ScheduledRolloutTargetType.FG_VALUE,
      ]);
    });

    test('a ramp is even, and ends exactly where it was told to', () {
      final draft = _draft();
      final isaan = _target(draft, ScheduledRolloutTargetType.FV_INLINE);
      draft.fillRamp(
        isaan,
        from: 100000,
        to: everyone,
        start: _ten,
        every: const Duration(hours: 1),
        count: 4,
      );
      expect(draft.points, [_at(0), _at(1), _at(2), _at(3)]);
      expect(
        [for (final p in draft.points) isaan.steps[p]!.percentage],
        [100000, 400000, 700000, 1000000],
      );
    });

    test('a ramp keeps the values its points already set', () {
      final draft = _draft();
      final isaan = _target(draft, ScheduledRolloutTargetType.FV_INLINE);
      draft.setStep(
        isaan,
        _at(0),
        const DraftStep(setsValue: true, value: 'uni'),
      );
      draft.fillRamp(
        isaan,
        from: 0,
        to: 500000,
        start: _ten,
        every: const Duration(hours: 1),
        count: 2,
      );
      expect(isaan.steps[_at(0)]!.value, 'uni');
      expect(isaan.steps[_at(0)]!.percentage, 0);
    });

    test('setting to null is sent, and is not the same as leaving alone', () {
      final draft = _draft();
      draft.setStep(
        _target(draft, ScheduledRolloutTargetType.FV_DEFAULT),
        _at(0),
        const DraftStep(setsValue: true),
      );
      final step = draft
          .toCreate()
          .featureValues
          .single
          .targets
          .single
          .steps
          .single;
      expect(step.toJson()['value'], <String, dynamic>{});
      expect(step.toJson().containsKey('percentage'), isFalse);
    });

    test('says what stops it being saved as it looks', () {
      final draft = RolloutDraft.create('env');
      expect(draft.problems, {DraftProblem.noName, DraftProblem.noFeatures});
      final started = _draft()..addPoint(_ten);
      expect(started.problems, {
        DraftProblem.featureUnchanged,
        DraftProblem.pointEmpty,
      });
      started.setStep(
        _target(started, ScheduledRolloutTargetType.FV_DEFAULT),
        _ten,
        const DraftStep(setsValue: true, value: 'uni'),
      );
      expect(started.problems, isEmpty);
    });

    test('points are whole minutes', () {
      final draft = _draft();
      expect(draft.addPoint(_ten.add(const Duration(seconds: 40))), isTrue);
      expect(draft.points, [_ten]);
      expect(draft.addPoint(_ten), isFalse);
    });
  });

  group('editing one', () {
    test('keeps ids, unlock choices, and what is no longer there', () {
      final update = RolloutDraft.edit(_existing(), _environment()).toUpdate();
      expect(update.version, 4);
      expect(update.timeZone, 'Asia/Bangkok');
      final fv = update.featureValues.single;
      expect([fv.unlock, fv.relockAtEnd], [true, true]);
      expect(fv.targets.map((t) => t.id), ['t1', 't2']);
    });

    test('previews without what is no longer there', () {
      final draft = RolloutDraft.edit(_existing(), _environment());
      expect(
        draft.previewRequest!.featureValues.single.targets.map((t) => t.id),
        ['t1'],
      );
    });

    test('keeps an archived feature, but does not preview it', () {
      final draft = RolloutDraft.edit(
        _existing(),
        _environment(features: [], values: []),
      );
      expect(draft.toUpdate().featureValues.single.targets, hasLength(2));
      expect(draft.previewRequest, isNull);
    });

    test('leaves the points already applied alone', () {
      final draft = RolloutDraft.edit(
        _existing(positionAt: _at(0)),
        _environment(),
      );
      final isaan = draft.featureValues.single.targets.firstWhere(
        (t) => t.ref == 'isaan',
      );

      draft.removePoint(_at(0));
      draft.movePoint(_at(0), _at(5));
      draft.setStep(isaan, _at(0), const DraftStep());
      expect(isaan.steps[_at(0)]!.percentage, 200000);
      expect(draft.addPoint(_at(-1)), isFalse);

      expect(draft.shift(const Duration(hours: 3)), isTrue);
      expect(draft.points, [_at(0), _at(4), _at(5)]);
      expect(isaan.steps[_at(5)]!.percentage, 600000);

      expect(draft.shift(const Duration(hours: -9)), isFalse);
      expect(draft.points, [_at(0), _at(4), _at(5)]);
    });

    test('shifting by the gap between points loses none of them', () {
      final draft = RolloutDraft.edit(_existing(), _environment());
      draft.shift(const Duration(hours: 1));
      expect(draft.points, [_at(1), _at(2), _at(3)]);
      final isaan = draft.featureValues.single.targets.firstWhere(
        (t) => t.ref == 'isaan',
      );
      expect(
        [for (final p in draft.points) isaan.steps[p]!.percentage],
        [200000, 400000, 600000],
      );
    });

    test(
      'previews only the points still to come, on top of how things are now',
      () {
        final started = RolloutDraft.edit(
          _existing(positionAt: _at(0)),
          _environment(),
        );
        final steps =
            started.previewRequest!.featureValues.single.targets.single.steps;
        expect(steps.map((s) => s.at), [_at(1), _at(2)]);
        expect(steps.map((s) => s.percentage!.set_), [400000, 600000]);
        // what applied points do is still saved
        expect(
          started.toUpdate().featureValues.single.targets.first.steps,
          hasLength(3),
        );

        expect(
          RolloutDraft.edit(
            _existing(positionAt: _at(2)),
            _environment(),
          ).previewRequest,
          isNull,
          reason: 'nothing is left to happen',
        );
      },
    );

    test('an applied point left empty by taking out its feature does not stop saving', () {
      final draft = RolloutDraft.edit(
        _existing(positionAt: _at(0)),
        _environment(),
      );
      final sethratanapong = DraftFeatureValue.from(
        FeatureValue(id: 'fv-orm', key: 'orm', locked: false, value: 'chago'),
        Feature(
          id: 'f-orm',
          key: 'orm',
          name: 'Orm',
          valueType: FeatureValueType.STRING,
          version: 1,
        ),
      );
      draft.featureValues.add(sethratanapong);
      for (final at in [_at(1), _at(2)]) {
        draft.setStep(
          sethratanapong.targets.first,
          at,
          const DraftStep(setsValue: true, value: 'abu chicken kwong'),
        );
      }

      draft.featureValues.removeWhere((f) => f.id == 'fv-pastry');
      expect(draft.problems, isEmpty);
      expect(draft.points, contains(_at(0)));

      draft.removePoint(_at(2));
      draft.setStep(sethratanapong.targets.first, _at(1), const DraftStep());
      expect(draft.problems, {
        DraftProblem.featureUnchanged,
        DraftProblem.pointEmpty,
      }, reason: 'a point still to come can be removed, so it must be');
    });

    test('a strategy that has gone can be taken out on its own, and nothing else can', () {
      final draft = RolloutDraft.edit(_existing(), _environment());
      final fv = draft.featureValues.single;
      final isaan = fv.targets.firstWhere((t) => t.ref == 'isaan');
      final gone = fv.targets.firstWhere((t) => t.ref == 'deleted');

      draft.removeTarget(fv, isaan);
      draft.removeTarget(fv, gone);
      expect(fv.targets.any((t) => t.ref == 'isaan'), isTrue);
      expect(draft.toUpdate().featureValues.single.targets.map((t) => t.id), [
        't1',
      ]);
      expect(draft.points, [_at(0), _at(1), _at(2)]);
      expect(draft.problems, isEmpty);
    });

    test('a point can not be moved onto another', () {
      final draft = RolloutDraft.edit(_existing(), _environment());
      draft.movePoint(_at(0), _at(1));
      expect(draft.points, [_at(0), _at(1), _at(2)]);
    });
  });

  group('a copy', () {
    final environment = EnvironmentFeaturesResult(
      features: [_pastry],
      featureValues: [_value()],
      environments: [],
      applications: [],
    );
    RolloutDraft copy(
      DateTime now, {
      List<(String, DraftTarget?)>? leftOut,
      String name = 'Copy of Keep Silent',
    }) => RolloutDraft.copy(
      _existing(positionAt: _at(2)),
      environment,
      name: name,
      now: now,
      start: _at(100),
      leftOut: leftOut ?? [],
    );

    test('is new, and starts again with the same gaps', () {
      final draft = copy(_at(5));
      expect(draft.existing, isNull);
      expect(draft.points, [_at(100), _at(101), _at(102)]);
      expect(draft.points.any(draft.isApplied), isFalse);
      final sent = draft.toCreate().featureValues.single;
      expect([sent.unlock, sent.relockAtEnd], [true, true]);
      expect(sent.targets.map((t) => t.id), everyElement(isNull));
      final isaan = sent.targets.firstWhere((t) => t.strategyRef == 'isaan');
      expect(isaan.steps.map((s) => s.percentage!.set_), [
        200000,
        400000,
        600000,
      ]);
    });

    test('keeps times that have not come yet', () {
      expect(copy(_at(-5)).points, [_at(0), _at(1), _at(2)]);
    });

    test('leaves out what has gone, and says so', () {
      final leftOut = <(String, DraftTarget?)>[];
      final draft = copy(_at(5), leftOut: leftOut);
      expect(
        draft.featureValues.expand((f) => f.targets).any((t) => t.missing),
        isFalse,
      );
      expect(leftOut.map((l) => (l.$1, l.$2?.missing)), [
        ('Kwong Pastry', true),
      ]);

      leftOut.clear();
      final gone = RolloutDraft.copy(
        _existing(),
        EnvironmentFeaturesResult(
          features: [],
          featureValues: [],
          environments: [],
          applications: [],
        ),
        name: 'x' * 200,
        now: _at(5),
        start: _at(100),
        leftOut: leftOut,
      );
      expect(leftOut, [('kwong_pastry', null)]);
      expect([gone.featureValues, gone.points], [isEmpty, isEmpty]);
      expect(gone.name, hasLength(120));
    });
  });

  test('a point gone by shows what had been scheduled by then', () {
    final draft = RolloutDraft.edit(
      _existing(positionAt: _at(1)),
      EnvironmentFeaturesResult(
        features: [_pastry],
        featureValues: [_value()],
        environments: [],
        applications: [],
      ),
    );
    final state = draft.scheduledBy(_at(0))['fv-pastry']!;
    expect(state.value, 'tofu', reason: 'nothing changes it');
    final isaan = state.strategies.firstWhere((s) => s.ref == 'isaan');
    expect([isaan.percentage, isaan.percentageKnown], [200000, true]);

    // nothing had changed it by then, and what it was isn't kept
    final target = draft.featureValues.single.targets.firstWhere(
      (t) => t.ref == 'isaan',
    );
    target.steps.remove(_at(0));
    final unknown = draft
        .scheduledBy(_at(0))['fv-pastry']!
        .strategies
        .firstWhere((s) => s.ref == 'isaan');
    expect([unknown.percentage, unknown.percentageKnown], [null, false]);
    final before = draft.scheduledBy(null)['fv-pastry']!;
    expect(before.value, 'tofu');
    expect(before.strategy(isaan.type, 'isaan')!.percentageKnown, isFalse);
  });

  test('says when it unlocks a feature, and locks it at the end', () {
    List<bool?> locks({
      DateTime? positionAt,
      required bool locked,
      DateTime? unlockedAt,
      bool relock = true,
      ScheduledRolloutStatus? status,
    }) {
      final rollout = _existing(positionAt: positionAt);
      rollout.featureValues.single
        ..unlock = true
        ..relockAtEnd = relock
        ..unlockedAt = unlockedAt;
      if (status != null) rollout.status = status;
      final draft = RolloutDraft.edit(
        rollout,
        EnvironmentFeaturesResult(
          features: [_pastry],
          featureValues: [_value()..locked = locked],
          environments: [],
          applications: [],
        ),
      );
      return [
        for (final at in [null, ...draft.points])
          draft.lockedAt(draft.featureValues.single, at),
      ];
    }

    final points = _existing().points.length;
    List<bool> middle(bool locked) => List.filled(points - 2, locked);
    expect(locks(locked: true), [true, false, ...middle(false), true]);
    expect(locks(locked: true, relock: false), [
      true,
      false,
      ...middle(false),
      false,
    ]);
    // nothing says whether it had been locked
    expect(locks(positionAt: _at(0), locked: false, unlockedAt: _at(0)), [
      null,
      false,
      ...middle(false),
      true,
    ]);
    // it was locked at the end, which leaves nothing saying it was unlocked, and someone has unlocked it since
    expect(
      locks(
        positionAt: _existing().points.last,
        locked: false,
        status: ScheduledRolloutStatus.COMPLETED,
      ),
      [null, false, ...middle(false), true],
    );
    // someone has locked it again
    expect(locks(positionAt: _at(0), locked: true, unlockedAt: _at(0)), [
      null,
      false,
      ...middle(true),
      true,
    ]);
  });

  group('the timeline', () {
    ScheduledRolloutPreviewFeatureValue preview(
      String id,
      Map<DateTime, Object?> values, {
      List<ScheduledRolloutRefusalReason> problems = const [],
    }) => ScheduledRolloutPreviewFeatureValue(
      featureValueId: id,
      featureKey: id,
      points: [
        for (final e in values.entries)
          ScheduledRolloutPreviewPoint(
            at: e.key,
            value: e.value,
            strategies: [],
            problems: problems,
          ),
      ],
    );

    const now = {'ling': FeatureState('a', []), 'orm': FeatureState('x', [])};

    test('starts with how things are now', () {
      final frames = framesOf(now, null);
      expect(frames.single.at, isNull);
      expect(frames.single.states, now);
      expect(frames.single.valueChanged('ling'), isFalse);
    });

    test('carries a feature forward through points that leave it alone', () {
      final frames = framesOf(
        now,
        ScheduledRolloutPreview(
          featureValues: [
            preview('ling', {_at(2): 'c', _at(0): 'b'}),
            preview('orm', {_at(1): 'y'}),
          ],
        ),
      );
      expect(frames.map((f) => f.at), [null, _at(0), _at(1), _at(2)]);
      expect(frames.map((f) => f.states['ling']!.value), ['a', 'b', 'b', 'c']);
      expect(frames.map((f) => f.states['orm']!.value), ['x', 'x', 'y', 'y']);
      expect(frames.map((f) => f.valueChanged('ling')), [
        false,
        true,
        false,
        true,
      ]);
      expect(frames.map((f) => f.valueChanged('orm')), [
        false,
        false,
        true,
        false,
      ]);
    });

    test('says at which point something would go wrong', () {
      final frames = framesOf(
        now,
        ScheduledRolloutPreview(
          featureValues: [
            preview(
              'ling',
              {_at(0): 'b'},
              problems: [
                ScheduledRolloutRefusalReason(
                  code: ScheduledRolloutRefusalCode.pERCENTAGEOVER100,
                  message: 'More than 100%',
                ),
              ],
            ),
          ],
        ),
      );
      expect(frames.last.problems, ['More than 100%']);
    });
  });
}
