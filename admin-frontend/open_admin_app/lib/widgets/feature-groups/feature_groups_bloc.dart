import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:flutter/widgets.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:rxdart/rxdart.dart';

class FeatureGroupsBloc implements Bloc, ManagementRepositoryAwareBloc {
  late FeatureGroupServiceApi featureGroupServiceApi;
  late ApplicationServiceApi applicationServiceApi;
  final ManagementRepositoryClientBloc _mrClient;

  late StreamSubscription<List<Application>> _currentApplicationsListListener;
  late StreamSubscription<String?> _currentAppIdListener;
  late StreamSubscription<String?> _currentEnvIdListener;

  String? currentEnvId;
  String? appId;
  ApplicationPermissions? userRoles;
  bool triggerEnvironmentListener = true;

  /// true once roles were asked for a particular environment (a group's settings page does), so they no longer follow
  /// the current one
  bool _rolesPinned = false;

  /// which request for the current application's permissions is the latest, so an earlier one that answers late is ignored
  int _permissionsRequest = 0;

  FeatureGroupsBloc(this._mrClient) {
    _currentApplicationsListListener = mrClient
        .streamValley.currentPortfolioApplicationsStream
        .listen(_getCurrentPortfolioApplications);
    mrClient.streamValley.includeEnvironmentsInApplicationRequest = true;
    featureGroupServiceApi = FeatureGroupServiceApi(_mrClient.apiClient);
    applicationServiceApi = ApplicationServiceApi(_mrClient.apiClient);
    mrClient.streamValley.includeEnvironmentsInApplicationRequest = true;

    // this tells the mrClient to run any callback code after the page has finished loading
    WidgetsBinding.instance
        .addPostFrameCallback((_) => mrClient.processLandingActions());
    _currentAppIdListener =
        _mrClient.streamValley.currentAppIdStream.listen(_refreshInitialData);

    _currentEnvIdListener =
        _mrClient.streamValley.currentEnvIdStream.listen(_updateEnvId);
  }

  final _featureGroupsStream =
      BehaviorSubject<List<FeatureGroupListGroup>>.seeded([]);
  BehaviorSubject<List<FeatureGroupListGroup>> get featureGroupsStream =>
      _featureGroupsStream;

  final _envRoleTypeStream = BehaviorSubject<List<RoleType>>.seeded([]);
  BehaviorSubject<List<RoleType>> get envRoleTypeStream => _envRoleTypeStream;

  final _currentApplicationsStream = BehaviorSubject<List<Application>>();
  BehaviorSubject<List<Application>> get currentApplicationsStream =>
      _currentApplicationsStream;

  final _featureGroupUpdateStream =
      BehaviorSubject<List<FeatureGroupUpdateFeature>>();

  Future<void> _getCurrentPortfolioApplications(
      List<Application> appList) async {
    _currentApplicationsStream.add(appList);
  }

  Future<void> getCurrentFeatureGroups(String? envId, String? appId) async {
    if (appId != null) {
      var featureGroupsList = await featureGroupServiceApi
          .listFeatureGroups(appId, environmentId: envId, max: 1000);
      _featureGroupsStream.add(featureGroupsList.featureGroups);
    }
  }

  void _updateEnvId(String? envId) {
    currentEnvId = envId;
    // the environment often changes after the application's permissions have arrived, so the roles shown have to
    // follow it, or the page keeps the roles (and the Create button) of the environment it started with
    _publishCurrentEnvRoles();
  }

  void _publishCurrentEnvRoles() {
    if (!_rolesPinned) _publishEnvRoles(userRoles, currentEnvId);
  }

  void _publishEnvRoles(ApplicationPermissions? permissions, String? envId) {
    final envRoles =
        permissions?.environments.firstWhereOrNull((env) => env.id == envId);
    _envRoleTypeStream.add(envRoles?.roles ?? []);
  }

  Future<void> _refreshInitialData(String? appId) async {
    _featureGroupsStream
        .add([]); // because appId changed, clear the groups list
    this.appId = appId;

    if (appId != null) {
      // check if the environment list has been refreshed. As there were no listeners before we were created,
      // its likely it has out-of-sync
      if (triggerEnvironmentListener) {
        mrClient.streamValley.getCurrentApplicationEnvironments();
        triggerEnvironmentListener = false;
      }
    }
    // with no application, this clears the roles, and an earlier application's answer that is still on its way is
    // then ignored when it arrives
    await getPermissions(appId);
  }

  /// The roles in the current environment, or with [envId] those in that one, which are then kept whatever becomes the
  /// current application or environment.
  Future<void> getPermissions(String? appId, {String? envId}) async {
    if (appId != null && envId != null) {
      _rolesPinned = true;
      _publishEnvRoles(
          await applicationServiceApi.applicationPermissions(appId), envId);
      return;
    }

    final request = ++_permissionsRequest;
    final permissions = appId == null
        ? null
        : await applicationServiceApi.applicationPermissions(appId);
    // another application was chosen meanwhile, whose permissions may already be in
    if (request != _permissionsRequest) return;
    userRoles = permissions;
    _publishCurrentEnvRoles();
  }

  Future<void> createFeatureGroup(String name, String? description) async {
    if (currentEnvId != null) {
      FeatureGroupCreate fgc = FeatureGroupCreate(
          name: name,
          description: description ?? name,
          environmentId: currentEnvId!,
          features: []);
      if (appId != null) {
        FeatureGroupListGroup group =
            await featureGroupServiceApi.createFeatureGroup(appId!, fgc);
        List<FeatureGroupListGroup> featureGroupList =
            _featureGroupsStream.value;
        featureGroupList.add(group);
        _featureGroupsStream.add(featureGroupList);
      }
    }
  }

  @override
  void dispose() {
    _currentApplicationsListListener.cancel();
    _currentAppIdListener.cancel();
    _currentEnvIdListener.cancel();
    _featureGroupsStream.close();
    _currentApplicationsStream.close();
    _featureGroupUpdateStream.close();
    _envRoleTypeStream.close();
  }

  @override
  ManagementRepositoryClientBloc get mrClient => _mrClient;

  Future<void> updateFeatureGroup(FeatureGroupListGroup featureGroupListGroup,
      {String? name,
      String? description,
      List<FeatureGroupUpdateFeature>? features,
      List<GroupRolloutStrategy>? strategies}) async {
    FeatureGroupUpdate fgc = FeatureGroupUpdate(
        id: featureGroupListGroup.id,
        name: name,
        description: description,
        version: featureGroupListGroup.version,
        features: features,
        strategies: strategies);
    fhosLogger.fine('Updating feature group with $fgc');
    if (appId != null) {
      await featureGroupServiceApi.updateFeatureGroup(appId!, fgc);
      getCurrentFeatureGroups(currentEnvId, appId);
    }
  }

  Future<void> deleteFeatureGroup(String id) async {
    if (appId != null) {
      await featureGroupServiceApi.deleteFeatureGroup(appId!, id);
      List<FeatureGroupListGroup> featureGroupList = _featureGroupsStream.value;
      featureGroupList.removeWhere((group) => group.id == id);
      _featureGroupsStream.add(featureGroupList);
    }
  }
}
