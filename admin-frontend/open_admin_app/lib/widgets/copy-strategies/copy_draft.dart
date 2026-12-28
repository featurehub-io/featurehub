import 'dart:convert';

import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/utils/environment_permissions.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_dialogs.dart';

/// 100%, as percentages are stored
const _everyone = 1000000;

/// An environment, and what the person copying can see and do there.
class CopyEnvironment {
  final String id;
  final String name;
  final EnvironmentPolicy? policy;
  final Set<RoleType> roles;

  /// by the feature's key
  final Map<String, FeatureValue> values;

  CopyEnvironment({
    required this.id,
    required this.name,
    required this.policy,
    required Iterable<RoleType> roles,
    required Iterable<FeatureValue> values,
  }) : roles = roles.toSet(),
       values = {for (final v in values) v.key: v};

  bool get canChange => roles.canSetValue;

  /// copying to a locked feature leaves it locked, so it needs both
  bool get canUnlock =>
      roles.contains(RoleType.UNLOCK) && roles.contains(RoleType.LOCK);
}

/// A strategy as it is in the environment being copied from.
class SourceStrategy {
  final StrategyTooltipKind kind;

  /// the id of a feature's own strategy, of the shared strategy, or of the feature group
  final String id;
  final String name;
  final Object? value;

  /// what it has here, whether from itself or a shared strategy it doesn't override
  final int? percentage;
  final bool percentageOverridden;
  final List<RolloutStrategyAttribute> attributes;
  final List<String> percentageAttributes;

  /// null when what the shared strategy or group matches couldn't be loaded
  final bool rulesKnown;

  /// whether it is turned off, there or everywhere, so nobody gets anything from it
  final bool off;

  /// Whether it is a shared strategy that is turned off itself, so nobody gets anything from it in any environment. A
  /// copy of one that is only turned off for its feature is on.
  final bool offEverywhere;

  const SourceStrategy({
    required this.kind,
    required this.id,
    required this.name,
    required this.value,
    this.percentage,
    this.percentageOverridden = false,
    this.attributes = const [],
    this.percentageAttributes = const [],
    this.rulesKnown = true,
    this.off = false,
    this.offEverywhere = false,
  });

  /// whether it has rules about who it is for, as well as any percentage
  bool get targeted => attributes.isNotEmpty;

  /// Whether [percentage] of those it is for is nobody. None at all is 0%, unless it isn't known what it has. 0% is no
  /// limit where there are rules.
  bool nobodyAt(int? percentage) =>
      !targeted && (percentage == null ? rulesKnown : percentage == 0);
}

/// Everything about an application that copying needs, as it was when it was loaded.
class CopyData {
  final String applicationId;
  final List<CopyEnvironment> environments;
  final List<Feature> features;
  final Map<String, ApplicationRolloutStrategy> applicationStrategies;
  final Map<String, PortfolioRolloutStrategy> portfolioStrategies;

  /// those with a strategy, in every environment
  final List<FeatureGroup> groups;

  /// the names of every group in each environment, by its id, whether or not they have a strategy
  final Map<String, Set<String>> groupNames;

  /// each feature filter's name, and the ids of the features of this application that have it
  final List<(String, Set<String>)> filters;

  late final _byId = {for (final f in features) f.id!: f};

  CopyData({
    required this.applicationId,
    required this.environments,
    required this.features,
    this.applicationStrategies = const {},
    this.portfolioStrategies = const {},
    this.groups = const [],
    this.groupNames = const {},
    this.filters = const [],
  });

  CopyData withGroups(List<FeatureGroup> groups) => CopyData(
    applicationId: applicationId,
    environments: environments,
    features: features,
    applicationStrategies: applicationStrategies,
    portfolioStrategies: portfolioStrategies,
    groups: groups,
    groupNames: groupNames,
    filters: filters,
  );

  CopyEnvironment? environment(String? id) =>
      environments.firstWhereOrNull((e) => e.id == id);

  Feature? feature(String id) => _byId[id];

  List<FeatureGroup> groupsIn(String? environmentId) =>
      groups.where((g) => g.environmentId == environmentId).toList();

  /// what [feature] has in [environment], in the order they are checked
  List<SourceStrategy> strategies(
    Feature feature,
    CopyEnvironment environment,
  ) {
    final fv = environment.values[feature.key];
    if (fv == null) return const [];
    return [
      for (final s in fv.rolloutStrategies ?? const <RolloutStrategy>[])
        if (s.id != null)
          SourceStrategy(
            kind: StrategyTooltipKind.custom,
            id: s.id!,
            name: s.name,
            value: s.value,
            percentage: s.percentage,
            attributes: s.attributes ?? const [],
            percentageAttributes: s.percentageAttributes ?? const [],
          ),
      for (final i
          in fv.rolloutStrategyInstances ?? const <RolloutStrategyInstance>[])
        if (applicationStrategies[i.strategyId] case final s)
          _shared(
            StrategyTooltipKind.application,
            i,
            s?.name,
            s?.percentage,
            s?.attributes,
            off: i.disabled == true || s?.disabled == true,
            offEverywhere: s?.disabled == true,
          ),
      for (final i
          in fv.portfolioStrategyInstances ?? const <RolloutStrategyInstance>[])
        if (portfolioStrategies[i.strategyId] case final s)
          _shared(
            StrategyTooltipKind.portfolio,
            i,
            s?.name,
            s?.percentage,
            s?.attributes,
            off: i.disabled == true || s?.disabled == true,
            offEverywhere: s?.disabled == true,
          ),
    ];
  }

