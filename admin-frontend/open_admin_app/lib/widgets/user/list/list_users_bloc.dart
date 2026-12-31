import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';

class SearchPersonEntry {
  final SearchPerson person;
  final OutstandingRegistration registration;
  final int totalRecords;

  SearchPersonEntry(this.person, this.registration, this.totalRecords);

  /// the server calls someone who hasn't given their name yet this
  bool get hasName => person.name.isNotEmpty && person.name != 'No name';
}

/// What came of removing someone from a group: one who a directory group also puts in it [stays], as the server puts them
/// back. Adding them again, to undo it, would then keep them in it after the identity provider has taken them out.
enum GroupRemoval { removed, stays, refused }

class ListUsersBloc implements Bloc {
  String? search;
  final ManagementRepositoryClientBloc mrClient;
  PersonServiceApi _personServiceApi;

  late StreamSubscription<String?>? _globalRefresherSubscriber;

  ListUsersBloc(this.search, this.mrClient)
      : _personServiceApi = PersonServiceApi(mrClient.apiClient) {
    _globalRefresherSubscriber =
        mrClient.streamValley.globalRefresherStream.listen((event) {
      if (mrClient.userIsSuperAdmin) {
        _personServiceApi = PersonServiceApi(mrClient.apiClient);
      }
    });
  }

  Future deletePerson(String personId, bool includeGroups) {
    return mrClient.personServiceApi
        .deletePerson(personId, includeGroups: includeGroups);
  }

  /// the account's new token, and when it expires
  Future<AdminServiceResetTokenResponse> resetApiKey(String accountId) {
    return mrClient.personServiceApi.resetSecurityToken(accountId);
  }

  Future<SearchPersonResult> findPeople(
      int? pageSize,
      int? startAt,
      String? filter,
      SortOrder? sortOrder,
      PersonType personType,
      {SearchPersonSortBy? sortBy,
      bool? includeDeactivated,
      PersonStatus? status}) async {
    return _personServiceApi.findPeople(
        order: sortOrder,
        filter: filter,
        countGroups: true,
        includeGroups: false,
        includeLastLoggedIn: true,
        includeDeactivated: includeDeactivated ?? false,
        status: status,
        pageSize: pageSize,
        startAt: startAt,
        personTypes: [personType],
        sortBy: sortBy);
  }

  List<SearchPersonEntry> transformPeople(SearchPersonResult data) {
    final results = <SearchPersonEntry>[];

    final hasLocal = mrClient.identityProviders.hasLocal;
    final emptyReg = OutstandingRegistration(expired: false, id: '', token: '');

    for (var person in data.summarisedPeople) {
      final spr = SearchPersonEntry(
          person,
          hasLocal
              ? data.outstandingRegistrations.firstWhere(
                  (element) => element.id == person.id,
                  orElse: () => emptyReg)
              : emptyReg,
          data.max);

      results.add(spr);
    }
    return results;
  }

  /// as many as the server gives at once
  static const _mostAtOnce = 100;

  /// Every admin service account, by name, with the groups each is in.
  Future<List<Person>> findAdminServiceAccounts() async {
    final found = <String, Person>{};
    for (var startAt = 0;; startAt += _mostAtOnce) {
      final page = await _personServiceApi.findPeople(
          order: SortOrder.ASC,
          includeGroups: true,
          pageSize: _mostAtOnce,
          startAt: startAt,
          personTypes: [PersonType.serviceAccount]);
      // by id, as one made or deleted meanwhile moves the others between pages
      found.addAll({for (final account in page.people) account.id!.id: account});
      if (page.people.length < _mostAtOnce) return found.values.toList();
    }
  }

  Future<Person> getPerson(String id) async {
    return await _personServiceApi.getPerson(id, includeGroups: true);
  }

  /// Adds someone, and gives the token they register with. It throws if they can't be added.
  Future<String> addPerson(String email, List<String> groupIds) async =>
      (await mrClient.personServiceApi.createPerson(
              CreatePersonDetails(email: email, personType: PersonType.person, groupIds: groupIds)))
          .token;

  /// Whoever has this email address, unless they are deactivated.
  Future<SearchPersonEntry?> findByEmail(String email) async {
    // the server finds everyone whose address or name has it as a part, which can be more than it gives at once
    for (var startAt = 0;; startAt += _mostAtOnce) {
      final page = transformPeople(await findPeople(_mostAtOnce, startAt, email, null, PersonType.person));
      final found = page.firstWhereOrNull((entry) => entry.person.email.toLowerCase() == email.toLowerCase());
      if (found != null || page.length < _mostAtOnce) return found;
    }
  }

  /// The portfolios this person may put people in the groups of, with those groups.
  Future<List<Portfolio>> findPortfoliosWithGroups() => _withGroups(mrClient.canManageGroupMembers);

  /// The portfolios with groups that someone new can be put in as they are added. Managing a portfolio's group members
  /// isn't enough: the server leaves those groups out, without saying so.
  Future<List<Portfolio>> findPortfoliosForNewPeople() => _withGroups(mrClient.isPortfolioOrSuperAdmin);

  Future<List<Portfolio>> _withGroups(bool Function(String id) may) async {
    final found = await mrClient.portfolioServiceApi.findPortfolios(includeGroups: true, order: SortOrder.ASC);
    return found.where((p) => p.groups.isNotEmpty && may(p.id)).toList();
  }

  /// Whether they were added. If not, whoever is adding them has been told why.
  Future<bool> addToGroup(Group group, String personId) =>
      _told(() => mrClient.groupServiceApi.addPersonsToGroup(group.id, personId: [personId]));

  /// If it is refused, whoever is removing them has been told why.
  Future<GroupRemoval> removeFromGroup(Group group, String personId) async {
    var stays = false;
    final done = await _told(() async {
      final now = await mrClient.groupServiceApi.deletePersonFromGroup(group.id, personId, includeMembersV2: true);
      stays = now.simpleMembers.any((m) => m.id == personId);
    });
    if (!done) return GroupRemoval.refused;
    return stays ? GroupRemoval.stays : GroupRemoval.removed;
  }

  Future<bool> _told(Future<void> Function() change) async {
    try {
      await change();
      return true;
    } catch (e, s) {
      await mrClient.dialogError(e, s);
      return false;
    }
  }

  /// a new registration link for someone whose link has expired
  Future<String> renewRegistration(String email) async =>
      mrClient.registrationUrl((await mrClient.authServiceApi.resetExpiredToken(email)).token);

  @override
  void dispose() {
    // cancel subs first
    _globalRefresherSubscriber?.cancel();
    _globalRefresherSubscriber = null;
  }

  Future<void> activatePerson(SearchPerson person) async {
    var up = UpdatePerson(version: person.version, unarchive: true);
    return await _personServiceApi.updatePersonV2(person.id, up);
  }
}
