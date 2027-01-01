import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/fv_strategy_editor_provider.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';

/// Opens the dialog that adds a new strategy to a feature value.
Future<void> showAddStrategyDialog(
        BuildContext context, EditingFeatureValueBloc bloc) =>
    showDialog(
        context: context,
        builder: (context) => AlertDialog(
              title: Text(AppLocalizations.of(context)!
                  .addRolloutStrategyTargetingRules),
              content: BlocProvider.builder(
                creator: (c, b) => StrategyEditorBloc(
                    EditingRolloutStrategy.newStrategy(
                        id: makeStrategyId(existing: bloc.ownStrategies)),
                    FeatureValueStrategyProvider(bloc)),
                builder: (ctx, bloc) =>
                    StrategyEditingWidget(bloc: bloc, editable: true),
              ),
            ));
