import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/copy_to_clipboard_html.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

class AdminAccessKeyDisplayWidget extends StatelessWidget {
  const AdminAccessKeyDisplayWidget(
      {super.key, required this.token, this.expires, this.note});

  final String token;

  /// when the token expires, if it does
  final DateTime? expires;

  /// says that this is the only time it is shown, where that isn't in a window of its own
  final String? note;

  @override
  Widget build(BuildContext context) {
    return Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Padding(
            padding: const EdgeInsets.only(top: 20.0),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Text(AppLocalizations.of(context)!.accessToken,
                    style: Theme.of(context).textTheme.titleSmall),
                Padding(
                  padding: const EdgeInsets.only(top: 8.0, bottom: 8.0),
                  // not FHSelectableText: that would put the token in the accessible name, readable from the page by
                  // any script or extension while the dialog is open. The copy button is the way to get it.
                  child: SelectableText(
                    token,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ),
              ],
            ),
          ),
          FHCopyToClipboardFlatButton(
            text: token,
            caption: ' ${AppLocalizations.of(context)!.copyAccessToken}',
          ),
          if (expires != null)
            FHTestId('access-token-expires',
                child: Padding(
                  padding: const EdgeInsets.only(top: 8.0),
                  child: Text(AppLocalizations.of(context)!.accessTokenExpiresOn(
                      DateFormat.yMMMd().format(expires!.toLocal()))),
                )),
          const SizedBox(height: 8.0),
          Text(
            note ?? AppLocalizations.of(context)!.accessTokenSecurityNote,
            style: Theme.of(context).textTheme.bodySmall,
          ),
        ]);
  }
}
