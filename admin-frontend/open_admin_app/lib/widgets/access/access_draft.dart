import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/utils/environment_permissions.dart';

/// The mixes of permissions in an environment that most people want, in the order of how much they allow. [custom] is
/// any other mix.
enum AccessLevel {
  none([]),
  view([RoleType.READ]),
  change([RoleType.READ, RoleType.CHANGE_VALUE]),
  manage([RoleType.READ, RoleType.LOCK, RoleType.UNLOCK, RoleType.CHANGE_VALUE]),
  custom(null);

  final List<RoleType>? roles;

  const AccessLevel(this.roles);

  /// the ones that can be picked
  static const choices = [none, view, change, manage];

  /// Reading extended data is a permission of its own, on top of any level: it doesn't make one custom.
  static AccessLevel of(Set<RoleType> roles) {
    final core = roles.difference({RoleType.EXTENDED_DATA});
    return choices.firstWhereOrNull((l) => const SetEquality<RoleType>().equals(l.roles!.toSet(), core)) ?? custom;
  }
}

/// What a group may do with an application's features, or with its strategies.
enum ApplicationAccess { none, create, all }

/// The two things in an application that [ApplicationAccess] is given for, and the roles that give it.
enum ApplicationThing {
  features(ApplicationRoleType.FEATURE_CREATE, ApplicationRoleType.FEATURE_EDIT_AND_DELETE,
      ApplicationRoleType.FEATURE_EDIT),
  strategies(ApplicationRoleType.APP_STRATEGY_CREATE, ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE,
      ApplicationRoleType.APP_STRATEGY_EDIT);

  final ApplicationRoleType _create;
  final ApplicationRoleType _all;

  /// no longer given, but still held by some groups: it is shown as [ApplicationAccess.all]
  final ApplicationRoleType _old;

  const ApplicationThing(this._create, this._all, this._old);

  ApplicationAccess accessIn(Iterable<ApplicationRoleType> roles) => roles.contains(_all) || roles.contains(_old)
      ? ApplicationAccess.all
      : roles.contains(_create)
          ? ApplicationAccess.create
          : ApplicationAccess.none;

  /// [roles], with those for this replaced by the ones that give [access]
  List<ApplicationRoleType> replacedIn(Iterable<ApplicationRoleType> roles, ApplicationAccess access) => [
        ...roles.where((r) => r != _create && r != _all && r != _old),
        if (access != ApplicationAccess.none) _create,
        if (access == ApplicationAccess.all) _all,
      ];
}

/// A group's or service account's permissions in an application as they were read, and as they are being changed to.
class AccessDraft {
  final Map<String, Set<RoleType>> _was;
  final Map<String, Set<RoleType>> _now;
  final List<ApplicationRoleType> _applicationWas;
  final Map<ApplicationThing, ApplicationAccess> _application = {};

  /// [environments] is what each environment, by its id, was read as having.
  AccessDraft(Map<String, Iterable<RoleType>> environments, [Iterable<ApplicationRoleType> application = const []])
      : _was = environments.map((id, roles) => MapEntry(id, withRead(roles))),
        _now = environments.map((id, roles) => MapEntry(id, withRead(roles))),
        _applicationWas = [...application];

  /// As the server does: any other permission brings Read with it. Setting values and retiring together are always
  /// CHANGE_VALUE alone, so that the same access is never two different mixes.
  static Set<RoleType> withRead(Iterable<RoleType> roles) {
    final all = [...roles];
    if (all.canSetValue && all.canRetire) all.setAllowed(RoleType.CHANGE_VALUE, true);
    return {if (all.isNotEmpty) RoleType.READ, ...all};
  }

  static bool _same(Set<RoleType>? a, Set<RoleType>? b) =>
      const SetEquality<RoleType>().equals(a ?? const {}, b ?? const {});

  Set<RoleType> roles(String environmentId) => _now[environmentId] ?? const {};

  AccessLevel level(String environmentId) => AccessLevel.of(roles(environmentId));

  /// Whether this allows a change that what was read didn't: anything other than reading.
  bool allowsMore(String environmentId) {
    final was = _was[environmentId] ?? const <RoleType>{};
    return singlePermissions.any((role) =>
        role != RoleType.READ &&
        role != RoleType.EXTENDED_DATA &&
        allows(environmentId, role) &&
        !was.allows(role));
  }

  /// What can be given one at a time. CHANGE_VALUE isn't here, as it is setting values and retiring together.
  static final singlePermissions = [...RoleType.values.where((r) => r != RoleType.CHANGE_VALUE)];

  bool allows(String environmentId, RoleType role) => roles(environmentId).allows(role);

  /// Reading extended data stays as it was, unless there is to be no access at all.
  void setLevel(String environmentId, AccessLevel level) {
    final wanted = level.roles!.toSet();
    if (wanted.isNotEmpty && roles(environmentId).contains(RoleType.EXTENDED_DATA)) wanted.add(RoleType.EXTENDED_DATA);
    _now[environmentId] = wanted;
  }

  /// Read can't be taken away while there is another permission, as that brings it.
  bool canToggle(String environmentId, RoleType role) => role != RoleType.READ || roles(environmentId).length <= 1;

  void toggle(String environmentId, RoleType role) {
    if (!canToggle(environmentId, role)) return;
    final now = [...roles(environmentId)]..setAllowed(role, !allows(environmentId, role));
    _now[environmentId] = withRead(now);
  }

  ApplicationAccess application(ApplicationThing thing) => _application[thing] ?? thing.accessIn(_applicationWas);

  void setApplication(ApplicationThing thing, ApplicationAccess access) {
    if (thing.accessIn(_applicationWas) == access) {
      // what was there is kept exactly, including roles that are no longer given
      _application.remove(thing);
    } else {
      _application[thing] = access;
    }
  }

  bool isChanged(String environmentId) => !_same(_was[environmentId], _now[environmentId]);

  bool isApplicationChanged(ApplicationThing thing) => _application.containsKey(thing);

  /// Only the environments that were changed, and what they are to have.
  Map<String, Set<RoleType>> get changedEnvironments =>
      {for (final id in _now.keys.where(isChanged)) id: roles(id)};

  /// Every environment and what it is to have.
  Map<String, Set<RoleType>> get environments => {for (final id in _now.keys) id: roles(id)};

  bool get applicationChanged => _application.isNotEmpty;

  List<ApplicationRoleType> get applicationRoles => _application.entries
      .fold(_applicationWas, (roles, change) => change.key.replacedIn(roles, change.value));

  int get changes => changedEnvironments.length + _application.length;

  void discard() {
    _now
      ..clear()
      ..addAll(_was);
    _application.clear();
  }

  /// These changes, made to what has been read since.
  AccessDraft madeTo(AccessDraft read) {
    changedEnvironments.forEach((id, roles) {
      // an environment that has gone has nothing to change
      if (read._was.containsKey(id)) read._now[id] = roles;
    });
    _application.forEach(read.setApplication);
    return read;
  }
}
