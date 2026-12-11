import 'package:flutter/semantics.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_web_plugins/flutter_web_plugins.dart';
import 'package:web/web.dart' as web;

const _accessibilityKey = 'fh_accessibility';

SemanticsHandle? _semanticsHandle;

void configureApp() {
  setUrlStrategy(PathUrlStrategy());
  _enableAccessibilityIfAsked();
}

/// Flutter web draws onto a canvas, so screen readers and browser automation (Playwright, AI agents) see nothing
/// until the semantics tree is built: then each control is mirrored as a labelled DOM element, and any
/// `Semantics(identifier:)` becomes a `flt-semantics-identifier` attribute. Opening the app with `?accessibility=on`
/// turns it on for this browser until `?accessibility=off`.
///
/// This runs before the app starts, so it must never throw: a browser that blocks storage throws a SecurityError on
/// any use of localStorage. Then only `?accessibility=on` on this page load turns it on.
void _enableAccessibilityIfAsked() {
  final asked = Uri.base.queryParameters['accessibility'];
  var enabled = asked == 'on';
  try {
    final storage = web.window.localStorage;
    if (asked == 'on') {
      storage.setItem(_accessibilityKey, 'on');
    } else if (asked == 'off') {
      storage.removeItem(_accessibilityKey);
    }
    enabled = storage.getItem(_accessibilityKey) == 'on';
  } catch (_) {
    // storage is unavailable, so nothing is remembered
  }

  if (enabled) {
    WidgetsFlutterBinding.ensureInitialized();
    _semanticsHandle ??= SemanticsBinding.instance.ensureSemantics();
  }
}
