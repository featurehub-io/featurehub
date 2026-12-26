import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';

/// Why an identity provider sign-in failed, as the server sends it in the failure page's `reason` (the server's
/// OAuth2FailureReason). No reason means the person signed in but may not use FeatureHub.
enum Oauth2FailReason {
  notAuthorised(null),
  providerRefused('provider-refused'),
  configuration('configuration'),
  codeRefused('code-refused'),
  unreachable('unreachable'),
  noIdentity('no-identity'),
  expired('expired'),
  notSetUp('not-set-up'),
  error('error');

  const Oauth2FailReason(this.code);

  final String? code;

  static Oauth2FailReason from(String? code) => Oauth2FailReason.values
      .firstWhere((r) => r.code == code, orElse: () => code == null ? notAuthorised : error);

  /// whether signing in again might work, without anyone changing anything
  bool get canRetry =>
      this == providerRefused ||
      this == codeRefused ||
      this == unreachable ||
      this == expired ||
      this == error;
}

class Oauth2FailRoute extends StatelessWidget {
  /// the `reason` the server sent, if any
  final String? reason;

  /// an error code: the identity provider's own (such as `access_denied`), or FeatureHub's for a refused SAML
  /// response (such as `saml-24`)
  final String? detail;

  const Oauth2FailRoute({super.key, this.reason, this.detail});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final failure = Oauth2FailReason.from(reason);
    final (heading, explanation) = _text(l10n, failure);
    // only an error code is shown: anything else in the link didn't come from the provider
    final providerCode = (detail != null && RegExp(r'^[A-Za-z0-9_.\-]{1,64}$').hasMatch(detail!)) ? detail : null;

    return Scaffold(
      body: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 640),
          child: Padding(
            padding: const EdgeInsets.all(24.0),
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              crossAxisAlignment: CrossAxisAlignment.center,
              children: [
                Image.asset('assets/logo/FeatureHub-icon.png',
                    width: 40, height: 40),
                const SizedBox(height: 24.0),
                Text(
                  heading,
                  textAlign: TextAlign.center,
                  style: const TextStyle(
                    fontSize: 30,
                  ),
                ),
                const SizedBox(height: 16.0),
                Text(
                  explanation,
                  textAlign: TextAlign.center,
                ),
                if (providerCode != null) ...[
                  const SizedBox(height: 16.0),
                  SelectableText(
                    l10n.oauth2ProviderErrorCode(providerCode),
                    textAlign: TextAlign.center,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ],
                if (failure.canRetry) ...[
                  const SizedBox(height: 24.0),
                  FilledButton(
                    onPressed: () =>
                        ManagementRepositoryClientBloc.router.navigateTo('/login'),
                    child: Text(l10n.oauth2SignInAgain),
                  ),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }

  static (String, String) _text(AppLocalizations l10n, Oauth2FailReason failure) {
    switch (failure) {
      case Oauth2FailReason.notAuthorised:
        return (l10n.oauth2NotAuthorized, l10n.oauth2ContactAdmin);
      case Oauth2FailReason.providerRefused:
        return (l10n.oauth2ProviderRefusedTitle, l10n.oauth2ProviderRefused);
      case Oauth2FailReason.configuration:
        return (l10n.oauth2ConfigurationTitle, l10n.oauth2Configuration);
      case Oauth2FailReason.codeRefused:
        return (l10n.oauth2CodeRefusedTitle, l10n.oauth2CodeRefused);
      case Oauth2FailReason.unreachable:
        return (l10n.oauth2UnreachableTitle, l10n.oauth2Unreachable);
      case Oauth2FailReason.noIdentity:
        return (l10n.oauth2NoIdentityTitle, l10n.oauth2NoIdentity);
      case Oauth2FailReason.expired:
        return (l10n.oauth2ExpiredTitle, l10n.oauth2Expired);
      case Oauth2FailReason.notSetUp:
        return (l10n.oauth2NotSetUpTitle, l10n.oauth2NotSetUp);
      case Oauth2FailReason.error:
        return (l10n.oauth2ErrorTitle, l10n.oauth2Error);
    }
  }
}
