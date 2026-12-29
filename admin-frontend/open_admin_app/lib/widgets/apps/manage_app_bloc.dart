import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:flutter/foundation.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

enum ManageAppPageState { loadingState, initialState }

class ApplicationGroupRoles {
  final Group group;
  final String applicationId;

  ApplicationGroupRoles(this.group, this.applicationId);
}

class ManageAppBloc implements Bloc, ManagementRepositoryAwareBloc {
  final ManagementRepositoryClientBloc _mrClient;
  late StreamSubscription<String?> _currentAppIdSubscription;
  late StreamSubscription<Application?>
      _currentApplicationWithEnvironmentSubscription;
  late StreamSubscription<List<Group>> _currentPortfolioGroupsSubscription;
  late StreamSubscription<ReleasedPortfolio> _currentPortfolioSubscription;

  // operational fields
  String? applicationId;
  Portfolio? portfolio;
  List<Environment> environmentsList = [];

  ApplicationServiceApi get _appServiceApi => _mrClient.applicationServiceApi;

  EnvironmentServiceApi get _environmentServiceApi =>
      _mrClient.environmentServiceApi;

  GroupServiceApi get _groupServiceApi => _mrClient.groupServiceApi;

  ServiceAccountServiceApi get _serviceAccountServiceApi =>
      _mrClient.serviceAccountServiceApi;

  ManageAppBloc(this._mrClient) {
    _pageStateBS.add(ManageAppPageState.loadingState);

    _currentPortfolioSubscription =
        _mrClient.streamValley.currentPortfolioStream.listen(_updatedPortfolio);

    _currentAppIdSubscription =
        _mrClient.streamValley.currentAppIdStream.listen(setApplicationId);

    _currentPortfolioGroupsSubscription = _mrClient
        .streamValley.currentPortfolioGroupsStream
        .listen(_updatePortfolioGroups);

    // we don't listen to the app itself because we need our own version, we
    // listen to our own stream instead
    _currentApplicationWithEnvironmentSubscription =
        applicationWithEnvironments.listen((app) {
      _publishEnvironmentListUpdate(app);
      _updateCurrentlySelectedGroupPermissions();
      _refreshServiceAccountsOnApplicationChange(app);
    });

    _mrClient.streamValley.refreshWebhookTypes();
  }

  @override
  ManagementRepositoryClientBloc get mrClient => _mrClient;

  @override
  void dispose() {
    _currentAppIdSubscription.cancel();
    _currentApplicationWithEnvironmentSubscription.cancel();
    _currentPortfolioGroupsSubscription.cancel();
    _currentPortfolioSubscription.cancel();
    _environmentBS.close();
    _pageStateBS.close();
    _groupWithRolesPS.close();
    _groupsBS.close();
    _serviceAccountsBS.close();
    _serviceAccountPS.close();
    _applicationWithEnvironmentsBS.close();
    newEnvironmentWanted.dispose();
    selectedGroupId.dispose();
  }

  final _applicationWithEnvironmentsBS = BehaviorSubject<Application?>();

  Stream<Application?> get applicationWithEnvironments =>
      _applicationWithEnvironmentsBS.stream;

  final _environmentBS = BehaviorSubject<List<Environment>>();

  Stream<List<Environment>> get environmentsStream =>
      _environmentBS.stream.map((envs) => _sortEnvironments(envs));

  final _currentServiceAccountIdSource = BehaviorSubject<String?>();

  Stream<String?> get currentServiceAccountIdStream =>
      _currentServiceAccountIdSource.stream;

  String? get currentServiceAccountId => _currentServiceAccountIdSource.value;

  final _groupsBS = BehaviorSubject<List<Group>>();

  Stream<List<Group>> get groupsStream => _groupsBS.stream;

  final _serviceAccountsBS = BehaviorSubject<List<ServiceAccount>>();

  Stream<List<ServiceAccount>> get serviceAccountsStream =>
      _serviceAccountsBS.stream;

