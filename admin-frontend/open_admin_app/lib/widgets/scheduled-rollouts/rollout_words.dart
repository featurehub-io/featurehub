import 'dart:convert';

import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_utils.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';
import 'package:openapi_dart_common/openapi.dart';

final _format = DateFormat('yyyy-MM-dd HH:mm');

/// a point, in the browser's time zone
String pointText(DateTime at) => _format.format(at.toLocal());

/// what someone typed as a point, in the browser's time zone, or null if it isn't one
DateTime? pointFromText(String text) {
  try {
    return _format.parseStrict(text.trim());
  } on FormatException {
    return null;
  }
}

String valueText(AppLocalizations l10n, Object? value) => switch (value) {
  null => l10n.rolloutNoValue,
  NotKnown() => l10n.rolloutNotKnown,
  true => l10n.rolloutOn,
  false => l10n.rolloutOff,
  // JSON gives a whole number as 2 in a browser and 2.0 elsewhere
  final num n when n == n.roundToDouble() => n.toStringAsFixed(0),
  '' => l10n.rolloutEmptyText,
  _ => '$value',
};

/// what a scheduled rollout changes the value or percentage of
String targetWords(
  AppLocalizations l10n,
  ScheduledRolloutTargetType type,
  String? name,
) => switch (type) {
  ScheduledRolloutTargetType.FV_DEFAULT => l10n.rolloutDefaultValue,
  ScheduledRolloutTargetType.FV_INLINE => l10n.rolloutTargetStrategy(
    name ?? '',
  ),
  ScheduledRolloutTargetType.FV_APP_LINK =>
    l10n.rolloutTargetApplicationStrategy(name ?? ''),
  ScheduledRolloutTargetType.FV_PORTFOLIO_LINK =>
    l10n.rolloutTargetPortfolioStrategy(name ?? ''),
  ScheduledRolloutTargetType.FG_VALUE => l10n.rolloutTargetGroup(name ?? ''),
};

String percentText(int percentage) {
  final text = percentageText(percentage);
  return '${text.endsWith('.0') ? text.substring(0, text.length - 2) : text}%';
}

/// what a point changes something to, such as "25% · On"
String stepText(AppLocalizations l10n, DraftStep step) => [
  if (step.setsPercentage)
    step.percentage == null
        ? l10n.rolloutOwnPercentage
        : percentText(step.percentage!),
  if (step.setsValue) valueText(l10n, step.value),
].join(' · ');

String statusText(AppLocalizations l10n, ScheduledRolloutStatus status) =>
    switch (status) {
      ScheduledRolloutStatus.DRAFT => l10n.rolloutStatusDraft,
      ScheduledRolloutStatus.SCHEDULED => l10n.rolloutStatusScheduled,
      ScheduledRolloutStatus.RUNNING => l10n.rolloutStatusRunning,
      ScheduledRolloutStatus.PAUSED => l10n.rolloutStatusPaused,
      ScheduledRolloutStatus.STEPPING_BACK => l10n.rolloutStatusSteppingBack,
      ScheduledRolloutStatus.STEP_BACK_INCOMPLETE =>
        l10n.rolloutStatusStepBackIncomplete,
      ScheduledRolloutStatus.COMPLETED => l10n.rolloutStatusCompleted,
      ScheduledRolloutStatus.CANCELLED => l10n.rolloutStatusCancelled,
    };

/// how a scheduled rollout's status is said: an archived one keeps the status it had, which isn't what matters any more
String rolloutStatusText(AppLocalizations l10n, ScheduledRollout rollout) =>
    rollout.archivedAt == null
    ? statusText(l10n, rollout.status)
    : l10n.rolloutStatusArchived;

/// A status as an icon. Each has a shape of its own, as well as a colour.
class RolloutStatusIcon extends StatelessWidget {
  final ScheduledRollout rollout;

  const RolloutStatusIcon(this.rollout, {super.key});

  @override
  Widget build(BuildContext context) {
    final colours = Theme.of(context).colorScheme;
    final dark = colours.brightness == Brightness.dark;
    Color pick(int onLight, int onDark) => Color(dark ? onDark : onLight);
    final quiet = colours.onSurfaceVariant;
    final (icon, colour) = rollout.archivedAt != null
        ? (Icons.archive_outlined, quiet)
        : switch (rollout.status) {
            ScheduledRolloutStatus.DRAFT => (Icons.edit_note, quiet),
            ScheduledRolloutStatus.SCHEDULED => (
              Icons.schedule,
              pick(0xFF1565C0, 0xFF64B5F6),
            ),
            ScheduledRolloutStatus.RUNNING => (
              Icons.play_circle,
              pick(0xFF2E7D32, 0xFF81C784),
            ),
            ScheduledRolloutStatus.PAUSED => (
              Icons.pause_circle,
              pick(0xFFB26A00, 0xFFFFB74D),
            ),
            ScheduledRolloutStatus.STEPPING_BACK => (
              Icons.fast_rewind,
              pick(0xFF6A1B9A, 0xFFCE93D8),
            ),
            ScheduledRolloutStatus.STEP_BACK_INCOMPLETE => (
              Icons.error,
              colours.error,
            ),
            ScheduledRolloutStatus.COMPLETED => (
              Icons.check_circle,
              pick(0xFF00796B, 0xFF4DB6AC),
            ),
            ScheduledRolloutStatus.CANCELLED => (Icons.cancel, quiet),
          };
    // it is said in words beside it as well
    return Tooltip(
      message: rolloutStatusText(AppLocalizations.of(context)!, rollout),
      excludeFromSemantics: true,
      child: Icon(icon, color: colour, size: 28.0),
    );
  }
}

