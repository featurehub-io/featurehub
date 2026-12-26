import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/utils/page_visibility.dart'
    if (dart.library.js_interop) 'package:open_admin_app/utils/page_visibility_web.dart';
import 'package:open_admin_app/widgets/notifications/notification_message.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

/// The signed-in person's notifications: the unread count for the bell, kept fresh by polling, and the list.
class NotificationsBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;
  final mr.NotificationServiceApi _api;

  /// finds which portfolio an application is in, for a link to a page in it
  final Future<String?> Function(String applicationId) _portfolioOfApplication;
  final Duration pollEvery;
  Timer? _timer;
  bool _unavailable = false;

  /// counts the count requests: an answer to one that isn't the latest is dropped, as it may be from before a change
  int _counts = 0;

  /// counts the list requests, as [_counts] does the count's
  int _lists = 0;

  /// whether the browser tab is hidden: no poll is made then, as each one marks the session as seen
  final bool Function() _pageHidden;

  final _unread = BehaviorSubject<int>.seeded(0);
  final _notifications = BehaviorSubject<List<mr.Notification>>();

  /// the chosen portfolio's id as it changes: a switch only shows here once it has taken effect
  final Stream<String?> Function() _portfolioIds;

  /// how long [choosePortfolioOf] waits for a switch before going on regardless
  final Duration portfolioSwitchWait;

  static final _dismissed = StreamController<void>.broadcast();

  /// emits whenever a notification has been dismissed, so whatever else shows notifications (a page's banner) can
  /// fetch them again
  static Stream<void> get dismissed => _dismissed.stream;

  NotificationsBloc(this.mrClient,
      {mr.NotificationServiceApi? api,
      this.pollEvery = const Duration(minutes: 5),
      Stream<String?> Function()? portfolioIds,
      this.portfolioSwitchWait = const Duration(seconds: 5),
      bool Function()? pageHidden,
      Future<String?> Function(String applicationId)? portfolioOfApplication})
      : _api = api ?? mr.NotificationServiceApi(mrClient.apiClient),
        _portfolioOfApplication = portfolioOfApplication ??
            ((id) async => (await mr.ApplicationServiceApi(mrClient.apiClient).getApplication(id)).portfolioId),
        _pageHidden = pageHidden ?? isPageHidden,
        _portfolioIds = portfolioIds ??
            (() => mrClient.streamValley.currentPortfolioIdStream) {
    refreshCount();
    // a hidden tab isn't polled, so leaving one open doesn't keep the person looking active: the next poll once it is
    // shown again brings the count up to date
    _timer = Timer.periodic(pollEvery, (_) {
      if (!_pageHidden()) refreshCount();
    });
  }

  Stream<int> get unread => _unread.stream;

  Stream<List<mr.Notification>> get notifications => _notifications.stream;

  /// false once the server has said it has no notifications (an older server), so the bell hides itself
  bool get available => !_unavailable;

  Future<void> refreshCount() async {
    if (_unavailable) return;
    final asked = ++_counts;
    try {
      final count = await _api.countNotifications();
      // a later count has been asked for since, and its answer is the current one; the bell may also have gone
      if (asked == _counts && !_unread.isClosed) _unread.add(count.unread);
    } on ApiException catch (e) {
      if (e.code == 404) {
        _unavailable = true;
        _timer?.cancel();
        if (!_unread.isClosed) _unread.add(0);
      }
    } catch (_) {
      // a failed poll is tried again at the next one
    }
  }

  /// The list, again. A failure is also put on [notifications], so the list says it couldn't be loaded rather than
  /// waiting for ever, or showing the last list as if it were current.
  ///
  /// Only the latest load's answer is put on [notifications]: an earlier one (from a list opened before) that answers
  /// last could bring back one dismissed since. Each caller still gets its own answer.
  Future<List<mr.Notification>> load() async {
    final asked = ++_lists;
    try {
      final found = await _api.listNotifications();
      if (asked == _lists && !_notifications.isClosed) _notifications.add(found);
      return found;
    } catch (e, s) {
      if (asked == _lists && !_notifications.isClosed) _notifications.addError(e, s);
      rethrow;
    }
  }

  /// Before going to [link]: an admin service account's token is seen from its portfolio, which may not be the one the
  /// reader has chosen, and the page is only shown to an admin of the chosen portfolio. Completes once the switch has
  /// taken effect (it is stored first), as the page checks the reader's permissions against the chosen portfolio.
  /// A link to an application's environment (a scheduled rollout's) switches to the application's portfolio, then
  /// chooses the application and environment, so the page opens on them.
  Future<void> choosePortfolioOf(NotificationLink link) async {
    final aid = link.applicationId;
    // an application that can't be read (gone, or no longer the reader's) leaves the portfolio as it is: the page says so
    var pid = link.portfolioId;
    if (pid == null && aid != null) {
      try {
        pid = await _portfolioOfApplication(aid);
      } catch (_) {}
    }
    if (pid != null && mrClient.currentPid != pid) {
      final switched = Completer<void>();
      final watching = _portfolioIds().listen((p) {
        if (p == pid && !switched.isCompleted) switched.complete();
      }, onError: (_) {});
      mrClient.setCurrentPid(pid);
      mrClient.setCurrentAid(null);
      // a switch that never shows (the portfolio has gone) shouldn't leave the reader waiting: the page then says no.
      // Either way it stops watching for it
      try {
        await switched.future.timeout(portfolioSwitchWait, onTimeout: () {});
      } finally {
        await watching.cancel();
      }
    }
    if (aid != null) {
      // the environment first: the page takes the remembered one once the application's environments arrive
      if (link.environmentId != null) mrClient.setCurrentEnvId(link.environmentId);
      mrClient.setCurrentAid(aid);
    }
  }

  /// marks every unread one in the list as read: opening the list is reading them
  Future<void> markAllRead(List<mr.Notification> shown) async {
    final unread = shown.where((n) => !n.read).toList();
    // all at once, so many unread ones don't keep the badge waiting on one request after another
    await Future.wait(unread.map((n) => _api.markNotificationRead(n.id).catchError((_) {})));
    if (unread.isNotEmpty) await refreshCount();
  }

  /// Dismisses it for the reader. One that is already gone (resolved since the list was loaded, as when its token was
  /// revoked) is dropped as if dismissed. False when it couldn't be dismissed: it stays in the list.
  Future<bool> dismiss(mr.Notification notification) async {
    try {
      await _api.dismissNotification(notification.id);
    } on ApiException catch (e) {
      if (e.code != 404) return false;
    } catch (_) {
      return false;
    }
    _dismissed.add(null);
    // the bell may have gone while it was being dismissed (the person signed out)
    if (_notifications.isClosed) return true;
    final remaining = (_notifications.valueOrNull ?? [])
        .where((n) => n.id != notification.id)
        .toList();
    _notifications.add(remaining);
    await refreshCount();
    return true;
  }

  @override
  void dispose() {
    _timer?.cancel();
    _unread.close();
    _notifications.close();
  }
}