  SourceStrategy _shared(
    StrategyTooltipKind kind,
    RolloutStrategyInstance instance,
    String? name,
    int? percentage,
    List<RolloutStrategyAttribute>? attributes, {
    required bool off,
    required bool offEverywhere,
  }) => SourceStrategy(
    kind: kind,
    id: instance.strategyId,
    name: name ?? instance.name ?? '',
    value: instance.value,
    percentage: instance.percentageOverride ?? percentage,
    percentageOverridden: instance.percentageOverride != null,
    attributes: attributes ?? const [],
    rulesKnown: name != null,
    off: off,
    offEverywhere: offEverywhere,
  );

  /// What someone in [environment] could be getting now from a strategy that is checked after a new one of [kind], and
  /// its name. A new one goes after the others of its kind. Who a group's strategy is for isn't known here, so it is
  /// taken to be for someone.
  List<(String, Object?)> checkedAfter(
    StrategyTooltipKind kind,
    Feature feature,
    CopyEnvironment environment,
  ) {
    // a new group is the last of them
    if (kind == StrategyTooltipKind.group) return const [];
    return [
      for (final s in strategies(feature, environment))
        if (s.kind.index > kind.index &&
            !s.off &&
            !s.nobodyAt(s.percentage))
          (s.name, s.value),
      for (final g
          in environment.values[feature.key]?.featureGroupStrategies ??
              const <ThinGroupRolloutStrategy>[])
        (g.name, _typed(feature.valueType, g.value)),
    ];
  }

  /// a group's value, which is given as text whatever the type
  static Object? _typed(FeatureValueType type, Object? value) => switch (type) {
    FeatureValueType.BOOLEAN => '$value' == 'true',
    FeatureValueType.NUMBER => value is String ? num.tryParse(value) : value,
    _ => value,
  };

  /// what [group] gives one of its features
  SourceStrategy groupStrategy(FeatureGroup group, String featureId) {
    final strategy = group.strategies!.first;
    return SourceStrategy(
      kind: StrategyTooltipKind.group,
      id: group.id,
      name: group.name,
      value: group.features.firstWhereOrNull((f) => f.id == featureId)?.value,
      percentage: strategy.percentage,
      attributes: strategy.attributes ?? const [],
      percentageAttributes: strategy.percentageAttributes ?? const [],
    );
  }
}

enum CopyStep { choose, setValues, review }

/// What a strategy that is new to an environment starts with there.
enum FillWith { everyoneGets, empty, sameAsSource }

/// What to do when the environment has another of the same name.
enum ClashAnswer { keep, add }

/// A strategy of a feature (or what a feature group gives it) in an environment being copied to.
typedef CellKey = ({String environmentId, String featureId, String strategyId});

/// What someone has changed in a cell. A boolean's value is a bool, and any other the text as typed.
class _CellEdit {
  final bool setsValue;
  final Object? value;
  final String? percentage;
  final bool skip;

  const _CellEdit({
    this.setsValue = false,
    this.value,
    this.percentage,
    this.skip = false,
  });
}

enum CellProblem { notANumber, notJson, notAPercentage, over100 }

/// Why something chosen isn't being copied to an environment, or nothing if it is.
enum LeftOut {
  /// the feature is locked there
  locked,

  /// there is another of the same name, and it hasn't been said what to do about it
  clash,

  /// they chose to keep the one that is there
  kept,

  /// they left it out
  skipped,

  /// it is there already, with this value and percentage
  unchanged,

  /// the feature has no value there to add it to
  noValue,

  /// not all of the group's features are chosen
  groupIncomplete,

  /// they chose not to create the group
  groupLeft,

  /// another of the group's features is locked there
  groupLocked,
}

/// What an environment will have of a strategy.
class CopyCell {
  final CellKey key;
  final SourceStrategy source;
  final FeatureValueType type;

  /// what the strategy has there already, when it is only its value and percentage that would change
  final SourceStrategy? existing;

  /// null if it is copied
  final LeftOut? leftOut;
  final CellProblem? problem;
  final Object? value;

  /// as typed, or as it would be: a problem means it may not be a value
  final String valueText;
  final bool hasPercentage;
  final int? percentage;
  final String percentageText;

  /// what everyone else gets there
  final Object? everyoneElse;
  final bool retired;

