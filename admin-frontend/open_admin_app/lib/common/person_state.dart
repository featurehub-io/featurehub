import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:rxdart/rxdart.dart';

typedef SetPersonHook = void Function(PersonState personState, Person person);

List<SetPersonHook> setPersonHooks = <SetPersonHook>[];

// avoids a null person, this is a person with no permission to anything
Person _unauthenticatedPerson =
    Person(id: PersonId(id: ''), name: '', email: '');

class PersonState {
  final BehaviorSubject<Person> _personSource =
      BehaviorSubject.seeded(_unauthenticatedPerson);

  Stream<Person> get personStream => _personSource.stream;

  String? lastOrgId;
  Person get person => _personSource.value;
  bool get isLoggedIn => _personSource.value != _unauthenticatedPerson;

  bool _isUserIsSuperAdmin = false;

  bool get userIsSuperAdmin => _isUserIsSuperAdmin;
  List<Group> get groupList => _personSource.value.groups;

  bool _userIsAnyPortfolioOrSuperAdmin = false;
  bool get userIsAnyPortfolioOrSuperAdmin => _userIsAnyPortfolioOrSuperAdmin;

  void logout() {
    _personSource.add(_unauthenticatedPerson);
  }

  void updatePerson(Person p, String? orgId) {
    // we want to determine these _before_ we trigger the source update
    _isUserIsSuperAdmin = _isSuperAdminGroupFound(p);
    _userIsAnyPortfolioOrSuperAdmin = _isAnyPortfolioOrSuperAdmin(p);
    // print("person updated to superadmin: ${_isUserIsSuperAdmin} ${_userIsAnyPortfolioOrSuperAdmin} ${p}");
    _personSource.add(p);
  }

  final _featureCreateRoles = [
    ApplicationRoleType.FEATURE_EDIT,
    ApplicationRoleType.FEATURE_EDIT_AND_DELETE,
    ApplicationRoleType.FEATURE_CREATE
  ];
  final _featureEditDeleteRoles = [
    ApplicationRoleType.FEATURE_EDIT,
    ApplicationRoleType.FEATURE_EDIT_AND_DELETE
  ];

  final _appStrategyCreateRoles = [
    ApplicationRoleType.APP_STRATEGY_EDIT,
    ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE,
    ApplicationRoleType.APP_STRATEGY_CREATE
  ];
  final _appStrategyEditDeleteRoles = [
    ApplicationRoleType.APP_STRATEGY_EDIT,
    ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE
  ];
  // only this role lets a person delete application strategies (as the server checks)
  final _appStrategyDeleteRoles = [ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE];

  // there are also portfolio level roles for this

  bool personCanEditFeaturesForApplication(String? appId) {
    return _personHasApplicationRoleInApp(appId, _featureEditDeleteRoles);
  }

  bool personCanEditStrategiesForApplication(String? appId) {
    return _personHasApplicationRoleInApp(appId, _appStrategyEditDeleteRoles);
  }

  bool personCanDeleteStrategiesForApplication(String? appId) {
    return _personHasApplicationRoleInApp(appId, _appStrategyDeleteRoles);
  }

  bool personCanCreateFeaturesForApplication(String? appId) {
    return _personHasApplicationRoleInApp(appId, _featureCreateRoles);
  }

  bool personCanCreateStrategiesForApplication(String? appId) {
    return _personHasApplicationRoleInApp(appId, _appStrategyCreateRoles);
  }

  // if we add roles that are NOT feature related, this will need to change to exclude them
  bool personCanAnythingFeaturesForApplication(String? appId) {
    return _isUserIsSuperAdmin ||
        person.groups.any((gp) =>
            gp.applicationRoles.any(
                (ar) => ar.applicationId == appId && ar.roles.isNotEmpty) ==
            true);
  }

  bool _personHasApplicationRoleInApp(
      String? appId, List<ApplicationRoleType> roles) {
    if (appId == null) {
      return _isUserIsSuperAdmin;
    }

    return _isUserIsSuperAdmin ||
        person.groups.any((gp) =>
            gp.applicationRoles.any((ar) =>
                ar.applicationId == appId &&
                (gp.admin == true ||
                    ar.roles.any((roleForAppInGroup) =>
                        roles.contains(roleForAppInGroup)))) ==
            true);
  }

