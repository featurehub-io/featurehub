import 'package:intl/intl.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/generated/l10n/app_localizations.dart';

// as the token tables show dates
final _date = DateFormat('yyyy-MM-dd');

/// The page a notification is about, as a route and its parameters, or null when there is none to show.
class NotificationLink {
  final String route;
  final Map<String, List<String>> params;

  /// the portfolio to choose before going there, when the page is per portfolio
  final String? portfolioId;

  const NotificationLink(this.route, [this.params = const {}, this.portfolioId]);
}

bool isAdminServiceAccountToken(mr.Notification n) =>
    n.params['ownerType'] == 'SERVICEACCOUNT';

/// The message for a notification, in the reader's language. The server sends only a code and its values.
String notificationMessage(AppLocalizations l10n, mr.Notification n) {
  final name = n.params['tokenName'] ?? '';
  final hint = n.params['tokenHint'] ?? '';
  final owner = n.params['ownerName'] ?? '';
  final expires = n.params['expiresAt'];
  // from stored data, so one that can't be read leaves the date out rather than failing the whole list
  final expiry = expires == null ? null : DateTime.tryParse(expires);
  final when = expiry == null ? '' : _date.format(expiry.toLocal());

  switch (n.code) {
    case 'token.expiring':
      return isAdminServiceAccountToken(n)
          ? l10n.notificationServiceAccountTokenExpiring(
              owner, name, hint, when)
          : l10n.notificationTokenExpiring(name, hint, when);
    case 'token.expired':
      return isAdminServiceAccountToken(n)
          ? l10n.notificationServiceAccountTokenExpired(owner, name, hint, when)
          : l10n.notificationTokenExpired(name, hint, when);
    case 'strategy.unsafe-regex-disabled':
      return _strategyDisabled(l10n, n) ?? l10n.notificationUnknown;
    default:
      // a notification from a newer server: say something rather than nothing
      return l10n.notificationUnknown;
  }
}

/// A strategy the upgrade turned off, as a rule in it had a regular expression too slow to check: what it was and where.
/// null for a kind this version doesn't know.
String? _strategyDisabled(AppLocalizations l10n, mr.Notification n) {
  String p(String key) => n.params[key] ?? '';
  final strategy = p('strategyName');
  final attribute = p('attribute');
  final pattern = p('pattern');
  switch (p('kind')) {
    case 'FEATURE_VALUE':
      return l10n.notificationStrategyDisabledFeatureValue(strategy,
          p('featureKey'), p('applicationName'), p('environmentName'), attribute, pattern);
    case 'APPLICATION_STRATEGY':
      return l10n.notificationStrategyDisabledApplication(
          strategy, p('applicationName'), attribute, pattern);
    case 'PORTFOLIO_STRATEGY':
      return l10n.notificationStrategyDisabledPortfolio(
          strategy, p('portfolioName'), attribute, pattern);
    case 'FEATURE_GROUP':
      return l10n.notificationStrategyDisabledFeatureGroup(strategy,
          p('groupName'), p('applicationName'), p('environmentName'), attribute, pattern);
  }
  return null;
}

/// Where to see and replace the token: the person's own token page, or the admin service account's page, where its
/// tokens are (it can have several, so not where the account is reset, which revokes them all), in the portfolio the notification is for (a portfolio admin's), or the one the account is in (a
/// superadmin's notice is for no portfolio, so the server says which the account is in when it is in only one).
NotificationLink? notificationLink(mr.Notification n) {
  if (n.subjectType == 'STRATEGY') return _strategyLink(n);
  if (n.subjectType != 'PAT') return null;
  if (isAdminServiceAccountToken(n)) {
    final account = n.params['ownerId'];
    final portfolio = n.portfolioId ?? n.params['accountPortfolioId'];
    return account == null
        ? NotificationLink('/admin-service-accounts', const {}, portfolio)
        : NotificationLink('/edit-admin-service-account',
            {'id': [account]}, portfolio);
  }
  return const NotificationLink('/access-tokens');
}

/// The page to change a strategy the upgrade turned off: an application or portfolio strategy's own page, or the feature
/// group's. A feature value's strategies are changed where its value is, which has no page of its own to link to.
NotificationLink? _strategyLink(mr.Notification n) {
  final portfolio = n.params['portfolioId'];
  final application = n.params['applicationId'];
  final environment = n.params['environmentId'];
  final id = n.subjectId;
  switch (n.params['kind']) {
    case 'APPLICATION_STRATEGY':
      return application == null
          ? null
          : NotificationLink('/edit-application-strategy', {
              'id': [id],
              'appid': [application]
            }, portfolio);
    case 'PORTFOLIO_STRATEGY':
      return portfolio == null
          ? null
          : NotificationLink('/edit-portfolio-strategy', {
              'id': [id],
              'pid': [portfolio]
            }, portfolio);
    case 'FEATURE_GROUP':
      return application == null || environment == null
          ? null
          : NotificationLink('/edit-feature-group-strategy-values', {
              'appid': [application],
              'envid': [environment],
              'groupid': [id]
            }, portfolio);
  }
  return null;
}