  /// A strategy there that gives something else, and is checked after this one is added: anyone both are for would
  /// get this one's value instead. Null if there is none.
  final String? checkedBefore;

  const CopyCell({
    required this.key,
    required this.source,
    required this.type,
    required this.existing,
    required this.leftOut,
    required this.problem,
    required this.value,
    required this.valueText,
    required this.hasPercentage,
    required this.percentage,
    required this.percentageText,
    required this.everyoneElse,
    required this.retired,
    required this.checkedBefore,
  });

  bool get copied => leftOut == null;

  /// whether it can be edited: one that is unchanged only is because nothing has been typed yet
  bool get editable => leftOut == null || leftOut == LeftOut.unchanged;

  bool get _none => (percentage ?? source.percentage) == 0;

  /// 0% of everyone is nobody, and so is anyone where the strategy is turned off
  bool get nobody =>
      source.offEverywhere || source.nobodyAt(percentage ?? source.percentage);

  /// but where there are rules, 0% is no limit on those who match them
  bool get noLimit => _none && source.targeted;

  bool get sameAsEveryoneElse => sameValue(type, value, everyoneElse);

  /// Whether anyone there could see something different once it is copied.
  bool get changesWhatPeopleSee =>
      copied &&
      problem == null &&
      !retired &&
      !source.offEverywhere &&
      (existing != null ||
          (!nobody && (!sameAsEveryoneElse || checkedBefore != null)));
}

bool sameValue(FeatureValueType type, Object? a, Object? b) => switch (type) {
  FeatureValueType.BOOLEAN => (a == true) == (b == true),
  // JSON gives a whole number as 2 in a browser and 2.0 elsewhere, and they are equal
  FeatureValueType.NUMBER => a == b,
  _ => (a ?? '') == (b ?? ''),
};

/// what a value is as text to edit
String editableText(Object? value) => switch (value) {
  null => '',
  final num n when n == n.roundToDouble() => n.toStringAsFixed(0),
  _ => '$value',
};

String _percentText(int? percentage) =>
    percentage == null ? '' : editableText(percentage / (_everyone / 100));

bool sameRules(
  List<RolloutStrategyAttribute> a,
  List<String> percentageA,
  List<RolloutStrategyAttribute> b,
  List<String> percentageB,
) {
  // their ids are different in each environment, and they all have to match, so their order doesn't matter
  Set<String> rules(List<RolloutStrategyAttribute> attributes) => {
    for (final r in attributes)
      jsonEncode([
        r.fieldName,
        r.conditional.name,
        r.type.name,
        [for (final v in r.values) editableText(v)]..sort(),
      ]),
  };
  return const SetEquality<String>().equals(rules(a), rules(b)) &&
      // what someone has for each is joined in this order to place them in the percentage, so it does matter
      const ListEquality<String>().equals(percentageA, percentageB);
}

/// What to do with one of the source environment's groups.
class GroupInTarget {
  /// whether there is one of the same name
  final bool sameName;

  /// whether that one has the same rules and features
  final bool alike;

  /// null if it is created there
  final LeftOut? leftOut;

  const GroupInTarget(this.sameName, this.alike, this.leftOut);
}

/// Something chosen that an environment won't have, or won't have changed.
class NotCopied {
  final StrategyTooltipKind kind;

  /// null for a feature group
  final Feature? feature;
  final String name;
  final LeftOut why;

  const NotCopied(this.kind, this.feature, this.name, this.why);
}

/// What copying does to an environment.
class CopyReview {
  final CopyEnvironment environment;

  /// each feature that is copied to, with what it is given
  final List<(Feature, List<CopyCell>)> copied;
  final List<NotCopied> notCopied;

  const CopyReview(this.environment, this.copied, this.notCopied);

  int get values => copied.map((c) => c.$2.length).sum;
  int get featuresChanged =>
      copied.where((c) => c.$2.any((cell) => cell.changesWhatPeopleSee)).length;
}

/// What someone has chosen to copy, and what each environment would be given. It holds no more than they chose: the
/// rest is worked out from [data], so what they chose is kept when that is loaded again.
class CopyDraft {
  CopyData data;
  String? _sourceId;
  final _targets = <String>{};
  final _chosen = <String>{};
  final _groups = <String, bool>{};
  final _groupsLeftOutOf = <(String, String)>{};
  final _fill = <String, FillWith>{};
  final _edits = <CellKey, _CellEdit>{};
  final _unlocked = <(String, String)>{};
  final _answers = <(String, String), ClashAnswer>{};
  ({String environmentId, FillWith? fill, Map<CellKey, _CellEdit> edits})?
  _refilled;

  /// what a copy is called when there is another of the same name
  final String Function(String name, String environment) nameOfCopy;

  CopyDraft(this.data, {required this.nameOfCopy, String? from})
    : _sourceId = data.environment(from)?.id;

