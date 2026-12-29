import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/services.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/matchers.dart';
import 'package:open_admin_app/widgets/strategyeditor/multiselect_dropdown.dart';
import 'package:open_admin_app/widgets/strategyeditor/transform_strategy_conditions.dart';
import 'package:open_admin_app/widgets/strategyeditor/transform_strategy_type_field.dart';

import 'attribute_value_chip_widget.dart';
import 'string_caps_extension.dart';

class EditAttributeStrategyWidget extends StatefulWidget {
  final EditingRolloutStrategyAttribute attribute;
  final bool attributeIsFirst;
  final StrategyEditorBloc bloc;

  // ignore: prefer_const_constructors, prefer_const_constructors_in_immutables
  EditAttributeStrategyWidget({
    super.key,
    required this.attribute,
    required this.attributeIsFirst,
    required this.bloc,
  });

  @override
  EditAttributeStrategyWidgetState createState() =>
      EditAttributeStrategyWidgetState();
}

class EditAttributeStrategyWidgetState
    extends State<EditAttributeStrategyWidget> {
  final TextEditingController _fieldName = TextEditingController();
  final TextEditingController _value = TextEditingController();

  late final StreamSubscription<List<EditingRolloutStrategyAttribute>> _changes;

  final FocusNode _keyFocus = FocusNode();
  final FocusNode _typeFocus = FocusNode();
  final FocusNode _conditionFocus = FocusNode();

  /// whether its key was a custom one when it was opened, which typing a well-known name doesn't change
  late bool _openedAsCustom;

  StrategyAttributeWellKnownNames? get _wellKnown => widget.attribute.wellKnown;

  RolloutStrategyFieldType? get _attributeType => widget.attribute.type; // which could be null

  List<RolloutStrategyAttributeConditional> get _matchers =>
      defineMatchers(_attributeType, _wellKnown);

  @override
  void initState() {
    super.initState();
    _keyFocus.addListener(_keyFocusChanged);
    _open();
    _changes = widget.bloc.attributes.listen((_) => _showTypedValues());
  }

  @override
  void didUpdateWidget(EditAttributeStrategyWidget oldWidget) {
    super.didUpdateWidget(oldWidget);

    if (oldWidget.attribute.id != widget.attribute.id) {
      _open();
    }
  }

  /// What they typed is gone from the field once it has been added to the values, which saving does too. Not while
  /// building: the form has to build again after a change to a field.
  void _showTypedValues() {
    if (_value.text != widget.attribute.typedValues) {
      _value.text = widget.attribute.typedValues;
    }
  }

  void _open() {
    _openedAsCustom = _wellKnown == null;
    _fieldName.text = widget.attribute.fieldName ?? '';
    _showTypedValues();
  }

  @override
  void dispose() {
    _changes.cancel();
    _keyFocus.dispose();
    _typeFocus.dispose();
    _conditionFocus.dispose();
    _fieldName.dispose();
    _value.dispose();
    super.dispose();
  }

  void _keyFocusChanged() {
    // going to another window takes the focus too, but gives it back when they return: they may not have finished
    final state = WidgetsBinding.instance.lifecycleState;
    if (!_keyFocus.hasFocus &&
        (state == null || state == AppLifecycleState.resumed)) {
      _keyLeft();
    }
  }

  /// They have finished typing the key, so if it is a well-known name this becomes that rule. Answers whether it did.
  bool _keyLeft() {
    final becomes = wellKnownRule(widget.attribute.fieldName);
    if (_wellKnown != null || becomes == null) return false;

    // the type can no longer be chosen, so can't have the focus
    if (_typeFocus.hasFocus) _conditionFocus.requestFocus();
    widget.bloc.settleKeys();
    return true;
  }

  Widget _nameField() {
    final l10n = AppLocalizations.of(context)!;
    if (_wellKnown != null) {
      final nameFieldMap = {
        StrategyAttributeWellKnownNames.country: l10n.wellKnownCountry,
        StrategyAttributeWellKnownNames.device: l10n.wellKnownDevice,
        StrategyAttributeWellKnownNames.platform: l10n.wellKnownPlatform,
        StrategyAttributeWellKnownNames.version: l10n.wellKnownVersion,
        StrategyAttributeWellKnownNames.userkey: l10n.wellKnownUserKey,
      };
      return Text(nameFieldMap[_wellKnown!]!,
          style: Theme.of(context).textTheme.titleSmall!.copyWith());
    } else {
      return TextFormField(
          controller: _fieldName,
          focusNode: _keyFocus,
          decoration: InputDecoration(
              labelText: l10n.customKey,
              helperText: l10n.customKeyExample,
              helperMaxLines: 2,
              labelStyle: Theme.of(context).textTheme.bodyLarge!.copyWith(
                  fontSize: 12.0,
                  color: Theme.of(context).buttonTheme.colorScheme?.primary)),
          style: const TextStyle(fontSize: 14.0),
          autofocus: true,
          textInputAction: TextInputAction.next,
          onChanged: (v) => widget.attribute.fieldName = v,
          onEditingComplete: () {
            _fieldName.clearComposing();
            _keyLeft() ? _conditionFocus.requestFocus() : _typeFocus.requestFocus();
          },
          // leaves the field when the pointer is released, not when it is pressed as Flutter does: what they are
          // clicking must still be there, and in the same place, to be clicked. A touch may be to scroll, so doesn't.
          onTapOutside: (_) {},
          onTapUpOutside: (event) {
            if (event.kind != PointerDeviceKind.touch) _keyFocus.unfocus();
          },
          validator: ((v) {
            if (v == null || v.isEmpty) {
              return l10n.ruleNameRequired;
            }
            return null;
          }));
    }
  }

  @override
  Widget build(BuildContext context) {
    // a custom key is typed into a field, which needs more room than the name of a well-known one. It keeps that room
    // when what is typed becomes a well-known name, so that the rest of the row stays where it is
    final nameFlex = _openedAsCustom ? 2 : 1;

    return Card(
      child: Padding(
        padding: const EdgeInsets.all(8.0),
        child: Row(
          children: [
            // its own element for a screen reader, as is the value: the card would otherwise give the only text field
            // in it its whole width, over the other controls
            Expanded(
                flex: nameFlex,
                child: Semantics(container: true, child: _nameField())),
            Expanded(flex: 8 - nameFlex, child: _buildCondition(context)),
            Expanded(
              flex: 1,
              child: Row(
                mainAxisAlignment: MainAxisAlignment.end,
                children: [
                  Material(
                      type: MaterialType.transparency,
                      shape: const CircleBorder(),
                      child: IconButton(
                          tooltip: AppLocalizations.of(context)!.deleteRule,
                          icon: Icon(
                            Icons.delete_forever_sharp,
                            color: Theme.of(context).colorScheme.error,
                            size: 20.0,
                          ),
                          onPressed: () =>
                              widget.bloc.deleteAttribute(widget.attribute))),
                ],
              ),
            )
          ],
        ),
      ),
    );
  }

  Row _buildCondition(BuildContext context) {
    return Row(children: [
      Expanded(
        flex: 2,
        child: Listener(
          // before these are clicked, so the menu that opens is the one for the rule it now is. They don't move
          onPointerDown: (_) => _keyLeft(),
          child: Column(
            children: [
              // stays where it was when what they typed becomes a well-known name, as do the controls around it
              if (_openedAsCustom) _customFieldType(),
              Padding(
                padding: const EdgeInsets.only(left: 8.0),
                child: Container(
                  padding: const EdgeInsets.all(4.0),
                  child: FHDropdownButton<RolloutStrategyAttributeConditional>(
                        focusNode: _conditionFocus,
                        isExpanded: true,
                        items: _conditionalItems().map(
                            (RolloutStrategyAttributeConditional
                                dropDownStringItem) {
                          return DropdownMenuItem<
                                  RolloutStrategyAttributeConditional>(
                              value: dropDownStringItem,
                              child: Text(_conditionalLabel(dropDownStringItem),
                                  style: Theme.of(context).textTheme.bodyMedium));
                        }).toList(),
                        hint: Text(AppLocalizations.of(context)!.selectCondition),
                        onChanged: (RolloutStrategyAttributeConditional? value) {
                          var readOnly = false; //TODO parametrise this if needed
                          if (!readOnly && value != null) {
                            setState(() {
                              widget.attribute.conditional = value;
                            });
                          }
                        },
                        value: widget.attribute.conditional),
                ),
              ),
            ],
          ),
        ),
      ),
      const SizedBox(width: 16.0),
      if (_wellKnown == StrategyAttributeWellKnownNames.country)
        Expanded(
            flex: 4,
            child: MultiSelectDropdown(
                values: widget.attribute.values,
                possibleValues: StrategyAttributeCountryName.values,
                enumToDisplayNameMapper: _countryNameMapper,
                enumToJsonMapper: (e) =>
                    (e as StrategyAttributeCountryName).toJson(),
                jsonToEnumMapper: (e) =>
                    StrategyAttributeCountryNameExtension.fromJson(e),
                hint: AppLocalizations.of(context)!.selectCountry))
      else if (_wellKnown == StrategyAttributeWellKnownNames.device)
        Expanded(
            flex: 4,
            child: MultiSelectDropdown(
              values: widget.attribute.values,
              possibleValues: StrategyAttributeDeviceName.values,
              enumToDisplayNameMapper: _deviceNameMapper,
              hint: AppLocalizations.of(context)!.selectDevice,
              enumToJsonMapper: (e) =>
                  (e as StrategyAttributeDeviceName).toJson(),
              jsonToEnumMapper: (e) =>
                  StrategyAttributeDeviceNameExtension.fromJson(e),
            ))
      else if (_wellKnown == StrategyAttributeWellKnownNames.platform)
        Expanded(
            flex: 4,
            child: MultiSelectDropdown(
              values: widget.attribute.values,
              possibleValues: StrategyAttributePlatformName.values,
              enumToDisplayNameMapper: _platformNameMapper,
              hint: AppLocalizations.of(context)!.selectPlatform,
              enumToJsonMapper: (e) =>
                  (e as StrategyAttributePlatformName).toJson(),
              jsonToEnumMapper: (e) =>
                  StrategyAttributePlatformNameExtension.fromJson(e),
            ))
      else
        Expanded(flex: 4, child: _fieldValueEditorByFieldType())
    ]);
  }

  /// The conditionals the dropdown lists: those offered for this attribute,
  /// plus the one it already has if that is no longer offered (a rule saved
  /// before, or through the API), so the dropdown can still show it.
  List<RolloutStrategyAttributeConditional> _conditionalItems() {
    final current = widget.attribute.conditional;
    if (current == null || _matchers.contains(current)) {
      return _matchers;
    }
    return [..._matchers, current];
  }

  String _conditionalLabel(RolloutStrategyAttributeConditional conditional) {
    final label = transformStrategyAttributeConditionalValueToString(
        conditional, _wellKnown);
    if (conditionalNeverMatches(_attributeType, conditional)) {
      return '$label (${AppLocalizations.of(context)!.strategyConditionNeverMatches})';
    }
    return label;
  }

  Widget _customFieldType() {
    return Container(
      padding: const EdgeInsets.all(4.0),
      margin: const EdgeInsets.all(8.0),
      child: FHDropdownButton<RolloutStrategyFieldType>(
            // another one once the type can't be chosen, which closes the menu if they had opened it
            key: ValueKey(_wellKnown == null),
            focusNode: _typeFocus,
            isExpanded: true,
            items: RolloutStrategyFieldType.values
                .map((RolloutStrategyFieldType dropDownStringItem) {
              return DropdownMenuItem<RolloutStrategyFieldType>(
                  value: dropDownStringItem,
                  child: Text(
                      transformRolloutStrategyTypeFieldToString(
                          dropDownStringItem),
                      style: Theme.of(context).textTheme.bodyMedium));
            }).toList(),
            hint: Text(AppLocalizations.of(context)!.selectValueType),
            onChanged: _wellKnown != null
                ? null
                : (RolloutStrategyFieldType? value) {
                    if (value != null) {
                      setState(() {
                        widget.attribute.changeType(value);
                        _showTypedValues();
                      });
                    }
                  },
            value: _attributeType),
    );
  }

  Widget _fieldValueEditorByFieldType() {
    final l10n = AppLocalizations.of(context)!;
    String labelText;
    String helperText;
    var inputFormatters = <TextInputFormatter>[];
    switch (_attributeType) {
      case RolloutStrategyFieldType.STRING:
        switch (_wellKnown) {
          case StrategyAttributeWellKnownNames.userkey:
            labelText = l10n.userKeys;
            helperText = l10n.userKeyExample;
            break;
          case StrategyAttributeWellKnownNames.version:
            labelText = l10n.versions;
            helperText = l10n.versionExample;
            break;
          default:
            labelText = l10n.customValues;
            helperText = l10n.customValuesExample;
            break;
        }
        break;
      case RolloutStrategyFieldType.SEMANTIC_VERSION:
        labelText = l10n.versions;
        helperText = l10n.versionExample;
        break;
      case RolloutStrategyFieldType.NUMBER:
        labelText = l10n.numbers;
        helperText = l10n.numberExample;
        break;
      case RolloutStrategyFieldType.DATE:
        labelText = l10n.dates;
        helperText = l10n.dateExample;
        break;
      case RolloutStrategyFieldType.DATETIME:
        labelText = l10n.dateTimes;
        helperText = l10n.dateTimeExample;
        break;
      case RolloutStrategyFieldType.BOOLEAN:
        final chosen = widget.attribute.chosenBoolean;
        return Padding(
            padding: const EdgeInsets.only(left: 8.0),
            child: Container(
              padding: const EdgeInsets.all(4.0),
              margin: const EdgeInsets.all(8.0),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  FHDropdownButton<String>(
                      isExpanded: true,
                      items: <String>['true', 'false']
                          .map<DropdownMenuItem<String>>((String value) {
                        return DropdownMenuItem<String>(
                          value: value,
                          child: Text(
                            value,
                            style: Theme.of(context).textTheme.bodyMedium,
                          ),
                        );
                      }).toList(),
                      value: chosen == -1
                          ? null
                          : widget.attribute.values[chosen].toString().toLowerCase(),
                      onChanged: (value) {
                        if (value != null) {
                          setState(() => widget.attribute.chooseBoolean(value));
                        }
                      },
                      hint: Text(l10n.selectValue)),
                  // any other values the rule has, from when it was of another type
                  _valueChips([
                    for (final (i, v) in widget.attribute.values.indexed)
                      if (i != chosen) v
                  ]),
                ],
              ),
            ));
      case RolloutStrategyFieldType.IP_ADDRESS:
        labelText = l10n.ipAddresses;
        helperText = l10n.ipAddressExample;
        break;
      default:
        return Container(); // nothing until they have chosen one
    }
    if (widget.attribute.conditional == RolloutStrategyAttributeConditional.REGEX) {
      helperText = l10n.regexValuesExample(r'^[a-z]{2,5}$');
    }

    return Container(
      padding: const EdgeInsets.all(4.0),
      margin: const EdgeInsets.all(8.0),
      child: Column(
        mainAxisAlignment: MainAxisAlignment.start,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Flexible(
                child: Semantics(
                  container: true,
                  child: Container(
                    constraints: const BoxConstraints(maxWidth: 250),
                    child: TextFormField(
                      controller: _value,
                      onChanged: (v) => widget.attribute.typedValues = v,
                      textInputAction: TextInputAction.next,
                      decoration: InputDecoration(
                          labelText: labelText,
                          helperText: helperText,
                          helperMaxLines: 3,
                          labelStyle: Theme.of(context).textTheme.bodyLarge!),
                      // readOnly: !widget.widget.editable,
                      autofocus: true,
                      onFieldSubmitted: (_) => FocusScope.of(context).nextFocus(),
                      inputFormatters: inputFormatters,
                    ),
                  ),
                ),
              ),
              Padding(
                padding: const EdgeInsets.only(left: 8.0),
                child: Tooltip(
                  message: l10n.addValue,
                  child: TextButton.icon(
                    onPressed: () => setState(() {
                      widget.attribute.addTypedValues();
                      _showTypedValues();
                    }),
                    icon: const Icon(Icons.add_outlined, size: 16.0),
                    label: Text(l10n.add),
                  ),
                ),
              )
            ],
          ),
          _valueChips(widget.attribute.values),
        ],
      ),
    );
  }

  Widget _valueChips(List<dynamic> values) {
    return Wrap(
      spacing: 4.0,
      children: [
        for (dynamic val in values)
          AttributeValueChipWidget(
            label: val.toString(),
            value: val,
            onSelected: (e) =>
                setState(() => widget.attribute.values.remove(e)),
          )
      ],
    );
  }
}

String _countryNameMapper(dynamic val) {
  return ((val is StrategyAttributeCountryName)
          ? val.toJson().toString()
          : val.toString())
      .toString()
      .replaceAll('_', ' ')
      .replaceAll('of the', '')
      .replaceAll('of', '')
      .trim()
      .capitalizeFirstofEach;
}

String _deviceNameMapper(dynamic val) {
  return (val is StrategyAttributeDeviceName)
      ? val.toJson().toString()
      : val.toString();
}

String _platformNameMapper(dynamic val) {
  return (val is StrategyAttributePlatformName)
      ? val.toJson().toString()
      : val.toString();
}
