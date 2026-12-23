import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/widgets/application-strategies/edit_application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/application-strategies/edit_application_strategy_provider.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';

class CreateApplicationStrategyRoute extends StatelessWidget {
  const CreateApplicationStrategyRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<EditApplicationStrategyBloc>(context);

    return Column(
      children: [
        Row(
          children: [
            FHHeader(
                title: AppLocalizations.of(context)!.createApplicationStrategyTitle(
                    bloc.mrBloc.streamValley.currentApp.application.name)),
          ],
        ),
        Row(
          children: [
            BlocProvider.builder(
              creator: (c, b) {
                return StrategyEditorBloc(EditingRolloutStrategy.newStrategy(),
                    EditApplicationStrategyProvider(bloc));
              },
              builder: (c, b) => StrategyEditingWidget(
                bloc: b,
                editable: true,
                returnToRoute: '/application-strategies',
              ),
            ),
          ],
        )
      ],
    );
  }
}
