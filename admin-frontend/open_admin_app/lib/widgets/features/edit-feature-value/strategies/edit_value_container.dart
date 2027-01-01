import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/utils/environment_permissions.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/edit_boolean_value_dropdown_widget.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/edit_json_value_container.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/edit_number_value_container.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/valueeditors/edit_string_value_container.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';

/// Edits what a strategy serves, or the default value when it is given none.
class EditValueContainer extends StatelessWidget {
  final RolloutStrategy? rolloutStrategy;
  final RolloutStrategyInstance? applicationRolloutStrategy;
  final RolloutStrategyInstance? portfolioRolloutStrategy;
  final EditingFeatureValueBloc strBloc;

  /// whether it can be changed: they may, and it is unlocked
  final bool editable;

  const EditValueContainer(
      {super.key,
      required this.strBloc,
      required this.editable,
      this.rolloutStrategy,
      this.applicationRolloutStrategy,
      this.portfolioRolloutStrategy});

  @override
  Widget build(BuildContext context) {
    // told apart, as a field that can't be used says which it is
    final canEdit = strBloc.environmentFeatureValue.roles.canSetValue;
    final unlocked = editable || !canEdit;
    switch (strBloc.feature.valueType) {
      case FeatureValueType.STRING:
        return EditStringValueContainer(
          canEdit: canEdit,
          unlocked: unlocked,
          rolloutStrategy: rolloutStrategy,
          applicationRolloutStrategy: applicationRolloutStrategy,
          portfolioRolloutStrategy: portfolioRolloutStrategy,
          strBloc: strBloc,
        );
      case FeatureValueType.BOOLEAN:
        return EditBooleanValueDropDownWidget(
          canEdit: canEdit,
          unlocked: unlocked,
          rolloutStrategy: rolloutStrategy,
          applicationRolloutStrategy: applicationRolloutStrategy,
          portfolioRolloutStrategy: portfolioRolloutStrategy,
          strBloc: strBloc,
        );
      case FeatureValueType.NUMBER:
        return EditNumberValueContainer(
          canEdit: canEdit,
          unlocked: unlocked,
          rolloutStrategy: rolloutStrategy,
          applicationRolloutStrategy: applicationRolloutStrategy,
          portfolioRolloutStrategy: portfolioRolloutStrategy,
          strBloc: strBloc,
        );
      case FeatureValueType.JSON:
        return EditJsonValueContainer(
          canEdit: canEdit,
          unlocked: unlocked,
          rolloutStrategy: rolloutStrategy,
          applicationRolloutStrategy: applicationRolloutStrategy,
          portfolioRolloutStrategy: portfolioRolloutStrategy,
          strBloc: strBloc,
        );
    }
  }
}
