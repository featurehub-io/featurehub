import 'package:open_admin_app/utils/browser/browser.dart' as browser;

typedef RootAttributeWriter = void Function(String name, String? value);

/// Counts the requests the admin app has sent and not yet had an answer to, and shows the count on the page's root
/// element: `data-fh-requests` is the count and `data-fh-busy` is "true" while it is above zero. Browser automation
/// (Playwright, AI agents) waits for `html[data-fh-busy="false"]` to know the app has its data before it looks.
class RequestsInFlight {
  final RootAttributeWriter _write;
  int _count = 0;

  RequestsInFlight({RootAttributeWriter? write})
      : _write = write ?? browser.setRootAttribute {
    _show();
  }

  int get count => _count;

  void started() {
    _count++;
    _show();
  }

  void finished() {
    // never below zero, should a finish ever be reported twice
    if (_count > 0) _count--;
    _show();
  }

  void _show() {
    _write('data-fh-requests', '$_count');
    _write('data-fh-busy', _count > 0 ? 'true' : 'false');
  }
}
