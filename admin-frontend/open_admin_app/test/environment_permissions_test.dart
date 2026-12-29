import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/utils/environment_permissions.dart';

const _split = [RoleType.CHANGE_VALUE, RoleType.SET_VALUE, RoleType.RETIRE];

void main() {
  // every combination of the three, whatever a script saved
  for (var bits = 0; bits < 8; bits++) {
    final held = [
      for (var i = 0; i < 3; i++)
        if (bits & (1 << i) != 0) _split[i]
    ];
    final set = held.contains(RoleType.CHANGE_VALUE) || held.contains(RoleType.SET_VALUE);
    final retire = held.contains(RoleType.CHANGE_VALUE) || held.contains(RoleType.RETIRE);

    test('$held allows setting values: $set, and retiring: $retire', () {
      expect(held.canSetValue, set);
      expect(held.canRetire, retire);
      expect(held.allows(RoleType.SET_VALUE), set);
      expect(held.allows(RoleType.RETIRE), retire);
      expect(held.allows(RoleType.CHANGE_VALUE), set && retire);
      expect(held.allows(RoleType.READ), isFalse);
    });

    for (final (role, allowed) in [
      (RoleType.SET_VALUE, true),
      (RoleType.SET_VALUE, false),
      (RoleType.RETIRE, true),
      (RoleType.RETIRE, false),
    ]) {
      test('$held with $role made $allowed is one role at most, and leaves the others', () {
        final roles = [RoleType.READ, ...held, RoleType.LOCK]..setAllowed(role, allowed);
        final nowSet = role == RoleType.SET_VALUE ? allowed : set;
        final nowRetire = role == RoleType.RETIRE ? allowed : retire;
        expect(roles, [
          RoleType.READ,
          RoleType.LOCK,
          if (nowSet && nowRetire)
            RoleType.CHANGE_VALUE
          else if (nowSet)
            RoleType.SET_VALUE
          else if (nowRetire)
            RoleType.RETIRE,
        ]);
      });
    }
  }

  test('any other role is only added or taken away, once', () {
    final roles = [RoleType.CHANGE_VALUE];
    roles.setAllowed(RoleType.UNLOCK, true);
    roles.setAllowed(RoleType.UNLOCK, true);
    expect(roles, [RoleType.CHANGE_VALUE, RoleType.UNLOCK]);
    roles.setAllowed(RoleType.UNLOCK, false);
    expect(roles, [RoleType.CHANGE_VALUE]);
  });

  test('a role this page does not know is left out, not a failure', () {
    expect(RoleTypeExtension.listFromJson(['READ', 'EAT_KWONG_PASTRY', 'RETIRE']),
        [RoleType.READ, RoleType.RETIRE]);
  });
}
