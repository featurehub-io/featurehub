import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/mcp/mcp_connections_bloc.dart';
import 'package:open_admin_app/widgets/mcp/mcp_connections_table.dart';

/// AI assistant (MCP) connections: the signed-in person's own, or every live one for a superuser.
class AiAssistantsRoute extends StatelessWidget {
  const AiAssistantsRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<McpConnectionsBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView(
        bloc.everyone ? 'organization-ai-assistants' : 'ai-assistants');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 8.0),
        FHHeader(
            title: bloc.everyone
                ? l10n.mcpOrganizationConnections
                : l10n.mcpConnections),
        const SizedBox(height: 8.0),
        Text(bloc.everyone
            ? l10n.mcpOrganizationConnectionsDescription
            : l10n.mcpConnectionsDescription),
        if (!bloc.everyone) ...[
          const SizedBox(height: 8.0),
          Row(children: [
            Text(l10n.mcpAddress),
            const SizedBox(width: 8.0),
            FHTestId('mcp-address', child: SelectableText(bloc.mcpAddress)),
          ]),
        ],
        const SizedBox(height: 8.0),
        const FHPageDivider(),
        const SizedBox(height: 16.0),
        StreamBuilder<List<McpSession>>(
            stream: bloc.sessions,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                return FHLoadingError(
                    error: snapshot.error, onRetry: bloc.load);
              }
              if (!snapshot.hasData) return const FHLoadingIndicator();
              final sessions = snapshot.data!;
              if (sessions.isEmpty) return Text(l10n.mcpNoConnections);
              return McpConnectionsTable(
                  sessions: sessions,
                  showPerson: bloc.everyone,
                  onDisconnect: (session) =>
                      confirmDisconnect(bloc.mrClient, bloc, session));
            }),
      ],
    );
  }
}
