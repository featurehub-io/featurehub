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
    _groupsBS.close();
    _applicationWithEnvironmentsBS.close();
    newEnvironmentWanted.dispose();
  }

  final _applicationWithEnvironmentsBS = BehaviorSubject<Application?>();

  Stream<Application?> get applicationWithEnvironments =>
      _applicationWithEnvironmentsBS.stream;

  final _environmentBS = BehaviorSubject<List<Environment>>();

  Stream<List<Environment>> get environmentsStream =>
      _environmentBS.stream.map((envs) => _sortEnvironments(envs));

  final _groupsBS = BehaviorSubject<List<Group>>();

  Stream<List<Group>> get groupsStream => _groupsBS.stream;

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
