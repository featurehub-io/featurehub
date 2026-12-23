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
    default:
      // a notification from a newer server: say something rather than nothing
      return l10n.notificationUnknown;
  }
}

/// Where to see and replace the token: the person's own token page, or the admin service account's page, where its
/// tokens are (it can have several, so not where the account is reset, which revokes them all), in the portfolio the notification is for (a portfolio admin's), or the one the account is in (a
/// superadmin's notice is for no portfolio, so the server says which the account is in when it is in only one).
NotificationLink? notificationLink(mr.Notification n) {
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
