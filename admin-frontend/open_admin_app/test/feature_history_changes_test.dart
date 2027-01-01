import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_zh.dart';
import 'package:open_admin_app/widgets/features/feature-history/feature_history_changes.dart';
import 'package:open_admin_app/widgets/features/strategy_rule_text.dart';

// What the history says each change was. The server only gives the whole value after each one.

final l10n = AppLocalizationsEn();

FeatureHistoryValue _entry({
  int version = 2,
  dynamic value = false,
  bool locked = false,
  bool retired = false,
  String? key = 'tofu',
  FeatureValueType? type = FeatureValueType.BOOLEAN,
  List<RolloutStrategy> strategies = const [],
}) => FeatureHistoryValue(
  version: version,
  when_: DateTime.utc(2026),
  who: AnemicPerson(id: 'ling', name: 'Ling', type: PersonType.person),
  key: key,
  type: type,
  value: value,
  locked: locked,
  retired: retired,
  rolloutStrategies: strategies,
);

RolloutStrategy _strategy(
  String id, {
  String? name,
  dynamic value = true,
  int? percentage,
  List<RolloutStrategyAttribute>? rules,
}) => RolloutStrategy(
  id: id,
  name: name ?? 'Kwong $id',
  value: value,
  percentage: percentage,
  attributes: rules ?? [],
);

RolloutStrategyAttribute _rule(
  String field,
  RolloutStrategyAttributeConditional conditional,
  List<Object> values, {
  String id = 'r',
}) => RolloutStrategyAttribute(
  id: id,
  fieldName: field,
  conditional: conditional,
  values: values,
  type: RolloutStrategyFieldType.STRING,
);

