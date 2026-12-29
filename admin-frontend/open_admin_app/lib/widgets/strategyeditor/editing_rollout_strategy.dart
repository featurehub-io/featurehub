import 'package:mrapi/api.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/strategyeditor/matchers.dart';

extension EditingTransformRS on RolloutStrategy {
  EditingRolloutStrategy toEditing() {
    return EditingRolloutStrategy.fromRolloutStrategy(this);
  }
}

extension EditingTransformFS on GroupRolloutStrategy {
  EditingRolloutStrategy toEditing() {
    return EditingRolloutStrategy.fromGroupRolloutStrategy(this, null);
  }
}

/// this represents a rollout strategy attribute that we are _EDITING_ - as such, it
/// can have null for any and all of its fields. However the API version *cannot*
/// have null for any of its fields

class EditingRolloutStrategyAttribute {
  RolloutStrategyAttributeConditional? conditional;

  String? fieldName;
  /* the value(s) associated with this rule */
  List<dynamic> values = [];

  /// what is in the field for typing values, until [addTypedValues]
  String typedValues = '';

  RolloutStrategyFieldType? type;
  /* A temporary id used only when validating. Saving strips these out as they are not otherwise necessary */
  String id;

  /// the well-known rule this is, null for a custom one. It is what the rule was made or saved as: a custom rule whose
  /// key has become a well-known name (they may still be typing it) is a custom one until [settleKey].
  StrategyAttributeWellKnownNames? get wellKnown => _wellKnown;
  StrategyAttributeWellKnownNames? _wellKnown;

  /// whether it was a custom rule until [settleKey], so its values were typed for that
  bool _wasCustom = false;

  @override
  String toString() {
    return "ersa: field $fieldName, values: $values, type: $type, id: $id, conditional: $conditional";
  }

  EditingRolloutStrategyAttribute(
      {this.conditional,
      this.fieldName,
      required this.values,
      this.type,
      required this.id})
      : _wellKnown = wellKnownRule(fieldName);

  /// Makes a custom rule whose key is a well-known name that well-known rule, as its button would have, and answers
  /// whether it did. Call it once they have finished typing the key.
  ///
  /// It gets the rule's type. It keeps its condition if the rule offers it, else they have to choose one. It keeps all
  /// of its values, as text: they can see any the rule can't have, and [violations] has them removed before it is saved.
  bool settleKey() {
    final settled = wellKnownRule(fieldName);
    if (_wellKnown != null || settled == null) return false;

    final typed = type != RolloutStrategyFieldType.BOOLEAN;
    _wellKnown = settled;
    _wasCustom = true;
    type = wellKnownFieldType(settled);
    values = values.map((v) => v.toString()).toList();
    if (!defineMatchers(type, settled).contains(conditional)) {
      conditional = null;
    }
    // the field they are in goes, so they become values too
    if (typed && wellKnownValuesAreListed(settled)) addTypedValues();
    return true;
  }

  /// Adds what they typed, one or more values with commas between them, to the values, and answers whether it did. What
  /// isn't a number, in a rule for numbers, stays typed for them to correct, and is one of the [violations].
  bool addTypedValues() {
    // no values are typed for a boolean: this is from before they chose that type
    if (type == null || type == RolloutStrategyFieldType.BOOLEAN) return false;

    // the comma of a repeat in a regular expression, such as a{1,3}, isn't between two values
    final separator = conditional == RolloutStrategyAttributeConditional.REGEX ? RegExp(r',(?!\d*\})') : ',';
    final typed = typedValues.split(separator).map((v) => v.trim()).where((v) => v.isNotEmpty);
    final refused = <String>[];
    for (final text in typed.toList()) {
      final value = type == RolloutStrategyFieldType.NUMBER ? double.tryParse(text) : text;
      if (value == null || (value is double && !value.isFinite)) {
        refused.add(text);
      } else if (!values.contains(value)) {
        values.add(value);
      }
    }

    final left = refused.join(', ');
    final changed = left != typedValues;
    typedValues = left;
    return changed;
  }

  RolloutStrategyAttribute? toRolloutStrategyAttribute() {
    if (conditional == null || fieldName == null || type == null) return null;
    return RolloutStrategyAttribute(
        conditional: conditional!,
        fieldName: fieldName!,
        type: type!,
        id: id,
        values: values);
  }

  EditingRolloutStrategyAttribute copy() {
    return EditingRolloutStrategyAttribute(
        conditional: conditional,
        fieldName: fieldName,
        values: values.toList(),
        type: type,
        id: id)
      ..typedValues = typedValues
      .._wellKnown = _wellKnown
      .._wasCustom = _wasCustom;
  }

