import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';

import 'copy_strategies_data.dart';

/// from isaan to [targets], with [chosen]
CopyDraft _draft(
  CopyData data, {
  List<String> chosen = const [],
  List<String> targets = const ['production'],
}) {
  final draft = CopyDraft(
    data,
    nameOfCopy: (name, environment) => '$name (from $environment)',
    from: 'e-isaan',
  );
  for (final t in targets) {
    draft.copyTo('e-$t', true);
  }
  return draft..choose(chosen.map((c) => 'f-$c'), true);
}

Feature _feature(String key) => features.firstWhere((f) => f.key == key);

extension on CopyDraft {
  CopyEnvironment env(String name) => data.environment('e-$name')!;

  SourceStrategy strategy(String key, String id) =>
      rows(_feature(key)).firstWhere((s) => s.id == id);

  CopyCell at(String key, String id, [String environment = 'production']) =>
      cell(_feature(key), strategy(key, id), env(environment));

  CopyStrategies? request([String environment = 'production']) =>
      requestFor(env(environment));

  List<Map<String, dynamic>> sent(String key) => request()!.features
      .firstWhere((f) => f.featureId == 'f-$key')
      .strategies
      .map((s) => s.toJson()..removeWhere((_, v) => v == null))
      .toList();
}

FeatureGroup _group([String environment = 'isaan', String id = 'g']) =>
    featureGroup(id, environment, 'always wonder', {
      'kwong_pastry': true,
      'uni': true,
    });

