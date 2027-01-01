import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:rxdart/rxdart.dart';

class EditingFeatureValueBloc implements Bloc {
  final Feature feature;
  final String applicationId;
  final String portfolioId;

  late FeatureServiceApi _featureServiceApi;
  late ApplicationRolloutStrategyServiceApi _applicationStrategyServiceApi;
  late PortfolioRolloutStrategyServiceApi _portfolioRolloutStrategyServiceApi;

  final EnvironmentFeatureValues environmentFeatureValue;
  final ManagementRepositoryClientBloc mrClient;
  late String environmentId;
  final FeatureValue featureValue;

  // actually ORIGINAL feature value (before changes)
  late FeatureValue currentFeatureValue;

  late StreamSubscription<FeatureValue> _featureValueStreamSubscription;

  late final BehaviorSubject<List<RolloutStrategy>> _strategySource;

  /// This value's own strategies as they are now, in the order they are checked. [currentFv] says when they change, as it
  /// does for those of the other kinds.
  List<RolloutStrategy> get ownStrategies => _strategySource.value;

  late final BehaviorSubject<List<RolloutStrategyInstance>>
      _applicationStrategySource;
  List<RolloutStrategyInstance> get applicationInstances =>
      _applicationStrategySource.value;
  late final BehaviorSubject<List<RolloutStrategyInstance>>
    _portfolioStrategySource;
  List<RolloutStrategyInstance> get portfolioInstances =>
      _portfolioStrategySource.value;

  final _isFeatureValueUpdatedSource = BehaviorSubject<bool>.seeded(false);
  BehaviorSubject<bool> get isFeatureValueUpdatedStream =>
      _isFeatureValueUpdatedSource;

  final _currentFv = BehaviorSubject<FeatureValue>();
  ValueStream<FeatureValue> get currentFv => _currentFv.stream;

  EditingFeatureValueBloc(
      this.mrClient,
      this.applicationId,
      this.portfolioId,
      this.feature,
      this.featureValue,
      this.environmentFeatureValue) {
    _featureServiceApi =
        FeatureServiceApi(mrClient.apiClient);
    _applicationStrategyServiceApi = ApplicationRolloutStrategyServiceApi(
        mrClient.apiClient);
    _portfolioRolloutStrategyServiceApi = PortfolioRolloutStrategyServiceApi(mrClient.apiClient);
    currentFeatureValue = FeatureValue.fromJson(featureValue
        .toJson()); // keeping original featureValue cached for resets
    _strategySource = BehaviorSubject<List<RolloutStrategy>>.seeded(
        [...currentFeatureValue.rolloutStrategies ?? []]);
    _applicationStrategySource =
        BehaviorSubject<List<RolloutStrategyInstance>>.seeded(
            [...currentFeatureValue.rolloutStrategyInstances ?? []]);
    _portfolioStrategySource =
      BehaviorSubject<List<RolloutStrategyInstance>>.seeded(
        [...currentFeatureValue.portfolioStrategyInstances ?? []]);
    environmentId = environmentFeatureValue.environmentId;
    addFeatureValueToStream(featureValue);
    _featureValueStreamSubscription = _currentFv.listen(featureValueHasChanged);
    loadRules();
  }

  /*
   * This takes the result of the adding of a new strategy and converts it back to a RolloutStrategy
   */
  void addStrategy(EditingRolloutStrategy rs) {
    var strategies = _strategySource.value;

    final index = strategies.indexWhere((s) => s.id == rs.id);
    if (index == -1) {
      dynamic value;

      if (feature.valueType == FeatureValueType.BOOLEAN) {
        value = !(currentFeatureValue.valueBoolean ?? false);
      }

      strategies.add(rs.toRolloutStrategy(value)!);
    } else {
      strategies[index] = rs.toRolloutStrategy(strategies[index].value)!;
    }

    currentFeatureValue.rolloutStrategies = strategies;
    addFeatureValueToStream(currentFeatureValue);
    _strategySource.add(strategies);
  }

  void updateStrategyValue() {
    final strategies = _strategySource.value;
    _strategySource.add(strategies);
    currentFeatureValue.rolloutStrategies = strategies;
    addFeatureValueToStream(currentFeatureValue);
  }

