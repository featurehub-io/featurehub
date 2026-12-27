import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/notifications/notification_message.dart';
import 'package:open_admin_app/widgets/notifications/notifications_bloc.dart';
import 'package:rxdart/rxdart.dart';

/// Shows, on a token page, the open notifications about the tokens on it, so whoever is there sees what needs
/// replacing. Shows nothing when there are none, or the server has no notifications.
class NotificationBanner extends StatefulWidget {
  final ManagementRepositoryClientBloc mrClient;

  /// which notifications belong on this page
  final bool Function(mr.Notification) matches;

  /// for tests
  final mr.NotificationServiceApi? api;

  /// the notifications are fetched again each time this emits, such as when the page's tokens change: revoking or
  /// replacing a token resolves its notifications. That includes its first event, which may be from a load after a
  /// change made on the page rather than the page's first. They are also fetched again when one is dismissed.
  final Stream<Object?>? refreshOn;

  const NotificationBanner(
      {super.key,
      required this.mrClient,
      required this.matches,
      this.api,
      this.refreshOn});

  /// a person's own tokens
  static bool ownTokens(mr.Notification n) =>
      n.subjectType == 'PAT' && n.audience == mr.NotificationAudience.PERSON;

  /// one admin service account's tokens
  static bool Function(mr.Notification) serviceAccountTokens(
          String accountId) =>
      (n) => n.subjectType == 'PAT' && n.params['ownerId'] == accountId;

  @override
  State<NotificationBanner> createState() => _NotificationBannerState();
}

class _NotificationBannerState extends State<NotificationBanner> {
  late Future<List<mr.Notification>> found;
  StreamSubscription<Object?>? _refreshes;

  @override
  void initState() {
    super.initState();
    found = _fetch();
    _refreshes = MergeStream<Object?>([
      if (widget.refreshOn != null) widget.refreshOn!,
      NotificationsBloc.dismissed,
    ]).listen((_) {
      if (!mounted) return;
      final fetched = _fetch();
      setState(() {
        found = fetched;
      });
    }, onError: (_) {});
  }

  @override
  void dispose() {
    _refreshes?.cancel();
    super.dispose();
  }

  List<mr.Notification> _lastShown = [];

  Future<List<mr.Notification>> _fetch() =>
      (widget.api ?? mr.NotificationServiceApi(widget.mrClient.apiClient))
          .listNotifications()
          .then((all) => all.where(widget.matches).toList())
          // a failed fetch keeps what was shown: the notifications haven't been resolved because the server didn't answer
          .catchError((_) => _lastShown);

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FutureBuilder<List<mr.Notification>>(
        future: found,
        builder: (context, snapshot) {
          // what was shown stays while it is fetched again, rather than the page jumping
          final shown = snapshot.data ?? _lastShown;
          _lastShown = shown;
          if (shown.isEmpty) return const SizedBox.shrink();
          final colours = Theme.of(context).colorScheme;
          // a warning only when something on it needs attention soon: a month-ahead reminder (INFO) isn't an error
          final warning = shown.any((n) => n.severity != mr.NotificationSeverity.INFO);
          final background = warning ? colours.errorContainer : colours.tertiaryContainer;
          final foreground = warning ? colours.onErrorContainer : colours.onTertiaryContainer;
          return FHTestId('notification-banner',
              child: Container(
                width: double.infinity,
                margin: const EdgeInsets.only(bottom: 16.0),
                padding: const EdgeInsets.all(12.0),
                decoration: BoxDecoration(
                    color: background,
                    borderRadius: FHRadius.small),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    for (final n in shown)
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 2.0),
                        child: Row(children: [
                          Icon(
                              n.severity == mr.NotificationSeverity.INFO
                                  ? Icons.info_outline
                                  : Icons.warning_amber_rounded,
                              color: foreground,
                              size: 18),
                          const SizedBox(width: 8.0),
                          Expanded(
                              child: Text(notificationMessage(l10n, n),
                                  style: TextStyle(
                                      color: foreground))),
                        ]),
                      ),
                  ],
                ),
              ));
        });
  }
}