void main() {
  test('every kind of strategy is listed in the order it is checked', () {
    final draft = _draft(
      copyData(groups: [_group()]),
      chosen: ['kwong_pastry', 'uni'],
    )..createGroup(_group(), true);
    expect(draft.rows(_feature('kwong_pastry')).map((s) => (s.kind, s.name)), [
      (StrategyTooltipKind.custom, 'ling'),
      (StrategyTooltipKind.custom, 'half'),
      (StrategyTooltipKind.portfolio, 'orm'),
      (StrategyTooltipKind.group, 'always wonder'),
    ]);
    // its own percentage unless it is overridden
    expect(draft.strategy('kwong_pastry', 'p-orm').percentage, 400000);
    expect(draft.strategy('kwong_pastry', 'p-orm').percentageOverridden, false);
  });

  test('new strategies start so that nobody notices', () {
    final draft = _draft(
      copyData(),
      chosen: ['kwong_pastry', 'tofu', 'char_siu'],
    );
    final half = draft.at('kwong_pastry', 'half');
    expect((half.value, half.percentage, half.nobody), (false, 0, true));
    final ling = draft.at('kwong_pastry', 'ling');
    expect(
      (ling.value, ling.hasPercentage, ling.sameAsEveryoneElse),
      (false, false, true),
    );
    expect(draft.at('tofu', 'silken').value, 'soft');
    expect(draft.review(draft.env('production')).featuresChanged, 0);
  });

  test('new strategies can start as they are in the source, or empty', () {
    final draft = _draft(copyData(), chosen: ['tofu', 'char_siu']);
    draft.fill('e-production', FillWith.sameAsSource);
    final silken = draft.at('tofu', 'silken');
    expect((silken.value, silken.percentage), ('silken', 200000));
    expect(silken.changesWhatPeopleSee, true);
    // what it had there is sent by not being sent
    expect(draft.sent('tofu'), [
      {'type': 'FEATURE', 'strategyId': 'silken', 'value': 'silken'},
      {'type': 'APPLICATION', 'strategyId': 'a-chago', 'value': 'firm'},
    ]);
    draft.fill('e-production', FillWith.empty);
    expect(draft.at('tofu', 'silken').value, null);
    expect(draft.at('tofu', 'silken').percentage, 0);
  });

  test('filling in again can be undone, and keeps what is already there', () {
    final production = plain()
      ..removeAt(1)
      ..add(
        fv(
          'tofu',
          'soft',
          application: [link('a-chago', 'soft', percentage: 10000)],
        ),
      );
    final draft = _draft(copyData(production: production), chosen: ['tofu']);
    draft.setValue(draft.at('tofu', 'silken').key, 'fried');
    draft.setPercentage(draft.at('tofu', 'a-chago').key, '7');
    draft.fill('e-production', FillWith.sameAsSource);
    expect(draft.refilled?.name, 'production');
    expect(draft.at('tofu', 'silken').value, 'silken');
    expect(draft.at('tofu', 'a-chago').percentage, 70000);
    draft.undoFill();
    expect(draft.at('tofu', 'silken').value, 'fried');
    expect(draft.fillOf('e-production'), FillWith.everyoneGets);
    expect(draft.refilled, null);
  });

  test(
    '0% of those who match a rule is no limit, and of everyone is nobody',
    () {
      final draft = _draft(copyData(), chosen: ['kwong_pastry']);
      final orm = draft.at('kwong_pastry', 'p-orm');
      draft.setValue(orm.key, true);
      expect(draft.at('kwong_pastry', 'p-orm').noLimit, true);
      expect(draft.at('kwong_pastry', 'p-orm').changesWhatPeopleSee, true);
      draft.setValue(draft.at('kwong_pastry', 'half').key, true);
      expect(draft.at('kwong_pastry', 'half').nobody, true);
      expect(draft.at('kwong_pastry', 'half').changesWhatPeopleSee, false);
    },
  );

  test('what is typed is checked for its type', () {
    final draft = _draft(copyData(), chosen: ['tofu', 'char_siu', 'juad']);
    CellProblem? typed(String key, String id, String text) {
      draft.setValue(draft.at(key, id).key, text);
      return draft.at(key, id).problem;
    }

    expect(typed('char_siu', 'more', 'lots'), CellProblem.notANumber);
    expect(draft.at('char_siu', 'more').valueText, 'lots');
    expect(typed('char_siu', 'more', '2.50'), null);
    expect(draft.at('char_siu', 'more').value, 2.5);
    expect(typed('juad', 'b', '{"a":'), CellProblem.notJson);
    expect(draft.problems, 1);
    expect(draft.canCopy, false);
    expect(typed('juad', 'b', ''), null);
    expect(draft.at('juad', 'b').value, null);
    // text can be empty without being missing
    expect(typed('tofu', 'silken', ''), null);
    expect(draft.at('tofu', 'silken').value, '');

    for (final (text, problem, percentage) in [
      ('12.5', null, 125000),
      ('0.0001', null, 1),
      ('101', CellProblem.notAPercentage, null),
      ('-1', CellProblem.notAPercentage, null),
      ('', CellProblem.notAPercentage, null),
      ('orm', CellProblem.notAPercentage, null),
    ]) {
      draft.setPercentage(draft.at('tofu', 'silken').key, text);
      final cell = draft.at('tofu', 'silken');
      expect(
        (cell.problem, cell.percentage),
        (problem, percentage),
        reason: text,
      );
    }
  });

  test('percentages of everyone that add up to more than 100% are caught', () {
    final production = plain()
      ..removeAt(1)
      ..add(
        fv(
          'tofu',
          'soft',
          strategies: [
            own('there', 'there', 'x', percentage: 700000),
            own(
              'rules',
              'rules',
              'x',
              percentage: 900000,
              rules: [country('china')],
            ),
          ],
        ),
      );
    final draft = _draft(copyData(production: production), chosen: ['tofu']);
    draft.setPercentage(draft.at('tofu', 'silken').key, '30');
    expect(draft.at('tofu', 'silken').problem, null);
    draft.setPercentage(draft.at('tofu', 'silken').key, '30.1');
    expect(draft.at('tofu', 'silken').problem, CellProblem.over100);
    // a shared strategy's is counted on its own
    draft.setPercentage(draft.at('tofu', 'silken').key, '30');
    draft.setPercentage(draft.at('tofu', 'a-chago').key, '100');
    expect(draft.problems, 0);
  });

  group('one that is there already', () {
    CopyDraft with_(RolloutStrategy there) => _draft(
      copyData(
        production: [
          fv('kwong_pastry', false, version: 9, strategies: [there]),
        ],
      ),
      chosen: ['kwong_pastry'],
    );

    test('with the same rules is only given a value', () {
      // the same rule has another id, as it does in another environment
      final draft = with_(
        own(
          'p-ling',
          'ling',
          false,
          rules: [country('thailand')..id = 'other'],
        ),
      );
      expect(draft.at('kwong_pastry', 'ling').leftOut, LeftOut.unchanged);
      expect(draft.at('kwong_pastry', 'ling').editable, true);
      draft.setValue(draft.at('kwong_pastry', 'ling').key, true);
      expect(draft.at('kwong_pastry', 'ling').copied, true);
      expect(draft.sent('kwong_pastry').first, {
        'type': 'FEATURE',
        'strategyId': 'ling',
        'targetStrategyId': 'p-ling',
        'value': true,
      });
    });

    test('with other rules is kept or added to, never replaced', () {
      final draft = with_(
        own('p-ling', 'ling', false, rules: [country('china')]),
      );
      final ling = draft.strategy('kwong_pastry', 'ling');
      final production = draft.env('production');
      expect(draft.at('kwong_pastry', 'ling').leftOut, LeftOut.clash);
      expect(draft.unansweredClashes, 1);
      expect(draft.canCopy, false);

      draft.answerClash(
        _feature('kwong_pastry'),
        ling,
        production,
        ClashAnswer.keep,
      );
      expect(draft.at('kwong_pastry', 'ling').leftOut, LeftOut.kept);
      expect(draft.canCopy, true);
      expect(draft.sent('kwong_pastry').map((s) => s['strategyId']), [
        'half',
        'p-orm',
      ]);

      draft.answerClash(
        _feature('kwong_pastry'),
        ling,
        production,
        ClashAnswer.add,
      );
      final sent = draft.sent('kwong_pastry').first;
      expect(sent['name'], 'ling (from isaan)');
      expect(sent['targetStrategyId'], null);
    });

    test('is not given a name that is taken', () {
      final production = [
        fv(
          'kwong_pastry',
          false,
          strategies: [
            own('1', 'ling', false, rules: [country('china')]),
            own('2', 'ling (from isaan)', false, rules: [country('china')]),
          ],
        ),
      ];
      final draft = _draft(
        copyData(production: production),
        chosen: ['kwong_pastry'],
      );
      draft.answerClash(
        _feature('kwong_pastry'),
        draft.strategy('kwong_pastry', 'ling'),
        draft.env('production'),
        ClashAnswer.add,
      );
      expect(draft.sent('kwong_pastry').first['name'], 'ling (from isaan) 2');
    });

    test('and shared has its own percentage until that is changed', () {
      final production = plain()
        ..removeAt(1)
        ..add(fv('tofu', 'soft', application: [link('a-chago', 'soft')]));
      final draft = _draft(copyData(production: production), chosen: ['tofu']);
      final chago = draft.at('tofu', 'a-chago');
      expect((chago.percentage, chago.leftOut), (300000, LeftOut.unchanged));
      draft.setValue(chago.key, 'firm');
      expect(draft.sent('tofu').last, {
        'type': 'APPLICATION',
        'strategyId': 'a-chago',
        'value': 'firm',
      });
      draft.setPercentage(chago.key, '1');
      expect(draft.sent('tofu').last['percentage'], 10000);
    });
  });

  group('locks', () {
    test('a locked feature is left out until it is unlocked for the copy', () {
      final draft = _draft(
        copyData(production: plain(locked: true)),
        chosen: ['tofu'],
      );
      expect(draft.at('tofu', 'silken').leftOut, LeftOut.locked);
      expect(draft.request(), null);
      expect(draft.canCopy, false);
      draft.unlock(draft.env('production'), [_feature('tofu')], true);
      expect(draft.at('tofu', 'silken').copied, true);
      expect(draft.request()!.features.single.unlock, true);
      expect(draft.relocks(draft.env('production')), true);
      draft.unlock(draft.env('production'), [_feature('tofu')], false);
      expect(draft.request(), null);
    });

    test('unlocking needs permission to lock it again', () {
      final draft = _draft(
        copyData(
          production: plain(locked: true),
          productionRoles: [
            RoleType.READ,
            RoleType.CHANGE_VALUE,
            RoleType.UNLOCK,
          ],
        ),
        chosen: ['tofu'],
      );
      draft.unlock(draft.env('production'), [_feature('tofu')], true);
      expect(draft.at('tofu', 'silken').leftOut, LeftOut.locked);
    });
  });

  for (final (role, copies) in [
    (RoleType.CHANGE_VALUE, true),
    (RoleType.SET_VALUE, true),
    (RoleType.RETIRE, false),
  ]) {
    test('$role in an environment allows copying to it: $copies', () {
      final draft = _draft(
        copyData(
            production: plain(), productionRoles: [RoleType.READ, role]),
        chosen: ['tofu'],
      );
      expect(draft.env('production').canChange, copies);
    });
  }

  group('feature groups', () {
    CopyDraft draftOf(CopyData data) =>
        _draft(data, chosen: ['kwong_pastry', 'uni']);

    test('are copied only whole, and only if that is chosen', () {
      final g = _group();
      final draft = _draft(copyData(groups: [g]), chosen: ['kwong_pastry']);
      expect(draft.missingFrom(g).map((f) => f.key), ['uni']);
      expect(draft.incompleteGroups, [g]);
      expect(draft.undecidedGroup, null);
      draft.choose(['f-uni'], true);
      expect(draft.undecidedGroup, g);
      expect(draft.canCopy, false);
      draft.createGroup(g, false);
      expect(draft.request()!.groups, isEmpty);
      draft.createGroup(g, true);
      final request = draft.request()!;
      expect(request.groups.single.toJson(), {
        'featureGroupId': 'g',
        'version': 3,
        'features': [
          {'featureId': 'f-kwong_pastry', 'value': false},
          {'featureId': 'f-uni', 'value': false},
        ],
      });
      // uni has nothing else to copy, but the server is told the version this was chosen from
      expect(
        request.features.firstWhere((f) => f.featureId == 'f-uni').version,
        7,
      );
    });

    test(
      'are not created where they are left out, or one feature is locked',
      () {
        final g = _group();
        final production = plain()
          ..removeWhere((v) => v.key == 'uni')
          ..add(fv('uni', false, locked: true));
        final draft = draftOf(copyData(groups: [g], production: production))
          ..copyTo('e-kohn kaen', true)
          ..createGroup(g, true)
          ..createGroupIn(g, 'e-kohn kaen', false);
        expect(
          draft.groupIn(g, draft.env('kohn kaen')).leftOut,
          LeftOut.groupLeft,
        );
        expect(
          draft.groupIn(g, draft.env('production')).leftOut,
          LeftOut.groupLocked,
        );
        expect(draft.at('uni', 'g').leftOut, LeftOut.locked);
        expect(draft.at('kwong_pastry', 'g').leftOut, LeftOut.groupLocked);
        expect(draft.request()!.groups, isEmpty);
        draft.unlock(draft.env('production'), [_feature('uni')], true);
        expect(draft.request()!.groups, hasLength(1));
      },
    );

    test('with a name that is there are kept, or added with another name', () {
      final g = _group();
      final other = featureGroup('o', 'production', 'always wonder', {
        'tofu': 'x',
      });
      final draft = draftOf(copyData(groups: [g, other]))..createGroup(g, true);
      expect(draft.groupIn(g, draft.env('production')).leftOut, LeftOut.clash);
      expect(draft.unansweredClashes, 1);
      draft.answer('e-production', 'g', ClashAnswer.keep);
      expect(draft.request()!.groups, isEmpty);
      expect(draft.canCopy, true);
      draft.answer('e-production', 'g', ClashAnswer.add);
      expect(draft.request()!.groups.single.name, 'always wonder (from isaan)');
    });

    test('that are there already, and the same, are kept without asking', () {
      final g = _group();
      final draft = draftOf(copyData(groups: [g, _group('production', 'same')]))
        ..createGroup(g, true);
      final there = draft.groupIn(g, draft.env('production'));
      expect((there.alike, there.leftOut), (true, LeftOut.kept));
      expect(draft.unansweredClashes, 0);
    });
  });

  test('the review says what is copied, what changes and what is left out', () {
    final production = plain()
      ..removeWhere((v) => v.key == 'char_siu')
      ..add(fv('char_siu', 1, locked: true));
    final draft = _draft(
      copyData(production: production),
      chosen: ['kwong_pastry', 'tofu', 'char_siu'],
    );
    draft.setValue(draft.at('kwong_pastry', 'ling').key, true);
    draft.leaveOut(draft.at('tofu', 'silken').key, true);
    final review = draft.review(draft.env('production'));
    expect(review.values, 4);
    expect(review.featuresChanged, 1);
    expect(review.notCopied.map((n) => (n.name, n.why)), [
      ('silken', LeftOut.skipped),
      ('more', LeftOut.locked),
    ]);
  });

  group('what people get from a strategy checked later', () {
    CopyReview review(FeatureValue there, {String key = 'kwong_pastry'}) {
      final draft = _draft(copyData(production: [there]), chosen: [key]);
      return draft.review(draft.env('production'));
    }

    test('changes, if a new one for the same people gives them another', () {
      // ling is for thailand and starts with what everyone gets, but is checked before the group
      expect(
        review(fv('kwong_pastry', false, groups: {'keep silent': 'true'}))
            .featuresChanged,
        1,
      );
      expect(
        review(fv('kwong_pastry', false, portfolio: [link('p-chago', true)]))
            .featuresChanged,
        1,
      );
    });

    test('does not change if it gives what the new one does', () {
      expect(
        review(fv('kwong_pastry', false, groups: {'keep silent': 'false'}))
            .featuresChanged,
        0,
      );
      expect(
        review(
          fv('char_siu', 1, groups: {'keep silent': '1.0'}),
          key: 'char_siu',
        ).featuresChanged,
        0,
      );
    });

    test('does not change if the new one is for nobody yet', () {
      expect(
        review(
          fv('tofu', 'soft', groups: {'keep silent': 'firm'}),
          key: 'tofu',
        ).featuresChanged,
        0,
      );
    });

    test('does not change if the one checked later is turned off', () {
      CopyReview withOrm({bool offThere = false, bool offEverywhere = false}) {
        final data = copyData(
          production: [
            fv(
              'kwong_pastry',
              false,
              portfolio: [link('p-orm', true)..disabled = offThere],
            ),
          ],
        );
        final draft = _draft(
          CopyData(
            applicationId: data.applicationId,
            environments: data.environments,
            features: data.features,
            applicationStrategies: data.applicationStrategies,
            portfolioStrategies: {
              'p-orm': PortfolioRolloutStrategy(
                id: 'p-orm',
                name: 'orm',
                disabled: offEverywhere,
                attributes: [country('china')],
              ),
            },
          ),
          chosen: ['kwong_pastry'],
        );
        return draft.review(draft.env('production'));
      }

      String? checkedBefore(CopyReview r) =>
          r.copied.single.$2.first.checkedBefore;
      expect(checkedBefore(withOrm()), 'orm');
      expect(checkedBefore(withOrm(offThere: true)), null);
      expect(checkedBefore(withOrm(offEverywhere: true)), null);
    });

    CopyDraft withOrm(
      Map<String, PortfolioRolloutStrategy> strategies, {
      List<FeatureValue>? isaan,
      List<RolloutStrategyInstance>? there,
    }) {
      final data = copyData(
        isaan: isaan,
        production: [fv('kwong_pastry', false, portfolio: there)],
      );
      return _draft(
        CopyData(
          applicationId: data.applicationId,
          environments: data.environments,
          features: data.features,
          portfolioStrategies: strategies,
        ),
        chosen: ['kwong_pastry'],
      );
    }

    PortfolioRolloutStrategy orm({
      bool off = false,
      int? percentage,
      List<RolloutStrategyAttribute>? rules,
    }) => PortfolioRolloutStrategy(
      id: 'p-orm',
      name: 'orm',
      disabled: off,
      percentage: percentage,
      attributes: rules,
    );

    test('does not change if the one checked later has no rules and no percentage', () {
      String? checkedBefore(Map<String, PortfolioRolloutStrategy> strategies) =>
          withOrm(strategies, there: [link('p-orm', true)..name = 'orm'])
              .at('kwong_pastry', 'ling')
              .checkedBefore;
      // no percentage is 0%, which is nobody
      expect(checkedBefore({'p-orm': orm()}), null);
      expect(checkedBefore({'p-orm': orm(percentage: 0)}), null);
      expect(checkedBefore({'p-orm': orm(percentage: 1)}), 'orm');
      expect(checkedBefore({'p-orm': orm(rules: [country('china')])}), 'orm');
      // it couldn't be loaded, so it may be for someone
      expect(checkedBefore({}), 'orm');
    });

    test('does not change by copying a shared strategy that is turned off everywhere', () {
      CopyCell copied({
        required bool offEverywhere,
        bool offInIsaan = false,
        List<RolloutStrategyInstance>? there,
      }) {
        final draft = withOrm(
          {'p-orm': orm(off: offEverywhere, rules: [country('china')])},
          isaan: [
            fv(
              'kwong_pastry',
              false,
              portfolio: [link('p-orm', true)..disabled = offInIsaan],
            ),
          ],
          there: there,
        );
        draft.setValue(draft.at('kwong_pastry', 'p-orm').key, true);
        return draft.at('kwong_pastry', 'p-orm');
      }

      expect(copied(offEverywhere: false).changesWhatPeopleSee, true);
      expect(copied(offEverywhere: true).changesWhatPeopleSee, false);
      expect(copied(offEverywhere: true).nobody, true);
      // a copy of one that is only off for the feature it is copied from is on
      expect(
        copied(offEverywhere: false, offInIsaan: true).changesWhatPeopleSee,
        true,
      );
      // changing one that is already there
      final there = [link('p-orm', false)];
      expect(
        copied(offEverywhere: false, there: there).changesWhatPeopleSee,
        true,
      );
      expect(
        copied(offEverywhere: true, there: there).changesWhatPeopleSee,
        false,
      );
    });

    test('does not change by copying one that has no rules and no percentage', () {
      final draft = withOrm({'p-orm': orm()});
      draft.setValue(draft.at('kwong_pastry', 'p-orm').key, true);
      expect(draft.at('kwong_pastry', 'p-orm').changesWhatPeopleSee, false);
    });

    test('is not mixed up with one that is checked first', () {
      // a new one of its own goes after those it has
      expect(
        review(
          fv(
            'kwong_pastry',
            false,
            strategies: [
              own('fiona', 'fiona', true, rules: [country('china')]),
            ],
          ),
        ).copied.single.$2.first.changesWhatPeopleSee,
        false,
      );
    });
  });

  test('percentages split by the same attributes in another order are not the same', () {
    // the values are joined in order to place someone, so it is other people who get it
    RolloutStrategy split(List<String> by) =>
        own('fwend', 'fwend', true, percentage: 200000)
          ..percentageAttributes = by;
    CopyDraft draft(List<String> there) => _draft(
      copyData(
        isaan: [
          fv(
            'uni',
            false,
            strategies: [
              split(['country', 'plan']),
            ],
          ),
        ],
        production: [
          fv('uni', false, strategies: [split(there)]),
        ],
      ),
      chosen: ['uni'],
    );
    expect(
      draft(['country', 'plan']).at('uni', 'fwend').leftOut,
      LeftOut.unchanged,
    );
    expect(
      draft(['plan', 'country']).at('uni', 'fwend').leftOut,
      LeftOut.clash,
    );
  });

  test('nobody sees a change to a feature that is retired', () {
    final draft = _draft(
      copyData(production: [fv('tofu', 'soft', retired: true)]),
      chosen: ['tofu'],
    )..fill('e-production', FillWith.sameAsSource);
    expect(draft.at('tofu', 'silken').changesWhatPeopleSee, false);
  });

  test('each environment is asked for on its own, with its versions', () {
    final draft = _draft(
      copyData(kohnKaen: plain(version: 21)),
      chosen: ['kwong_pastry'],
      targets: ['kohn kaen', 'production'],
    );
    final there = draft.request('kohn kaen')!.features.single;
    expect((there.fromVersion, there.version), (4, 21));
    expect(draft.request()!.features.single.version, 7);
  });

  test('only an environment whose values can be changed can be copied to', () {
    final draft = _draft(copyData(productionRoles: [RoleType.READ]));
    expect(draft.targets, isEmpty);
    expect(draft.canCopyTo(draft.env('isaan')), false);
  });

  test('a feature with nothing to copy cannot be chosen', () {
    final draft = _draft(copyData(), chosen: ['uni']);
    expect(draft.canChoose(_feature('uni')), false);
    expect(draft.chosen, isEmpty);
  });

  test('features are found by name, key, strategy, group and filter', () {
    final draft = _draft(
      copyData(
        groups: [_group()],
        filters: [
          ('omu', {'f-tofu', 'f-juad'}),
        ],
      ),
    );
    List<String> found(String text, [Set<String> filters = const {}]) =>
        draft.find(text, filters).$1.map((f) => f.key).toList();
    expect(found('PASTRY'), ['kwong_pastry']);
    expect(found('char_siu'), ['char_siu']);
    expect(found('chago'), ['tofu']);
    expect(found('always'), ['kwong_pastry', 'uni']);
    expect(draft.find('uni', {}).$2, hasLength(1));
    expect(found('', {'omu'}), ['tofu', 'juad']);
    expect(draft.find('', {'omu'}).$2, isEmpty);
  });

  test('what was chosen is kept when the application is loaded again', () {
    final draft = _draft(copyData(), chosen: ['tofu', 'kwong_pastry']);
    draft.setValue(draft.at('tofu', 'silken').key, 'fried');
    final latest = copyData(production: plain(version: 30));
    draft
      ..reloaded(latest)
      ..groupsAre(const []);
    expect(draft.at('tofu', 'silken').value, 'fried');
    expect(draft.request()!.features.last.version, 30);
  });

  test('copying from somewhere else starts again', () {
    final draft = _draft(copyData(), chosen: ['tofu']);
    draft.setValue(draft.at('tofu', 'silken').key, 'fried');
    draft
      ..from('e-production')
      ..groupsAre(const []);
    expect(draft.targets, isEmpty);
    expect(draft.chosen, isEmpty);
  });
}