  List<RolloutStrategyViolation> violations() {
    final violations = <RolloutStrategyViolation>[];

    if (fieldName == null) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.attrMissingFieldName,
          id: id));
    }
    if (conditional == null) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.attrMissingConditional,
          id: id));
    }
    if (type == null) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.attrMissingFieldType,
          id: id));
    }
    if (type == RolloutStrategyFieldType.NUMBER && typedValues.trim().isNotEmpty) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.attrValNotNumber, id: id));
    } else if (values.isEmpty) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.attrMissingValue, id: id));
    }
    // one saved with such a value through the API is left alone: it does match people sent with it
    if (_wasCustom && values.any((v) => !wellKnownValueIsListed(_wellKnown, v))) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.attrInvalidWellKnownEnum,
          id: id));
    }
    if (conditionalNeverMatches(type, conditional)) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.attrConditionalNeverMatches,
          id: id));
    }

    return violations;
  }

  static EditingRolloutStrategyAttribute fromRolloutStrategyAttribute(
      RolloutStrategyAttribute rsa) {
    return EditingRolloutStrategyAttribute(
        values: [...rsa.values],
        conditional: rsa.conditional,
        fieldName: rsa.fieldName,
        type: rsa.type,
        id: rsa.id!);
  }
}

class EditingRolloutStrategy {
  String id;
  /* value between 0 and 1000000 - for four decimal places */
  int? percentage;
  /* if you don't wish to apply percentage based on user id, you can use one or more attributes defined here */
  List<String>? percentageAttributes;

  List<EditingRolloutStrategyAttribute> attributes = [];
  /* names are unique in a case insensitive fashion */
  String? name;

  bool saved;

  EditingRolloutStrategy(
      {required this.id,
      required this.saved,
      this.percentage,
      this.percentageAttributes,
      required this.attributes,
      this.name});

  double get maxPercentage => 1000000.0;
  double get percentageMultiplier => maxPercentage / 100.0;

  set percentageFromText(String p) => percentage = p.trim().isEmpty
      ? null
      : (double.parse(p) * percentageMultiplier).round();

  String get percentageText =>
      percentage == null ? '' : (percentage! / percentageMultiplier).toString();

  @override
  String toString() {
    return "name: $name, id: $id, percentage $percentage, percentage attr: $percentageAttributes, $attributes";
  }

  static EditingRolloutStrategy fromRolloutStrategy(RolloutStrategy rs) {
    return EditingRolloutStrategy(
        id: rs.id!,
        saved: true,
        percentage: rs.percentage,
        percentageAttributes: rs.percentageAttributes,
        name: rs.name,
        attributes: (rs.attributes ?? [])
            .map((e) =>
                EditingRolloutStrategyAttribute.fromRolloutStrategyAttribute(e))
            .toList());
  }

  RolloutStrategy? toRolloutStrategy(dynamic value) {
    if (name == null ||
        attributes.any((rsa) => rsa.toRolloutStrategyAttribute() == null)) {
      return null;
    }
    return RolloutStrategy(
        id: id,
        name: name!,
        value: value,
        percentage: percentage,
        percentageAttributes: percentageAttributes,
        attributes:
            attributes.map((e) => e.toRolloutStrategyAttribute()!).toList());
  }

  EditingRolloutStrategy copy(
      {String? id,
      int? percentage,
      List<String>? percentageAttributes,
      dynamic value,
      List<EditingRolloutStrategyAttribute>? attributes,
      String? name}) {
    return EditingRolloutStrategy(
        id: id ?? this.id,
        saved: saved,
        attributes:
            (attributes ?? this.attributes).map((e) => e.copy()).toList(),
        percentage: percentage ?? this.percentage,
        percentageAttributes: percentageAttributes ?? this.percentageAttributes,
        name: name ?? this.name);
  }

  List<RolloutStrategyViolation> violations() {
    final violations = <RolloutStrategyViolation>[];

    if (name == null) {
      violations.add(RolloutStrategyViolation(
          violation: RolloutStrategyViolationType.noName));
    }

    for (var rsa in attributes) {
      violations.addAll(rsa.violations());
    }

    return violations;
  }

  static EditingRolloutStrategy fromGroupRolloutStrategy(
      GroupRolloutStrategy rs, dynamic value) {
    return EditingRolloutStrategy(
        id: rs.id!,
        saved: true,
        percentage: rs.percentage,
        percentageAttributes: rs.percentageAttributes,
        name: rs.name,
        attributes: (rs.attributes ?? [])
            .map((e) =>
                EditingRolloutStrategyAttribute.fromRolloutStrategyAttribute(e))
            .toList());
  }

  GroupRolloutStrategy? toGroupRolloutStrategy() {
    return GroupRolloutStrategy(
        name: name!,
        id: id,
        percentage: percentage,
        percentageAttributes: percentageAttributes,
        attributes:
            attributes.map((e) => e.toRolloutStrategyAttribute()!).toList());
  }

  static EditingRolloutStrategy newStrategy(
      {int? percentage,
      String? id,
      List<String>? percentageAttributes,
      List<EditingRolloutStrategyAttribute>? attributes,
      String? name}) {
    return EditingRolloutStrategy(
        id: id ?? makeStrategyId(),
        saved: false,
        attributes: attributes ?? [],
        name: name,
        percentageAttributes: percentageAttributes,
        percentage: percentage);
  }
}
