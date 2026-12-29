import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_table.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';

/// What a scheduled rollout did at each point, and each time it was stepped back, newest first. It is only read once
/// it is opened, and then as often as the scheduled rollout is: what it did can change without it changing.
class RolloutHistory extends StatefulWidget {
  /// how many are shown at first, and how many more each time more are asked for
  static const page = 20;

  final ScheduledRollout rollout;
  final Future<ScheduledRolloutLog> Function() read;

  /// how many times [rollout] has been read
  final int looks;

  const RolloutHistory({
    super.key,
    required this.rollout,
    required this.read,
    required this.looks,
  });

  @override
  State<RolloutHistory> createState() => _RolloutHistoryState();
}

class _RolloutHistoryState extends State<RolloutHistory> {
  bool _open = false;
  int _shown = RolloutHistory.page;

  /// null until it has been read
  List<ScheduledRolloutLogEntry>? _entries;
  Object? _error;
  int _reads = 0;

  @override
  void didUpdateWidget(RolloutHistory old) {
    super.didUpdateWidget(old);
    if (_open && old.looks != widget.looks) _read();
  }

  /// What was read before stays until there is something newer to show. An answer that comes after it was asked for
  /// again is dropped.
  Future<void> _read() async {
    final asked = ++_reads;
    try {
      final log = await widget.read();
      if (!mounted || asked != _reads) return;
      setState(() {
        _entries = log.entries;
        _error = null;
      });
    } catch (e) {
      if (!mounted || asked != _reads) return;
      setState(() => _error = e);
    }
  }

  void _toggle() {
    setState(() {
      _open = !_open;
      _shown = RolloutHistory.page;
    });
    if (_open) _read();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return RolloutPanel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              Expanded(
                child: Text(
                  l10n.rolloutHistory,
                  style: theme.textTheme.titleMedium,
                ),
              ),
              FHTestId(
                'rollout-history-toggle',
                child: TextButton.icon(
                  icon: Icon(_open ? Icons.expand_less : Icons.expand_more),
                  label: Text(
                    _open ? l10n.rolloutHistoryHide : l10n.rolloutHistoryShow,
                  ),
                  onPressed: _toggle,
                ),
              ),
            ],
          ),
          if (_open) ..._body(l10n, theme),
        ],
      ),
    );
  }

  List<Widget> _body(AppLocalizations l10n, ThemeData theme) {
    final entries = _entries;
    return [
      if (_error != null) FHLoadingError(error: _error, onRetry: _read),
      if (entries == null && _error == null) const FHLoadingIndicator(),
      if (entries != null) ...[
        if (entries.isEmpty) Text(l10n.rolloutHistoryNone),
        for (final e in entries.take(_shown)) _entry(l10n, theme, e),
        if (entries.length > _shown)
          FHTestId(
            'rollout-history-more',
            child: TextButton(
              onPressed: () => setState(() => _shown += RolloutHistory.page),
              child: Text(l10n.rolloutHistoryMore),
            ),
          ),
      ],
    ];
  }

  Widget _entry(
    AppLocalizations l10n,
    ThemeData theme,
    ScheduledRolloutLogEntry entry,
  ) {
    final done = entry.whenDone;
    final undone = entry.undoneAt;
    final who = entry.who?.name;
    return Padding(
      key: ValueKey(entry.id),
      padding: const EdgeInsets.symmetric(vertical: 8.0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(
            historyTitle(l10n, widget.rollout, entry),
            style: theme.textTheme.titleSmall,
          ),
          Text(
            [
              done == null
                  ? l10n.rolloutHistoryNotDone
                  : entry.incomplete == true
                  ? l10n.rolloutHistoryIncomplete(pointText(done))
                  : l10n.rolloutHistoryDone(pointText(done)),
              if (who != null) l10n.rolloutHistoryBy(who),
              if (undone != null) l10n.rolloutHistoryUndone(pointText(undone)),
            ].join(' · '),
            style: theme.textTheme.bodySmall,
          ),
          if (entry.results.isEmpty && done != null)
            Text(l10n.rolloutHistoryNoResults),
          for (final r in entry.results) _result(l10n, theme, entry, r),
        ],
      ),
    );
  }

  Widget _result(
    AppLocalizations l10n,
    ThemeData theme,
    ScheduledRolloutLogEntry entry,
    ScheduledRolloutLogResult result,
  ) {
    final bad = _attention.contains(result.result);
    final colours = theme.colorScheme;
    return Padding(
      padding: const EdgeInsets.only(top: 4.0),
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Icon(
            bad ? Icons.error_outline : Icons.check,
            size: 18.0,
            color: bad ? colours.error : colours.onSurfaceVariant,
          ),
          const SizedBox(width: 4.0),
          Expanded(
            child: Text(
              historyResult(
                l10n,
                widget.rollout,
                result,
                stepBack: entry.stepBack,
              ),
            ),
          ),
        ],
      ),
    );
  }
}

/// what didn't happen, though it was meant to
const _attention = {
  ScheduledRolloutResult.SKIPPED_LOCKED,
  ScheduledRolloutResult.SKIPPED_ORPHANED,
  ScheduledRolloutResult.SKIPPED_PAUSED,
  ScheduledRolloutResult.SKIPPED_ENABLER_ARCHIVED,
  ScheduledRolloutResult.SKIPPED_NO_PERMISSION,
  ScheduledRolloutResult.SKIPPED_ORGANISATION_ARCHIVED,
  ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED,
  ScheduledRolloutResult.SUPERSEDED,
  ScheduledRolloutResult.FAILED,
};