  /// The groups are known only once the source is, as each has to be asked for.
  void groupsAre(List<FeatureGroup> groups) {
    data = data.withGroups(groups);
    final from = source;
    _chosen.removeWhere((id) {
      final feature = data.feature(id);
      return feature == null || from == null || !_has(feature, from);
    });
  }

  /// Carries on with what the application has now. [groupsAre] is to be told its groups next.
  void reloaded(CopyData latest) {
    data = latest;
    if (source == null) {
      from(latest.environments.firstOrNull?.id);
    }
    _targets.removeWhere((id) => !canCopyTo(latest.environment(id)));
    _refilled = null;
  }

  // environments

  CopyEnvironment? get source => data.environment(_sourceId);

  /// What was typed was about the strategies of the environment being left. [groupsAre] is to be told its groups next.
  void from(String? id) {
    if (id == _sourceId) return;
    _sourceId = id;
    _targets.remove(id);
    _groups.clear();
    _groupsLeftOutOf.clear();
    _edits.clear();
    _answers.clear();
    _refilled = null;
  }

  bool canCopyTo(CopyEnvironment? environment) =>
      environment != null &&
      environment.id != _sourceId &&
      environment.canChange;

  List<CopyEnvironment> get targets =>
      data.environments.where((e) => _targets.contains(e.id)).toList();

  void copyTo(String id, bool copy) {
    if (copy && canCopyTo(data.environment(id))) {
      _targets.add(id);
    } else {
      _targets.remove(id);
    }
  }

  /// Goes on with only these: the rest have been copied to.
  void onlyTo(Set<String> ids) => _targets.retainAll(ids);

  // features

  bool _has(Feature feature, CopyEnvironment environment) =>
      environment.values[feature.key] != null &&
      (data.strategies(feature, environment).isNotEmpty ||
          data
              .groupsIn(environment.id)
              .any((g) => g.features.any((f) => f.id == feature.id)));

  /// whether [feature] has anything to copy
  bool canChoose(Feature feature) => source != null && _has(feature, source!);

  List<Feature> get chosen =>
      data.features.where((f) => _chosen.contains(f.id)).toList();

  bool isChosen(Feature feature) => _chosen.contains(feature.id);

  void choose(Iterable<String> ids, bool choose) {
    for (final id in ids) {
      final feature = data.feature(id);
      if (feature == null) continue;
      if (choose && canChoose(feature)) {
        _chosen.add(id);
      } else {
        _chosen.remove(id);
      }
    }
  }

  // feature groups

  List<FeatureGroup> get sourceGroups => data.groupsIn(_sourceId);

  List<FeatureGroup> groupsOf(Feature feature) => sourceGroups
      .where((g) => g.features.any((f) => f.id == feature.id))
      .toList();

  /// the groups any chosen feature is in
  List<FeatureGroup> get touchedGroups => sourceGroups
      .where((g) => g.features.any((f) => _chosen.contains(f.id)))
      .toList();

  List<Feature> membersOf(FeatureGroup group) =>
      group.features.map((f) => data.feature(f.id)).nonNulls.toList();

  /// a group is copied whole, or not at all
  List<Feature> missingFrom(FeatureGroup group) =>
      membersOf(group).where((f) => !_chosen.contains(f.id)).toList();

  /// whether to create it, or null if that hasn't been said
  bool? createsGroup(FeatureGroup group) => _groups[group.id];

  void createGroup(FeatureGroup group, bool create) =>
      _groups[group.id] = create;

  bool createsGroupIn(FeatureGroup group, String environmentId) =>
      !_groupsLeftOutOf.contains((group.id, environmentId));

  void createGroupIn(FeatureGroup group, String environmentId, bool create) =>
      create
      ? _groupsLeftOutOf.remove((group.id, environmentId))
      : _groupsLeftOutOf.add((group.id, environmentId));

  /// the first group that has all of its features, but nobody has said whether to create
  FeatureGroup? get undecidedGroup => touchedGroups.firstWhereOrNull(
    (g) => missingFrom(g).isEmpty && createsGroup(g) == null,
  );

  List<FeatureGroup> get incompleteGroups =>
      touchedGroups.where((g) => missingFrom(g).isNotEmpty).toList();

  /// those being created somewhere
  List<FeatureGroup> get createdGroups => touchedGroups
      .where((g) => missingFrom(g).isEmpty && createsGroup(g) == true)
      .toList();

  Set<String> _groupNamesIn(CopyEnvironment target) => {
    ...?data.groupNames[target.id],
    for (final g in data.groupsIn(target.id)) g.name,
  };