  final _serviceAccountPS = BehaviorSubject<ServiceAccount>();

  Stream<ServiceAccount> get serviceAccountStream => _serviceAccountPS.stream;

  final _groupWithRolesPS = BehaviorSubject<ApplicationGroupRoles?>();

  Stream<ApplicationGroupRoles?> get groupRoleStream =>
      _groupWithRolesPS.stream;

  final _pageStateBS = BehaviorSubject<ManageAppPageState?>();

  Stream<ManageAppPageState?> get pageStateStream => _pageStateBS.stream;

  void setApplicationId(String? id) {
    if (id != applicationId) {
      _pageStateBS.add(ManageAppPageState.loadingState);

      applicationId = id;
      _refreshApplication();
    }
  }

  void _updatedPortfolio(ReleasedPortfolio portfolio) {
    this.portfolio = portfolio.portfolio;
  }

  // the portfolio changed, so update the groups
  void _updatePortfolioGroups(List<Group> groups) {
    if (!_groupsBS.isClosed) {
      _groupsBS.add(groups);
      if (groups.isEmpty) {
        selectedGroup = null;
      } else {
        if (groups[0].id != _selectedGroupId) {
          selectedGroup = groups[0].id;
        }
      }
    }
  }

  Future<void> _refreshApplication() async {
    if (applicationId == null) {
      return;
    }

    await _appServiceApi
        .getApplication(applicationId!, includeEnvironments: true)
        .then((value) async {
      if (!_applicationWithEnvironmentsBS.isClosed) {
        _applicationWithEnvironmentsBS.add(value);
      }
      if (!_pageStateBS.isClosed) {
        if (_pageStateBS.value == ManageAppPageState.loadingState) {
          _pageStateBS.add(ManageAppPageState.initialState);
        }
      }
    }).catchError((e, s) {
      if (!(e is ApiException && e.code == 404)) {
        _mrClient.dialogError(e, s);
      }
      _applicationWithEnvironmentsBS.add(null);
      _pageStateBS.add(ManageAppPageState.loadingState);
    });
  }

  void _publishEnvironmentListUpdate(Application? app) async {
    environmentsList = app == null ? [] : app.environments;
    if (!_environmentBS.isClosed) {
      _environmentBS.add(environmentsList);
    }
  }

  List<Environment> _sortEnvironments(List<Environment> environments,
      {String parentId = '', List<Environment>? result}) {
    final out = result ?? <Environment>[];
    for (final env in environments) {
      if (env.priorEnvironmentId == null && parentId == '') {
        out.insert(0, env);
        _sortEnvironments(environments, parentId: env.id, result: out);
      } else if (env.priorEnvironmentId == parentId) {
        out.add(env);
        _sortEnvironments(environments, parentId: env.id, result: out);
      }
    }
    return out;
  }

  /// The id of the group chosen, which is before its permissions have been read: until then [groupRoleStream] still has
  /// those of the group before it.
  final selectedGroupId = ValueNotifier<String?>(null);

  String? get _selectedGroupId => selectedGroupId.value;

  String? get selectedGroup => _selectedGroupId;

  set selectedGroup(String? groupId) {
    selectedGroupId.value = groupId;
    _getGroupRoles(_selectedGroupId);
  }

  Future<void> _fetchServiceAccountsFromApplication(Application app) async {
    if (_mrClient.userIsCurrentPortfolioAdmin) {
      try {
        final serviceAccounts = await _serviceAccountServiceApi
            .searchServiceAccountsInPortfolio(app.portfolioId!,
                includePermissions: true);

        if (!_serviceAccountsBS.isClosed) {
          if (serviceAccounts.isNotEmpty) {
            _currentServiceAccountIdSource.add(null);
            final routeSaId =
                _mrClient.currentRoute?.params['service-account']?.first;
            final target =
                serviceAccounts.firstWhereOrNull((sa) => sa.id == routeSaId);
            // ignore: unawaited_futures
            selectServiceAccount((target ?? serviceAccounts[0]).id);
          }
          _serviceAccountsBS.add(serviceAccounts);
        }
      } catch (e, s) {
        await _mrClient.dialogError(e, s);
      }
    }
  }

