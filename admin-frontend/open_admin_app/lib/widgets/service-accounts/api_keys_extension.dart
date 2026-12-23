import 'package:flutter/widgets.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/service-accounts/service_accounts_env_bloc.dart';

/// Lets a host app add content to the API Keys screen, through [WidgetCreator.apiKeysExtension]. Open-source FeatureHub
/// has none, and the screen is then exactly as it would be without this.
///
/// The screen gets one for as long as it is shown, and disposes of it when it goes, so an extension can load what it
/// needs once for the application rather than once for each row.
abstract class ApiKeysExtension {
  /// Whether it applies, given the settings the server sent with the service accounts ([ApiKeysResponse.config]).
  /// When it doesn't, the screen behaves as if there were no extension.
  bool isEnabled(Map<String, dynamic> config);

  /// Shown above the list of service accounts.
  Widget header(
    BuildContext context,
    Application application,
    ServiceAccountEnvironments data,
  );

  /// The heading of an extra column, or null for none. [rowCell] is only asked for when there is one.
  Widget? columnHeader(BuildContext context);

  /// The extra column's cell for a service account's environment.
  Widget rowCell(
    BuildContext context,
    ServiceAccount serviceAccount,
    Environment environment,
  );

  /// Whether a service account's environment can be expanded to show [rowDetail]. Asked for every row each time the
  /// screen is built, so it should be quick.
  bool hasRowDetail(ServiceAccount serviceAccount, Environment environment);

  /// Shown under a service account's environment when it is expanded. Only asked for while it is.
  Widget rowDetail(
    BuildContext context,
    ServiceAccount serviceAccount,
    Environment environment,
  );

  /// Shown in the tooltip of the button that copies the client-evaluated ([clientEval]) or server-evaluated API key,
  /// under the key itself, or null to show only the key.
  Widget? keyTooltip(
    BuildContext context,
    ServiceAccount serviceAccount,
    Environment environment,
    bool clientEval,
  );

  void dispose();
}

/// [extension] if it applies to the screen with these settings, otherwise null
ApiKeysExtension? enabledApiKeysExtension(
  ApiKeysExtension? extension,
  Map<String, dynamic> config,
) => extension != null && extension.isEnabled(config) ? extension : null;