  GroupInTarget groupIn(FeatureGroup group, CopyEnvironment target) {
    final sameNamed = data
        .groupsIn(target.id)
        .where((g) => g.name == group.name)
        .toList();
    bool alike(FeatureGroup g) {
      final a = g.strategies!.first;
      final b = group.strategies!.first;
      return const SetEquality<String>().equals(
            g.features.map((f) => f.id).toSet(),
            group.features.map((f) => f.id).toSet(),
          ) &&
          a.percentage == b.percentage &&
          sameRules(
            a.attributes ?? const [],
            a.percentageAttributes ?? const [],
            b.attributes ?? const [],
            b.percentageAttributes ?? const [],
          );
    }

    final same = sameNamed.firstWhereOrNull(alike) ?? sameNamed.firstOrNull;
    final isAlike = same != null && alike(same);
    // one without a strategy isn't among those above, but still has its name
    final taken = same != null || _groupNamesIn(target).contains(group.name);
    final members = membersOf(group);
    final answer =
        answerTo(target.id, group.id) ?? (isAlike ? ClashAnswer.keep : null);
    return GroupInTarget(
      taken,
      isAlike,
      missingFrom(group).isNotEmpty
          ? LeftOut.groupIncomplete
          : createsGroup(group) != true || !createsGroupIn(group, target.id)
          ? LeftOut.groupLeft
          : members.any((f) => target.values[f.key] == null)
          ? LeftOut.noValue
          : taken && answer == null
          ? LeftOut.clash
          : taken && answer == ClashAnswer.keep
          ? LeftOut.kept
          : members.any((f) => isLocked(f, target))
          ? LeftOut.groupLocked
          : null,
    );
  }

  // locks

  bool isLockedThere(Feature feature, CopyEnvironment target) =>
      target.values[feature.key]?.locked == true;

  /// whether it is locked, and isn't to be unlocked for the copy
  bool isLocked(Feature feature, CopyEnvironment target) =>
      isLockedThere(feature, target) &&
      !(target.canUnlock && _unlocked.contains((target.id, feature.id)));

  void unlock(CopyEnvironment target, Iterable<Feature> features, bool unlock) {
    for (final f in features) {
      unlock
          ? _unlocked.add((target.id, f.id!))
          : _unlocked.remove((target.id, f.id!));
    }
  }

  // names that are there already

  ClashAnswer? answerTo(String environmentId, String strategyId) =>
      _answers[(environmentId, strategyId)];

  void answer(String environmentId, String strategyId, ClashAnswer answer) =>
      _answers[(environmentId, strategyId)] = answer;

  /// Asks again about the names that are used in an environment. What was added there under another name could be there
  /// by now, and would be added once more.
  void askAgain(String environmentId) =>
      _answers.removeWhere((key, _) => key.$1 == environmentId);

  /// The target's own strategy each of the source's is the same as, if there is one, and whether there is another of
  /// the same name that isn't the same. No two are the same as one.
  Map<String, (RolloutStrategy?, bool)> _own(
    Feature feature,
    CopyEnvironment target,
  ) {
    final there = [
      ...?target.values[feature.key]?.rolloutStrategies?.where(
        (s) => s.id != null,
      ),
    ];
    final found = <String, (RolloutStrategy?, bool)>{};
    for (final s in data.strategies(feature, source!)) {
      if (s.kind != StrategyTooltipKind.custom) continue;
      final sameNamed = there.where((t) => t.name == s.name).toList();
      final same = sameNamed.firstWhereOrNull(
        (t) => sameRules(
          s.attributes,
          s.percentageAttributes,
          t.attributes ?? const [],
          t.percentageAttributes ?? const [],
        ),
      );
      there.remove(same);
      found[s.id] = (same, same == null && sameNamed.isNotEmpty);
    }
    return found;
  }

  /// what to call a copy that is added beside one of the same name
  String _newName(String name, Iterable<String> taken) {
    final base = nameOfCopy(name, source!.name);
    var name_ = base;
    for (var i = 2; taken.contains(name_); i++) {
      name_ = '$base $i';
    }
    return name_;
  }

  // values and percentages

  FillWith fillOf(String environmentId) =>
      _fill[environmentId] ?? FillWith.everyoneGets;

  /// Starts every new strategy in an environment again. What was changed about those already there is kept.
  void fill(String environmentId, FillWith fill) {
    final before = Map.of(_edits);
    final target = data.environment(environmentId)!;
    _refilled = (
      environmentId: environmentId,
      fill: _fill[environmentId],
      edits: before,
    );
    for (final f in data.features) {
      for (final s in rows(f)) {
        final key = keyOf(target, f, s);
        final edit = _edits[key];
        if (edit == null || cell(f, s, target).existing != null) continue;
        _edits[key] = _CellEdit(skip: edit.skip);
      }
    }
    _fill[environmentId] = fill;
  }

  /// the environment whose new strategies were just filled in again, until something else is changed
  CopyEnvironment? get refilled => data.environment(_refilled?.environmentId);

  void undoFill() {
    final before = _refilled;
    if (before == null) return;
    before.fill == null
        ? _fill.remove(before.environmentId)
        : _fill[before.environmentId] = before.fill!;
    _edits
      ..clear()
      ..addAll(before.edits);
    _refilled = null;
  }

