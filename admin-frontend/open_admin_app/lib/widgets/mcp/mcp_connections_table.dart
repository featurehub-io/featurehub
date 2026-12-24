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
import 'package:open_admin_app/widgets/mcp/mcp_connections_bloc.dart';

final _time = DateFormat('yyyy-MM-dd HH:mm');

/// AI assistant connections, with a button to disconnect each live one.
class McpConnectionsTable extends StatelessWidget {
  final List<McpSession> sessions;
  final bool showPerson;
  final void Function(McpSession session) onDisconnect;

  const McpConnectionsTable(
      {super.key,
      required this.sessions,
      required this.onDisconnect,
      this.showPerson = false});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final now = DateTime.now();
    return SingleChildScrollView(
      scrollDirection: Axis.horizontal,
      child: SelectionArea(
        child: DataTable(
          columnSpacing: 24.0,
          dataRowMinHeight: kMinInteractiveDimension,
          dataRowMaxHeight: double.infinity,
          columns: [
            for (final title in [
              l10n.mcpAssistant,
              if (showPerson) l10n.mcpPerson,
              l10n.mcpAccess,
              l10n.mcpConnected,
              l10n.mcpEnds,
              l10n.tokenLastUsed,
              l10n.columnActions,
            ])
              DataColumn(label: Text(title))
          ],
          rows: [
            for (final session in sessions) _row(context, l10n, session, now)
          ],
        ),
      ),
    );
  }

  DataRow _row(BuildContext context, AppLocalizations l10n, McpSession session,
      DateTime now) {
    final live = mcpLive(session, now);
    return DataRow(key: ValueKey(session.id), cells: [
      DataCell(_wrapped(
          // the name is what the assistant calls itself: only verified when the server says what it was verified as
          '${session.clientVerified == null ? l10n.mcpNameUnverified(session.clientName) : session.clientName}'
          '\n${session.redirectVerified ? session.redirectHost : l10n.mcpUnverified}',
          220)),
      if (showPerson)
        DataCell(_wrapped(
            [session.personName, session.personEmail]
                .whereType<String>()
                .join('\n'),
            200)),
      DataCell(Text(session.scope == McpScope.full
          ? l10n.mcpReadAndChange
          : l10n.mcpReadOnly)),
      DataCell(Text(_local(session.whenCreated))),
      DataCell(Text(session.whenRevoked != null
          ? l10n.mcpEndedOn(_local(session.whenRevoked!),
              _reason(l10n, session.revokeReason))
          : live
              ? _local(session.expiresAt)
              : l10n.tokenExpiredOn(_local(session.expiresAt)))),
      DataCell(Text(session.whenLastUsed == null
          ? l10n.tokenNeverUsed
          : _local(session.whenLastUsed!))),
      DataCell(live
          ? FHTestId('mcp-disconnect-${session.id}',
              child: FHIconButton(
                  icon: const Icon(Icons.link_off),
                  tooltip: l10n.mcpDisconnectNamed(session.clientName),
                  onPressed: () => onDisconnect(session)))
          : const SizedBox.shrink()),
    ]);
  }

  static String _reason(AppLocalizations l10n, McpEndReason? reason) {
    switch (reason) {
      case McpEndReason.EXPIRED:
        return l10n.mcpEndExpired;
      case McpEndReason.POLICY_DENIED:
        return l10n.mcpEndPolicy;
      case McpEndReason.USER_DISABLED:
        return l10n.mcpEndUserDisabled;
      case McpEndReason.REFRESH_REUSED:
        return l10n.mcpEndRefreshReused;
      default:
        return l10n.mcpEndDisconnected;
    }
  }

  Widget _wrapped(String text, double width) => Container(
      constraints: BoxConstraints(maxWidth: width),
      padding: const EdgeInsets.symmetric(vertical: 8.0),
      child: Text(text));

  static String _local(DateTime time) => _time.format(time.toLocal());
}

/// Asks before disconnecting, as it can't be taken back, then does it.
void confirmDisconnect(
    ManagementRepositoryClientBloc client, McpConnectionsBloc bloc, McpSession session) {
  client.addOverlay((context) {
    final l10n = AppLocalizations.of(context)!;
    return FHAlertDialog(
      title: Text(l10n.mcpDisconnectNamed(session.clientName)),
      content: Text(l10n.mcpDisconnectWarning),
      actions: [
        FHFlatButtonTransparent(
            title: l10n.cancel, keepCase: true, onPressed: client.removeOverlay),
        FHTestId('mcp-disconnect-confirm',
            child: FHFlatButton(
                title: l10n.mcpDisconnect,
                onPressed: () async {
                  client.removeOverlay();
                  try {
                    await bloc.disconnect(session);
                    client.addSnackbar(Text(l10n.mcpDisconnected));
                  } catch (e, s) {
                    client.dialogError(e, s);
                  }
                })),
      ],
    );
  });
}
