import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/utils/shown_environments.dart';

void main() {
  Environment env(String id, String appId, String name) =>
      Environment(id: id, applicationId: appId, name: name, version: 1);

  test(
      'only the named environments of the given application are chosen, even when another has the same names',
      () {
    final environments = [
      env('ling-dev', 'app-ling', 'dev'),
      env('ling-prod', 'app-ling', 'production'),
      env('orm-prod', 'app-orm', 'production'),
    ];

    expect(shownEnvironmentIds(environments, 'app-ling', ['production']),
        ['ling-prod']);
    expect(shownEnvironmentIds(environments, 'app-kwong', ['production']),
        isEmpty);
  });
}
