import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

final _log = Logger('feature-value-page');

/// A feature with its value in each of the application's environments, in their order.
class FeatureValuePage {
  final Application application;
  final Feature feature;
  final List<EnvironmentFeatureValues> environments;
  final Set<String> productionEnvironmentIds;

  FeatureValuePage(this.application, this.feature, this.environments,
      this.productionEnvironmentIds);

  EnvironmentFeatureValues? environment(String id) =>
      environments.firstWhereOrNull((e) => e.environmentId == id);

  /// null where the person has no access to the environment
  FeatureValue? value(EnvironmentFeatureValues environment) => environment
          .roles.isEmpty
      ? null
      : environment.features.firstWhereOrNull((fv) => fv.key == feature.key);
}

/// Loads what the page editing a feature's value shows from what is in its address alone, as it may have been opened
/// from a link, by someone last looking at another portfolio.
class FeatureValuePageBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;
  final String applicationId;
  final String featureKey;

  /// null in the stream when there is no such feature, or none they may see
  final _page = BehaviorSubject<FeatureValuePage?>();
  Stream<FeatureValuePage?> get page => _page.stream;

  StreamSubscription<String?>? _portfolioIds;
  bool _disposed = false;

  /// how long to wait for the portfolios, and the one last looked at, when the app has only just started
  static Duration portfolioWait = const Duration(seconds: 10);

  FeatureValuePageBloc(this.mrClient, this.applicationId, this.featureKey) {
    load();
  }

  Future<void> load() async {
    final api = mrClient.apiClient;
    try {
      final (application, values, environments) = await (
        ApplicationServiceApi(api).getApplication(applicationId),
        // the values as the table shows them, so with every kind of strategy. The filter also finds features whose
        // key or name only contains this one
        FeatureServiceApi(api)
            .findAllFeatureAndFeatureValuesForEnvironmentsByApplication(
                applicationId,
                filter: featureKey,
                max: 10000),
        EnvironmentServiceApi(api).findEnvironments(applicationId),
      ).wait;
      if (_disposed) return;

      final feature =
          values.features.firstWhereOrNull((f) => f.key == featureKey);
      _page.add(feature == null
          ? null
          : FeatureValuePage(
              application,
              feature,
              values.environments,
              environments
                  .where((e) => e.production == true)
                  .map((e) => e.id)
                  .toSet()));
      if (feature != null) unawaited(_showItsPortfolio(application));
    } catch (e, s) {
      if (_disposed) return;
      _page.add(null);
      final cause =
          e is ParallelWaitError ? _firstError(e.errors) ?? e : e;
      // the page itself says that it could not be found
      if (cause is ApiException && const [403, 404].contains(cause.code)) {
        _log.fine('no feature value $featureKey in $applicationId', e, s);
      } else {
        await mrClient.dialogError(cause, s);
      }
    }
  }

  static Object? _firstError(Object? errors) {
    if (errors is (AsyncError?, AsyncError?, AsyncError?)) {
      return (errors.$1 ?? errors.$2 ?? errors.$3)?.error;
    }
    return null;
  }

  /// Makes the feature's portfolio and application the current ones, for the menu and the page gone back to, then
  /// leaves this page if the person picks another portfolio.
  Future<void> _showItsPortfolio(Application application) async {
    final portfolioId = application.portfolioId;
    final streams = mrClient.streamValley;
    if (portfolioId == null) return;
    try {
      // when the app has only just started it is still choosing the portfolio last looked at
      final current = await streams.currentPortfolioIdStream
          .firstWhere((id) => id != null)
          .timeout(portfolioWait);
      if (_disposed) return;

      if (current == portfolioId) {
        if (mrClient.currentAid != applicationId) {
          mrClient.setCurrentAid(applicationId);
        }
      } else {
        // switching portfolio picks this application, if it is the one remembered
        await prefs.setCurrentApplicationId(applicationId);
        if (_disposed) return;
        mrClient.setCurrentPid(portfolioId);
        await streams.currentPortfolioIdStream
            .firstWhere((id) => id == portfolioId)
            .timeout(portfolioWait);
      }
      if (_disposed) return;
      _portfolioIds = streams.currentPortfolioIdStream
          .where((id) => id != null && id != portfolioId)
          .listen((_) => backToFeatures());
    } on TimeoutException catch (e, s) {
      _log.warning('could not show portfolio $portfolioId', e, s);
    }
  }

  EditingFeatureValueBloc editor(FeatureValuePage page,
          EnvironmentFeatureValues environment, FeatureValue value) =>
      EditingFeatureValueBloc(
          mrClient,
          applicationId,
          page.application.portfolioId ?? mrClient.currentPid ?? '',
          page.feature,
          value,
          environment);

  void backToFeatures() => showFeatures(applicationId);

  @override
  void dispose() {
    _disposed = true;
    _portfolioIds?.cancel();
    _page.close();
  }
}
