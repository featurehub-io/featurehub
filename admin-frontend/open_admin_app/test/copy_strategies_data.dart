import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';

/// An application with a few features, whose strategies are in isaan, to copy to kohn kaen and production.

RolloutStrategyAttribute country(String name) => RolloutStrategyAttribute(
  id: 'rule-$name',
  conditional: RolloutStrategyAttributeConditional.EQUALS,
  fieldName: 'country',
  values: [name],
  type: RolloutStrategyFieldType.STRING,
);

RolloutStrategy own(
  String id,
  String name,
  Object? value, {
  int? percentage,
  List<RolloutStrategyAttribute>? rules,
}) => RolloutStrategy(
  id: id,
  name: name,
  value: value,
  percentage: percentage,
  attributes: rules ?? [],
);

RolloutStrategyInstance link(String id, Object? value, {int? percentage}) =>
    RolloutStrategyInstance(
      strategyId: id,
      value: value,
      percentageOverride: percentage,
    );

Feature feature(String key, FeatureValueType type) => Feature(
  id: 'f-$key',
  key: key,
  name: key.replaceAll('_', ' '),
  valueType: type,
  version: 1,
);

/// a feature's value, set in the field for its type as the server does
FeatureValue fv(
  String key,
  Object? value, {
  int version = 1,
  bool locked = false,
  bool retired = false,
  List<RolloutStrategy>? strategies,
  List<RolloutStrategyInstance>? application,
  List<RolloutStrategyInstance>? portfolio,
  Map<String, Object?> groups = const {},
}) => FeatureValue(
  id: 'fv-$key',
  key: key,
  locked: locked,
  retired: retired,
  version: version,
  value: value,
  valueBoolean: value is bool ? value : null,
  valueNumber: value is num ? value : null,
  valueString: value is String ? value : null,
  rolloutStrategies: strategies ?? [],
  rolloutStrategyInstances: application ?? [],
  portfolioStrategyInstances: portfolio ?? [],
  // the server gives these as text, whatever the feature's type
  featureGroupStrategies: [
    for (final g in groups.entries)
      ThinGroupRolloutStrategy(name: g.key, value: g.value),
  ],
);

const everything = RoleType.values;

CopyEnvironment environment(
  String name,
  List<FeatureValue> values, {
  Iterable<RoleType> roles = everything,
  EnvironmentPolicy? policy,
}) => CopyEnvironment(
  id: 'e-$name',
  name: name,
  policy: policy,
  roles: roles,
  values: values,
);

FeatureGroup featureGroup(
  String id,
  String environment,
  String name,
  Map<String, Object?> gives, {
  List<RolloutStrategyAttribute>? rules,
  int version = 3,
}) => FeatureGroup(
  id: id,
  name: name,
  order: 1,
  description: name,
  version: version,
  environmentId: 'e-$environment',
  environmentName: environment,
  features: [
    for (final g in gives.entries)
      FeatureGroupFeature(
        id: 'f-${g.key}',
        key: g.key,
        name: g.key,
        type: FeatureValueType.BOOLEAN,
        value: g.value,
        locked: false,
      ),
  ],
  strategies: [
    GroupRolloutStrategy(
      id: 's-$id',
      name: 'fwend',
      attributes: rules ?? [country('thailand')],
    ),
  ],
);

final features = [
  feature('kwong_pastry', FeatureValueType.BOOLEAN),
  feature('tofu', FeatureValueType.STRING),
  feature('char_siu', FeatureValueType.NUMBER),
  feature('juad', FeatureValueType.JSON),
  feature('uni', FeatureValueType.BOOLEAN),
];

final isaanValues = [
  fv(
    'kwong_pastry',
    false,
    version: 4,
    strategies: [
      own('ling', 'ling', true, rules: [country('thailand')]),
      own('half', 'half', true, percentage: 500000),
    ],
    portfolio: [link('p-orm', true)],
  ),
  fv(
    'tofu',
    'soft',
    strategies: [own('silken', 'silken', 'silken', percentage: 200000)],
    application: [link('a-chago', 'firm', percentage: 100000)],
  ),
  fv(
    'char_siu',
    1,
    strategies: [own('more', 'more', 2.5, percentage: 1000000)],
  ),
  fv(
    'juad',
    '{"a":1}',
    strategies: [
      own('b', 'b', '{"b":2}', rules: [country('china')]),
    ],
  ),
  fv('uni', false),
];

List<FeatureValue> plain({int version = 7, bool locked = false}) => [
  fv('kwong_pastry', false, version: version, locked: locked),
  fv('tofu', 'soft', version: version, locked: locked),
  fv('char_siu', 1, version: version, locked: locked),
  fv('juad', '{"a":1}', version: version, locked: locked),
  fv('uni', false, version: version, locked: locked),
];

final applicationStrategies = {
  'a-chago': ApplicationRolloutStrategy(
    id: 'a-chago',
    name: 'chago',
    percentage: 300000,
  ),
};
final portfolioStrategies = {
  'p-orm': PortfolioRolloutStrategy(
    id: 'p-orm',
    name: 'orm',
    percentage: 400000,
    attributes: [country('china')],
  ),
};

CopyData copyData({
  List<FeatureValue>? isaan,
  List<FeatureValue>? kohnKaen,
  List<FeatureValue>? production,
  List<FeatureGroup> groups = const [],
  Iterable<RoleType> productionRoles = everything,
  List<(String, Set<String>)> filters = const [],
}) => CopyData(
  applicationId: 'app',
  environments: [
    environment('isaan', isaan ?? isaanValues),
    environment('kohn kaen', kohnKaen ?? plain()),
    environment('production', production ?? plain(), roles: productionRoles),
  ],
  features: features,
  applicationStrategies: applicationStrategies,
  portfolioStrategies: portfolioStrategies,
  groups: groups,
  filters: filters,
);
