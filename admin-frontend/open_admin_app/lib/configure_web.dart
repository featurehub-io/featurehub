import 'package:flutter_web_plugins/flutter_web_plugins.dart';
import 'package:open_admin_app/widgets/accessibility/screen_reader_support.dart';
import 'package:web/web.dart' as web;

const _accessibilityKey = 'fh_accessibility';

void configureApp() {
  setUrlStrategy(PathUrlStrategy());
  _configureScreenReaderSupport();
}

/// Turns on [screenReaderSupport] if it was chosen in this browser: on the sign-in page, in the profile menu, or by
/// opening the app with `?accessibility=on` (`?accessibility=off` turns it off again).
///
/// This runs before the app starts, so it must never throw: a browser that blocks storage throws a SecurityError on
/// any use of localStorage. Then nothing is remembered, and it lasts until the page is loaded again.
void _configureScreenReaderSupport() {
  screenReaderSupport.store = _store;
  final asked = Uri.base.queryParameters['accessibility'];
  if (asked == 'on' || asked == 'off') {
    screenReaderSupport.choose(asked == 'on');
  } else if (_stored()) {
    screenReaderSupport.apply(true);
  }
}

bool _stored() {
  try {
    return web.window.localStorage.getItem(_accessibilityKey) == 'on';
  } catch (_) {
    return false;
  }
}

void _store(bool on) {
  try {
    final storage = web.window.localStorage;
    on ? storage.setItem(_accessibilityKey, 'on') : storage.removeItem(_accessibilityKey);
  } catch (_) {
    // storage is unavailable, so nothing is remembered
  }
}
