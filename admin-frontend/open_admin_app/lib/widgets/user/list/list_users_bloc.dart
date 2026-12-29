import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';

class SearchPersonEntry {
  final SearchPerson person;
  final OutstandingRegistration registration;
  final int totalRecords;

  SearchPersonEntry(this.person, this.registration, this.totalRecords);
}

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
      bool? includeDeactivated}) async {
    return _personServiceApi.findPeople(
        order: sortOrder,
        filter: filter,
        countGroups: true,
        includeGroups: false,
        includeLastLoggedIn: true,
        includeDeactivated: includeDeactivated ?? false,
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
