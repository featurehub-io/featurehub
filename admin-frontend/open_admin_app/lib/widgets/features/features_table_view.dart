import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/config/route_names.dart';

/// What the features table is narrowed to. It is kept in the page's address, so that it survives going to a feature
/// value and back, a reload and a copied link.
class FeaturesTableView {
  final String search;
  final List<FeatureValueType> types;
  final List<String> featureFilterIds;
  final bool includeArchived;

  /// Z to A
  final bool descending;

  const FeaturesTableView(
      {this.search = '',
      this.types = const [],
      this.featureFilterIds = const [],
      this.includeArchived = false,
      this.descending = false});

  FeaturesTableView.fromParams(Map<String, List<String>> params)
      : search = params['search']?.firstOrNull ?? '',
        types = _split(params['types'])
            .map((name) => FeatureValueType.values
                .firstWhereOrNull((t) => t.name == name))
            .nonNulls
            .toList(),
        featureFilterIds = _split(params['filters']),
        includeArchived = params['archived']?.firstOrNull == 'true',
        descending = params['sort']?.firstOrNull == 'desc';

  // several are written as one, separated by commas
  static List<String> _split(List<String>? values) => (values ?? [])
      .expand((v) => v.split(','))
      .where((v) => v.isNotEmpty)
      .toList();

  Map<String, List<String>> toParams() => {
        if (search.isNotEmpty) 'search': [search],
        if (types.isNotEmpty) 'types': types.map((t) => t.name!).toList(),
        if (featureFilterIds.isNotEmpty) 'filters': featureFilterIds,
        if (includeArchived) 'archived': ['true'],
        if (descending) 'sort': ['desc'],
      };

  @override
  bool operator ==(Object other) =>
      other is FeaturesTableView &&
      search == other.search &&
      includeArchived == other.includeArchived &&
      descending == other.descending &&
      const ListEquality().equals(types, other.types) &&
      const ListEquality().equals(featureFilterIds, other.featureFilterIds);

  @override
  int get hashCode => Object.hash(search, includeArchived, descending,
      Object.hashAll(types), Object.hashAll(featureFilterIds));

  // the view last shown, and of which application, to go back to
  static String? _lastApplicationId;
  static FeaturesTableView _last = const FeaturesTableView();

  static void shown(String? applicationId, FeaturesTableView view) {
    _lastApplicationId = applicationId;
    _last = view;
  }

  /// as it was last shown for the application. The filters belong to a portfolio, so they mean nothing in another
  static FeaturesTableView lastOf(String applicationId) =>
      _lastApplicationId == applicationId ? _last : const FeaturesTableView();
}

/// Goes to the features page, narrowed as it was when [applicationId] was last looked at.
void showFeatures(String applicationId) =>
    ManagementRepositoryClientBloc.router.navigateTo(routeNameFeatureDashboard,
        params: FeaturesTableView.lastOf(applicationId).toParams());
