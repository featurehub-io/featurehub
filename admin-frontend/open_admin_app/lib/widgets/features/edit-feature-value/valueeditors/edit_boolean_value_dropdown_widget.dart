import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/edit_feature_value_widget.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';

class EditBooleanValueDropDownWidget extends EditFeatureValueWidget {
  const EditBooleanValueDropDownWidget({
    super.key,
    required super.unlocked,
    required super.canEdit,
    super.rolloutStrategy,
    super.applicationRolloutStrategy,
    super.portfolioRolloutStrategy,
    required super.strBloc,
  });

  @override
  EditBooleanValueDropDownWidgetState createState() =>
      EditBooleanValueDropDownWidgetState();
}

class EditBooleanValueDropDownWidgetState
    extends EditFeatureValueState<EditBooleanValueDropDownWidget> {
  String boolFeatureValue = 'Off';

  @override
  void initState() {
    super.initState();
    final v = resolveValue(widget.strBloc.currentFeatureValue.valueBoolean);
    final boolValue = (v as bool?) ?? false;
    boolFeatureValue = boolValue ? 'On' : 'Off';
  }

  @override
  Widget build(BuildContext context) {
    return Align(
      alignment: Alignment.centerLeft,
      child: SizedBox(
        width: 100,
        child: FHTestId('feature-value-boolean', child: FHDropdownButton<String>(
            isExpanded: true,
            background: boolFeatureValue == 'On'
                ? FeaturesPalette.of(context).onBack
                : null,
            items: <String>['On', 'Off']
                .map<DropdownMenuItem<String>>((String value) {
              return DropdownMenuItem<String>(
                value: value,
                child: Text(
                  value,
                  style: Theme.of(context).textTheme.bodyMedium,
                ),
              );
            }).toList(),
            value: boolFeatureValue,
            onChanged: widget.canEdit && widget.unlocked
                ? (value) {
                    final replacementBoolean = (value == 'On');
                    updateValue(replacementBoolean);
                    setState(() {
                      boolFeatureValue = replacementBoolean ? 'On' : 'Off';
                    });
                  }
                : null,
            disabledHint: Text(boolFeatureValue))),
      ),
    );
  }
}
