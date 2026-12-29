import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_impact.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:rxdart/rxdart.dart';

class EditingFeatureValueBloc implements Bloc {
  final Feature feature;
  final String applicationId;
  final String portfolioId;

  late FeatureServiceApi _featureServiceApi;
  late FeatureHistoryServiceApi _featureHistoryServiceApi;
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
  Stream<List<RolloutStrategy>> get strategies => _strategySource.stream;

  late final BehaviorSubject<List<RolloutStrategyInstance>>
      _applicationStrategySource;
  Stream<List<RolloutStrategyInstance>> get applicationStrategies =>
      _applicationStrategySource
          .stream; // should it be ApplicationRolloutStrategy type?
  late final BehaviorSubject<List<RolloutStrategyInstance>>
    _portfolioStrategySource;

  Stream<List<RolloutStrategyInstance>> get portfolioStrategies =>
    _portfolioStrategySource.stream;

  late final BehaviorSubject<List<ListApplicationRolloutStrategyItem>>
      _availableApplicationStrategiesSource;
  Stream<List<ListApplicationRolloutStrategyItem>>
      get availableApplicationStrategies =>
          _availableApplicationStrategiesSource.stream;

  late final BehaviorSubject<List<ListPortfolioRolloutStrategyItem>>
    _availablePortfolioStrategiesSource;
  Stream<List<ListPortfolioRolloutStrategyItem>>
  get availablePortfolioStrategies =>
      _availablePortfolioStrategiesSource.stream;

  final _isFeatureValueUpdatedSource = BehaviorSubject<bool>.seeded(false);
  BehaviorSubject<bool> get isFeatureValueUpdatedStream =>
      _isFeatureValueUpdatedSource;

  final _currentFv = BehaviorSubject<FeatureValue>();
  ValueStream<FeatureValue> get currentFv => _currentFv.stream;

  final _featureHistoryListSource = BehaviorSubject<FeatureHistoryItem?>();
  ValueStream<FeatureHistoryItem?> get featureHistoryListSource => _featureHistoryListSource.stream;

  EditingFeatureValueBloc(
      this.mrClient,
      this.applicationId,
      this.portfolioId,
      this.feature,
      this.featureValue,
      this.environmentFeatureValue) {
    _featureServiceApi =
        FeatureServiceApi(mrClient.apiClient);
    _featureHistoryServiceApi =
        FeatureHistoryServiceApi(mrClient.apiClient);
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
    _availableApplicationStrategiesSource =
        BehaviorSubject<List<ListApplicationRolloutStrategyItem>>.seeded([]);
    _portfolioStrategySource =
      BehaviorSubject<List<RolloutStrategyInstance>>.seeded(
        [...currentFeatureValue.portfolioStrategyInstances ?? []]);
    _availablePortfolioStrategiesSource =
      BehaviorSubject<List<ListPortfolioRolloutStrategyItem>>.seeded([]);

    environmentId = environmentFeatureValue.environmentId;
    addFeatureValueToStream(featureValue);
    _featureValueStreamSubscription = _currentFv.listen(featureValueHasChanged);
  }

  String? _selectedStrategyIdToAdd;

  set selectedStrategyToAdd(String? selectedStrategyToAdd) {
    _selectedStrategyIdToAdd = selectedStrategyToAdd;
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
        value = !(featureValue.valueBoolean ?? false);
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
    _featureHistoryListSource.close();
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

  Future<void> getHistory() async {
    var featureHistory = await _featureHistoryServiceApi.listFeatureHistory(
        applicationId,
        order: FeatureHistoryOrder.desc,
        environmentIds: [environmentId],
        featureIds: [feature.id!],
        max: 20); //showing last 20
    if (!_featureHistoryListSource.isClosed) {
      _featureHistoryListSource.add(featureHistory.items.firstOrNull);
    }
  }

  Future<void> getApplicationStrategies() async {
    var appStrategiesList = await _applicationStrategyServiceApi
        .listApplicationStrategies(applicationId, max: 1000);
    _availableApplicationStrategiesSource.add(appStrategiesList.items);
  }

  void clearHistory() {
    _featureHistoryListSource.add(null);
  }

  void addApplicationStrategy() {
    if (_selectedStrategyIdToAdd != null) {
      final strategyList = _availableApplicationStrategiesSource.value;

      ListApplicationRolloutStrategyItem ars = strategyList.firstWhere(
          (strategy) => strategy.strategy.id == _selectedStrategyIdToAdd!);
      var currentApplicationStrategies = _applicationStrategySource.value;
      if (!currentApplicationStrategies.any(
          (strategy) => strategy.strategyId == _selectedStrategyIdToAdd!)) {
        var rolloutStrategy = RolloutStrategyInstance(
            value: feature.valueType == FeatureValueType.BOOLEAN ? false : null,
            name: ars.strategy.name,
            strategyId: ars.strategy.id);
        currentApplicationStrategies.add(rolloutStrategy);
        _applicationStrategySource.add(currentApplicationStrategies);
        updateApplicationStrategyValue();
      }
    }
  }

  Future<void> getPortfolioStrategies() async {
    final pStrategiesList = await _portfolioRolloutStrategyServiceApi.listPortfolioStrategies(portfolioId, max: 1000);
    _availablePortfolioStrategiesSource.add(pStrategiesList.items);
  }

  void addPortfolioStrategy() {
    if (_selectedStrategyIdToAdd != null) {
      final currentPortfolioStrategies = _portfolioStrategySource.value;
      if (!currentPortfolioStrategies.any((strategy) => strategy.strategyId == _selectedStrategyIdToAdd)) {
        final strategyList = _availablePortfolioStrategiesSource.value;
        final ars = strategyList.firstWhere((strategy) => strategy.strategy.id == _selectedStrategyIdToAdd);
        final rs = RolloutStrategyInstance(
            strategyId: ars.strategy.id,
            value: feature.valueType == FeatureValueType.BOOLEAN ? false : null,
            name: ars.strategy.name);
        currentPortfolioStrategies.add(rs);
        _portfolioStrategySource.add(currentPortfolioStrategies);
        updatePortfolioStrategyValue();
      }
    }
  }
}