  void _refreshServiceAccountsOnApplicationChange(Application? app) async {
    if (app == null) {
      _serviceAccountsBS.add([]);
    } else {
      try {
        await _fetchServiceAccountsFromApplication(app);
      } catch (e, s) {
        await _mrClient.dialogError(e, s);
      }
    }
  }

  // the application changed, so we need to refresh the group roles
  void _updateCurrentlySelectedGroupPermissions() {
    _getGroupRoles(selectedGroup);
  }

  Future<void> _getGroupRoles(String? groupId) async {
    if (groupId == null ||
        !_mrClient.userIsCurrentPortfolioAdmin ||
        applicationId == null) {
      _groupWithRolesPS.add(null);
    } else {
      final appId = applicationId!;
      try {
        final group = await _groupServiceApi.getGroup(groupId,
            includeGroupRoles: true, byApplicationId: appId);

        // the downstream needs to know which application this group is paired with
        // so it knows when to refresh its internal state
        if (_isShownGroup(groupId, appId)) {
          _groupWithRolesPS.add(ApplicationGroupRoles(group, appId));
        }
      } catch (e) {
        // print("this group has failed");
        if (_isShownGroup(groupId, appId)) _groupWithRolesPS.add(null);
      }
    }
  }

  /// Whether the group is still the one chosen, in the same application: another may have been chosen while the server
  /// was answering, and its permissions must not be replaced by this one's.
  bool _isShownGroup(String groupId, String appId) =>
      !_groupWithRolesPS.isClosed && groupId == _selectedGroupId && appId == applicationId;

  void resetGroup(Group group) {
    _getGroupRoles(group.id);
  }

  Future<void> selectServiceAccount(String said) async {
    if (_mrClient.userIsCurrentPortfolioAdmin) {
      await _serviceAccountServiceApi
          .getServiceAccount(said,
              includePermissions: true, byApplicationId: applicationId)
          .then((sa) {
        _currentServiceAccountIdSource.add(sa.id);
        if (!_serviceAccountPS.isClosed) {
          _serviceAccountPS.add(sa);
        }
      }).catchError((e, s) {
        _mrClient.dialogError(e, s);
      });
    }
  }

  Future<Group?> updateGroupWithEnvironmentRoles(String? gid, Group group) async {
    final appId = applicationId!;
    try {
      final updatedGroup = await _groupServiceApi
          .updateGroupOnPortfolioV2(portfolio!.id, UpdateGroup(id: group.id, version: group.version,
          applicationRoles: group.applicationRoles, environmentRoles: group.environmentRoles),
          includeGroupRoles: true,
          applicationId: appId,
          updateApplicationGroupRoles: true,
          updateEnvironmentGroupRoles: true);

      if (_isShownGroup(updatedGroup.id, appId)) {
        _groupWithRolesPS.add(ApplicationGroupRoles(updatedGroup, appId));
      }

      // we need to do this to ensure the list of environments has the right set of ACLs
      if (_mrClient.rocketOpened) {
        await _mrClient.streamValley.getCurrentApplicationEnvironments();
      }

      return updatedGroup;
    } catch (e, s) {
      _mrClient.dialogError(e, s);
    }

    return null;
  }

  Future<ServiceAccount?> updateServiceAccountPermissions(
      String sid, ServiceAccount serviceAccount, String? appId) async {
    final shownAppId = applicationId;
    try {
      final updatedServiceAccount =
          await _serviceAccountServiceApi.updateServiceAccountOnPortfolio(
        portfolio!.id,
        serviceAccount,
        includePermissions: true,
        appId: appId
      );

      // another, or another application, may have been chosen while this was saved
      if (!_serviceAccountPS.isClosed &&
          updatedServiceAccount.id == currentServiceAccountId &&
          shownAppId == applicationId) {
        _serviceAccountPS.add(updatedServiceAccount);
      }

      unawaited(
          _mrClient.streamValley.getEnvironmentServiceAccountPermissions());
      // the setup progress stepper reads the application summary: refresh it
      _mrClient.streamValley.triggerRocket();

      return updatedServiceAccount;
    } catch (e, s) {
      _mrClient.dialogError(e, s);
    }

    return null;
  }

