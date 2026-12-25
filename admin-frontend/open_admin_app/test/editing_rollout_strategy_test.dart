import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';

RolloutStrategyAttribute _rule() => RolloutStrategyAttribute(
    id: 'uni',
    conditional: RolloutStrategyAttributeConditional.REGEX,
    fieldName: 'city',
    type: RolloutStrategyFieldType.STRING,
    values: ['^khon kaen\$']);

/// A disabled strategy has no switch in the editor, so editing it, for example to fix the pattern that had it
/// disabled, must not turn it back on.
void main() {
  test("a feature value's strategy that is disabled stays disabled when edited and saved", () {
    final editing = RolloutStrategy(id: 'ling', name: 'kwong pastry', disabled: true, attributes: [_rule()])
        .toEditing()
        .copy(name: 'lingling');
    final saved = editing.toRolloutStrategy('tofu')!;
    expect(saved.disabled, isTrue);
    expect(saved.name, 'lingling');
    expect(saved.value, 'tofu');
  });

  test("a feature group's strategy that is disabled stays disabled when edited and saved", () {
    final editing = GroupRolloutStrategy(id: 'orm', name: 'ormkorn', disabled: true, attributes: [_rule()])
        .toEditing()
        .copy(percentage: 20000);
    expect(editing.toGroupRolloutStrategy()!.disabled, isTrue);
  });

  test("one that is on, or never said, is saved as it was", () {
    expect(RolloutStrategy(id: 'ling', name: 'chago', disabled: false, attributes: [_rule()])
        .toEditing().toRolloutStrategy(null)!.disabled, isFalse);
    expect(RolloutStrategy(id: 'ling', name: 'chago', attributes: [_rule()])
        .toEditing().toRolloutStrategy(null)!.disabled, isFalse);
    expect(EditingRolloutStrategy.newStrategy(name: 'fiona').toRolloutStrategy(null)!.disabled, isFalse);
  });
}
