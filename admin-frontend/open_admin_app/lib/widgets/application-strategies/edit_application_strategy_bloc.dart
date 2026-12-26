import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:openapi_dart_common/openapi.dart';

class EditApplicationStrategyBloc implements Bloc {
  final ManagementRepositoryClientBloc mrBloc;
  String? strId;
  String? appId;
  late ApplicationRolloutStrategyServiceApi
      _applicationRolloutStrategyServiceApi;
  late ApplicationRolloutStrategy applicationRolloutStrategy;
  late RolloutStrategy rolloutStrategy;

  EditApplicationStrategyBloc(this.mrBloc,
      {String? strategyId, required String? applicationId}) {
    strId = strategyId;
    appId = applicationId;
    _applicationRolloutStrategyServiceApi =
        ApplicationRolloutStrategyServiceApi(mrBloc.apiClient);
  }

  @override
  void dispose() {}

  Future<RolloutStrategy> getStrategy(String? strategyId, String? appId) async {
    // String? appId = mrBloc.getCurrentAid();
    if (appId != null && strategyId != null) {
      try {
        applicationRolloutStrategy = await _applicationRolloutStrategyServiceApi
            .getApplicationStrategy(appId, strategyId);
      } catch (e, s) {
        await mrBloc.dialogError(e, s,
            showDetails: false,
            messageTitle:
                "We could not load a strategy you are looking for. Please check the provided URL and try again. ");
      }
      rolloutStrategy = RolloutStrategy(
          id: applicationRolloutStrategy.id,
          name: applicationRolloutStrategy.name,
          percentage: applicationRolloutStrategy.percentage,
          percentageAttributes: applicationRolloutStrategy.percentageAttributes,
          disabled: applicationRolloutStrategy.disabled,
          attributes: applicationRolloutStrategy.attributes);
    }
    return rolloutStrategy;
  }

  Future<void> addStrategy(EditingRolloutStrategy ers) async {
    RolloutStrategy? rs = ers.toRolloutStrategy(null);
    try {
      if (strId == null) {
        var appStrategy = CreateApplicationRolloutStrategy(
            name: rs!.name,
            percentage: rs.percentage,
            percentageAttributes: rs.percentageAttributes,
            attributes: rs.attributes);
        await _applicationRolloutStrategyServiceApi.createApplicationStrategy(
            mrBloc.currentAid!, appStrategy);
      } else {
        UpdateApplicationRolloutStrategy update =
            UpdateApplicationRolloutStrategy(
                name: rs!.name,
                percentage: rs.percentage,
                percentageAttributes: rs.percentageAttributes,
                // left out, it is sent as false, which turns the strategy on
                disabled: rs.disabled,
                attributes: rs.attributes);
        await _applicationRolloutStrategyServiceApi.updateApplicationStrategy(
            mrBloc.currentAid!, ers.id, update);
      }
    } catch (e, s) {
      if (e is ApiException && e.code == 409) {
        await mrBloc.dialogError(e, s,
            messageTitle:
                "Application strategy with name '${rs!.name}' already exists",
            showDetails: false);
      } else {
        await mrBloc.dialogError(e, s);
      }
    }
  }

  Future<RolloutStrategyValidationResponse> validationCheck(
      EditingRolloutStrategy strategy) async {
    var rs = strategy.toRolloutStrategy(null)!;

    List<RolloutStrategy> strategies = [];
    strategies.add(rs);

    return _applicationRolloutStrategyServiceApi.validate(
        mrBloc.currentAid!,
        RolloutStrategyValidationRequest(
          customStrategies: strategies,
          sharedStrategies: <RolloutStrategyInstance>[],
        ));
  }
}