  void updateApplicationStrategyValue() {
    final strategies = _applicationStrategySource.value;
    _applicationStrategySource.add(strategies);
    currentFeatureValue.rolloutStrategyInstances = strategies;
    addFeatureValueToStream(currentFeatureValue);
  }

  void updatePortfolioStrategyValue() {
    final strategies = _portfolioStrategySource.value;
    _portfolioStrategySource.add(strategies);
    currentFeatureValue.portfolioStrategyInstances = strategies;
    addFeatureValueToStream(currentFeatureValue);
  }

  // the editors that hold something that can't be this feature's value, so it isn't in [currentFeatureValue]
  final _invalidEditors = <Object>{};

  /// whether what was typed can be saved
  bool get isValid => _invalidEditors.isEmpty;

  void setEditorValid(Object editor, bool valid) {
    final changed =
        valid ? _invalidEditors.remove(editor) : _invalidEditors.add(editor);
    if (changed && !_isFeatureValueUpdatedSource.isClosed) {
      featureValueHasChanged(currentFeatureValue);
    }
  }

  // the editors that hold something typed that hasn't been passed on yet
  final _typingEditors = <Object>{};

  /// whether something is being typed that [hasUnsavedChanges] doesn't know of yet
  bool get isTyping => _typingEditors.isNotEmpty;

  void setEditorTyping(Object editor, bool typing) =>
      typing ? _typingEditors.add(editor) : _typingEditors.remove(editor);

  void featureValueHasChanged(FeatureValue updatedFeatureValue) {
    if (featureValue != updatedFeatureValue || !isValid) {
      _isFeatureValueUpdatedSource.add(true);
    } else {
      _isFeatureValueUpdatedSource.add(false);
    }
  }

  void removeStrategy(RolloutStrategy rs) {
    // tag it to ensure it has a number so we can remove it
    final strategies = _strategySource.value;
    fhosLogger.fine(
        "removing strategy ${rs.id} from list ${strategies.map((e) => e.id)}");
    strategies.removeWhere((e) => e.id == rs.id);
    updateStrategyValue();
  }

  void removeApplicationStrategy(RolloutStrategyInstance rs) {
    final strategies = _applicationStrategySource.value;
    fhosLogger.fine(
        "removing application strategy ${rs.strategyId} from list ${strategies.map((e) => e.strategyId)}");
    _applicationStrategySource.value
        .removeWhere((e) => e.strategyId == rs.strategyId);
    updateApplicationStrategyValue();
  }

  void removePortfolioStrategy(RolloutStrategyInstance rs) {
    final strategies = _portfolioStrategySource.value;
    fhosLogger.fine("removing portfolio strategy ${rs.strategyId} from list ${strategies.map((e) => e.strategyId)}");
    _portfolioStrategySource.value
        .removeWhere((e) => e.strategyId == rs.strategyId);
    updatePortfolioStrategyValue();
  }

  void updateFeatureValueLockedStatus(bool locked) {
    currentFeatureValue.locked = locked;
    addFeatureValueToStream(currentFeatureValue);
  }

  void updateFeatureValueRetiredStatus(bool? retired) {
    currentFeatureValue.retired = retired ?? false;
    addFeatureValueToStream(currentFeatureValue);
  }

  void updateFeatureValueDefault(dynamic replacementValue) {
    // The backend reads the preferred `value` field first, only falling back to
    // the deprecated typed fields when it is null. If we don't update `value`
    // the change is ignored on save. We also keep the typed field in sync for
    // the table/display which still read them.
    currentFeatureValue.value = replacementValue;
    switch (feature.valueType) {
      case FeatureValueType.BOOLEAN:
        currentFeatureValue.valueBoolean = replacementValue;
        break;
      case FeatureValueType.STRING:
        currentFeatureValue.valueString = replacementValue;
        break;
      case FeatureValueType.NUMBER:
        currentFeatureValue.valueNumber = replacementValue;
        break;
      case FeatureValueType.JSON:
        currentFeatureValue.valueJson = replacementValue;
        break;
    }
    addFeatureValueToStream(currentFeatureValue);
  }

