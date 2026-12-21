import 'package:mrapi/api.dart';

/// every token may read, so this scope can't be left out
const readScope = 'read';

/// everything the person may do, so it covers every other scope
const fullScope = 'full';

/// Ready-made choices of scopes. Any other choice is made scope by scope.
enum AccessTokenPreset {
  readOnly({readScope}),
  features({readScope, 'features', 'feature-values'}),
  full({readScope, fullScope});

  final Set<String> scopes;

  const AccessTokenPreset(this.scopes);
}

/// The scopes chosen for a new token, out of those the server offers.
class AccessTokenScopeSelection {
  /// what the server knows, in the order it offers them
  final List<PersonalAccessTokenScopeInfo> offered;
  final Set<String> _chosen;

  AccessTokenScopeSelection(this.offered, [Set<String> chosen = const {}])
      : _chosen = {...chosen, readScope};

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

  /// this choice with [scope] ticked or unticked
  AccessTokenScopeSelection change(String scope, bool ticked) {
    if (!canChange(scope)) return this;
    return AccessTokenScopeSelection(
        offered, ticked ? {..._chosen, scope} : _chosen.difference({scope}));
  }

  bool canUse(AccessTokenPreset preset) => preset.scopes.every(_isAllowed);

  AccessTokenScopeSelection use(AccessTokenPreset preset) =>
      canUse(preset) ? AccessTokenScopeSelection(offered, preset.scopes) : this;

  /// the ready-made choice this is, or null for the person's own combination
  AccessTokenPreset? get preset {
    final asked = requested.toSet();
    for (final p in AccessTokenPreset.values) {
      if (p.scopes.length == asked.length && p.scopes.containsAll(asked)) {
        return p;
      }
    }
    return null;
  }

  /// what to ask the server for, in the order it offers them. With full, the others add nothing.
  List<String> get requested => offered
      .map((o) => o.name)
      .where((name) => isFull
          ? name == readScope || name == fullScope
          : _chosen.contains(name))
      .toList();
}
