import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart' as mr;
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/notifications/notification_message.dart';
import 'package:open_admin_app/widgets/notifications/notifications_bloc.dart';

/// A bell in the app bar with the unread count. Opening it lists the notifications and marks them read.
class NotificationBell extends StatefulWidget {
  final ManagementRepositoryClientBloc mrBloc;

  /// for tests: the bloc to use instead of making one
  final NotificationsBloc? bloc;

  const NotificationBell({super.key, required this.mrBloc, this.bloc});

  @override
  State<NotificationBell> createState() => _NotificationBellState();
}

class _NotificationBellState extends State<NotificationBell> {
  late final NotificationsBloc bloc;
  late final bool ownsBloc;

  @override
  void initState() {
    super.initState();
    ownsBloc = widget.bloc == null;
    bloc = widget.bloc ?? NotificationsBloc(widget.mrBloc);
  }

  @override
  void dispose() {
    if (ownsBloc) bloc.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<int>(
        stream: bloc.unread,
        builder: (context, snapshot) {
          if (!bloc.available) return const SizedBox.shrink();
          final unread = snapshot.data ?? 0;
          return FHTestId('notifications-bell',
              child: IconButton(
                  tooltip: l10n.notificationsTooltip(unread),
                  color: Theme.of(context).colorScheme.primary,
                  icon: Badge(
                      isLabelVisible: unread > 0,
                      label: Text(unread > 99 ? '99+' : '$unread'),
                      child: Icon(unread > 0
                          ? Icons.notifications_active_outlined
                          : Icons.notifications_none)),
                  onPressed: () => showDialog(
                      context: context,
                      builder: (_) => NotificationsDialog(bloc: bloc))));
        });
  }
}

class NotificationsDialog extends StatefulWidget {
  final NotificationsBloc bloc;

  const NotificationsDialog({super.key, required this.bloc});

  @override
  State<NotificationsDialog> createState() => _NotificationsDialogState();
}

class _NotificationsDialogState extends State<NotificationsDialog> {
  /// whether the last dismiss failed: the notification stays in the list
  bool _dismissFailed = false;

  /// why the last View couldn't go anywhere, if it couldn't
  NotificationSwitch? _viewFailed;

  /// the notification whose View is choosing its portfolio: until it has, no View can be pressed again
  String? _opening;

  /// whether this opening's list has loaded: until it has, the list from the last opening (which may have notices
  /// resolved since) isn't shown
  bool _loaded = false;

  Future<void> _dismiss(mr.Notification n) async {
    final dismissed = await widget.bloc.dismiss(n);
    if (mounted) setState(() => _dismissFailed = !dismissed);
  }

  @override
  void initState() {
    super.initState();
    widget.bloc.load().whenComplete(() {
      if (mounted) setState(() => _loaded = true);
    }).then((shown) async {
      // only what the reader has had the list open to see: one closed while it loaded is left unread
      if (mounted) await widget.bloc.markAllRead(shown);
    }).catchError((_) {});
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return AlertDialog(
      title: Text(l10n.notifications),
      content: SizedBox(
        width: 520,
        child: StreamBuilder<List<mr.Notification>>(
            stream: widget.bloc.notifications,
            builder: (context, snapshot) {
              if (_loaded && snapshot.hasError) return Text(l10n.notificationsLoadFailed);
              if (!_loaded || !snapshot.hasData) {
                return const SizedBox(
                    height: 80,
                    child: Center(child: CircularProgressIndicator()));
              }
              final found = snapshot.data!;
              if (found.isEmpty) {
                return FHTestId('notifications-empty',
                    child: Text(l10n.noNotifications));
              }
              return ListView(
                shrinkWrap: true,
                children: [
                  if (_dismissFailed)
                    FHTestId('notifications-dismiss-failed',
                        child: Padding(
                          padding: const EdgeInsets.only(bottom: 8.0),
                          child: Text(l10n.notificationDismissFailed,
                              style: TextStyle(
                                  color: Theme.of(context).colorScheme.error)),
                        )),
                  if (_viewFailed != null)
                    FHTestId('notifications-view-failed',
                        child: Padding(
                          padding: const EdgeInsets.only(bottom: 8.0),
                          child: Text(
                              _viewFailed == NotificationSwitch.gone
                                  ? l10n.notificationViewFailed
                                  : l10n.notificationViewTryAgain,
                              style: TextStyle(
                                  color: Theme.of(context).colorScheme.error)),
                        )),
                  for (final n in found)
                    NotificationTile(
                        notification: n,
                        onDismiss: () => _dismiss(n),
                        opening: _opening == n.id,
                        onView: _opening != null ? null : () async {
                          final link = notificationLink(n);
                          if (link == null) return;
                          final navigator = Navigator.of(context);
                          setState(() {
                            _opening = n.id;
                            _viewFailed = null;
                          });
                          // the page checks permissions against the chosen portfolio, so it waits for the switch
                          final NotificationSwitch switched;
                          try {
                            switched = await widget.bloc.choosePortfolioOf(link, wanted: () => mounted);
                          } catch (e, s) {
                            // every View stays usable: none is left waiting for a switch that failed
                            if (mounted) setState(() => _opening = null);
                            FlutterError.reportError(FlutterErrorDetails(
                                exception: e, stack: s, library: 'notifications'));
                            return;
                          }
                          if (!mounted) return;
                          final chosen = switched == NotificationSwitch.chosen;
                          setState(() {
                            _opening = null;
                            _viewFailed = chosen ? null : switched;
                          });
                          if (!chosen) return;
                          navigator.pop();
                          ManagementRepositoryClientBloc.router
                              .navigateTo(link.route, params: link.params);
                        })
                ],
              );
            }),
      ),
      actions: [
        TextButton(
            onPressed: () => Navigator.of(context).pop(),
            child: Text(l10n.close))
      ],
    );
  }
}

class NotificationTile extends StatelessWidget {
  final mr.Notification notification;
  final VoidCallback onDismiss;

  /// null while another notification's View is opening
  final VoidCallback? onView;

  /// whether this one's View is waiting for its portfolio to be chosen
  final bool opening;

  const NotificationTile(
      {super.key,
      required this.notification,
      required this.onDismiss,
      required this.onView,
      this.opening = false});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final warning = notification.severity == mr.NotificationSeverity.WARNING;
    final colours = Theme.of(context).colorScheme;
    // ids on the message and on each button, not around the whole row: FHTestId merges what it wraps into one node,
    // which would hide View and Dismiss from screen readers
    return ListTile(
      leading: Icon(warning ? Icons.warning_amber_rounded : Icons.info_outline,
          color: warning ? colours.error : colours.primary),
      title: FHTestId('notification-${notification.id}',
          child: Text(notificationMessage(l10n, notification),
              style: TextStyle(
                  fontWeight:
                      notification.read ? FontWeight.normal : FontWeight.bold))),
      trailing: Row(mainAxisSize: MainAxisSize.min, children: [
        if (notificationLink(notification) != null)
          FHTestId('notification-view-${notification.id}',
              child: opening
                  ? const SizedBox(
                      width: 20, height: 20, child: CircularProgressIndicator(strokeWidth: 2))
                  : TextButton(
                      onPressed: onView, child: Text(l10n.notificationView))),
        FHTestId('notification-dismiss-${notification.id}',
            child: IconButton(
                tooltip: l10n.notificationDismiss,
                icon: const Icon(Icons.close),
                onPressed: onDismiss)),
      ]),
    );
  }
}
