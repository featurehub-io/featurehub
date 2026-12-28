import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/api/client_api.dart';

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

  /// what else to say, under the rest
  final Widget? warning;
  final bool isResetThing;
  final bool removeOverlay;

  const FHDeleteThingWarningWidget(
      {super.key,
      required this.deleteSelected,
      this.thing,
      this.wholeWarning,
      this.extraWarning = false,
      required this.bloc,
      this.content, this.warning, this.isResetThing = false,
        this.removeOverlay = true})
      : assert(thing != null || wholeWarning != null);

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final scheme = Theme.of(context).colorScheme;
    return FHAlertDialog(
      title: Row(
        spacing: 12.0,
        children: <Widget>[
          Icon(Icons.warning, size: extraWarning ? 48.0 : 28.0, color: scheme.error),
          Expanded(
            child: Text(wholeWarning ?? l10n.deleteConfirmTitle(thing ?? ''),
                style: TextStyle(color: extraWarning ? scheme.error : null)),
          ),
        ],
      ),
      content: SizedBox(
        width: 480,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 12.0,
          children: [
            Text(content ?? l10n.cannotBeUndone),
            ?warning,
          ],
        ),
      ),
      actions: <Widget>[
        // usually buttons at the bottom of the dialog
        FHFlatButtonTransparent(
          title: l10n.cancel,
          keepCase: true,
          onPressed: () {
            bloc.removeOverlay();
          },
        ),
        FilledButton(
            // red is for what takes something away for good
            style: isResetThing
                ? null
                : FilledButton.styleFrom(backgroundColor: scheme.error, foregroundColor: scheme.onError),
            onPressed: () async {
              // only this dialog: it may have been closed, and another opened, while it deleted
              if (await deleteSelected() && removeOverlay && context.mounted) {
                bloc.removeOverlay();
              }
            },
            child: Text(isResetThing ? l10n.reset : l10n.delete))
      ],
    );
  }
}