  CellKey keyOf(
    CopyEnvironment target,
    Feature feature,
    SourceStrategy strategy,
  ) => (
    environmentId: target.id,
    featureId: feature.id!,
    strategyId: strategy.id,
  );

  _CellEdit _editOf(CellKey key) => _edits[key] ?? const _CellEdit();

  /// a bool for a boolean, otherwise the text typed
  void setValue(CellKey key, Object value) {
    final had = _editOf(key);
    _edits[key] = _CellEdit(
      setsValue: true,
      value: value,
      percentage: had.percentage,
      skip: had.skip,
    );
    _refilled = null;
  }

  void setPercentage(CellKey key, String percentage) {
    final had = _editOf(key);
    _edits[key] = _CellEdit(
      setsValue: had.setsValue,
      value: had.value,
      percentage: percentage,
      skip: had.skip,
    );
    _refilled = null;
  }

  void leaveOut(CellKey key, bool leaveOut) {
    final had = _editOf(key);
    _edits[key] = _CellEdit(
      setsValue: had.setsValue,
      value: had.value,
      percentage: had.percentage,
      skip: leaveOut,
    );
    _refilled = null;
  }

  /// what [feature] has to copy, with what each group being created gives it last, as they are checked last
  List<SourceStrategy> rows(Feature feature) => source == null
      ? const []
      : [
          ...data.strategies(feature, source!),
          for (final g in createdGroups)
            if (g.features.any((f) => f.id == feature.id))
              data.groupStrategy(g, feature.id!),
        ];

  /// what everyone no strategy is for gets
  Object? defaultIn(Feature feature, CopyEnvironment environment) {
    final fv = environment.values[feature.key];
    return fv == null ? null : defaultValueOf(feature, fv);
  }

  SourceStrategy? _existing(
    Feature feature,
    SourceStrategy strategy,
    CopyEnvironment target,
    Map<String, (RolloutStrategy?, bool)> own,
  ) {
    if (strategy.kind == StrategyTooltipKind.group) return null;
    final id = strategy.kind == StrategyTooltipKind.custom
        ? own[strategy.id]?.$1?.id
        : strategy.id;
    return data
        .strategies(feature, target)
        .firstWhereOrNull((s) => s.kind == strategy.kind && s.id == id);
  }

  CopyCell cell(
    Feature feature,
    SourceStrategy strategy,
    CopyEnvironment target,
  ) => _cell(feature, strategy, target, checkTotal: true);

  CopyCell _cell(
    Feature feature,
    SourceStrategy strategy,
    CopyEnvironment target, {
    required bool checkTotal,
  }) {
    final key = keyOf(target, feature, strategy);
    final edit = _editOf(key);
    final type = feature.valueType;
    final isGroup = strategy.kind == StrategyTooltipKind.group;
    final own = _own(feature, target);
    final existing = _existing(feature, strategy, target, own);
    final everyoneElse = defaultIn(feature, target);
    final fill = fillOf(target.id);

    final Object? startValue = existing != null
        ? existing.value
        : switch (fill) {
            FillWith.sameAsSource => strategy.value,
            FillWith.everyoneGets => everyoneElse,
            FillWith.empty => null,
          };
    // what a group gives has no percentage of its own: the group's strategy is copied as it is
    final hasPercentage =
        !isGroup &&
        (existing?.percentage != null || strategy.percentage != null);
    final int? startPercentage = !hasPercentage
        ? null
        : existing != null
        ? existing.percentage
        : fill == FillWith.sameAsSource
        ? strategy.percentage
        : 0;

    CellProblem? problem;
    Object? value = startValue;
    if (type == FeatureValueType.BOOLEAN) {
      value = (edit.setsValue ? edit.value : startValue) == true;
    } else if (edit.setsValue) {
      final text = edit.value as String;
      switch (type) {
        case FeatureValueType.NUMBER:
          final number = num.tryParse(text.trim());
          value = number;
          if (text.trim().isNotEmpty && (number == null || !number.isFinite)) {
            problem = CellProblem.notANumber;
          }
        case FeatureValueType.JSON:
          value = text.trim().isEmpty ? null : text;
          if (value != null) {
            try {
              jsonDecode(text);
            } on FormatException {
              problem = CellProblem.notJson;
            }
          }
        case _:
          value = text;
      }
    }

    var percentage = startPercentage;
    if (hasPercentage && edit.percentage != null) {
      percentage = percentFrom(edit.percentage!);
      final cleared =
          edit.percentage!.trim().isEmpty && startPercentage == null;
      if (percentage == null && !cleared) {
        problem ??= CellProblem.notAPercentage;
      }
    }

    LeftOut? leftOut;
    if (isGroup) {
      final group = sourceGroups.firstWhere((g) => g.id == strategy.id);
      leftOut = groupIn(group, target).leftOut;
      if (leftOut == LeftOut.groupLocked && isLocked(feature, target)) {
        leftOut = LeftOut.locked;
      }
    } else if (target.values[feature.key] == null) {
      leftOut = LeftOut.noValue;
    } else if (isLocked(feature, target)) {
      leftOut = LeftOut.locked;
    } else if (edit.skip) {
      leftOut = LeftOut.skipped;
    } else if (own[strategy.id]?.$2 == true &&
        answerTo(target.id, _clashId(feature, strategy)) != ClashAnswer.add) {
      leftOut =
          answerTo(target.id, _clashId(feature, strategy)) == ClashAnswer.keep
          ? LeftOut.kept
          : LeftOut.clash;
    } else if (existing != null &&
        problem == null &&
        sameValue(type, value, existing.value) &&
        percentage == existing.percentage) {
      leftOut = LeftOut.unchanged;
    }
    if (leftOut != null) problem = null;

    if (checkTotal &&
        leftOut == null &&
        problem == null &&
        strategy.kind == StrategyTooltipKind.custom &&
        !strategy.targeted &&
        percentage != null &&
        _total(feature, target) > _everyone) {
      problem = CellProblem.over100;
    }

    return CopyCell(
      key: key,
      source: strategy,
      type: type,
      existing: existing,
      leftOut: leftOut,
      problem: problem,
      value: value,
      valueText: edit.setsValue && edit.value is String
          ? edit.value as String
          : editableText(startValue),
      hasPercentage: hasPercentage,
      percentage: percentage,
      percentageText: edit.percentage ?? _percentText(startPercentage),
      everyoneElse: everyoneElse,
      retired: target.values[feature.key]?.retired == true,
      checkedBefore: data
          .checkedAfter(strategy.kind, feature, target)
          .firstWhereOrNull((s) => !sameValue(type, s.$2, value))
          ?.$1,
    );
  }

