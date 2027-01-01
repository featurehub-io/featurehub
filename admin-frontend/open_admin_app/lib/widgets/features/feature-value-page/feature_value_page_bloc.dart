import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:logging/logging.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/config/route_names.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:rxdart/rxdart.dart';

final _log = Logger('feature-value-page');

/// Who changed a value last, and when.
typedef FeatureValueUpdate = ({String who, DateTime at});

/// A feature with its value in each of the application's environments, in their order.
class FeatureValuePage {
  final Application application;
  final Feature feature;
  final List<EnvironmentFeatureValues> environments;

  /// the policy of each environment that has one, by the environment's id
  final Map<String, EnvironmentPolicy> policies;

  /// who changed each value last, and when, by the environment's id
  final Map<String, FeatureValueUpdate> updates;

  FeatureValuePage(this.application, this.feature, this.environments,
      this.policies, this.updates);

  EnvironmentFeatureValues? environment(String id) =>
      environments.firstWhereOrNull((e) => e.environmentId == id);

  bool hasAccess(EnvironmentFeatureValues environment) =>
      environment.roles.isNotEmpty;

  /// null where the person has no access to the environment, or the feature has no value in it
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

  FeatureValuePageBloc(this.mrClient, this.applicationId, this.featureKey) {
    load();
  }

  /// What is saved now, or null when there is no such feature, or none they may see.
  Future<FeatureValuePage?> read() async {
    final api = mrClient.apiClient;
    final (application, (feature, values), environments, updates) = await (
      ApplicationServiceApi(api).getApplication(applicationId),
      _findFeature(FeatureServiceApi(api)),
      EnvironmentServiceApi(api).findEnvironments(applicationId),
      _updates(FeatureServiceApi(api)),
    ).wait;
    return feature == null
        ? null
        : FeatureValuePage(
            application,
            feature,
            values.environments,
            {
              for (final e in environments) e.id: ?e.policy
            },
            updates);
  }

  /// The values as the table shows them don't say who changed them, so this is asked for on its own. The page does
  /// without it if it can't be read.
  Future<Map<String, FeatureValueUpdate>> _updates(FeatureServiceApi api) async {
    try {
      final values = await api.getAllFeatureValuesByApplicationForKey(
          applicationId, featureKey);
      return {
        for (final v in values)
          if ((v.featureValue?.whoUpdated?.name, v.featureValue?.whenUpdated)
              case (final who?, final at?))
            v.environment.id: (who: who, at: at)
      };
    } catch (e, s) {
      _log.fine('could not read who changed $featureKey', e, s);
      return {};
    }
  }

  Future<void> load() async {
    try {
      final page = await read();
      if (_disposed) return;

      _page.add(page);
      if (page != null && _portfolioIds == null) {
        _showItsPortfolio(page.application);
      }
    } catch (e, s) {
      if (_disposed) return;
      _page.add(null);
      final cause = _cause(e);
      // the page itself says that it could not be found
      if (_isGone(cause)) {
        _log.fine('no feature value $featureKey in $applicationId', e, s);
      } else {
        await mrClient.dialogError(cause, s);
      }
    }
  }

  /// Reads what is shown already again. That it can't be read is thrown, rather than shown as if it isn't there.
  Future<void> reload() async {
    FeatureValuePage? page;
    try {
      page = await read();
    } catch (e) {
      final cause = _cause(e);
      if (!_isGone(cause)) throw cause;
    }
    if (!_disposed) _page.add(page);
  }

  static Object _cause(Object e) =>
      e is ParallelWaitError ? _firstError(e.errors) ?? e : e;

  /// it isn't there, or they may not see it
  static bool _isGone(Object cause) =>
      cause is ApiException && const [403, 404].contains(cause.code);

  /// The feature and its values, as the table shows them, so with every kind of strategy. The filter also finds
  /// features whose key or name only contains this one, which can take more than one page.
  Future<(Feature?, ApplicationFeatureValues)> _findFeature(
      FeatureServiceApi api) async {
    var seen = 0;
    for (var page = 0;; page++) {
      final values = await api
          .findAllFeatureAndFeatureValuesForEnvironmentsByApplication(
              applicationId,
              filter: featureKey,
              max: 10000,
              page: page);
      final feature =
          values.features.firstWhereOrNull((f) => f.key == featureKey);
      seen += values.features.length;
      if (feature != null ||
          values.features.isEmpty ||
          seen >= values.maxFeatures) {
        return (feature, values);
      }
    }
  }

  static Object? _firstError(Object? errors) {
    if (errors is (AsyncError?, AsyncError?, AsyncError?, AsyncError?)) {
      return (errors.$1 ?? errors.$2 ?? errors.$3 ?? errors.$4)?.error;
    }
    return null;
  }

  /// Makes the feature's portfolio and application the current ones, for the menu and the page gone back to, then
  /// leaves this page if the person picks another portfolio.
  void _showItsPortfolio(Application application) {
    final portfolioId = application.portfolioId;
    if (portfolioId == null) return;
    var selected = false;
    var shown = false;
    // when the app has only just started there is none yet, for however long it takes to choose the one last looked at
    _portfolioIds = mrClient.streamValley.currentPortfolioIdStream
        .where((id) => id != null)
        .distinct()
        .listen((id) async {
      if (id == portfolioId) {
        if (!selected && !shown && mrClient.currentAid != applicationId) {
          mrClient.setCurrentAid(applicationId);
        }
        shown = true;
      } else if (shown) {
        // with nothing kept of how the table was narrowed, as the filters belong to the portfolio being left
        final left = await ManagementRepositoryClientBloc.router
            .navigateTo(routeNameFeatureDashboard);
        if (!left && !_disposed) await _select(portfolioId);
      } else if (!selected) {
        selected = true;
        await _select(portfolioId);
      }
    });
  }

  Future<void> _select(String portfolioId) async {
    // switching portfolio picks this application, if it is the one remembered
    await prefs.setCurrentApplicationId(applicationId);
    if (!_disposed) mrClient.setCurrentPid(portfolioId);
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
