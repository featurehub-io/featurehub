import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/config/route_names.dart';

/// what `tab` is in the address of the History tab
const featureValueHistoryTab = 'history';

/// What is in the address of the page that edits a feature's value in an environment.
Map<String, List<String>> featureValueParams(
        {required String applicationId,
        required String key,
        required String environmentId,
        bool history = false}) =>
    {
      'appid': [applicationId],
      'key': [key],
      'envid': [environmentId],
      if (history) 'tab': [featureValueHistoryTab],
    };

/// Goes to the page that edits the value of the feature [key] in an environment. Its address can be copied and opened
/// by anyone with access, so all it needs is in it.
void openFeatureValue(
    {required String applicationId,
    required String key,
    required String environmentId,
    bool history = false}) {
  ManagementRepositoryClientBloc.router.navigateTo(routeNameFeatureValues,
      params: featureValueParams(
          applicationId: applicationId,
          key: key,
          environmentId: environmentId,
          history: history));
}