  /// a strategy's id is only its own within a feature
  static String _clashId(Feature feature, SourceStrategy strategy) =>
      '${feature.id}/${strategy.id}';

  /// The answer about a feature's own strategy, or null if there is no other of the same name in [target].
  bool clashes(
    Feature feature,
    SourceStrategy strategy,
    CopyEnvironment target,
  ) =>
      strategy.kind == StrategyTooltipKind.custom &&
      _own(feature, target)[strategy.id]?.$2 == true;

  ClashAnswer? answerFor(
    Feature feature,
    SourceStrategy strategy,
    CopyEnvironment target,
  ) => answerTo(target.id, _clashId(feature, strategy));

  void answerClash(
    Feature feature,
    SourceStrategy strategy,
    CopyEnvironment target,
    ClashAnswer answered,
  ) => answer(target.id, _clashId(feature, strategy), answered);

  /// What the feature's own strategies that are only a percentage of everyone would add up to. The server refuses more
  /// than 100%, as the last of them could never have all of theirs.
  int _total(Feature feature, CopyEnvironment target) {
    final own = _own(feature, target);
    final there = {
      for (final s in data.strategies(feature, target))
        if (s.kind == StrategyTooltipKind.custom && !s.targeted)
          s.id: s.percentage ?? 0,
    };
    for (final s in data.strategies(feature, source!)) {
      if (s.kind != StrategyTooltipKind.custom || s.targeted) continue;
      final c = _cell(feature, s, target, checkTotal: false);
      if (c.copied) {
        there[own[s.id]?.$1?.id ?? 'new ${s.id}'] = c.percentage ?? 0;
      }
    }
    return there.values.sum;
  }

  // what it comes to

  CopyReview review(CopyEnvironment target) {
    final copied = <(Feature, List<CopyCell>)>[];
    final notCopied = <NotCopied>[];
    for (final f in chosen) {
      final cells = <CopyCell>[];
      for (final s in rows(f)) {
        final c = cell(f, s, target);
        if (c.copied) {
          cells.add(c);
        } else if (s.kind != StrategyTooltipKind.group) {
          notCopied.add(NotCopied(s.kind, f, s.name, c.leftOut!));
        }
      }
      if (cells.isNotEmpty) copied.add((f, cells));
    }
    for (final g in touchedGroups) {
      if (groupIn(g, target).leftOut case final why?) {
        notCopied.add(NotCopied(StrategyTooltipKind.group, null, g.name, why));
      }
    }
    return CopyReview(target, copied, notCopied);
  }

  Iterable<CopyCell> _cells(CopyEnvironment target) sync* {
    for (final f in chosen) {
      for (final s in rows(f)) {
        yield cell(f, s, target);
      }
    }
  }

  /// how many values and percentages can't be used as they are
  int get problems =>
      targets.expand(_cells).where((c) => c.problem != null).length;

  /// how many times it hasn't been said what to do about a name that is there already
  int get unansweredClashes => targets.map((t) {
    final strategies = chosen.expand(
      (f) => data.strategies(f, source!).map((s) => cell(f, s, t)),
    );
    return strategies.where((c) => c.leftOut == LeftOut.clash).length +
        createdGroups
            .where((g) => groupIn(g, t).leftOut == LeftOut.clash)
            .length;
  }).sum;