void main() {
  List<String> changes(FeatureHistoryValue? before, FeatureHistoryValue after) =>
      historyChanges(l10n, FeatureValueType.BOOLEAN, before, after);

  test('the first one says what it was made with', () {
    expect(
      changes(
        null,
        _entry(version: 1, locked: true, strategies: [_strategy('uni')]),
      ),
      ['Created: OFF', 'Locked', 'Added Kwong uni, serving ON'],
    );
  });

  test('one older than its history does not say it was made then', () {
    expect(changes(null, _entry(version: 9, value: true)), [
      'First recorded: ON',
    ]);
  });

  test('locked, retired, its value, key and type', () {
    expect(
      changes(
        _entry(locked: true),
        _entry(value: true, retired: true),
      ),
      ['Unlocked', 'Retired', 'Default value: OFF → ON'],
    );
    expect(
      changes(_entry(retired: true), _entry(locked: true)),
      ['Locked', 'No longer retired'],
    );
    expect(
      changes(
        _entry(),
        _entry(key: 'taho', type: FeatureValueType.STRING, value: 'x'),
      ),
      ['Key: tofu → taho', 'Type: BOOLEAN → STRING', 'Default value: OFF → x'],
    );
  });

  test('a value too long for a line is only said to have changed', () {
    expect(
      changes(
        _entry(type: FeatureValueType.JSON, value: '{}'),
        _entry(type: FeatureValueType.JSON, value: '{"a": 1}' * 20),
      ),
      ['Default value changed'],
    );
  });

  test('a number is the same however it is written', () {
    FeatureHistoryValue number(num n) =>
        _entry(type: FeatureValueType.NUMBER, value: n);
    expect(changes(number(5), number(5.0)), ['Saved without changes']);
    expect(changes(number(5), number(6)), ['Default value: 5 → 6']);
  });

  test('strategies added, removed, renamed and changed', () {
    expect(
      changes(
        _entry(
          strategies: [
            _strategy('a', name: 'Satay', percentage: 200000),
            _strategy('b', name: 'Rojak'),
            _strategy('c', name: 'Laksa', percentage: 5),
          ],
        ),
        _entry(
          strategies: [
            _strategy('a', name: 'Satay', percentage: 505000),
            _strategy('c', name: 'Asam laksa', value: false),
            _strategy('d', name: 'Cendol', percentage: 100000),
          ],
        ),
      ),
      [
        'Removed Rojak',
        'Satay: 20% → 50.5%',
        'Renamed Laksa to Asam laksa',
        'Asam laksa: 0.0005% → no percentage',
        'Asam laksa: ON → OFF',
        'Added Cendol at 10%, serving ON',
      ],
    );
  });

  test('a shared strategy read at two times is not renamed by it', () {
    final rule = _rule('plan', RolloutStrategyAttributeConditional.EQUALS, [
      'pro',
    ]);
    for (final id in ['@s', '^p']) {
      final before = _entry(strategies: [_strategy(id, name: 'Satay')]);
      expect(
        changes(
          before,
          _entry(strategies: [_strategy(id, name: 'Rojak', rules: [rule])]),
        ),
        [l10n.changeMaybeShared],
      );
      expect(
        changes(
          before,
          _entry(strategies: [_strategy(id, name: 'Rojak', value: false)]),
        ),
        ['Rojak: ON → OFF'],
      );
      // nor by gaining its first rule, which 0% is no limit with
      expect(
        changes(
          _entry(strategies: [_strategy(id, percentage: 0)]),
          _entry(strategies: [_strategy(id, percentage: 0, rules: [rule])]),
        ),
        [l10n.changeMaybeShared],
      );
    }
  });

  test('empty text is a change from no value', () {
    FeatureHistoryValue text(String? value) =>
        _entry(type: FeatureValueType.STRING, value: value);
    expect(changes(text(null), text('')), [l10n.changeDefaultLong]);
    expect(changes(text(null), text(null)), ['Saved without changes']);
    expect(changes(text(''), text('')), ['Saved without changes']);
  });

  test('0% with rules is no limit', () {
    final rule = _rule('plan', RolloutStrategyAttributeConditional.EQUALS, [
      'pro',
    ]);
    final zero = _strategy('a', percentage: 0, rules: [rule]);
    expect(changes(_entry(), _entry(strategies: [zero])), [
      'Added Kwong a, serving ON',
    ]);
    expect(
      changes(
        _entry(strategies: [_strategy('a', rules: [rule])]),
        _entry(strategies: [zero]),
      ),
      ['Saved without changes'],
    );
    expect(
      strategyRuleText(l10n, percentage: 0, attributes: [rule]),
      'Plan is pro',
    );
  });

  test('a country that is a pattern is shown as it is', () {
    expect(
      strategyRuleText(
        l10n,
        attributes: [
          _rule('country', RolloutStrategyAttributeConditional.REGEX, [
            r'^new_zealand$',
            'new_zealand',
          ]),
        ],
      ),
      r'Country matches ^new_zealand$ or new_zealand',
    );
  });

  test('rules are compared by what they say, not by their ids', () {
    final equals = RolloutStrategyAttributeConditional.EQUALS;
    FeatureHistoryValue with_(String country, String id) => _entry(
      strategies: [
        _strategy(
          'a',
          name: 'Isaan',
          rules: [
            _rule('country', equals, [country], id: id),
          ],
        ),
      ],
    );
    expect(changes(with_('thailand', '1'), with_('laos', '1')), [
      'Isaan: rules changed',
    ]);
    expect(changes(with_('thailand', '1'), with_('thailand', '2')), [
      'Saved without changes',
    ]);
  });

  test('a new order is only of those that stayed', () {
    final (a, b, c) = (_strategy('a'), _strategy('b'), _strategy('c'));
    expect(
      changes(_entry(strategies: [a, b]), _entry(strategies: [b, a])),
      ['Changed the order of the strategies'],
    );
    expect(
      changes(_entry(strategies: [a, b, c]), _entry(strategies: [b, c])),
      ['Removed Kwong a'],
    );
  });

  test('strategies are put in the order they are checked', () {
    final entry = _entry(
      strategies: [
        for (final id in ['a', '!g', '@s', '^p']) _strategy(id),
      ],
    );
    expect(historyStrategies(entry).map((s) => s.id), ['a', '@s', '^p', '!g']);
  });

  test('one that is the same may be a shared strategy being edited', () {
    for (final id in ['@s', '^p']) {
      final same = _entry(strategies: [_strategy(id)]);
      expect(changes(same, same), [l10n.changeMaybeShared]);
    }
    final group = _entry(strategies: [_strategy('!g')]);
    expect(changes(group, group), ['Saved without changes']);
  });

  test('a feature group is not said to be added where none was recorded', () {
    final after = _entry(strategies: [_strategy('!g'), _strategy('a')]);
    expect(changes(_entry(key: null, type: null), after), [
      'Added Kwong a, serving ON',
    ]);
    expect(changes(_entry(), after), hasLength(2));
  });

  group('who a strategy is for', () {
    const c = RolloutStrategyAttributeConditional.EQUALS;

    test('in plain words', () {
      expect(
        strategyRuleText(
          l10n,
          percentage: 500000,
          attributes: [
            _rule('country', c, ['new_zealand', 'thailand']),
            _rule('userkey', RolloutStrategyAttributeConditional.ENDS_WITH, [
              '@mailinator.com',
            ]),
          ],
        ),
        'Country is New Zealand or Thailand and user key ends with '
        '@mailinator.com, 50% of people',
      );
      expect(strategyRuleText(l10n, percentage: 0), '0% of people');
      expect(strategyRuleText(l10n), l10n.tooltipNoRules);
      expect(strategyRuleText(l10n, noRules: false), '');
    });

    test('with a long list cut short', () {
      expect(
        strategyRuleText(
          l10n,
          attributes: [
            _rule('plan', c, [for (var i = 1; i <= 8; i++) 'p$i']),
          ],
        ),
        'Plan is p1, p2, p3, p4, p5 or 3 more',
      );
    });

    test('for every condition, and in Chinese', () {
      for (final condition in RolloutStrategyAttributeConditional.values) {
        for (final language in [l10n, AppLocalizationsZh()]) {
          expect(
            strategyRuleText(
              language,
              attributes: [
                _rule('plan', condition, ['pro']),
              ],
            ),
            endsWith('pro'),
          );
        }
      }
    });
  });
}
