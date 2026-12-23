import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

final _time = DateFormat('yyyy-MM-dd HH:mm');

/// a token that expires sooner than this is pointed out
const expiresSoon = Duration(days: 7);

/// A person's access tokens, with a button to revoke each that still works.
class AccessTokensTable extends StatelessWidget {
  final List<PersonalAccessToken> tokens;
  final void Function(PersonalAccessToken token) onRevoke;

  const AccessTokensTable(
      {super.key, required this.tokens, required this.onRevoke});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      child: SelectionArea(
        child: DataTable(
          columnSpacing: 24.0,
          // as tall as a wrapped name or list of scopes needs
          dataRowMinHeight: kMinInteractiveDimension,
          dataRowMaxHeight: double.infinity,
          columns: [
            for (final title in [
              l10n.tokenNameLabel,
              l10n.tokenScopes,
              l10n.accessToken,
              l10n.tokenCreated,
              l10n.tokenExpires,
              l10n.tokenLastUsed,
              l10n.columnActions,
            ])
              DataColumn(label: Text(title))
          ],
          rows: [for (final token in tokens) _row(context, l10n, token)],
        ),
      ),
    );
  }

  DataRow _row(
      BuildContext context, AppLocalizations l10n, PersonalAccessToken token) {
    final now = DateTime.now();
    final works =
        token.whenRevoked == null && token.whenExpires.isAfter(now);
    return DataRow(key: ValueKey(token.id), cells: [
      DataCell(token.legacy == true
          ? Row(mainAxisSize: MainAxisSize.min, children: [
              _wrapped(token.name, 200),
              const SizedBox(width: 8.0),
              FHTestId('access-token-legacy-${token.name}',
                  child: Tooltip(
                      message: l10n.legacyTokenTooltip,
                      child: Chip(
                          label: Text(l10n.legacyToken),
                          visualDensity: VisualDensity.compact))),
            ])
          : _wrapped(token.name, 200)),
      DataCell(_wrapped(token.scopes.join(', '), 200)),
      DataCell(Text(token.hint)),
      DataCell(Text(_local(token.whenCreated))),
      DataCell(_expiry(context, l10n, token, now)),
      DataCell(_wrapped(
          token.whenLastUsed == null
              ? l10n.tokenNeverUsed
              : [
                  _local(token.whenLastUsed!),
                  if (token.lastUsedIp != null) token.lastUsedIp!
                ].join('\n'),
          130)),
      DataCell(works
          ? FHTestId('access-token-revoke-${token.name}',
              child: FHIconButton(
                  icon: const Icon(Icons.block),
                  tooltip: l10n.revokeNamed(token.name),
                  onPressed: () => onRevoke(token)))
          : const SizedBox.shrink()),
    ]);
  }

  /// text that goes onto more lines rather than pushing the revoke button out of the window
  Widget _wrapped(String text, double width) => Container(
      constraints: BoxConstraints(maxWidth: width),
      padding: const EdgeInsets.symmetric(vertical: 8.0),
      child: Text(text));

  Widget _expiry(BuildContext context, AppLocalizations l10n,
      PersonalAccessToken token, DateTime now) {
    if (token.whenRevoked != null) {
      return Text(l10n.tokenRevokedOn(_local(token.whenRevoked!)));
    }
    if (!token.whenExpires.isAfter(now)) {
      return Text(l10n.tokenExpiredOn(_local(token.whenExpires)));
    }
    if (token.whenExpires.isAfter(now.add(expiresSoon))) {
      return Text(_local(token.whenExpires));
    }
    return Row(mainAxisSize: MainAxisSize.min, children: [
      Text(_local(token.whenExpires)),
      const SizedBox(width: 4.0),
      Tooltip(
          message: l10n.tokenExpiresSoon,
          child: Icon(Icons.warning_amber_outlined,
              size: 18.0, color: Theme.of(context).colorScheme.error)),
    ]);
  }

  static String _local(DateTime time) => _time.format(time.toLocal());
}

/// Asks before revoking, as it can't be taken back, then does it with [revoke].
void confirmRevoke(ManagementRepositoryClientBloc client,
    {required String Function(AppLocalizations l10n) title,
    required Future<void> Function() revoke}) {
  client.addOverlay((context) {
    final l10n = AppLocalizations.of(context)!;
    return FHAlertDialog(
      title: Text(title(l10n)),
      content: Text(l10n.revokeTokenWarning),
      actions: [
        FHFlatButtonTransparent(
            title: l10n.cancel,
            keepCase: true,
            onPressed: client.removeOverlay),
        FHTestId('access-token-revoke-confirm',
            child: FHFlatButton(
                title: l10n.revoke,
                onPressed: () async {
                  client.removeOverlay();
                  try {
                    await revoke();
                    client.addSnackbar(Text(l10n.tokenRevoked));
                  } catch (e, s) {
                    client.dialogError(e, s);
                  }
                })),
      ],
    );
  });
}
