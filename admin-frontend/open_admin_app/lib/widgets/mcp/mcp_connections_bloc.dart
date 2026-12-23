import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// AI assistant (MCP) connections: the signed-in person's own, or, for a superuser, every live one.
class McpConnectionsBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;

  /// every live connection in the organisation, rather than the person's own
  final bool everyone;
  final McpSessionServiceApi _api;
  final _sessions = BehaviorSubject<List<McpSession>>();
  int _loads = 0;

  Stream<List<McpSession>> get sessions => _sessions.stream;

  McpConnectionsBloc(this.mrClient,
      {this.everyone = false, McpSessionServiceApi? api})
      : _api = api ?? McpSessionServiceApi(mrClient.apiClient) {
    load();
  }

  /// where an assistant connects: the address the server gives, or else this server's address with /mcp
  String get mcpAddress {
    final given = mrClient.identityProviders.mcpAddress;
    if (given != null) return given;
    final base = mrClient.apiClient.basePath;
    return '${base.endsWith('/') ? base.substring(0, base.length - 1) : base}/mcp';
  }

  Future<void> load() async {
    // a slower answer to an earlier question must not replace the answer to the latest one
    final load = ++_loads;
    try {
      final found = everyone
          ? await _api.listAllMcpSessions()
          : await _api.listOwnMcpSessions();
      if (load == _loads && !_sessions.isClosed) _sessions.add(found);
    } catch (e, s) {
      if (load == _loads && !_sessions.isClosed) _sessions.addError(e, s);
    }
  }

  Future<void> disconnect(McpSession session) async {
    await _api.revokeMcpSession(session.id);
    await load();
  }

  @override
  void dispose() {
    _sessions.close();
  }
}

/// how far ahead the browser's clock may be of the server's before a connection the server still counts as live is
/// shown as expired
const _clockSkew = Duration(minutes: 2);

/// whether a connection can still be used, allowing for the browser's clock being a little ahead of the server's
bool mcpLive(McpSession session, DateTime now) =>
    session.whenRevoked == null && session.expiresAt.isAfter(now.subtract(_clockSkew));
