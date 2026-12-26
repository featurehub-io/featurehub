import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/config/route_names.dart';

/// Goes to the page that edits the value of the feature [key] in an environment. Its address can be copied and opened
/// by anyone with access, so all it needs is in it.
void openFeatureValue(
    {required String applicationId,
    required String key,
    required String environmentId}) {
  ManagementRepositoryClientBloc.router
      .navigateTo(routeNameFeatureValues, params: {
    'appid': [applicationId],
    'key': [key],
    'envid': [environmentId],
  });
}
