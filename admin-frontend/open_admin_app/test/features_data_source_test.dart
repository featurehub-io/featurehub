import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/features/feature-data-table/features_data_source.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';

class _FakeBloc extends Fake implements PerApplicationFeaturesBloc {}

void main() {
  Feature feature(String key, FeatureValueType type) =>
      Feature(id: key, key: key, name: key, valueType: type, version: 1);

  EnvironmentFeatureValues environment(String id, List<FeatureValue> values) =>
      EnvironmentFeatureValues(environmentId: id, environmentName: id, features: values, roles: [RoleType.READ]);

  test('a feature value is shown as the server sent it, and a missing one as missing, not made up', () {
    final juad = FeatureValue(id: 'juad-isaan', key: 'juad', locked: true, value: true, version: 3,
        environmentId: 'isaan');
    final source = FeaturesDataSource(
        FeatureStatusFeatures(ApplicationFeatureValues(
            applicationId: 'kwong-pastry',
            features: [feature('juad', FeatureValueType.BOOLEAN), feature('tofu', FeatureValueType.STRING)],
            environments: [environment('isaan', [juad])],
            maxFeatures: 2)),
        _FakeBloc(),
        '',
        [],
        10);

    AggregatedFeatureCellData cell(String key) => source.rows
        .firstWhere((row) => (row.getCells().first.value as Feature).key == key)
        .getCells()
        .firstWhere((c) => c.columnName == 'isaan')
        .value as AggregatedFeatureCellData;

    expect(cell('juad').fv, same(juad));
    expect(cell('tofu').fv, isNull);
  });
}
