import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/access_tokens/access_token_scopes.dart';

List<PersonalAccessTokenScopeInfo> offered({Set<String> refused = const {}}) => [
      for (final name in [
        'read',
        'feature-values',
        'features',
        'group-members',
        'full'
      ])
        PersonalAccessTokenScopeInfo(
            name: name,
            description: 'lets chago $name',
            allowed: !refused.contains(name))
    ];

List<String> shown(AccessTokenScopeSelection selection) =>
    selection.shown.map((s) => s.name).toList();

void main() {
  test('a new token starts read only, showing only read, which can not be unticked', () {
    final selection = AccessTokenScopeSelection(offered());
    expect(selection.mode, AccessTokenScopeMode.readOnly);
    expect(shown(selection), ['read']);
    expect(selection.covers('read'), isTrue);
    expect(selection.canChange('read'), isFalse);
    expect(selection.change('read', false).requested, ['read']);
    expect(selection.change('features', true).requested, ['read'],
        reason: 'nothing else can be picked in read only');
  });

  test('limited shows every scope but full, starting with features and their values', () {
    final selection =
        AccessTokenScopeSelection(offered()).use(AccessTokenScopeMode.limited);
    expect(shown(selection), ['read', 'feature-values', 'features', 'group-members']);
    expect(selection.requested, ['read', 'feature-values', 'features']);
    expect(selection.canChange('read'), isFalse);
    expect(selection.canChange('full'), isFalse);
    expect(selection.change('full', true).requested,
        ['read', 'feature-values', 'features']);
  });

  test('in limited each scope is ticked on its own, asked for in the order the server offers', () {
    var selection = AccessTokenScopeSelection(offered())
        .use(AccessTokenScopeMode.limited)
        .change('group-members', true)
        .change('feature-values', false);
    expect(selection.requested, ['read', 'features', 'group-members']);
    selection = selection.change('features', false);
    expect(selection.requested, ['read', 'group-members']);
  });

  test('what was picked in limited comes back after another mode', () {
    final limited = AccessTokenScopeSelection(offered())
        .use(AccessTokenScopeMode.limited)
        .change('group-members', true);
    final readOnly = limited.use(AccessTokenScopeMode.readOnly);
    expect(readOnly.requested, ['read']);
    expect(readOnly.use(AccessTokenScopeMode.limited).requested,
        ['read', 'feature-values', 'features', 'group-members']);
  });

  test('full shows and covers every scope, and unticking full goes back to limited', () {
    final full = AccessTokenScopeSelection(offered())
        .use(AccessTokenScopeMode.limited)
        .change('group-members', true)
        .use(AccessTokenScopeMode.full);
    expect(shown(full), ['read', 'feature-values', 'features', 'group-members', 'full']);
    expect(full.requested, ['read', 'full']);
    expect(full.covers('features'), isTrue);
    expect(full.canChange('features'), isFalse);
    expect(full.canChange('full'), isTrue);
    final back = full.change('full', false);
    expect(back.mode, AccessTokenScopeMode.limited);
    expect(back.requested,
        ['read', 'feature-values', 'features', 'group-members']);
  });

  test('a scope the organisation does not allow can not be ticked, nor full used without it', () {
    final selection =
        AccessTokenScopeSelection(offered(refused: {'full', 'feature-values'}));
    expect(selection.canUse(AccessTokenScopeMode.full), isFalse);
    expect(selection.use(AccessTokenScopeMode.full).requested, ['read']);
    expect(selection.canUse(AccessTokenScopeMode.readOnly), isTrue);
    final limited = selection.use(AccessTokenScopeMode.limited);
    expect(limited.requested, ['read', 'features'],
        reason: 'limited starts with only what is allowed');
    expect(limited.canChange('feature-values'), isFalse);
    expect(limited.change('feature-values', true).requested, ['read', 'features']);
  });

  test('limited can not be used when the organisation allows none of its scopes', () {
    final selection = AccessTokenScopeSelection(
        offered(refused: {'feature-values', 'features', 'group-members'}));
    expect(selection.canUse(AccessTokenScopeMode.limited), isFalse);
    expect(selection.canUse(AccessTokenScopeMode.full), isTrue);
  });
}
