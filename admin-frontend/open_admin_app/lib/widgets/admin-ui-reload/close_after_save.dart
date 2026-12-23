import 'package:flutter/widgets.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';

/// Runs [save], then closes [route], the panel or dialog being saved from. If the server refused because this page is
/// too old the route is left open, so that what was typed can be seen behind the message asking for a reload.
///
/// After any other failure it is closed before [onError], as error messages are shown on the page underneath it.
Future<void> closeAfterSave(
    {required ModalRoute<dynamic>? route,
    required AdminUiLevelCheck check,
    required Future<void> Function() save,
    required void Function() onSaved,
    required void Function(Object e, StackTrace s) onError}) async {
  void close() {
    // it may have been closed while we were waiting
    if (route == null || !route.isActive) return;
    if (route.isCurrent) {
      route.navigator?.pop();
    } else {
      route.navigator?.removeRoute(route); // something else is open on top
    }
  }

  try {
    await save();
  } catch (e, s) {
    if (check.current != AdminUiReload.notNeeded) return;
    close();
    onError(e, s);
    return;
  }

  close();
  onSaved();
}
