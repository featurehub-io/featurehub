import 'package:mrapi/api.dart';

/// every token may read, so this scope can't be left out
const readScope = 'read';

/// everything the person may do, so it covers every other scope
const fullScope = 'full';

/// what Limited starts with, of the scopes the organisation allows
const defaultLimitedScopes = {'features', 'feature-values'};

/// The kinds of token: one that can only read, one with the scopes picked for it, or one that can do everything the
/// person can. Each shows only the scopes that mean something for it.
enum AccessTokenScopeMode { readOnly, limited, full }

/// The scopes chosen for a new token, out of those the server offers.
class AccessTokenScopeSelection {
  /// what the server knows, in the order it offers them
  final List<PersonalAccessTokenScopeInfo> offered;
  final AccessTokenScopeMode mode;

  /// the scopes picked for Limited, kept while another mode is shown so coming back to it finds them again
  final Set<String> _limited;

  AccessTokenScopeSelection(this.offered)
      : mode = AccessTokenScopeMode.readOnly,
        _limited = defaultLimitedScopes
            .where((s) => offered.any((o) => o.name == s && o.allowed))
            .toSet();

  AccessTokenScopeSelection._(this.offered, this.mode, this._limited);

  bool _isAllowed(String scope) =>
      offered.any((o) => o.name == scope && o.allowed);

  /// the scopes a person may pick from in Limited: all but read (always there) and full (its own mode)
  static bool _isLimitedScope(String scope) =>
      scope != readScope && scope != fullScope;

  /// the scopes shown for this mode, in the order the server offers them
  List<PersonalAccessTokenScopeInfo> get shown => offered
      .where((o) => switch (mode) {
            AccessTokenScopeMode.readOnly => o.name == readScope,
            AccessTokenScopeMode.limited => o.name != fullScope,
            AccessTokenScopeMode.full => true,
          })
      .toList();

  /// whether a token with this choice could use [scope], which is ticked for it
  bool covers(String scope) =>
      scope == readScope ||
      switch (mode) {
        AccessTokenScopeMode.readOnly => false,
        AccessTokenScopeMode.limited => _limited.contains(scope),
        AccessTokenScopeMode.full => true,
      };

  /// whether the person can tick or untick [scope]: in Limited, its scopes the organisation allows; in Full, only full
  /// (unticking it goes back to Limited)
  bool canChange(String scope) => switch (mode) {
        AccessTokenScopeMode.readOnly => false,
        AccessTokenScopeMode.limited =>
          _isLimitedScope(scope) && _isAllowed(scope),
        AccessTokenScopeMode.full => scope == fullScope,
      };

  /// this choice with [scope] ticked or unticked
  AccessTokenScopeSelection change(String scope, bool ticked) {
    if (!canChange(scope)) return this;
    if (scope == fullScope) {
      return ticked ? this : _withMode(AccessTokenScopeMode.limited);
    }
    return AccessTokenScopeSelection._(offered, mode,
        ticked ? {..._limited, scope} : _limited.difference({scope}));
  }

  /// Read only always can be, Limited needs a scope the organisation allows to pick, and Full needs full allowed
  bool canUse(AccessTokenScopeMode mode) => switch (mode) {
        AccessTokenScopeMode.readOnly => true,
        AccessTokenScopeMode.limited =>
          offered.any((o) => _isLimitedScope(o.name) && o.allowed),
        AccessTokenScopeMode.full => _isAllowed(fullScope),
      };

  AccessTokenScopeSelection use(AccessTokenScopeMode mode) =>
      canUse(mode) ? _withMode(mode) : this;

  AccessTokenScopeSelection _withMode(AccessTokenScopeMode mode) =>
      AccessTokenScopeSelection._(offered, mode, _limited);

  /// what to ask the server for, in the order it offers them
  List<String> get requested => offered
      .map((o) => o.name)
      .where((name) => switch (mode) {
            AccessTokenScopeMode.readOnly => name == readScope,
            AccessTokenScopeMode.limited =>
              name == readScope || _limited.contains(name),
            AccessTokenScopeMode.full =>
              name == readScope || name == fullScope,
          })
      .toList();
}