/// what is wrong, and what can be done about it
String problemText(
  AppLocalizations l10n,
  ScheduledRollout rollout,
  ScheduledRolloutProblem problem,
) {
  final feature = problem.featureKey ?? '';
  final target = rollout.featureValues
      .expand((f) => f.targets)
      .where((t) => t.id == problem.targetId)
      .firstOrNull;
  final text = switch (problem.code) {
    ScheduledRolloutProblemCode.TARGET_LOCKED => l10n.rolloutProblemLocked(
      feature,
    ),
    ScheduledRolloutProblemCode.TARGET_ORPHANED =>
      l10n.rolloutProblemTargetGone(target?.strategyName ?? '', feature),
    ScheduledRolloutProblemCode.FEATURE_ARCHIVED =>
      l10n.rolloutProblemFeatureArchived(feature),
    ScheduledRolloutProblemCode.NO_PERMISSION =>
      l10n.rolloutProblemNoPermission,
    ScheduledRolloutProblemCode.OWNER_ARCHIVED =>
      l10n.rolloutProblemOwnerArchived,
    ScheduledRolloutProblemCode.ENABLER_ARCHIVED =>
      l10n.rolloutProblemEnablerArchived,
    ScheduledRolloutProblemCode.MISSED_TICKS => l10n.rolloutProblemMissedTicks,
    ScheduledRolloutProblemCode.ENDED_WHILE_PAUSED =>
      l10n.rolloutProblemEndedWhilePaused,
    ScheduledRolloutProblemCode.STEP_BACK_INCOMPLETE =>
      l10n.rolloutProblemStepBackIncomplete,
    ScheduledRolloutProblemCode.CHANGE_FAILED =>
      l10n.rolloutProblemChangeFailed(feature),
    ScheduledRolloutProblemCode.RELOCK_FAILED =>
      l10n.rolloutProblemRelockFailed(feature),
  };
  // for the others it would only say the same again
  const explained = {
    ScheduledRolloutProblemCode.NO_PERMISSION,
    ScheduledRolloutProblemCode.STEP_BACK_INCOMPLETE,
    ScheduledRolloutProblemCode.CHANGE_FAILED,
    ScheduledRolloutProblemCode.RELOCK_FAILED,
  };
  final detail = problem.detail?.trim() ?? '';
  return detail.isEmpty || !explained.contains(problem.code)
      ? text
      : '$text $detail';
}

/// what is wrong with all of [rollout], or with what it does to one of the feature values it covers
List<ScheduledRolloutProblem> problemsFor(
  ScheduledRollout rollout,
  String? featureValueId,
) => [
  for (final p in rollout.problems)
    if (p.featureValueId == null || p.featureValueId == featureValueId) p,
];

/// Everything wrong with a scheduled rollout, in words, or only [problems].
class RolloutProblems extends StatelessWidget {
  final ScheduledRollout rollout;
  final List<ScheduledRolloutProblem>? problems;

  const RolloutProblems(this.rollout, {super.key, this.problems});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final error = Theme.of(context).colorScheme.error;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        for (final problem in problems ?? rollout.problems)
          Padding(
            padding: const EdgeInsets.only(top: 4.0),
            child: Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Icon(Icons.error_outline, size: 18.0, color: error),
                const SizedBox(width: 4.0),
                Expanded(
                  child: Text(
                    problemText(l10n, rollout, problem),
                    style: TextStyle(color: error),
                  ),
                ),
              ],
            ),
          ),
      ],
    );
  }
}

/// Why the server refused something about a scheduled rollout: it says every reason, in words. Empty if it didn't.
List<ScheduledRolloutRefusalReason> refusalReasons(Object error) {
  if (error is! ApiException || (error.code != 400 && error.code != 409)) {
    return const [];
  }
  try {
    return ScheduledRolloutRefusal.fromJson(jsonDecode(error.message ?? ''))
        .reasons;
  } catch (_) {
    return const [];
  }
}

/// Says what wasn't done to a scheduled rollout, and why, to someone who may no longer be looking at it.
class RolloutNotDone extends StatelessWidget {
  final String Function(AppLocalizations) says;
  final Object error;

  const RolloutNotDone({super.key, required this.says, required this.error});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final reasons = refusalReasons(error);
    return Text(
      [
        says(l10n),
        if (reasons.isEmpty) l10n.rolloutActionFailed,
        for (final r in reasons) r.message,
      ].join('\n'),
    );
  }
}
