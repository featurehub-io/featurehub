import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';

/// What environment labels mean, as the server applies them: an environment is a production one when one of its labels
/// is shown as production, and of its labels that say how a new feature's value starts, the stricter wins (locked beats
/// unlocked, retired beats not retired). When none says, a flag (boolean) starts locked, anything else unlocked, and
/// nothing starts retired.

/// Whether [environment] is a production one: one of its labels is shown as production. The environment's deprecated
/// `production` field is never used.
bool isProductionEnvironment(Environment environment) =>
    environment.labels?.any((label) => label.shownAsProduction) ?? false;

/// true if any of [settings] says true, false if they all say false, null if none says.
bool? _stricter(Iterable<bool?> settings) {
  final said = settings.whereType<bool>();
  if (said.isEmpty) return null;
  return said.any((s) => s);
}

/// Whether a new feature's value starts locked in an environment with [labels]: null when none of them says.
bool? startsLocked(Iterable<EnvironmentLabel> labels) => _stricter(labels.map((l) => l.lockDefault));

/// Whether a new feature's value starts retired in an environment with [labels]: null when none of them says.
bool? startsRetired(Iterable<EnvironmentLabel> labels) => _stricter(labels.map((l) => l.retireDefault));

/// What one label says of new features, such as "New features start locked, not retired".
String describeLabel(EnvironmentLabel label, AppLocalizations l10n) {
  final parts = <String>[
    if (label.lockDefault == true) l10n.envLabelPartLocked,
    if (label.lockDefault == false) l10n.envLabelPartUnlocked,
    if (label.retireDefault == true) l10n.envLabelPartRetired,
    if (label.retireDefault == false) l10n.envLabelPartNotRetired,
  ];

  if (parts.isEmpty) return l10n.envLabelSaysNothing;
  return l10n.envLabelNewFeaturesStart(parts.join(l10n.envLabelPartSeparator));
}

/// How a new feature's value starts in an environment with [labels], with what applies when no label says.
String describeEnvironmentLabels(Iterable<EnvironmentLabel> labels, AppLocalizations l10n) {
  final locked = startsLocked(labels);
  final retired = startsRetired(labels) ?? false;

  final lock = locked == null
      ? l10n.envLabelPartLockedIfFlag
      : (locked ? l10n.envLabelPartLocked : l10n.envLabelPartUnlocked);
  final retire = retired ? l10n.envLabelPartRetired : l10n.envLabelPartNotRetired;

  return l10n.envLabelNewFeaturesStart([lock, retire].join(l10n.envLabelPartSeparator));
}
