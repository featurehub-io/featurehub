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

void main() {
  test('a new token starts read only, and read can not be unticked', () {
    final selection = AccessTokenScopeSelection(offered());
    expect(selection.preset, AccessTokenPreset.readOnly);
    expect(selection.canChange('read'), isFalse);
    expect(selection.change('read', false).requested, ['read']);
  });

  test('a preset ticks its scopes, asked for in the order the server offers', () {
    final selection =
        AccessTokenScopeSelection(offered()).use(AccessTokenPreset.features);
    expect(selection.requested, ['read', 'feature-values', 'features']);
    expect(selection.preset, AccessTokenPreset.features);
  });

  test('ticking scopes one by one is a combination of its own until it matches a preset', () {
    var selection = AccessTokenScopeSelection(offered()).change('features', true);
    expect(selection.preset, isNull);
    selection = selection.change('feature-values', true);
    expect(selection.preset, AccessTokenPreset.features);
    selection = selection.change('features', false);
    expect(selection.requested, ['read', 'feature-values']);
  });

  test('full covers every scope, and unticking it brings back what was chosen before', () {
    final before = AccessTokenScopeSelection(offered()).change('group-members', true);
    final full = before.change('full', true);
    expect(full.requested, ['read', 'full']);
    expect(full.preset, AccessTokenPreset.full);
    expect(full.covers('features'), isTrue);
    expect(full.canChange('features'), isFalse);
    expect(full.change('full', false).requested, ['read', 'group-members']);
  });

  test('a scope the organisation does not allow can not be ticked, nor a preset that needs it', () {
    final selection =
        AccessTokenScopeSelection(offered(refused: {'full', 'feature-values'}));
    expect(selection.canChange('full'), isFalse);
    expect(selection.change('full', true).requested, ['read']);
    expect(selection.canUse(AccessTokenPreset.full), isFalse);
    expect(selection.canUse(AccessTokenPreset.features), isFalse);
    expect(selection.use(AccessTokenPreset.features).requested, ['read']);
    expect(selection.canUse(AccessTokenPreset.readOnly), isTrue);
  });
}
