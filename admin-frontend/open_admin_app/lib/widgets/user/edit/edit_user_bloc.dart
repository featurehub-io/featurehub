import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/user/common/portfolio_group.dart';
import 'package:open_admin_app/widgets/user/common/select_portfolio_group_bloc.dart';
import 'package:rxdart/rxdart.dart' as rxdart;

enum EditUserForm { loadingState, initialState, errorState, successState }

class EditUserBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;
  final SelectPortfolioGroupBloc selectGroupBloc;
  final String? personId;
  Person? person;

  final _formStateStream = rxdart.BehaviorSubject<EditUserForm?>();
  Stream<EditUserForm?> get formState => _formStateStream.stream;

  EditUserBloc(this.mrClient, this.personId, {required this.selectGroupBloc}) {
    _loadInitialPersonData();
  }

  @override
  void dispose() {
    _formStateStream.close();
  }

  Future<void> resetUserPassword(String password) async {
    if (personId != null) {
      final passwordReset = PasswordReset(
        password: password,
      );

      final updated =
          await mrClient.authServiceApi.resetPassword(personId!, passwordReset);

      // Resetting a password writes to the person record, so the server bumps its version. Without
      // syncing it here the page would still hold the pre-reset version and a subsequent
      // "save and close" would fail optimistic locking with a 422.
      //
      // Only the version is taken: the person returned by resetPassword is built without groups,
      // so replacing `person` wholesale would drop the group data this page relies on.
      //
      // And only if the reset was the one change since the page was loaded. If someone else changed them too, keeping
      // the old version makes saving fail, instead of overwriting that change with what this page has.
      final loaded = person?.version;
      if (loaded != null && updated.version == loaded + 1) {
        person!.version = updated.version;
      }
    }
  }

  void _loadInitialPersonData() async {
    if (personId != null) {
      await _findPersonAndTriggerInitialState(personId!);
      if (person != null) {
        _findPersonsGroupsAndPushToStream();
      }
    }
  }

  Future<void> _findPersonAndTriggerInitialState(String queryParameter) async {
    try {
      person = await mrClient.personServiceApi
          .getPerson(queryParameter, includeGroups: true);
      _formStateStream.add(EditUserForm.initialState);
    } catch (e, s) {
      await mrClient.dialogError(e, s);
    }
  }

  List<String> _currentPersonGroups() {
    return selectGroupBloc.listOfAddedPortfolioGroups
        .map((pg) => pg.group.id)
        .toList();
  }

  Future<void> updateDetails(UpdatePerson updatedPerson, String name) async {
    await mrClient.personServiceApi.updatePersonV2(
        personId!,
        updatedPerson
          ..name = name
          ..groups = _currentPersonGroups());
  }

  Future<void> updatePersonDetails(String email, String name) async {
    if (person != null) {
      await updateDetails(
          UpdatePerson(version: person!.version!, email: email), name);
    }
  }

  Future<void> updateApiKeyDetails(String name) async {
    if (person != null) {
      updateDetails(UpdatePerson(version: person!.version!), name);
    }
  }

  Future<List<Portfolio>> _findPortfolios() async {
    List<Portfolio> portfolios = [];
    try {
      portfolios = await mrClient.portfolioServiceApi
          .findPortfolios(includeGroups: true);
    } catch (e, s) {
      await mrClient.dialogError(e, s);
    }
    return portfolios;
  }

  void _findPersonsGroupsAndPushToStream() async {
    if (person != null) {
      final portfoliosList = await _findPortfolios();

      final listOfExistingGroups = <PortfolioGroup>[];
      for (var group in person!.groups) {
        {
          listOfExistingGroups.add(PortfolioGroup(
              portfoliosList.firstWhereOrNull((p) =>
                  p.id ==
                  group
                      .portfolioId), // null is set for Portfolio for super admin group which doesn't belong to any portfolio
              group));
        }
      }
      selectGroupBloc.pushExistingGroupToStream(listOfExistingGroups);
    }
  }

  Portfolio isSuperAdminPortfolio() {
    return Portfolio(name: 'Super-Admin', description: 'Super-Admin Portfolio', version: -1, id: '');
  }
}
