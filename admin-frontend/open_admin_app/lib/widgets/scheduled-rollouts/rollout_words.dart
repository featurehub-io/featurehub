import 'dart:convert';

import 'package:intl/intl.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_utils.dart';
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
  true => l10n.rolloutOn,
  false => l10n.rolloutOff,
  // JSON gives a whole number as 2 in a browser and 2.0 elsewhere
  final num n when n == n.roundToDouble() => n.toStringAsFixed(0),
  '' => l10n.rolloutEmptyText,
  _ => '$value',
};

String percentText(int percentage) {
  final text = percentageText(percentage);
  return '${text.endsWith('.0') ? text.substring(0, text.length - 2) : text}%';
}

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