  Future<bool> deleteEnv(String eid) async {
    final toRemove = environmentsList.firstWhere((env) => env.id == eid);
    final toUpdate = environmentsList
        .firstWhereOrNull((env) => env.priorEnvironmentId == toRemove.id);
    if (toUpdate != null) {
      toUpdate.priorEnvironmentId = toRemove.priorEnvironmentId;
    }
    final success = await _environmentServiceApi
        .deleteEnvironment(eid, includeAcls: true, includeFeatures: true)
        .catchError((e, s) {
      _mrClient.dialogError(e, s);
      return false;
    });

    if (success) {
      // await updateEnvs(applicationId, environmentsList);
      await _refreshApplication();
      _mrClient.streamValley.triggerRocket();
      return true;
    }
    return false;
  }

  /// Returns whether the order was saved: the error is shown when it wasn't.
  Future<bool> updateEnvs(String appId, List<Environment> envs) async {
    try {
      // only the order is changed, so only what says which environment comes after which is sent: not the deprecated
      // production field or the policy
      environmentsList = await _environmentServiceApi.environmentOrdering(
          appId,
          envs
              .map((e) => Environment(
                  id: e.id,
                  name: e.name,
                  applicationId: e.applicationId,
                  version: e.version,
                  priorEnvironmentId: e.priorEnvironmentId))
              .toList());
      _environmentBS.add(environmentsList);
      return true;
    } catch (e, s) {
      _mrClient.dialogError(e, s);
      // refused, as it is when an environment has changed since it was read: the next try needs them as they are now
      if (e is ApiException && e.code == 400) await _refreshApplication();
      return false;
    }
  }

  /// Reads the application's environments again: something other than this bloc has changed them, or may have.
  Future<void> refreshEnvironments() => _refreshApplication();

  /// Asks the Environments tab to open its panel for a new environment. It is asked again until it has, as the tab may
  /// not be shown yet.
  final newEnvironmentWanted = ValueNotifier<bool>(false);

  /// Gives [env] the name [name], unless that is null, and when [changePolicy] is set the policy [policyId], none when
  /// that is null. What isn't changed isn't sent, so it stays as it is. Errors are left to the caller, which shows them.
  Future<void> updateEnv(Environment env, {String? name, bool changePolicy = false, String? policyId}) async {
    final update = UpdateEnvironmentV2(
        version: env.version,
        id: env.id,
        name: name,
        policyId: changePolicy ? policyId : null,
        removePolicy: changePolicy && policyId == null ? true : null);
    await _environmentServiceApi.updateEnvironmentOnApplication(applicationId!, update);
    await _refreshApplication();
  }

  /// Creates an environment with the policy [policyId], none when that is null. Errors are left to the caller.
  Future<Environment> createEnv(String name, String? policyId) async {
    final toUpdate = environmentsList
        .firstWhereOrNull((env) => env.priorEnvironmentId == null);
    final env = await _environmentServiceApi.createEnvironmentOnApplication(
        applicationId!,
        CreateEnvironment(
          name: name,
          description: name,
          policyId: policyId,
        ));
    if (toUpdate != null) {
      toUpdate.priorEnvironmentId = env.id;
    }
    environmentsList.add(env);
    _mrClient.streamValley.triggerRocket();
//    updateEnvs(applicationId, environmentsList);
    final envs = await _mrClient.streamValley.getCurrentApplicationEnvironments();
    if (!_environmentBS.isClosed) _environmentBS.add(envs);
    return env;
  }
}
