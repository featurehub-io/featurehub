/// Counts sign-ins and sign-outs, so work started for one session can tell it has ended.
class BearerSession {
  String? _token;
  int _session = 0;

  int get session => _session;

  /// Called whenever the bearer token is set or cleared. The same token again (as when the page recovers from
  /// maintenance with its stored cookie) is the same session, so work in flight for it still finishes.
  void tokenSet(String? token) {
    if (token == _token) return;
    _token = token;
    _session++;
  }
}