  bool get hasChoices => source != null && _chosen.isNotEmpty;

  /// whether there is anything to look at after the first step
  bool get canGoOn => hasChoices && targets.isNotEmpty;

  bool get canCopy =>
      canGoOn &&
      undecidedGroup == null &&
      problems == 0 &&
      unansweredClashes == 0 &&
      targets.any((t) => requestFor(t) != null);

  /// whether a feature is unlocked for the copy, so is locked again after it
  bool relocks(CopyEnvironment target) =>
      requestFor(target)?.features.any((f) => f.unlock) == true;

  /// What to ask the server for, or null if there is nothing to copy to [target].
  CopyStrategies? requestFor(CopyEnvironment target) {
    final from = source;
    if (from == null) return null;
    final groups = createdGroups
        .where((g) => groupIn(g, target).leftOut == null)
        .toList();
    final inGroups = groups.expand((g) => g.features.map((f) => f.id)).toSet();
    final features = <CopyStrategiesFeature>[];
    for (final f in chosen) {
      final sourceValue = from.values[f.key];
      final targetValue = target.values[f.key];
      if (sourceValue == null || targetValue == null) continue;
      final own = _own(f, target);
      final names = {
        ...?targetValue.rolloutStrategies?.map((s) => s.name),
        for (final s in data.strategies(f, from)) s.name,
      };
      final strategies = <CopyStrategy>[];
      for (final s in data.strategies(f, from)) {
        final c = cell(f, s, target);
        if (!c.copied) continue;
        String? name;
        if (own[s.id]?.$2 == true) {
          name = _newName(s.name, names);
          names.add(name);
        }
        strategies.add(
          CopyStrategy(
            type: switch (s.kind) {
              StrategyTooltipKind.application => CopyStrategyType.APPLICATION,
              StrategyTooltipKind.portfolio => CopyStrategyType.PORTFOLIO,
              _ => CopyStrategyType.FEATURE,
            },
            strategyId: s.id,
            targetStrategyId: own[s.id]?.$1?.id,
            name: name,
            value: c.value,
            // left out, one that is there keeps its own, and a new one has the source's
            percentage: c.percentage == (c.existing ?? s).percentage
                ? null
                : c.percentage,
          ),
        );
      }
      if (strategies.isEmpty && !inGroups.contains(f.id)) continue;
      features.add(
        CopyStrategiesFeature(
          featureId: f.id!,
          fromVersion: sourceValue.version,
          version: targetValue.version,
          unlock: targetValue.locked,
          strategies: strategies,
        ),
      );
    }
    if (features.isEmpty) return null;
    final names = _groupNamesIn(target);
    String? newName(FeatureGroup group) {
      if (!groupIn(group, target).sameName) return null;
      final name = _newName(group.name, names);
      names.add(name);
      return name;
    }

    return CopyStrategies(
      fromEnvironmentId: from.id,
      features: features,
      groups: [
        for (final g in groups)
          CopyStrategiesGroup(
            featureGroupId: g.id,
            version: g.version,
            name: newName(g),
            features: [
              for (final f in membersOf(g))
                CopyStrategiesGroupFeature(
                  featureId: f.id!,
                  value: cell(f, data.groupStrategy(g, f.id!), target).value,
                ),
            ],
          ),
      ],
    );
  }

  // finding features

  /// Everything a feature has in the source that could be copied, its groups' strategies included.
  List<SourceStrategy> toCopy(Feature feature) => [
    if (source case final from?) ...data.strategies(feature, from),
    for (final g in groupsOf(feature)) data.groupStrategy(g, feature.id!),
  ];

  /// The features and groups that match what is typed, by any of their names, and any of the filters ticked.
  (List<Feature>, List<FeatureGroup>) find(String text, Set<String> filters) {
    final from = source;
    if (from == null) return (const [], const []);
    final wanted = text.trim().toLowerCase();
    bool has(Iterable<String> names) =>
        wanted.isEmpty || names.any((n) => n.toLowerCase().contains(wanted));
    final filtered = {
      for (final (name, ids) in data.filters)
        if (filters.contains(name)) ...ids,
    };
    bool inFilters(Feature f) => filters.isEmpty || filtered.contains(f.id);

    final features = data.features
        .where(
          (f) =>
              inFilters(f) &&
              has([
                f.name,
                f.key,
                ...data.strategies(f, from).map((s) => s.name),
                ...groupsOf(f).map((g) => g.name),
              ]),
        )
        .toList();
    final groups = sourceGroups
        .where(
          (g) =>
              membersOf(g).any(inFilters) &&
              has([
                g.name,
                ...membersOf(g).expand((f) => [f.name, f.key]),
              ]),
        )
        .toList();
    return (features, groups);
  }
}
