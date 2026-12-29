import 'dart:async';
import 'dart:convert';
import 'dart:math';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/mr_client_aware.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:collection/collection.dart';
import 'package:rxdart/rxdart.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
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

/// Group strategy details for the dashboard hover cards, keyed by feature
/// group id, plus the ids whose details are still being fetched.
class GroupStrategyDetails {
  final Map<String, GroupRolloutStrategy> strategies;
  final Set<String> loading;

  const GroupStrategyDetails(
      {this.strategies = const {}, this.loading = const {}});
}

class CollectedFeatureTableData {
  final ApplicationFeatureValues applicationFeatureValues;
  final List<Environment> availableEnvironments;

  /// the page these are, counted from 0, and how many features a page has
  final int page;
  final int rowsPerPage;

  /// what these are narrowed to
  final FeaturesTableView view;

  CollectedFeatureTableData(
      this.applicationFeatureValues, this.availableEnvironments,
      {this.page = 0,
      this.rowsPerPage = 5,
      this.view = const FeaturesTableView()});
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
  late PortfolioRolloutStrategyServiceApi _portfolioRolloutStrategyServiceApi;
  late FeatureGroupServiceApi _featureGroupServiceApi;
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
  bool includeArchived = false;
  bool sortDescending = false;

  final _hiddenEnvironmentSource = BehaviorSubject<HiddenEnvironments?>();
  Stream<List<Application>?> get applications => _appSearchResultSource.stream;

  final _shownEnvironmentsSource = BehaviorSubject<List<String>>.seeded([]);

  Stream<List<String>> get shownEnvironmentsStream =>
      _shownEnvironmentsSource.stream;

  // feature-id, environments for feature

  final _environments = <Environment>[];

  // strategy-id -> shared strategy definition, so the dashboard can show the
  // rules of application / portfolio strategies (feature values only carry
  // a reference to them)
  var _applicationStrategies = <String, ApplicationRolloutStrategy>{};
  var _portfolioStrategies = <String, PortfolioRolloutStrategy>{};

  ApplicationRolloutStrategy? applicationStrategy(String strategyId) =>
      _applicationStrategies[strategyId];

  PortfolioRolloutStrategy? portfolioStrategy(String strategyId) =>
      _portfolioStrategies[strategyId];

  // feature-group-id -> the group's strategy, for group strategy tooltips.
  // Loaded after the table is shown so it doesn't hold up the table, hence a
  // stream the group cells listen to.
  final _groupStrategiesSource = BehaviorSubject<GroupStrategyDetails>.seeded(
      const GroupStrategyDetails());
  int _groupStrategiesLoadGeneration = 0;

  Stream<GroupStrategyDetails> get groupStrategiesStream =>
      _groupStrategiesSource.stream;

  GroupStrategyDetails get groupStrategies => _groupStrategiesSource.value;

  // the live scheduled rollout that covers each feature value on the page, by the feature value's id. Loaded after the
  // table is shown, as what is in the groups is.
  final _rolloutsSource =
      BehaviorSubject<Map<String, ScheduledRollout>>.seeded(const {});
  int _rolloutsLoadGeneration = 0;

  Stream<Map<String, ScheduledRollout>> get rolloutsStream =>
      _rolloutsSource.stream;

  Map<String, ScheduledRollout> get rollouts => _rolloutsSource.value;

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

  /// [view] is what the address of the page asks for, of [viewApplicationId] if it says. If that is nothing, the table
  /// is as it was last shown.
  PerApplicationFeaturesBloc(this._mrClient,
      {FeaturesTableView view = const FeaturesTableView(),
      String? viewApplicationId}) {
    if (view != const FeaturesTableView()) {
      _asked = (view: view, applicationId: viewApplicationId);
      _setView(view);
    }
    _appServiceApi = ApplicationServiceApi(_mrClient.apiClient);
    _featureServiceApi = FeatureServiceApi(_mrClient.apiClient);
    _userStateServiceApi = UserStateServiceApi(_mrClient.apiClient);
    _rolloutStrategyServiceApi =
        ApplicationRolloutStrategyServiceApi(_mrClient.apiClient);
    _portfolioRolloutStrategyServiceApi =
        PortfolioRolloutStrategyServiceApi(_mrClient.apiClient);
    _featureGroupServiceApi = FeatureGroupServiceApi(_mrClient.apiClient);
    _environmentServiceApi = EnvironmentServiceApi(_mrClient.apiClient);

    _currentPid = _mrClient.streamValley.currentPortfolioIdStream
        .listen(addApplicationsToStream);

    _currentEnvironmentFilter =
        _hiddenEnvironmentSource.listen(hiddenEnvironmentChanged);

    _currentAppId = _mrClient.streamValley.currentAppIdStream.listen(setAppId);
  }

