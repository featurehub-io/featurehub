import 'package:mrapi/api.dart';

/// every token may read, so this scope can't be left out
const readScope = 'read';

/// everything the person may do, so it covers every other scope
const fullScope = 'full';

/// The common kinds of token, each a choice of scopes. Limited is any other choice: the scopes the person ticked.
/// The one shown as chosen always matches the ticked scopes, so ticking a scope can change it.
enum AccessTokenPreset {
  readOnly({readScope}),
  features({readScope, 'features', 'feature-values'}),
  limited(null),
  full({readScope, fullScope});

  /// the scopes it ticks, or null for Limited, which is whatever was ticked
  final Set<String>? scopes;

  const AccessTokenPreset(this.scopes);
}

/// The scopes chosen for a new token, out of those the server offers.
class AccessTokenScopeSelection {
  /// what the server knows, in the order it offers them
  final List<PersonalAccessTokenScopeInfo> offered;
  final Set<String> _chosen;

  /// the last choice that was Limited, which choosing Limited again brings back
  final Set<String>? _lastLimited;

  AccessTokenScopeSelection(this.offered)
      : _chosen = {readScope},
        _lastLimited = null;

  AccessTokenScopeSelection._(
      this.offered, Set<String> chosen, Set<String>? lastLimited)
      : _chosen = {...chosen, readScope},
        _lastLimited = lastLimited;

  /// this selection with [chosen] ticked, remembered if it is a Limited choice
  AccessTokenScopeSelection _with(Set<String> chosen) {
    final next = AccessTokenScopeSelection._(offered, chosen, _lastLimited);
    return next.preset == AccessTokenPreset.limited
        ? AccessTokenScopeSelection._(offered, next._chosen, next._chosen)
        : next;
  }

  bool _isAllowed(String scope) =>
      offered.any((o) => o.name == scope && o.allowed);

  bool get isFull => _chosen.contains(fullScope);

  /// whether a token with this choice could use [scope], which is ticked for it
  bool covers(String scope) => isFull || _chosen.contains(scope);

  /// whether the person can tick or untick [scope]: not read (always there), not one the organisation doesn't allow,
  /// and not one that full covers anyway
  bool canChange(String scope) =>
      scope != readScope &&
      _isAllowed(scope) &&
      (scope == fullScope || !isFull);

  /// this choice with [scope] ticked or unticked. Unticking full brings back what was ticked before it.
  AccessTokenScopeSelection change(String scope, bool ticked) {
    if (!canChange(scope)) return this;
    return _with(ticked ? {..._chosen, scope} : _chosen.difference({scope}));
  }

  /// the scopes [preset] ticks: its own, or for Limited the last Limited choice
  Set<String>? _scopesOf(AccessTokenPreset preset) =>
      preset.scopes ?? _lastLimited;

  /// whether [preset] can be chosen: the organisation allows its scopes, and for Limited there is a choice of the
  /// person's own to go back to (until then, Limited is chosen by ticking scopes)
  bool canUse(AccessTokenPreset preset) =>
      _scopesOf(preset)?.every(_isAllowed) ?? false;

  /// this selection with [preset]'s scopes ticked. Full is ticked on top of what is there, so unticking it again brings
  /// that back.
  AccessTokenScopeSelection use(AccessTokenPreset preset) {
    if (!canUse(preset)) return this;
    return preset == AccessTokenPreset.full
        ? _with({..._chosen, fullScope})
        : _with(_scopesOf(preset)!);
  }

  /// the preset the ticked scopes match, or Limited for any other choice
  AccessTokenPreset get preset {
    final asked = requested.toSet();
    for (final p in AccessTokenPreset.values) {
      final scopes = p.scopes;
      if (scopes != null &&
          scopes.length == asked.length &&
          scopes.containsAll(asked)) {
        return p;
      }
    }
    return AccessTokenPreset.limited;
  }

  /// what to ask the server for, in the order it offers them. With full, the others add nothing.
  List<String> get requested => offered
      .map((o) => o.name)
      .where((name) => isFull
          ? name == readScope || name == fullScope
          : _chosen.contains(name))
      .toList();
}
