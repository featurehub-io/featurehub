import 'package:mrapi/api.dart';

/// What the roles someone has in an environment allow. CHANGE_VALUE allows both setting values and retiring, so ask
/// this rather than looking for one of them.
extension EnvironmentPermissions on Iterable<RoleType> {
  /// set values and strategies
  bool get canSetValue =>
      contains(RoleType.CHANGE_VALUE) || contains(RoleType.SET_VALUE);

  /// retire a feature's value, and bring it back
  bool get canRetire =>
      contains(RoleType.CHANGE_VALUE) || contains(RoleType.RETIRE);

  /// whether these allow what [role] does
  bool allows(RoleType role) => switch (role) {
        RoleType.CHANGE_VALUE => canSetValue && canRetire,
        RoleType.SET_VALUE => canSetValue,
        RoleType.RETIRE => canRetire,
        _ => contains(role),
      };
}

extension EditingEnvironmentPermissions on List<RoleType> {
  /// Allows what [role] does, or stops allowing it, and leaves the rest as it was. Both setting values and retiring is
  /// always CHANGE_VALUE alone, which servers and scripts from before the other two understand.
  void setAllowed(RoleType role, bool allowed) {
    var set = canSetValue;
    var retire = canRetire;
    switch (role) {
      case RoleType.SET_VALUE:
        set = allowed;
      case RoleType.RETIRE:
        retire = allowed;
      case RoleType.CHANGE_VALUE:
        set = allowed;
        retire = allowed;
      default:
        remove(role);
        if (allowed) add(role);
        return;
    }
    removeWhere((r) =>
        r == RoleType.CHANGE_VALUE ||
        r == RoleType.SET_VALUE ||
        r == RoleType.RETIRE);
    if (set && retire) {
      add(RoleType.CHANGE_VALUE);
    } else if (set) {
      add(RoleType.SET_VALUE);
    } else if (retire) {
      add(RoleType.RETIRE);
    }
  }
}
