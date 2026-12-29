import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/access/access_draft.dart';

const read = RoleType.READ;
const lock = RoleType.LOCK;
const change = RoleType.CHANGE_VALUE;
const extended = RoleType.EXTENDED_DATA;
const setValue = RoleType.SET_VALUE;
const retire = RoleType.RETIRE;

void main() {
  test('a mix of permissions is the level it matches, and custom when it matches none', () {
    expect(AccessLevel.of({}), AccessLevel.none);
    expect(AccessLevel.of({read}), AccessLevel.view);
    expect(AccessLevel.of({change, read}), AccessLevel.change);
    expect(AccessLevel.of({read, lock, RoleType.UNLOCK, change}), AccessLevel.manage);
    expect(AccessLevel.of({read, lock}), AccessLevel.custom);
    expect(AccessLevel.of({read, extended}), AccessLevel.view, reason: 'extended data is on top of any level');
  });

  test('a level keeps extended data as it was, except that no access is none at all', () {
    final draft = AccessDraft({'isaan': [read, extended]});
    draft.setLevel('isaan', AccessLevel.change);
    expect(draft.roles('isaan'), {read, change, extended});
    draft.setLevel('isaan', AccessLevel.none);
    expect(draft.roles('isaan'), isEmpty);
  });

  test('read comes with any other permission, and stays while there is one', () {
    final draft = AccessDraft({'isaan': []});
    draft.toggle('isaan', lock);
    expect(draft.roles('isaan'), {read, lock});
    expect(draft.canToggle('isaan', read), isFalse);
    draft.toggle('isaan', read);
    expect(draft.roles('isaan'), {read, lock});
    draft.toggle('isaan', lock);
    draft.toggle('isaan', read);
    expect(draft.roles('isaan'), isEmpty);
    expect(draft.changes, 0, reason: 'it is as it was');
  });

  test('setting values and retiring are given separately, and together are the one role from before them', () {
    final draft = AccessDraft({'isaan': [read, change], 'kohn kaen': [setValue, retire]});
    expect(draft.level('kohn kaen'), AccessLevel.change);
    expect(draft.roles('kohn kaen'), {read, change});
    expect(AccessDraft.singlePermissions, isNot(contains(change)));

    draft.toggle('isaan', setValue);
    expect(draft.roles('isaan'), {read, retire});
    expect(draft.level('isaan'), AccessLevel.custom);
    expect([draft.allows('isaan', setValue), draft.allows('isaan', retire)], [false, true]);
    expect(draft.allowsMore('isaan'), isFalse, reason: 'it could already retire');

    draft.toggle('isaan', setValue);
    expect(draft.roles('isaan'), {read, change});
    expect(draft.changes, 0, reason: 'it is as it was');
  });

  test('being given the other half is a warning in production', () {
    final draft = AccessDraft({'isaan': [read, retire]})..toggle('isaan', setValue);
    expect(draft.level('isaan'), AccessLevel.change);
    expect(draft.allowsMore('isaan'), isTrue);
  });

  test('only what is different is a change, and discarding puts it back', () {
    final draft = AccessDraft({'isaan': [change], 'kohn kaen': []}, [ApplicationRoleType.FEATURE_CREATE]);
    draft.setLevel('isaan', AccessLevel.change);
    expect(draft.changes, 0, reason: 'the server had already added read');
    draft.setLevel('kohn kaen', AccessLevel.view);
    draft.setApplication(ApplicationThing.strategies, ApplicationAccess.create);
    expect(draft.changes, 2);
    expect(draft.changedEnvironments, {'kohn kaen': {read}});
    draft.discard();
    expect(draft.changes, 0);
    expect(draft.level('kohn kaen'), AccessLevel.none);
    expect(draft.application(ApplicationThing.strategies), ApplicationAccess.none);
  });

  test('only a permission to do more than read is a warning in production', () {
    final draft = AccessDraft({'isaan': [read, change]});
    expect(draft.allowsMore('isaan'), isFalse, reason: 'it could already');
    draft.setLevel('isaan', AccessLevel.manage);
    expect(draft.allowsMore('isaan'), isTrue);
    draft.setLevel('isaan', AccessLevel.view);
    expect(draft.allowsMore('isaan'), isFalse);
  });

  group('across the application', () {
    const old = [ApplicationRoleType.FEATURE_EDIT, ApplicationRoleType.APP_STRATEGY_CREATE];

    test('changing one leaves the other exactly as it was, with roles that are no longer given', () {
      final draft = AccessDraft({}, old);
      expect(draft.application(ApplicationThing.features), ApplicationAccess.all);
      draft.setApplication(ApplicationThing.strategies, ApplicationAccess.all);
      expect(draft.applicationRoles, [
        ApplicationRoleType.FEATURE_EDIT,
        ApplicationRoleType.APP_STRATEGY_CREATE,
        ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE
      ]);
    });

    test('taking it away takes the old role with it', () {
      final draft = AccessDraft({}, old)..setApplication(ApplicationThing.features, ApplicationAccess.none);
      expect(draft.applicationRoles, [ApplicationRoleType.APP_STRATEGY_CREATE]);
    });

    test('picking what it was again is no change', () {
      final draft = AccessDraft({}, old)
        ..setApplication(ApplicationThing.features, ApplicationAccess.none)
        ..setApplication(ApplicationThing.features, ApplicationAccess.all);
      expect(draft.changes, 0);
      expect(draft.applicationRoles, old);
    });
  });

  test('changes are made to what was read since, keeping what someone else changed', () {
    final draft = AccessDraft({'isaan': [], 'kohn kaen': [], 'gone': []})
      ..setLevel('isaan', AccessLevel.view)
      ..setLevel('gone', AccessLevel.view);
    final now = draft.madeTo(AccessDraft({'isaan': [], 'kohn kaen': [change]}));
    expect(now.changedEnvironments, {'isaan': {read}});
    expect(now.environments, {'isaan': {read}, 'kohn kaen': {read, change}});
  });
}
