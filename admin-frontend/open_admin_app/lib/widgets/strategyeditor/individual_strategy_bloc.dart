import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/matchers.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editor_provider.dart';
import 'package:rxdart/rxdart.dart';


// this represents a single strategy and allows us to track its state outside of the widget
class StrategyEditorBloc extends Bloc {
  final StrategyEditorProvider strategyEditorProvider;
  final EditingRolloutStrategy rolloutStrategy;
  final BehaviorSubject<List<EditingRolloutStrategyAttribute>>
      _rolloutStrategyAttributeSource;

  final BehaviorSubject<List<RolloutStrategyViolation>> _violationSource;
  Stream<List<RolloutStrategyViolation>> get violationStream =>
      _violationSource.stream;

  Stream<List<EditingRolloutStrategyAttribute>> get attributes =>
      _rolloutStrategyAttributeSource.stream;

  List<EditingRolloutStrategyAttribute> get currentAttributes =>
      _rolloutStrategyAttributeSource.value;

  StrategyEditorBloc(this.rolloutStrategy, this.strategyEditorProvider)
      : _violationSource =
            BehaviorSubject<List<RolloutStrategyViolation>>.seeded([]),
        _rolloutStrategyAttributeSource =
            BehaviorSubject<List<EditingRolloutStrategyAttribute>>.seeded(
                rolloutStrategy.attributes);

  void createAttribute({StrategyAttributeWellKnownNames? type}) {
    final rs = EditingRolloutStrategyAttribute(
      id: makeStrategyId(),
      fieldName: type?.name,
      type: type == null ? null : wellKnownFieldType(type),
      values: []
    );

    addAttribute(rs);
  }

  void addAttribute(EditingRolloutStrategyAttribute rs) {
    rolloutStrategy.attributes = [...rolloutStrategy.attributes, rs];
    _rolloutStrategyAttributeSource.add(rolloutStrategy.attributes);
  }

  void deleteAttribute(EditingRolloutStrategyAttribute rs) {
    rolloutStrategy.attributes.remove(rs);
    _rolloutStrategyAttributeSource.add(rolloutStrategy.attributes);
  }

  /// Makes each custom rule whose key is a well-known name that well-known rule: call it when they leave the key's field,
  /// and before saving, as they can save while still in it.
  void settleKeys() {
    final settled = rolloutStrategy.attributes.where((rs) => rs.settleKey()).toList();
    if (settled.isNotEmpty) {
      _rolloutStrategyAttributeSource.add(rolloutStrategy.attributes);
    }
  }

  @override
  void dispose() {}

  void updateLocalViolations(List<RolloutStrategyViolation> violations) {
    _violationSource.add(violations);
  }

  /// updates our list of violations and updates the stream

  void updateStrategyViolations(
      RolloutStrategyValidationResponse validationCheck) {
    var violations = <RolloutStrategyViolation>[];

    final customViolations = validationCheck.customStategyViolations
        .firstWhereOrNull(
            (rs) => rs.strategy.id == rolloutStrategy.id);

    if (customViolations != null && customViolations.violations.isNotEmpty) {
      violations.addAll(customViolations.violations);
    }

    _violationSource.add(violations);
  }
}