  Future<RolloutStrategyValidationResponse> validationCheck(
          List<RolloutStrategy> customStrategies,
          List<RolloutStrategyInstance> sharedStrategies) =>
      _applicationStrategyServiceApi.validate(
          applicationId,
          RolloutStrategyValidationRequest(
            customStrategies: customStrategies,
            sharedStrategies: sharedStrategies,
          ));

  bool get hasUnsavedChanges => _isFeatureValueUpdatedSource.value;

  void addFeatureValueToStream(FeatureValue fv) {
    // what is typed is only passed on once the typing stops, which can be after the page has been left
    if (!_currentFv.isClosed) _currentFv.add(fv);
  }

  @override
  void dispose() {
    _featureValueStreamSubscription.cancel();
    _currentFv.close();
    _isFeatureValueUpdatedSource.close();
    _strategySource.close();
    _sharedStrategies.close();
    _groupRules.close();
  }

  /// What saving would take away from scheduled rollouts, by removing strategies they change.
  Future<RolloutImpact> rolloutImpact() {
    Set<(ScheduledRolloutTargetType, String?)> strategies(FeatureValue fv) => {
          for (final s in fv.rolloutStrategies ?? <RolloutStrategy>[])
            (ScheduledRolloutTargetType.FV_INLINE, s.id),
          for (final s
              in fv.rolloutStrategyInstances ?? <RolloutStrategyInstance>[])
            (ScheduledRolloutTargetType.FV_APP_LINK, s.strategyId),
          for (final s
              in fv.portfolioStrategyInstances ?? <RolloutStrategyInstance>[])
            (ScheduledRolloutTargetType.FV_PORTFOLIO_LINK, s.strategyId),
        };
    return RolloutImpactChecker(mrClient.apiClient).savingFeatureValue(
        environmentId,
        currentFeatureValue,
        strategies(featureValue).difference(strategies(currentFeatureValue)));
  }

  Future<void> saveFeatureValueUpdates() async {
    await _featureServiceApi.updateAllFeatureValuesByApplicationForKey(
        applicationId, feature.key, [currentFeatureValue]);
  }

  /// the application and portfolio strategies there are to choose from, with their rules
  final _sharedStrategies =
      BehaviorSubject<SharedStrategies>.seeded(const SharedStrategies());
  ValueStream<SharedStrategies> get sharedStrategies =>
      _sharedStrategies.stream;
  bool _readingShared = false;

  /// Reads the application and portfolio strategies that haven't been yet. One of the two can fail on its own, which
  /// the result says, as what a strategy is for can be left out, but not that there are some to choose from.
  ///
  /// With [again] those that have been are too, for what was added since. They stay as they are until then.
  Future<void> loadSharedStrategies({bool again = false}) async {
    final had = _sharedStrategies.value;
    if (_readingShared || (had.loaded && !again)) return;
    _readingShared = true;
    if (!had.loaded) {
      _sharedStrategies.add(SharedStrategies(
          application: had.application,
          portfolio: had.portfolio,
          loading: true));
    }

    Future<List<SharedStrategy>?> read(
        Future<List<SharedStrategy>> Function() strategies) async {
      try {
        return await strategies();
      } catch (e, s) {
        fhosLogger.fine('unable to load shared strategies', e, s);
        return null;
      }
    }

    final (application, portfolio) = await (
      had.application != null && !again
          ? Future.value(had.application)
          : read(() async => [
                for (final item in (await _applicationStrategyServiceApi
                        .listApplicationStrategies(applicationId, max: 1000))
                    .items)
                  SharedStrategy(
                      kind: StrategyTooltipKind.application,
                      id: item.strategy.id,
                      name: item.strategy.name,
                      percentage: item.strategy.percentage,
                      attributes: item.strategy.attributes)
              ]),
      had.portfolio != null && !again
          ? Future.value(had.portfolio)
          : read(() async => [
                for (final item in (await _portfolioRolloutStrategyServiceApi
                        .listPortfolioStrategies(portfolioId, max: 1000))
                    .items)
                  SharedStrategy(
                      kind: StrategyTooltipKind.portfolio,
                      id: item.strategy.id,
                      name: item.strategy.name,
                      percentage: item.strategy.percentage,
                      attributes: item.strategy.attributes)
              ]),
    ).wait;
    _readingShared = false;
    if (_sharedStrategies.isClosed) return;
    _sharedStrategies.add(SharedStrategies(
        application: application ?? had.application,
        portfolio: portfolio ?? had.portfolio));
  }

