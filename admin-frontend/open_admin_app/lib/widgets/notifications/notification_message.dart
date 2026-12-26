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

  /// the application and environment to choose there, when the page shows one environment's: the portfolio is the
  /// application's, looked up before going there when [portfolioId] isn't given
  final String? applicationId;
  final String? environmentId;

  const NotificationLink(this.route,
      [this.params = const {}, this.portfolioId, this.applicationId, this.environmentId]);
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
      return _rolloutMessage(l10n, n) ??
          // a notification from a newer server: say something rather than nothing
          l10n.notificationUnknown;
  }
}

const _rolloutPrefix = 'scheduled-rollout.';

bool _isRollout(mr.Notification n) =>
    n.subjectType == 'SCHEDULED_ROLLOUT' && n.code.startsWith(_rolloutPrefix);

/// A scheduled rollout's notice: it started or completed, its owner lacks a permission it needs, or one of the problems
/// its page shows. Null for a code this version doesn't know.
String? _rolloutMessage(AppLocalizations l10n, mr.Notification n) {
  if (!_isRollout(n)) return null;
  final name = n.params['scheduledRolloutName'] ?? '';
  final environment = n.params['environmentName'] ?? '';
  final feature = n.params['featureKey'] ?? '';
  String problem(String text) => l10n.notificationRolloutProblem(name, environment, text);

  return switch (n.code.substring(_rolloutPrefix.length)) {
    'started' => l10n.notificationRolloutStarted(name, environment),
    'completed' => l10n.notificationRolloutCompleted(name, environment),
    'owner-permissions' => n.params['willPause'] == 'true'
        ? l10n.notificationRolloutOwnerPermissionsPause(name, environment)
        : l10n.notificationRolloutOwnerPermissions(name, environment),
    'target-locked' => problem(l10n.rolloutProblemLocked(feature)),
    'target-orphaned' => problem(l10n.notificationRolloutTargetGone(feature)),
    'feature-archived' => problem(l10n.rolloutProblemFeatureArchived(feature)),
    'no-permission' => problem(l10n.rolloutProblemNoPermission),
    'owner-archived' => problem(l10n.rolloutProblemOwnerArchived),
    'enabler-archived' => problem(l10n.rolloutProblemEnablerArchived),
    'missed-ticks' => problem(l10n.rolloutProblemMissedTicks),
    'ended-while-paused' => problem(l10n.rolloutProblemEndedWhilePaused),
    'step-back-incomplete' => problem(l10n.rolloutProblemStepBackIncomplete),
    'change-failed' => problem(l10n.rolloutProblemChangeFailed(feature)),
    'relock-failed' => problem(l10n.rolloutProblemRelockFailed(feature)),
    _ => null,
  };
}

/// Where to see and replace the token: the person's own token page, or the admin service account's page, where its
/// tokens are (it can have several, so not where the account is reset, which revokes them all), in the portfolio the notification is for (a portfolio admin's), or the one the account is in (a
/// superadmin's notice is for no portfolio, so the server says which the account is in when it is in only one).
NotificationLink? notificationLink(mr.Notification n) {
  if (_isRollout(n)) {
    // the Scheduled Rollouts page, on the rollout's application and environment
    final application = n.params['applicationId'];
    final environment = n.params['environmentId'];
    if (application == null || environment == null) return null;
    return NotificationLink('/scheduled-rollouts', const {}, n.portfolioId, application, environment);
  }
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
