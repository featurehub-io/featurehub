import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:collection/collection.dart';
import 'package:rxdart/rxdart.dart';
import 'package:open_admin_app/utils/latest_only_runner.dart';
import 'package:open_admin_app/utils/shown_environments.dart';

var _log = Logger("per-app-features");

class FeatureStatusFeatures {
  final ApplicationFeatureValues applicationFeatureValues;
  List<String> sortedByNameEnvironmentIds = [];

  // envId, EnvironmentFeatureValues mapping - so it is done only once not once per line in table
  Map<String, EnvironmentFeatureValues> applicationEnvironments = {};

  FeatureStatusFeatures(this.applicationFeatureValues) {
    sortedByNameEnvironmentIds = applicationFeatureValues.environments
        .map((e) => e.environmentId)
        .toList();

    for (var e in applicationFeatureValues.environments) {
      applicationEnvironments[e.environmentId] = e;
    }
  }
}

class CollectedFeatureTableData {
  final ApplicationFeatureValues applicationFeatureValues;
  final List<Environment> availableEnvironments;

  CollectedFeatureTableData(
      this.applicationFeatureValues, this.availableEnvironments);
}

///
/// This holds state relative to the whole set of features across the entire application
/// so application level stuff should happen here.
///
class PerApplicationFeaturesBloc
    implements Bloc, ManagementRepositoryAwareBloc {
  String? portfolioId;
  String? applicationId;
  final ManagementRepositoryClientBloc _mrClient;
  late ApplicationServiceApi _appServiceApi;
  late UserStateServiceApi _userStateServiceApi;
  late ApplicationRolloutStrategyServiceApi _rolloutStrategyServiceApi;
  late EnvironmentServiceApi _environmentServiceApi;

  late FeatureServiceApi _featureServiceApi;

  final _appSearchResultSource = BehaviorSubject<List<Application>?>();

  String searchFieldTerm = '';
  int totalFeatures = 0;
  int currentPageIndex = 0;
  int currentRowsPerPage = 5;
  List<FeatureValueType> selectedFeatureTypesByUser = [];
  List<String> selectedEnvironmentNamesByUser = [];
  List<String> selectedFeatureFilterIdsByUser = [];

  final _hiddenEnvironmentSource = BehaviorSubject<HiddenEnvironments?>();
  Stream<List<Application>?> get applications => _appSearchResultSource.stream;

  final _shownEnvironmentsSource = BehaviorSubject<List<String>>.seeded([]);

  Stream<List<String>> get shownEnvironmentsStream =>
      _shownEnvironmentsSource.stream;

  // feature-id, environments for feature

  final _environments = <Environment>[];

  final _appFeatureValues = BehaviorSubject<CollectedFeatureTableData?>();

  Stream<CollectedFeatureTableData?> get appFeatureValuesStream =>
      _appFeatureValues.stream;

  late StreamSubscription<String?> _currentPid;
  late StreamSubscription<String?> _currentAppId;
  late StreamSubscription<HiddenEnvironments?> _currentEnvironmentFilter;

  final _publishNewFeatureSource = PublishSubject<Feature>();

  Stream<Feature> get publishNewFeatureStream =>
      _publishNewFeatureSource.stream;

  final _featureMetadataStream = BehaviorSubject<Feature?>();

  Stream<Feature?> get featureMetadataStream => _featureMetadataStream.stream;

  PerApplicationFeaturesBloc(this._mrClient) {
    _appServiceApi = ApplicationServiceApi(_mrClient.apiClient);
    _featureServiceApi = FeatureServiceApi(_mrClient.apiClient);
    _userStateServiceApi = UserStateServiceApi(_mrClient.apiClient);
    _rolloutStrategyServiceApi =
        ApplicationRolloutStrategyServiceApi(_mrClient.apiClient);
    _environmentServiceApi = EnvironmentServiceApi(_mrClient.apiClient);

    _currentPid = _mrClient.streamValley.currentPortfolioIdStream
        .listen(addApplicationsToStream);

    _currentEnvironmentFilter =
        _hiddenEnvironmentSource.listen(hiddenEnvironmentChanged);

    _currentAppId = _mrClient.streamValley.currentAppIdStream.listen(setAppId);
  }

  Future<void> hiddenEnvironmentChanged(HiddenEnvironments? env) async {
    if (env != null) {
      await getApplicationFeatureValuesData(applicationId!, searchFieldTerm,
          selectedFeatureTypesByUser, currentRowsPerPage, currentPageIndex);
    }
  }

  Future<void> updateHiddenEnvironments() async {
    HiddenEnvironments envs =
        await _userStateServiceApi.getHiddenEnvironments(applicationId!);

    _hiddenEnvironmentSource.add(envs);
    _updateSelectedEnvironmentNames(envs);
  }

  void _updateSelectedEnvironmentNames(HiddenEnvironments envs) {
    final candidateEnvs =
        (envs.environmentIds.isEmpty && (envs.noneSelected != true))
            ? _environments
            : _environments
                .where((env) => envs.environmentIds.contains(env.id))
                .toList();

    selectedEnvironmentNamesByUser = candidateEnvs.map((e) => e.name).toList();
  }

  @override
  ManagementRepositoryClientBloc get mrClient => _mrClient;

  Future<void> fetchEnvironmentsAvailableToApp() async {
    final envs = await _environmentServiceApi.findEnvironments(applicationId!);
    _environments.clear();
    _environments.addAll(envs);
  }

  String _rppKey(String appId) => 'features_rpp_$appId';
  String _pageKey(String appId) => 'features_page_$appId';

  Future<void> setAppId(String? appId) async {
    _currentAppId
        .pause(); // as we are async, we tell the subscription to not let any other requests thru
    try {
      _log.fine("setAppId: $appId");
      applicationId = appId;

      if (applicationId != null) {
        currentRowsPerPage =
            (await prefs.getInt(_rppKey(applicationId!))) ?? 5;
        currentPageIndex =
            (await prefs.getInt(_pageKey(applicationId!))) ?? 0;
        await fetchEnvironmentsAvailableToApp();
        await updateHiddenEnvironments();
      }
    } finally {
      _currentAppId.resume();
    }
  }

  Future<RolloutStrategyValidationResponse> validationCheck(
      List<RolloutStrategy> customStrategies,
      List<RolloutStrategyInstance> sharedStrategies) async {
    // print('validating custom strategies $customStrategies');

    return _rolloutStrategyServiceApi.validate(
        applicationId!,
        RolloutStrategyValidationRequest(
          customStrategies: customStrategies,
          sharedStrategies: sharedStrategies,
        ));
  }

  // every tick in the environment selector saves, so a quick run of clicks (or a double click) would send overlapping
  // saves: they run one at a time instead, and only the latest selection waiting is saved. Each application has its
  // own queue, so switching application while a save waits neither redirects it nor drops it.
  late final KeyedLatestOnlyRunner<String, List<String>>
      _shownEnvironmentsSaver = KeyedLatestOnlyRunner(_saveShownEnvironments,
          onError: (e, s) => _mrClient.dialogError(e, s));

  Future<void> updateShownEnvironments(List<String> environmentNames) {
    final appId = applicationId;
    if (appId == null) {
      return Future.value();
    }

    // which application, and which of its environments, are taken now: by the time a queued save runs, another
    // application (with environments of the same names) may be showing
    return _shownEnvironmentsSaver.run(
        appId, shownEnvironmentIds(_environments, appId, environmentNames));
  }

  Future<void> _saveShownEnvironments(String appId, List<String> envIds) async {
    final envs = await _userStateServiceApi.saveHiddenEnvironments(
        appId,
        HiddenEnvironments(
          noneSelected: envIds.isEmpty,
          environmentIds: envIds,
        ));

    // another application is showing now, so this one's selection isn't for this page
    if (appId != applicationId) {
      return;
    }

    // a newer selection is about to be saved: showing this one would only make the page flicker back to it
    if (_shownEnvironmentsSaver.hasPending(appId)) {
      return;
    }

    _shownEnvironmentsSource.add(envs.environmentIds);
    _hiddenEnvironmentSource.add(envs);

    _updateSelectedEnvironmentNames(envs);
  }

  void clearAppFeatureValuesStream() {
    if (!_appFeatureValues.isClosed) {
      _appFeatureValues.add(null);
    }
  }

  void checkPortfolioIdIsLegit(List<Portfolio> portfolios) {
    if (!portfolios.any((p) => p.id == portfolioId)) {
      //if portfolioId not found in the system - set it to null
      portfolioId = null;
      mrClient.customError(
          messageTitle: 'Provided portfolio ID is not found in the system');
    }
  }

  Future<void> addApplicationsToStream(String? pid) async {
    _currentPid.pause();
    try {
      portfolioId = pid;
      clearAppFeatureValuesStream();

      if (pid != null) {
        List<Application>? appList;
        try {
          appList =
              await _appServiceApi.findApplications(pid, order: SortOrder.ASC);
          if (!_appSearchResultSource.isClosed) {
            _appSearchResultSource.add(appList);
          }
        } catch (e, s) {
          await mrClient.dialogError(e, s);
        }
        if (appList != null && applicationId != null) {
          checkApplicationIdIsLegit(appList);
        }
      }
    } finally {
      _currentPid.resume();
    }
  }

  void checkApplicationIdIsLegit(List<Application> appList) {
    if (!appList.any((app) => app.id == applicationId)) {
      //if applicationId not found in the system - set it to null
      applicationId = null;
    }
  }

  Future<void> createFeature(
      String name,
      String key,
      FeatureValueType featureValueType,
      String featureAlias,
      String featureLink,
      String featureDescription,
      {List<String>? featureFilterIds}) async {
    final feature = CreateFeature(
        name: name,
        valueType: featureValueType,
        key: key,
        alias: featureAlias,
        link: featureLink,
        description: featureDescription,
        featureFilter: featureFilterIds);
    List<Feature> allFeatures = await _featureServiceApi
        .createFeaturesForApplication(applicationId!, feature);

    final feat = allFeatures.firstWhereOrNull((e) => e.key == key);

    if (feat != null) {
      mrClient.streamValley.triggerRocket();
      _publishNewFeatureSource.add(feat);
    }
  }

  Future<void> updateFeature(
      Feature feature,
      String newName,
      String newKey,
      String newFeatureAlias,
      String newFeatureLink,
      String newFeatureDescription,
      {List<String>? featureFilterIds}) async {
    final currentFeature =
        await _featureServiceApi.getFeatureByKey(applicationId!, feature.key);
    final newFeature = currentFeature
      ..name = newName
      ..alias = newFeatureAlias
      ..link = newFeatureLink
      ..description = newFeatureDescription
      ..featureFilter = featureFilterIds
      ..key = newKey;
    await _featureServiceApi.updateFeatureForApplication(
        applicationId!, feature.key, newFeature);
  }

  Future<void> getFeatureIncludingMetadata(Feature feature) async {
    _featureMetadataStream.add(null);
    final currentFeature = await _featureServiceApi
        .getFeatureByKey(applicationId!, feature.key, includeMetaData: true);
    _featureMetadataStream.add(currentFeature);
  }

  Future<void> updateFeatureMetadata(Feature feature, String metaData) async {
    final currentFeature = await _featureServiceApi
        .getFeatureByKey(applicationId!, feature.key, includeMetaData: true);
    final newFeature = currentFeature..metaData = metaData;
    await _featureServiceApi.updateFeatureForApplication(
        applicationId!, feature.key, newFeature);
    await getFeatureIncludingMetadata(newFeature);
  }

  Future<void> deleteFeature(String key) async {
    await _featureServiceApi.deleteFeatureForApplication(applicationId!, key);
    // addAppFeatureValuesToStream();
    mrClient.streamValley.triggerRocket();
  }

  @override
  void dispose() {
    _currentPid.cancel();
    _currentAppId.cancel();
    _currentEnvironmentFilter.cancel();
    _appSearchResultSource.close();
    _featureMetadataStream.close();
    _appFeatureValues.close();
  }

  Future<void> getApplicationFeatureValuesData(
      String appId,
      String searchTerm,
      List<FeatureValueType> featureTypes,
      int rowsPerPage,
      int pageOffset,
      {List<String>? featureFilterIds}) async {
    fhosLogger.fine(
        "started: getApplicationFeatureValuesData with $appId search $searchTerm");
    if (!_hiddenEnvironmentSource.hasValue) {
      return;
    }

    final hiddenEnvs = _hiddenEnvironmentSource.value!;
    var allFeatureValues = await _featureServiceApi
        .findAllFeatureAndFeatureValuesForEnvironmentsByApplication(appId,
            max: rowsPerPage,
            page: pageOffset,
            filter: searchTerm,
            featureTypes: featureTypes,
            featureFilter: featureFilterIds,
            environmentIds: (hiddenEnvs.environmentIds.isEmpty &&
                    (hiddenEnvs.noneSelected != true))
                ? null
                : hiddenEnvs.environmentIds);

    _appFeatureValues
        .add(CollectedFeatureTableData(allFeatureValues, _environments));
    // set current values
    searchFieldTerm = searchTerm;
    totalFeatures = allFeatureValues.maxFeatures;
    currentPageIndex = pageOffset;
    selectedFeatureTypesByUser = featureTypes;
    selectedFeatureFilterIdsByUser = featureFilterIds ?? [];
    currentRowsPerPage = rowsPerPage;
    prefs.saveInt(_rppKey(appId), rowsPerPage);
    prefs.saveInt(_pageKey(appId), pageOffset);
    fhosLogger.fine(
        "finished: getApplicationFeatureValuesData with $appId search $searchTerm");
  }

  Future<void> updateApplicationFeatureValuesStream() async {
    await getApplicationFeatureValuesData(applicationId!, searchFieldTerm,
        selectedFeatureTypesByUser, currentRowsPerPage, currentPageIndex,
        featureFilterIds: selectedFeatureFilterIdsByUser);
  }

  EditingFeatureValueBloc perFeatureStateTrackingBloc(
      Feature feature,
      FeatureValue featureValue,
      EnvironmentFeatureValues environmentFeatureValue) {
    return EditingFeatureValueBloc(
        applicationId!,
        feature,
        featureValue,
        environmentFeatureValue,
        this,
        _appFeatureValues.value!.applicationFeatureValues);
  }

  Future<Feature>? loadFreshFeature(String featureKey) async {
    return _featureServiceApi.getFeatureByKey(applicationId!, featureKey, includeFilters: true);
  }
}