  bool userHasPortfolioPermission(String? pid) {
    // _log.finer("portfolio permission: ${pid} -> person ${person.groups}");
    if (pid == null) return false;

    // if any of their groups have that portfolio, they have permission to at least see it
    return person.groups.any((g) => g.portfolioId == pid);
  }

  bool userHasApplicationPermission(String? appId) {
    if (appId == null) return false;

    return person.groups.any((g) =>
        g.applicationRoles.any((appRole) => appRole.applicationId == appId) ==
        true);
  }

  // if they are admin in a group where there is no portfolio id, they are super-admin
  bool _isSuperAdminGroupFound([Person? providedPerson]) {
    Person p = providedPerson ?? person;
    return p.groups
        .any((group) => group.admin == true && group.portfolioId == null);
  }

  bool _isAnyPortfolioAdmin([Person? providedPerson]) {
    Person p = providedPerson ?? person;
    return p.groups.any((group) => group.admin == true);
  }

  bool userIsPortfolioAdmin(String? id) {
    if (id == null) {
      return false;
    }

    return person.groups
        .any((group) => group.admin == true && group.portfolioId == id);
  }

  bool _isAnyPortfolioOrSuperAdmin([Person? providedPerson]) {
    Person p = providedPerson ?? person;
    return (_isSuperAdminGroupFound(p) || _isAnyPortfolioAdmin(p));
  }

  Group? personInSuperuserGroup() {
    if (person != _unauthenticatedPerson) {
      return groupList.firstWhereOrNull(
          (group) => group.admin == true && group.portfolioId == null);
    }

    return null;
  }

  void dispose() {
    _personSource.close();
  }

  bool isPersonSuperUserOrPortfolioAdmin(String? portfolioId) {
    return _isUserIsSuperAdmin || userIsPortfolioAdmin(portfolioId);
  }

  // the person's groups that belong to this portfolio. Roles in other portfolios' groups never count here.
  Iterable<Group> _groupsInPortfolio(String? portfolioId) {
    if (person == _unauthenticatedPerson || portfolioId == null) {
      return const <Group>[];
    }

    return groupList.where((group) => group.portfolioId == portfolioId);
  }

  // the app level roles are above, this is done once because it is a very involved request
  // and can be determined when a user swaps portfolios.
  bool isPersonPortfolioFeatureCreator(String? portfolioId) {
    return _groupsInPortfolio(portfolioId).any((group) => group.applicationRoles
        .any((role) => role.roles.any((r) => _featureCreateRoles.contains(r))));
  }

  // a group manager role in any of their groups in this portfolio means the groups menu should show
  bool isPersonGroupManagerRole(String? portfolioId) {
    return _groupsInPortfolio(portfolioId).any((group) =>
        group.portfolioRoles?.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) == true);
  }

  /// Whether they may add people to and remove people from groups in this portfolio: superusers, its portfolio
  /// admins and anyone with the group member manager role in one of its groups.
  bool canManageGroupMembers(String? portfolioId) =>
      isPersonSuperUserOrPortfolioAdmin(portfolioId) || isPersonGroupManagerRole(portfolioId);

  /// Whether they may search for people, which takes an administrator, or a group member manager, of any portfolio.
  bool get userMaySearchPeople =>
      _userIsAnyPortfolioOrSuperAdmin ||
      groupList.any((group) => isPersonGroupManagerRole(group.portfolioId));

  final portfolioStrategyEditorRoles = {
    PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT,
    PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT_AND_DELETE
  };

  bool isPortfolioStrategyEditor(String? portfolioId) {
    return _groupsInPortfolio(portfolioId).any((group) =>
        group.portfolioRoles?.intersection(portfolioStrategyEditorRoles).isNotEmpty == true);
  }

  bool isPortfolioStrategyEditDelete(String? portfolioId) {
    return _groupsInPortfolio(portfolioId).any((group) =>
        group.portfolioRoles?.contains(PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT_AND_DELETE) == true);
  }
}
