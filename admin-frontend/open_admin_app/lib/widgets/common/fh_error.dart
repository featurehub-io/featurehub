import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widget_creator.dart';

class FHErrorWidget extends StatelessWidget {
  final FHError error;

  const FHErrorWidget({super.key, required this.error});

  @override
  Widget build(BuildContext context) {
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);

    return Stack(children: [
      GestureDetector(
        onTap: () => mrBloc.addError(null),
        child: Container(
          color: Theme.of(context).colorScheme.scrim.withValues(alpha: 0.54),
        ),
      ),
      FHAlertDialog(
          escKey: () => mrBloc.addError(null),
          title: Text(error.humanErrorMessage),
          content: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              mainAxisSize: MainAxisSize.min,
              children: <Widget>[
                if (error.errorMessage != null)
                  Visibility(
                      visible: error.errorMessage != '',
                      child: Text(error.errorMessage!)),
                widgetCreator.errorMessageDetailsWidget(fhError: error),
              ]),
          actions: <Widget>[
            FHFlatButton(
                title: AppLocalizations.of(context)!.close,
                onPressed: () {
                  //clear the error stream so we show the error only once
                  mrBloc.addError(null);
                })
          ]),
    ]);
  }
}