/// What ran. A point is only numbered while the scheduled rollout still has it: editing it can take points away.
String historyTitle(
  AppLocalizations l10n,
  ScheduledRollout rollout,
  ScheduledRolloutLogEntry entry,
) {
  final at = entry.pointAt;
  if (at == null) {
    return entry.stepBack
        ? l10n.rolloutHistoryStepBackStart
        : l10n.rolloutHistory;
  }
  final points = rollout.points.sorted((a, b) => a.compareTo(b));
  final index = points.indexWhere((p) => p.isAtSameMomentAs(at));
  final point = [
    if (index >= 0) l10n.rolloutPointNumber(index + 1),
    pointText(at),
  ].join(' · ');
  if (entry.stepBack) return l10n.rolloutHistoryStepBack(point);
  return switch (entry.kind) {
    ScheduledRolloutTickKind.CATCH_UP => l10n.rolloutHistoryCatchUp(point),
    ScheduledRolloutTickKind.FINISH_NOW => l10n.rolloutHistoryFinish(point),
    ScheduledRolloutTickKind.RETRY => l10n.rolloutHistoryRetry(point),
    ScheduledRolloutTickKind.POINT || null => point,
  };
}

/// What happened to one part of it, or to all of it, in words.
String historyResult(
  AppLocalizations l10n,
  ScheduledRollout rollout,
  ScheduledRolloutLogResult result, {
  required bool stepBack,
}) {
  final message = result.message?.trim() ?? '';
  final happened = switch (result.result) {
    ScheduledRolloutResult.APPLIED => l10n.rolloutResultApplied,
    ScheduledRolloutResult.NO_CHANGE => l10n.rolloutResultNoChange,
    ScheduledRolloutResult.SKIPPED_LOCKED => l10n.rolloutResultLocked,
    ScheduledRolloutResult.SKIPPED_ORPHANED => l10n.rolloutResultGone,
    ScheduledRolloutResult.SKIPPED_PAUSED => l10n.rolloutResultNotRun,
    ScheduledRolloutResult.SKIPPED_ENABLER_ARCHIVED =>
      l10n.rolloutResultEnablerArchived,
    ScheduledRolloutResult.SKIPPED_NO_PERMISSION =>
      l10n.rolloutResultNoPermission,
    ScheduledRolloutResult.SKIPPED_ORGANISATION_ARCHIVED =>
      l10n.rolloutResultOrganisationArchived,
    ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED =>
      l10n.rolloutResultFeatureArchived,
    ScheduledRolloutResult.SUPERSEDED => l10n.rolloutResultSuperseded,
    ScheduledRolloutResult.FAILED => l10n.rolloutResultFailed,
    ScheduledRolloutResult.UNDONE => l10n.rolloutResultUndone,
    ScheduledRolloutResult.UNDO_CONFLICT => l10n.rolloutResultKept,
    ScheduledRolloutResult.UNDO_OVERWRITTEN => l10n.rolloutResultOverwritten,
  };
  // for the others the message would only say the same again
  const explained = {
    ScheduledRolloutResult.SKIPPED_PAUSED,
    ScheduledRolloutResult.SKIPPED_NO_PERMISSION,
    ScheduledRolloutResult.FAILED,
  };
  final says = explained.contains(result.result) && message.isNotEmpty
      ? '$happened $message'
      : happened;

  if (result.featureValueId == null) return says;
  final feature = rollout.featureValues.firstWhereOrNull(
    (f) => f.featureValueId == result.featureValueId,
  );
  if (feature == null) return '${l10n.rolloutHistoryFeatureGone} · $says';
  final target = feature.targets.firstWhereOrNull(
    (t) => t.id == result.targetId,
  );
  final what = target != null
      ? targetWords(l10n, target.type, target.strategyName)
      : result.targetId != null
      ? l10n.rolloutHistoryTargetGone
      : stepBack
      ? _undid(l10n, result.result, message)
      : null;
  return [feature.featureKey, ?what, says].join(' · ');
}

/// Which part of a feature value a step back's result is about. It has no target, but its message names it: "default
/// value", "uni percentage" or "lock: locked".
String? _undid(
  AppLocalizations l10n,
  ScheduledRolloutResult result,
  String message,
) {
  if (const {
    ScheduledRolloutResult.FAILED,
    ScheduledRolloutResult.SKIPPED_FEATURE_ARCHIVED,
  }.contains(result)) {
    return null;
  }
  return switch (message) {
    '' => null,
    'default value' => l10n.rolloutDefaultValue,
    'lock: locked' => '${l10n.rolloutStepBackLock} · ${l10n.rolloutLocked}',
    'lock: unlocked' => '${l10n.rolloutStepBackLock} · ${l10n.rolloutUnlocked}',
    _ when message.endsWith(' percentage') => l10n.rolloutHistoryPercentageOf(
      message.substring(0, message.length - ' percentage'.length),
    ),
    _ when message.endsWith(' value') => l10n.rolloutHistoryValueOf(
      message.substring(0, message.length - ' value'.length),
    ),
    _ => message,
  };
}
