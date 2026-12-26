import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';

import 'fh_alert_dialog.dart';
import 'fh_flat_button_transparent.dart';

typedef DeleteThingFunction = Future<bool> Function();

// when deleting a thing, call this as it provides the generic functionality.
// it must be provided with a callback and either a part or whole message.
class FHDeleteThingWarningWidget extends StatelessWidget {
  final ManagementRepositoryClientBloc bloc;
  final DeleteThingFunction deleteSelected;
  final String? thing;
  final String? wholeWarning;
  final bool extraWarning;
  final String? content;
  final bool isResetThing;
  final bool removeOverlay;

  const FHDeleteThingWarningWidget(
      {super.key,
      required this.deleteSelected,
      this.thing,
      this.wholeWarning,
      this.extraWarning = false,
      required this.bloc,
      this.content, this.isResetThing = false,
        this.removeOverlay = true})
      : assert(thing != null || wholeWarning != null);

  @override
  Widget build(BuildContext context) {
    return FHAlertDialog(
      title: Row(
        children: <Widget>[
          _WarningWidget(
            extra: extraWarning,
          ),
          Text(wholeWarning ?? AppLocalizations.of(context)!.deleteConfirmTitle(thing ?? ''),
              style: TextStyle(color: extraWarning ? Theme.of(context).colorScheme.error : null)),
        ],
      ),
      content: Row(
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.all(8.0),
            child: Text(content ?? AppLocalizations.of(context)!.cannotBeUndone),
          ),
        ],
      ),
      actions: <Widget>[
        // usually buttons at the bottom of the dialog
        FHFlatButtonTransparent(
          title: AppLocalizations.of(context)!.cancel,
          keepCase: true,
          onPressed: () {
            bloc.removeOverlay();
          },
        ),
        FHFlatButton(
            title: isResetThing ? AppLocalizations.of(context)!.reset : AppLocalizations.of(context)!.delete,
            onPressed: () async {
              // only this dialog: it may have been closed, and another opened, while it deleted
              if (await deleteSelected() && removeOverlay && context.mounted) {
                bloc.removeOverlay();
              }
            })
      ],
    );
  }
}

class _WarningWidget extends StatelessWidget {
  final bool extra;

  const _WarningWidget({this.extra = false});

  @override
  Widget build(BuildContext context) {
    final size = extra ? 50.0 : 40.0;
    final iconSize = extra ? 48.0 : 36.0;
    return SizedBox(
      width: size,
      height: size,
      child: Icon(
        Icons.warning,
        size: iconSize,
        color: Theme.of(context).colorScheme.error,
      ),
    );
  }
}
