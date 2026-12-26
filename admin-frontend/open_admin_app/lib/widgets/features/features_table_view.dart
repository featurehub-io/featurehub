import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/config/route_names.dart';

/// What the features table is narrowed to. It is kept in the page's address, so that it survives going to a feature
/// value and back, a reload and a copied link. It is also remembered until the browser is reloaded, for coming back to
/// the page from any other.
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

  /// which application an address that narrows the table is of, if it says
  static String? applicationIn(Map<String, List<String>> params) =>
      params['appid']?.firstOrNull;

  /// The address of the table of [applicationId] narrowed to this. What it is narrowed to only makes sense for that
  /// application, so the address says which it is, unless there is nothing to say.
  Map<String, List<String>> toParams(String? applicationId) {
    final params = _narrowed();
    return {
      if (applicationId != null && params.isNotEmpty) 'appid': [applicationId],
      ...params,
    };
  }

  Map<String, List<String>> _narrowed() => {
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

  // the view last shown of each application, to come back to
  static final _last = <String, FeaturesTableView>{};

  static void shown(String applicationId, FeaturesTableView view) =>
      _last[applicationId] = view;

  /// when someone else may sign in
  static void forget() => _last.clear();

  /// as it was last shown for the application
  static FeaturesTableView lastOf(String applicationId) =>
      _last[applicationId] ?? const FeaturesTableView();
}

/// Goes to the features page, narrowed as it was when [applicationId] was last looked at.
void showFeatures(String applicationId) =>
    ManagementRepositoryClientBloc.router.navigateTo(routeNameFeatureDashboard,
        params: FeaturesTableView.lastOf(applicationId).toParams(applicationId));
