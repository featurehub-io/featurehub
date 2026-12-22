import 'package:intl/intl.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/generated/l10n/app_localizations.dart';

// as the token tables show dates
final _date = DateFormat('yyyy-MM-dd');

/// The page a notification is about, as a route and its parameters, or null when there is none to show.
class NotificationLink {
  final String route;
  final Map<String, List<String>> params;

  const NotificationLink(this.route, [this.params = const {}]);
}

bool isAdminServiceAccountToken(mr.Notification n) =>
    n.params['ownerType'] == 'SERVICEACCOUNT';

/// The message for a notification, in the reader's language. The server sends only a code and its values.
String notificationMessage(AppLocalizations l10n, mr.Notification n) {
  final name = n.params['tokenName'] ?? '';
  final hint = n.params['tokenHint'] ?? '';
  final owner = n.params['ownerName'] ?? '';
  final expires = n.params['expiresAt'];
  final when = expires == null
      ? ''
      : _date.format(DateTime.parse(expires).toLocal());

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

/// Where to see and replace the token: the person's own token page, or the admin service account's page.
NotificationLink? notificationLink(mr.Notification n) {
  if (n.subjectType != 'PAT') return null;
  if (isAdminServiceAccountToken(n)) {
    final owner = n.params['ownerId'];
    if (owner == null) return null;
    return NotificationLink('/edit-admin-service-account', {
      'id': [owner]
    });
  }
  return const NotificationLink('/access-tokens');
}