  Future<void> hiddenEnvironmentChanged(HiddenEnvironments? env) async {
    // a refresh loads the table itself for the environments it read. Any others came from switching application or
    // choosing environments, which load it even while a refresh runs
    if (env != null && !identical(env, _refreshedEnvironments)) {
      await getApplicationFeatureValuesData(applicationId!, searchFieldTerm,
          selectedFeatureTypesByUser, currentRowsPerPage, currentPageIndex,
          featureFilterIds: selectedFeatureFilterIdsByUser);
    }
  }

  Future<void> updateHiddenEnvironments() async {
    final selection = _applicationSelection;
    final request = ++_shownRequested;
    HiddenEnvironments envs =
        await _userStateServiceApi.getHiddenEnvironments(applicationId!);
    if (selection != _applicationSelection || request < _shownAnswered) {
      return; // another application was picked, or this was read before what is shown now
    }

    _shownAnswered = request;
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
    final selection = _applicationSelection;
    final request = ++_environmentsRequested;
    final envs = await _environmentServiceApi.findEnvironments(applicationId!);
    if (selection != _applicationSelection) {
      return; // an application was picked meanwhile, and is loading its own
    }
    if (request < _environmentsAnswered) {
      return; // asked for before the ones it has now
    }
    _environmentsAnswered = request;
    _environments.clear();
    _environments.addAll(envs);
  }

  String _rppKey(String appId) => 'features_rpp_$appId';
  String _pageKey(String appId) => 'features_page_$appId';

  // what the table was narrowed to when that page of it was shown
  String _pageViewKey(String appId) => 'features_page_view_$appId';

  static String _written(FeaturesTableView view) =>
      jsonEncode(view.toParams(null));