  /// the strategy of each feature group this value has one from, by the group's id. One that can't be read is left out
  final _groupRules =
      BehaviorSubject<Map<String, GroupRolloutStrategy>>.seeded(const {});
  ValueStream<Map<String, GroupRolloutStrategy>> get groupRules =>
      _groupRules.stream;

  /// Reads who the strategies already on this value are for, as the value only has what they serve.
  Future<void> loadRules() async {
    if (_applicationStrategySource.value.isNotEmpty ||
        _portfolioStrategySource.value.isNotEmpty) {
      unawaited(loadSharedStrategies());
    }
    final groups = {
      for (final s
          in featureValue.featureGroupStrategies ?? <ThinGroupRolloutStrategy>[])
        ?s.featureGroupId
    };
    if (groups.isEmpty) return;
    final api = FeatureGroupServiceApi(mrClient.apiClient);
    final rules = <String, GroupRolloutStrategy>{};
    await Future.wait([
      for (final id in groups)
        () async {
          try {
            final group = await api.getFeatureGroup(applicationId, id);
            final strategy = group.strategies?.firstOrNull;
            if (strategy != null) rules[id] = strategy;
          } catch (e, s) {
            fhosLogger.fine('unable to load feature group $id', e, s);
          }
        }()
    ]);
    if (!_groupRules.isClosed) _groupRules.add(rules);
  }

  /// whether this value has [strategy] already
  bool uses(SharedStrategy strategy) =>
      _instances(strategy.kind).value.any((s) => s.strategyId == strategy.id);

  BehaviorSubject<List<RolloutStrategyInstance>> _instances(
          StrategyTooltipKind kind) =>
      kind == StrategyTooltipKind.application
          ? _applicationStrategySource
          : _portfolioStrategySource;

  /// Adds a shared strategy after the others of its kind. As with a new one, it turns a flag to what it isn't by default.
  void addSharedStrategy(SharedStrategy strategy) {
    if (uses(strategy)) return;
    _instances(strategy.kind).value.add(RolloutStrategyInstance(
        value: feature.valueType == FeatureValueType.BOOLEAN
            ? !(currentFeatureValue.valueBoolean ?? false)
            : null,
        name: strategy.name,
        strategyId: strategy.id));
    _updated(strategy.kind);
  }

  void _updated(StrategyTooltipKind kind) {
    switch (kind) {
      case StrategyTooltipKind.custom:
        updateStrategyValue();
      case StrategyTooltipKind.application:
        updateApplicationStrategyValue();
      case StrategyTooltipKind.portfolio:
        updatePortfolioStrategyValue();
      case StrategyTooltipKind.group:
        break; // set in the feature group
    }
  }

  /// Moves a strategy among those of its kind. [to] is its place once it has been taken out of the list.
  void moveStrategy(StrategyTooltipKind kind, int from, int to) {
    if (kind == StrategyTooltipKind.group) return; // set by the feature groups
    final List<Object> strategies = kind == StrategyTooltipKind.custom
        ? _strategySource.value
        : _instances(kind).value;
    strategies.insert(to, strategies.removeAt(from));
    _updated(kind);
  }
}

/// An application or portfolio strategy, which any feature there can use.
class SharedStrategy {
  final StrategyTooltipKind kind;
  final String id;
  final String name;
  final int? percentage;
  final List<RolloutStrategyAttribute>? attributes;

  const SharedStrategy(
      {required this.kind,
      required this.id,
      required this.name,
      this.percentage,
      this.attributes});
}

/// What has been read of the shared strategies. A list is null until it has been, and if it could not be.
class SharedStrategies {
  final List<SharedStrategy>? application;
  final List<SharedStrategy>? portfolio;
  final bool loading;

  const SharedStrategies(
      {this.application, this.portfolio, this.loading = false});

  bool get loaded => application != null && portfolio != null;

  List<SharedStrategy> get all => [...?application, ...?portfolio];

  SharedStrategy? find(StrategyTooltipKind kind, String id) =>
      all.where((s) => s.kind == kind && s.id == id).firstOrNull;
}
