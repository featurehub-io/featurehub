import 'package:open_admin_app/utils/browser/browser.dart' as browser;

import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/web_interface/url_handler.dart';
import 'package:openapi_dart_common/openapi.dart';

class ServerCapabilities {
  List<String> _identityProviders = <String>['local'];
  Map<String, IdentityProviderInfo> identityInfo = {};
  Map<String, String> _capabilities = {};
  bool _capabilitiesLoaded = false;

  set identityProviders(List<String> val) => _identityProviders = val;
  set capabilities(Map<String, String> val) {
    _capabilities = val;
    _capabilitiesLoaded = true;
  }

  /// Whether the server has said what it can do. Until it has, everything it might not support looks unsupported.
  bool get capabilitiesLoaded => _capabilitiesLoaded;

  bool get hasLocal => _identityProviders.contains('local');
  bool get has3rdParty =>
      _identityProviders.where((p) => p != 'local').isNotEmpty;

  // external providers are defined in the FH server properties file, e.g. oauth2.providers=oauth2-google,oauth2-azure,oauth2-github

  List<String> get externalProviders =>
      _identityProviders.where((p) => p != 'local').toList(growable: false);

  bool get hasMultiple3rdPartyProviders => externalProviders.length > 1;

  final ManagementRepositoryClientBloc bloc;
  AuthServiceApi? _authServiceApi;
  final ApiClient apiClient;

  ServerCapabilities(this.bloc, this.apiClient);

  void authenticateViaProvider(String provider) {
    _authServiceApi ??= AuthServiceApi(apiClient);

    _authServiceApi!.getLoginUrlForProvider(provider).then((value) {
      if (AbstractWebInterface.isSafeRedirect(value.redirectUrl,
          fromSecurePage: AbstractWebInterface.pageIsSecure)) {
        browser.navigateTo(value.redirectUrl);
      } else {
        bloc.dialogError(
            Exception(
                'The sign-in address for $provider was refused: ${value.redirectUrl}'),
            null,
            messageTitle: 'Unable to sign in',
            messageBody: AbstractWebInterface.refusedSignInMessage);
      }
      return value.redirectUrl;
    }).catchError((e, s) {
      bloc.dialogError(e, s);
      return '';
    });
  }

  ///the server supports webhooks if it returns this
  bool get capabilityWebhooks => _capabilities['webhook.features'] == 'true';
  bool get capabilityWebhookEncryption =>
      _capabilities['webhook.encryption'] == 'true';
  bool get capabilityWebhookDecryption =>
      _capabilities['webhook.decryption'] == 'true';
  bool get dacha1Enabled => _capabilities['dacha1Enabled'] == 'true';
  bool get integrationsEnabled => true;
  bool get featurePropertyExtendedDataEnabled => true;
  bool get systemConfigEnabled => _capabilities['system.config'] == 'true';

  /// whether the server has personal access tokens. An organisation can still turn them off.
  bool get accessTokensSupported =>
      _capabilities['personal-access-tokens'] == 'true';

  /// whether AI assistants can connect to the server through MCP. An organisation decides who may.
  bool get mcpSupported => _capabilities['mcp'] == 'true';

  /// the address assistants connect to, when the server gives one (for example, where MCP is served at another path
  /// than the API's). Otherwise it is the API's address with /mcp.
  String? get mcpAddress {
    final address = _capabilities['mcp.address'];
    return address == null || address.trim().isEmpty ? null : address.trim();
  }

  /// whether the server keeps notifications (such as tokens about to expire) for the bell in the app bar
  bool get notificationsSupported => _capabilities['notifications'] == 'true';

  /// whether the server can change feature values over time
  bool get scheduledRolloutsSupported =>
      _capabilities['scheduled-rollouts'] == 'true';

  /// whether the server can copy strategies from one environment to others
  bool get copyStrategiesSupported =>
      _capabilities['copy-strategies'] == 'true';

  /// whether the server has SCIM user provisioning, which a superuser sets up in the Admin UI
  bool get scimSupported => _capabilities['scim'] == 'true';
}
