import 'package:dio/dio.dart';
import 'package:open_admin_app/utils/browser/browser.dart' as browser;
import 'package:rxdart/rxdart.dart';

/// Raised when a page loaded before an upgrade must not be used after it. See
/// docs/machine-usage/admin-ui-reload.md, and AdminUiLevelFilter on the server.
const adminUiLevel = 1;

enum AdminUiReload {
  /// this page works with the server
  notNeeded,

  /// the server needs a newer page than this one
  needed,

  /// it still does after reloading: the server gave us the same old page again
  didNotHelp
}

/// Compares this page with the oldest Admin UI the server says it works with.
class AdminUiLevelCheck {
  static const minimumHeader = 'x-fh-admin-ui-minimum';
  static const baggageKey = 'x-fh-admin-ui';
  static const _askedKey = 'fh-reload-asked-for-level';

  final int level;
  final String? Function(String key) _read;
  final void Function(String key, String value) _write;
  final void Function() _reload;
  final _source = BehaviorSubject<AdminUiReload>.seeded(AdminUiReload.notNeeded);

  AdminUiLevelCheck(
      {this.level = adminUiLevel,
      String? Function(String key) read = browser.sessionValue,
      void Function(String key, String value) write =
          browser.setSessionValue,
      void Function() reload = browser.reloadPage})
      : _read = read,
        _write = write,
        _reload = reload;

  /// tells the server which level this page is
  String get baggage => '$baggageKey=$level';

  Stream<AdminUiReload> get stream => _source.stream;

  AdminUiReload get current => _source.value;

  /// Called with the headers of every response. Once a reload is needed it stays needed: during a rolling upgrade other
  /// servers, not upgraded yet, still answer.
  void seen(Headers headers) {
    if (current != AdminUiReload.notNeeded) return;

    final minimum = int.tryParse(headers[minimumHeader]?.first ?? '');
    if (minimum == null || minimum <= level) return;

    // kept for this browser tab only, across the reload
    final askedBefore = _read(_askedKey) == '$minimum';
    _write(_askedKey, '$minimum');
    _source.add(
        askedBefore ? AdminUiReload.didNotHelp : AdminUiReload.needed);
  }

  void reload() => _reload();
}
