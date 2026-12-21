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
    expect(selection.use(AccessTokenPreset.readOnly).requested, ['read']);
  });

  test('ticking scopes moves to the preset they match, and to limited for any other choice', () {
    var selection = AccessTokenScopeSelection(offered()).change('features', true);
    expect(selection.preset, AccessTokenPreset.limited);
    selection = selection.change('feature-values', true);
    expect(selection.preset, AccessTokenPreset.features);
    selection = selection.change('group-members', true);
    expect(selection.preset, AccessTokenPreset.limited);
    selection = selection.change('full', true);
    expect(selection.preset, AccessTokenPreset.full);
    selection = selection.change('full', false);
    expect(selection.preset, AccessTokenPreset.limited);
    selection = selection
        .change('group-members', false)
        .change('features', false)
        .change('feature-values', false);
    expect(selection.preset, AccessTokenPreset.readOnly);
  });

  test('limited can only be chosen once there is a choice of its own, which it brings back', () {
    final fresh = AccessTokenScopeSelection(offered());
    expect(fresh.canUse(AccessTokenPreset.limited), isFalse);
    expect(fresh.use(AccessTokenPreset.limited).requested, ['read']);

    final own = fresh.change('group-members', true).change('features', true);
    expect(own.preset, AccessTokenPreset.limited);
    final features = own.use(AccessTokenPreset.features);
    expect(features.requested, ['read', 'feature-values', 'features']);
    expect(features.canUse(AccessTokenPreset.limited), isTrue);
    final back = features.use(AccessTokenPreset.limited);
    expect(back.preset, AccessTokenPreset.limited);
    expect(back.requested, ['read', 'features', 'group-members']);
  });

  test('full covers every scope, and unticking it brings back what was chosen before', () {
    final before = AccessTokenScopeSelection(offered()).change('group-members', true);
    final full = before.use(AccessTokenPreset.full);
    expect(full.requested, ['read', 'full']);
    expect(full.preset, AccessTokenPreset.full);
    expect(full.covers('features'), isTrue);
    expect(full.canChange('features'), isFalse);
    expect(full.change('full', false).requested, ['read', 'group-members']);
    expect(full.change('full', false).preset, AccessTokenPreset.limited);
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
