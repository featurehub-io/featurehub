import 'package:flutter/semantics.dart';
import 'package:flutter/widgets.dart';

/// Whether the Admin UI is described to screen readers. Flutter web draws onto a canvas, so screen readers and browser
/// automation (Playwright, AI agents) see nothing until the semantics tree is built: then each control is mirrored as a
/// labelled DOM element, and any `Semantics(identifier:)` becomes a `flt-semantics-identifier` attribute. It isn't
/// always on, because keeping that up to date makes large pages slower.
///
/// Its value is what was chosen in this browser. configure_web.dart reads it when the app starts, and gives it [store]
/// to remember a new choice with.
class ScreenReaderSupport extends ValueNotifier<bool> {
  ScreenReaderSupport() : super(false);

  void Function(bool on)? store;
  SemanticsHandle? _handle;

  /// Turns it [on] or off from now, and remembers it for this browser.
  void choose(bool on) {
    apply(on);
    store?.call(on);
  }

  /// Turns it [on] or off without remembering it.
  void apply(bool on) {
    if (on) {
      WidgetsFlutterBinding.ensureInitialized();
      _handle ??= SemanticsBinding.instance.ensureSemantics();
    } else {
      _handle?.dispose();
      _handle = null;
    }
    value = on;
  }
}

final screenReaderSupport = ScreenReaderSupport();