  Future<void> setAppId(String? appId) async {
    _currentAppId
        .pause(); // as we are async, we tell the subscription to not let any other requests thru
    try {
      _log.fine("setAppId: $appId");
      applicationId = appId;
      _applicationPicked();
      final selection = _applicationSelection;
      _tableLoadGeneration++; // a load still running was for the filters cleared here
      // the filters belong to the portfolio, so the ones the page was opened with are for its first application only
      if (_applicationShown) {
        selectedFeatureFilterIdsByUser = [];
      }
      if (applicationId != null) {
        _restoreView(applicationId!);
        _applicationShown = true;
        currentRowsPerPage = (await prefs.getInt(_rppKey(appId!))) ?? 5;
        final page = (await prefs.getInt(_pageKey(appId))) ?? 0;
        final pageOf = await prefs.getString(_pageViewKey(appId)) ??
            _written(const FeaturesTableView());
        // a page of other features says nothing about where to start in these
        currentPageIndex = pageOf == _written(view) ? page : 0;
        // it wasn't one of the portfolio's, or the page was left
        if (selection != _applicationSelection) return;
        await fetchEnvironmentsAvailableToApp();
        if (selection != _applicationSelection) return;
        await updateHiddenEnvironments();
      }
    } finally {
      _currentAppId.resume();
    }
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

    // the names are those of the table on the page, which a refresh may already have newer environments than
    final table = _appFeatureValues.valueOrNull;
    if (table != null &&
        table.applicationFeatureValues.applicationId != appId) {
      return Future.value(); // chosen for the application being left
    }
    final known = _environments.map((e) => e.id).toSet();
    final shown = (table?.availableEnvironments ?? _environments)
        .where((e) => known.contains(e.id))
        .toList();

    // which application, and which of its environments, are taken now: by the time a queued save runs, another
    // application (with environments of the same names) may be showing
    return _shownEnvironmentsSaver.run(
        appId, shownEnvironmentIds(shown, appId, environmentNames));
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

    _shownAnswered = ++_shownRequested; // whatever is still being read may be from before this save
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
      // the same one can be loaded again, which doesn't load its application's table again
      if (pid != portfolioId) {
        clearAppFeatureValuesStream();
      }
      portfolioId = pid;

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
      _applicationPicked();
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

  /// Restores (unarchives) a previously archived feature.
  ///
  /// The backend locates the archived feature by its [Feature.id] (its key has
  /// been rewritten with an archive marker, so it can't be found by key), then
  /// renames it back to the supplied [Feature.key]. This requires:
  ///   * the archived feature's `id` (carried on the row from the
  ///     includeArchived listing),
  ///   * `includeArchived: true` so the archived row is in scope, and
  ///   * `unarchiveFeature: true` to clear the archive marker.
  ///
  /// Throws an [ApiException] with code 409 if a live feature with the same
  /// name already exists.
  Future<void> unarchiveFeature(Feature feature) async {
    await _featureServiceApi.updateFeatureForApplicationOnFeature(
        applicationId!, feature,
        includeArchived: true, unarchiveFeature: true);
    mrClient.streamValley.triggerRocket();
  }

  @override
  void dispose() {
    // what is still loading has nowhere to be shown, nor its errors
    _applicationSelection++;
    _tableLoadGeneration++;
    _currentPid.cancel();
    _currentAppId.cancel();
    _currentEnvironmentFilter.cancel();
    _appSearchResultSource.close();
    _featureMetadataStream.close();
    _groupStrategiesSource.close();
    _rolloutsSource.close();
    _appFeatureValues.close();
    _refreshing.close();
    _viewReplaced.close();
  }

  Future<void> getApplicationFeatureValuesData(String appId, String searchTerm,
      List<FeatureValueType> featureTypes, int rowsPerPage, int pageOffset,
      {List<String>? featureFilterIds}) async {
    fhosLogger.fine(
        "started: getApplicationFeatureValuesData with $appId search $searchTerm");
    if (!_hiddenEnvironmentSource.hasValue) {
      return;
    }

    // what was asked for, straight away: a refresh started or still running meanwhile loads the table for it too
    final generation = ++_tableLoadGeneration;
    searchFieldTerm = searchTerm;
    currentPageIndex = pageOffset;
    selectedFeatureTypesByUser = featureTypes;
    selectedFeatureFilterIdsByUser = featureFilterIds ?? [];
    currentRowsPerPage = rowsPerPage;
    _loadFailed = false;
    final asked = view;

    final hiddenEnvs = _hiddenEnvironmentSource.value!;
    final sharedStrategies = _loadSharedStrategies(appId);
    final ApplicationFeatureValues allFeatureValues;
    try {
      allFeatureValues = await _featureServiceApi
          .findAllFeatureAndFeatureValuesForEnvironmentsByApplication(appId,
              max: rowsPerPage,
              page: pageOffset,
              filter: searchTerm,
              featureTypes: featureTypes,
              featureFilter: featureFilterIds,
              includeArchived: includeArchived,
              sortOrder: sortDescending ? SortOrder.DESC : null,
              environmentIds: (hiddenEnvs.environmentIds.isEmpty &&
                      (hiddenEnvs.noneSelected != true))
                  ? null
                  : hiddenEnvs.environmentIds);
    } catch (e, s) {
      if (generation != _tableLoadGeneration || appId != applicationId) {
        _log.fine("a load of $appId failed after another took over", e, s);
        return;
      }
      // the table stays as it was, so what says how it is narrowed goes back to that
      _loadFailed = true;
      // nor is it for the next application
      final failed = _asked;
      if (failed != null && failed.applicationId == null) {
        _asked = (view: failed.view, applicationId: appId);
      }
      final shown = _appFeatureValues.valueOrNull;
      if (shown != null) _appFeatureValues.add(shown);
      rethrow;
    }

    final (applicationStrategies, portfolioStrategies) = await sharedStrategies;

    // a later load, or another application, has taken over the table
    if (generation != _tableLoadGeneration || appId != applicationId) {
      return;
    }

    // someone else may have deleted or archived enough features that this page is gone: show the last one there is
    final lastPage =
        max(0, (allFeatureValues.maxFeatures / rowsPerPage).ceil() - 1);
    if (pageOffset > lastPage) {
      return getApplicationFeatureValuesData(
          appId, searchTerm, featureTypes, rowsPerPage, lastPage,
          featureFilterIds: featureFilterIds);
    }

    _applicationStrategies = applicationStrategies;
    _portfolioStrategies = portfolioStrategies;
    // a copy, as the environments change before the table that goes with them has loaded
    _asked = null;
    _appFeatureValues.add(CollectedFeatureTableData(
        allFeatureValues, List.of(_environments),
        page: pageOffset, rowsPerPage: rowsPerPage, view: asked));
    // group strategy details only feed the hover cards, so load them after
    // the table is shown rather than holding it up
    unawaited(_loadGroupStrategies(appId, allFeatureValues));
    unawaited(_loadRollouts(allFeatureValues));
    totalFeatures = allFeatureValues.maxFeatures;
    prefs.saveInt(_rppKey(appId), rowsPerPage);
    prefs.saveInt(_pageKey(appId), pageOffset);
    prefs.saveString(_pageViewKey(appId), _written(asked));
    fhosLogger.fine(
        "finished: getApplicationFeatureValuesData with $appId search $searchTerm");
  }

  /// Loads the application and portfolio strategy definitions used to build
  /// the dashboard tooltips. Failures are logged and ignored, the tooltips
  /// just fall back to having no rule detail.
  Future<
      (
        Map<String, ApplicationRolloutStrategy>,
        Map<String, PortfolioRolloutStrategy>
      )> _loadSharedStrategies(String appId) async {
    final pid = portfolioId;
    final application = <String, ApplicationRolloutStrategy>{};
    final portfolio = <String, PortfolioRolloutStrategy>{};
    await Future.wait([
      _rolloutStrategyServiceApi
          .listApplicationStrategies(appId, includeArchived: true, max: 1000)
          .then((list) {
        application.addEntries(
            list.items.map((i) => MapEntry(i.strategy.id, i.strategy)));
      }).catchError((e) {
        _log.fine("unable to load application strategies for $appId", e);
      }),
      if (pid != null)
        _portfolioRolloutStrategyServiceApi
            .listPortfolioStrategies(pid, includeArchived: true, max: 1000)
            .then((list) {
          portfolio.addEntries(
              list.items.map((i) => MapEntry(i.strategy.id, i.strategy)));
        }).catchError((e) {
          _log.fine("unable to load portfolio strategies for $pid", e);
        }),
    ]);
    return (application, portfolio);
  }

  /// Loads the strategy of each feature group referenced by the feature values
  /// on this page, as feature values only carry the group's name and value.
  /// A group that fails to load keeps the details from the previous load (if
  /// any) and is otherwise shown with no rule detail. Results of a load
  /// superseded by a later one are discarded.
  Future<void> _loadGroupStrategies(
      String appId, ApplicationFeatureValues featureValues) async {
    final generation = ++_groupStrategiesLoadGeneration;
    final groupIds = featureValues.environments
        .expand((env) => env.features)
        .expand(
            (fv) => fv.featureGroupStrategies ?? <ThinGroupRolloutStrategy>[])
        .map((gs) => gs.featureGroupId)
        .nonNulls
        .toSet();

    final previous = _groupStrategiesSource.value.strategies;
    if (groupIds.isNotEmpty && !_groupStrategiesSource.isClosed) {
      // keep showing what we have while these are fetched
      _groupStrategiesSource
          .add(GroupStrategyDetails(strategies: previous, loading: groupIds));
    }

    final loaded = <String, GroupRolloutStrategy>{};
    await Future.wait(groupIds.map((fgId) =>
        _featureGroupServiceApi.getFeatureGroup(appId, fgId).then((group) {
          final strategy = group.strategies?.firstOrNull;
          if (strategy != null) {
            loaded[fgId] = strategy;
          }
        }).catchError((e) {
          _log.fine("unable to load feature group $fgId for $appId", e);
          final last = previous[fgId];
          if (last != null) {
            loaded[fgId] = last;
          }
        })));

    if (generation == _groupStrategiesLoadGeneration &&
        !_groupStrategiesSource.isClosed) {
      _groupStrategiesSource.add(GroupStrategyDetails(strategies: loaded));
    }
  }

  /// Loads the live scheduled rollouts of the environments shown. An environment whose rollouts don't load keeps those
  /// it had, and the results of a load superseded by a later one are discarded.
  Future<void> _loadRollouts(ApplicationFeatureValues featureValues) async {
    final generation = ++_rolloutsLoadGeneration;
    if (!_mrClient.identityProviders.scheduledRolloutsSupported) return;
    final api = ScheduledRolloutServiceApi(_mrClient.apiClient);
    final previous = _rolloutsSource.value;
    final loaded = <String, ScheduledRollout>{};
    await Future.wait([
      for (final environment in featureValues.environments)
        if (environment.roles.isNotEmpty && environment.features.isNotEmpty)
          api.listScheduledRollouts(environment.environmentId).then((list) {
            for (final rollout in list.scheduledRollouts.where(isLive)) {
              for (final covered in rollout.featureValues) {
                loaded[covered.featureValueId] = rollout;
              }
            }
          }).catchError((e) {
            _log.fine(
                "unable to load scheduled rollouts of ${environment.environmentId}",
                e);
            previous.forEach((id, rollout) {
              if (rollout.environmentId == environment.environmentId) {
                loaded[id] = rollout;
              }
            });
          }),
    ]);
    if (generation == _rolloutsLoadGeneration && !_rolloutsSource.isClosed) {
      _rolloutsSource.add(loaded);
    }
  }

  // whether the application showing is being refreshed: a refresh of one that was left doesn't count
  final _refreshing = BehaviorSubject<bool>.seeded(false);

  Stream<bool> get refreshingStream => _refreshing.stream;

  bool get refreshing => _refreshing.value;

  // changes each time an application is picked, even the same one again: what was asked for before is out of date
  int _applicationSelection = 0;

  void _applicationPicked() {
    _applicationSelection++;
    if (!_refreshing.isClosed) {
      _refreshing.add(false);
    }
  }

  // of the requests for the environments that overlap, one asked for earlier never replaces a later one's answer
  int _environmentsRequested = 0;
  int _environmentsAnswered = 0;

  // the same for which environments are shown, where saving a choice counts as the latest request
  int _shownRequested = 0;
  int _shownAnswered = 0;

  // the environments shown, as the latest refresh read them
  HiddenEnvironments? _refreshedEnvironments;

  // of the loads of the table that overlap, only the latest is shown
  int _tableLoadGeneration = 0;

  /// Loads the Features table again from the server, as opening the page does: the application's environments (one
  /// may have been added, renamed or deleted since), which of them this person shows, the shared strategies and the
  /// features and their values, for the search, filters and page already chosen. The table is rebuilt only from what
  /// the server sends, so nothing changed on the page and not saved is kept.
  Future<void> refresh() async {
    final appId = applicationId;
    if (appId == null || refreshing) {
      return;
    }

    _refreshing.add(true);
    final selection = _applicationSelection;
    try {
      await fetchEnvironmentsAvailableToApp();
      final request = ++_shownRequested;
      final envs = await _userStateServiceApi.getHiddenEnvironments(appId);
      if (selection != _applicationSelection) {
        return; // an application was picked meanwhile, and is loading its own
      }
      if (request < _shownAnswered) {
        // others were chosen meanwhile, and may have been saved after these were read
        _updateSelectedEnvironmentNames(_hiddenEnvironmentSource.value!);
      } else {
        _shownAnswered = request;
        _refreshedEnvironments = envs;
        _hiddenEnvironmentSource.add(envs);
        _updateSelectedEnvironmentNames(envs);
      }
      await updateApplicationFeatureValuesStream();
    } catch (e, s) {
      if (selection != _applicationSelection) {
        _log.fine("a refresh of $appId failed after it was left", e, s);
        return;
      }
      await _mrClient.dialogError(e, s);
    } finally {
      if (selection == _applicationSelection) {
        _refreshing.add(false);
      }
    }
  }

  Future<void> updateApplicationFeatureValuesStream() async {
    await getApplicationFeatureValuesData(applicationId!, searchFieldTerm,
        selectedFeatureTypesByUser, currentRowsPerPage, currentPageIndex,
        featureFilterIds: selectedFeatureFilterIdsByUser);
  }

  // What the controls of the table do. Each changes one thing and keeps the rest of what was chosen. All but
  // choosing a page change which features there are, or where they fall, so they start again at the first page.

  Future<void> showPage(int page) => _loadTable(page: page);

  Future<void> showRowsPerPage(int rowsPerPage) =>
      _loadTable(rowsPerPage: rowsPerPage);

  Future<void> searchFor(String term) => _loadTable(searchTerm: term);

  Future<void> filterByFeatureTypes(List<FeatureValueType> types) =>
      _loadTable(featureTypes: types);

  Future<void> filterByFeatureFilters(List<String> ids) =>
      _loadTable(featureFilterIds: ids);

  Future<void> showArchived(bool archived) {
    includeArchived = archived;
    return _loadTable();
  }

  Future<void> sortFeatures({required bool descending}) {
    sortDescending = descending;
    return _loadTable();
  }

  Future<void> _loadTable(
      {int page = 0,
      int? rowsPerPage,
      String? searchTerm,
      List<FeatureValueType>? featureTypes,
      List<String>? featureFilterIds}) async {
    final appId = applicationId;
    if (appId == null) {
      return;
    }
    try {
      await getApplicationFeatureValuesData(
          appId,
          searchTerm ?? searchFieldTerm,
          featureTypes ?? selectedFeatureTypesByUser,
          rowsPerPage ?? currentRowsPerPage,
          page,
          featureFilterIds: featureFilterIds ?? selectedFeatureFilterIdsByUser);
    } catch (e, s) {
      // the table still shows what it did before, which must not pass for what was asked for
      await _mrClient.dialogError(e, s);
    }
  }

  bool _applicationShown = false;

  // a view that was asked for, by the page's address or a link, and has yet to be shown. One with no application is for
  // the first there is a table of
  ({FeaturesTableView view, String? applicationId})? _asked;

  /// Shows [appId] as it was last looked at, unless something else was asked for. When the page opens while the
  /// portfolio is being changed, the application left comes first, so what was asked for stays until there is a table.
  void _restoreView(String appId) {
    final asked = _asked;
    if (asked != null && asked.applicationId == null) return;
    _setView(asked?.applicationId == appId
        ? asked!.view
        : FeaturesTableView.lastOf(appId));
    _viewReplaced.add(null);
  }

  // whether the latest load of the table failed, so that it doesn't show what was asked for
  bool _loadFailed = false;

  /// What the table is narrowed to, or about to be while it loads. After a load that failed it is what the table still
  /// shows, though the next load asks for the rest of [view] too.
  FeaturesTableView get shownView =>
      (_loadFailed ? _appFeatureValues.valueOrNull?.view : null) ?? view;

  /// what the table was last asked to be narrowed to
  FeaturesTableView get view => FeaturesTableView(
      search: searchFieldTerm,
      types: selectedFeatureTypesByUser,
      featureFilterIds: selectedFeatureFilterIdsByUser,
      includeArchived: includeArchived,
      descending: sortDescending);

  void _setView(FeaturesTableView view) {
    searchFieldTerm = view.search;
    selectedFeatureTypesByUser = view.types;
    selectedFeatureFilterIdsByUser = view.featureFilterIds;
    includeArchived = view.includeArchived;
    sortDescending = view.descending;
  }

  final _viewReplaced = PublishSubject<void>();

  /// says when [showView] replaces everything the table is narrowed to, along with a search still being typed
  Stream<void> get viewReplacedStream => _viewReplaced.stream;

  /// Narrows the table to [view], all at once.
  Future<void> showView(FeaturesTableView view) {
    _asked = (view: view, applicationId: applicationId);
    _setView(view);
    _viewReplaced.add(null);
    return _loadTable();
  }

  Future<Feature>? loadFreshFeature(String featureKey) async {
    return _featureServiceApi.getFeatureByKey(applicationId!, featureKey,
        includeFilters: true);
  }
}
