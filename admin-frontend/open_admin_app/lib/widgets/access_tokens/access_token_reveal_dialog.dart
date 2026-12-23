import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/admin_sdk_service_account/admin_sa_access_key_display_widget.dart';
import 'package:open_admin_app/widgets/common/copy_to_clipboard_html.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// Shows a new token's value, the only time it can be seen, with the address a tool has to use it with. Nothing else
/// keeps the value, so closing this forgets it.
class AccessTokenRevealDialog extends StatelessWidget {
  final ManagementRepositoryClientBloc client;
  final CreatedPersonalAccessToken token;

  const AccessTokenRevealDialog(
      {super.key, required this.client, required this.token});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final baseUrl = widgetCreator.accessTokenBaseUrl(client);
    return FHAlertDialog(
      title: Text(l10n.accessTokenCreated(token.name)),
      // the value can't be shown again, so a stray Escape doesn't throw it away
      escKey: () {},
      content: SizedBox(
        width: 560,
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisSize: MainAxisSize.min,
          children: [
            AdminAccessKeyDisplayWidget(
                token: token.token, expires: token.whenExpires),
            const SizedBox(height: 16.0),
            Text(l10n.accessTokenBaseUrl,
                style: Theme.of(context).textTheme.titleSmall),
            Row(children: [
              Flexible(child: SelectableText(baseUrl)),
              FHCopyToClipboard(
                  tooltipMessage: l10n.copyUrlToClipboard, copyString: baseUrl),
            ]),
          ],
        ),
      ),
      actions: [
        FHTestId('access-token-reveal-close',
            child: FHFlatButton(
                title: l10n.close, onPressed: client.removeOverlay)),
      ],
    );
  }
}
