import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_boxed_list.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:openapi_dart_common/openapi.dart';

/// What a change someone is about to make would take away from scheduled rollouts.
class RolloutImpact {
  static const none = RolloutImpact([]);

  final List<ScheduledRolloutImpactTarget> targets;

  /// whether there are others, in environments they can't see. The server says no more of them than that
  final bool others;

  /// false when the server couldn't say
  final bool known;

  const RolloutImpact(this.targets, {this.others = false}) : known = true;
  const RolloutImpact.unknown()
    : targets = const [],
      others = false,
      known = false;

  bool get needsWarning => !known || others || targets.isNotEmpty;
}

/// Asks what a change would take away from scheduled rollouts. It never throws: not being able to ask isn't a reason
/// to stop the change, only to say so.
class RolloutImpactChecker {
  final ApiClient _client;

  RolloutImpactChecker(this._client);

  /// Saving [value], which no longer has what is in [removed]. Only that is warned of: something else can be missing
  /// from it only because someone added it since the page was opened, and saving doesn't take that away.
  Future<RolloutImpact> savingFeatureValue(
    String environmentId,
    FeatureValue value,
    Set<(ScheduledRolloutTargetType, String?)> removed,
  ) async {
    if (removed.isEmpty) return RolloutImpact.none;
    final found = await _ask([
      environmentId,
    ], ScheduledRolloutImpactRequest(featureValue: value));
    return found.known
        ? RolloutImpact([
            for (final t in found.targets)
              if (removed.contains((t.target.type, t.target.strategyRef))) t,
          ])
        : found;
  }

  /// Taking the features with the ids [leaving] out of a feature group.
  Future<RolloutImpact> leavingGroup(
    String environmentId,
    String groupId,
    List<String> leaving,
  ) async => leaving.isEmpty
      ? RolloutImpact.none
      : await _ask(
          [environmentId],
          ScheduledRolloutImpactRequest(
            featureGroupId: groupId,
            featureIdsLeavingGroup: leaving,
          ),
        );

  Future<RolloutImpact> deletingGroup(String environmentId, String groupId) =>
      _ask([
        environmentId,
      ], ScheduledRolloutImpactRequest(featureGroupId: groupId));

  Future<RolloutImpact> deletingApplicationStrategy(
    String applicationId,
    String strategyId,
  ) => _find(
    () async => [
      for (final e in await EnvironmentServiceApi(
        _client,
      ).findEnvironments(applicationId))
        e.id,
    ],
    ScheduledRolloutImpactRequest(applicationStrategyId: strategyId),
    (api) =>
        api.applicationStrategyScheduledRollouts(applicationId, strategyId),
  );

  Future<RolloutImpact> deletingPortfolioStrategy(
    String portfolioId,
    String strategyId,
  ) => _find(
    () async => [
      for (final a in await ApplicationServiceApi(
        _client,
      ).findApplications(portfolioId, includeEnvironments: true))
        for (final e in a.environments) e.id,
    ],
    ScheduledRolloutImpactRequest(portfolioStrategyId: strategyId),
    (api) => api.portfolioStrategyScheduledRollouts(portfolioId, strategyId),
  );

  /// Someone who can delete a shared strategy may not see any environment. They are told by [unseen] only whether there
  /// are any scheduled rollouts.
  Future<RolloutImpact> _find(
    Future<List<String>> Function() environments,
    ScheduledRolloutImpactRequest request,
    Future<ScheduledRolloutsAffected> Function(ScheduledRolloutServiceApi api)
    unseen,
  ) async {
    var seen = const <String>[];
    try {
      seen = await environments();
    } catch (e) {
      if (!_cannotSee(e)) return const RolloutImpact.unknown();
    }
    final found = await _askFirst(seen, request);
    if (found != null) return found;
    try {
      final answer = await unseen(ScheduledRolloutServiceApi(_client));
      return RolloutImpact(const [], others: answer.affected);
    } catch (e) {
      // they can't delete it, or it is gone already, which deleting it says
      return _cannotSee(e) ? RolloutImpact.none : const RolloutImpact.unknown();
    }
  }

  Future<RolloutImpact> _ask(
    List<String> environments,
    ScheduledRolloutImpactRequest request,
  ) async => await _askFirst(environments, request) ?? RolloutImpact.none;

  /// The first of [environments] that they can see answers for all of them: a shared strategy is looked for in every
  /// one they can see. Null if they can't see any.
  Future<RolloutImpact?> _askFirst(
    List<String> environments,
    ScheduledRolloutImpactRequest request,
  ) async {
    final api = ScheduledRolloutServiceApi(_client);
    for (final id in environments) {
      try {
        final found = await api.scheduledRolloutImpact(id, request);
        return RolloutImpact(found.targets, others: found.others == true);
      } catch (e) {
        if (!_cannotSee(e)) return const RolloutImpact.unknown();
      }
    }
    return null;
  }

  static bool _cannotSee(Object e) =>
      e is ApiException && (e.code == 403 || e.code == 404);
}

/// How many scheduled rollouts [impact] is about: one can change something in many feature values.
int _count(RolloutImpact impact) =>
    {for (final t in impact.targets) t.scheduledRolloutId}.length;

/// Each scheduled rollout there is, with what is said of it under its name.
class _Affected extends StatelessWidget {
  final RolloutImpact impact;
  final String Function(ScheduledRolloutImpactTarget target) says;

  /// where a scheduled rollout is, if it could be in more than one place
  final String Function(ScheduledRolloutImpactTarget target)? where;
  final Color? colour;

  const _Affected(this.impact, {required this.says, this.where, this.colour});

  @override
  Widget build(BuildContext context) {
    final small = Theme.of(context).textTheme.bodySmall
        ?.copyWith(color: colour);
    final rollouts = <String, List<ScheduledRolloutImpactTarget>>{};
    for (final t in impact.targets) {
      (rollouts[t.scheduledRolloutId] ??= []).add(t);
    }
    return FHBoxedList(
      colour: colour,
      rows: [
        for (final targets in rollouts.values)
          Padding(
            padding: const EdgeInsets.all(12.0),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Wrap(
                  spacing: FHSpace.small,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    Text(
                      targets.first.scheduledRolloutName,
                      style: const TextStyle(fontWeight: FontWeight.bold),
                    ),
                    if (where case final where?)
                      Text(where(targets.first), style: small),
                  ],
                ),
                for (final line in {for (final t in targets) says(t)})
                  Text(line, style: small),
              ],
            ),
          ),
      ],
    );
  }
}

/// What is deleted that a scheduled rollout can change.
enum RolloutImpactOf { applicationStrategy, portfolioStrategy, featureGroup }

/// Says which scheduled rollouts would no longer change something that is about to be deleted, or that it isn't known.
class RolloutImpactNotice extends StatelessWidget {
  final RolloutImpact impact;
  final RolloutImpactOf of;

  const RolloutImpactNotice(this.impact, {super.key, required this.of});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final group = of == RolloutImpactOf.featureGroup;
    final count = _count(impact);
    // only a shared strategy is used in environments other than the one they are in
    return impact.known && count == 0
        ? FHNotice(
            title: l10n.rolloutImpactDeleteHiddenTitle,
            child: Text(l10n.rolloutImpactDeleteHidden),
          )
        : impact.known
        ? FHNotice(
            title: l10n.rolloutImpactDeleteTitle(count),
            child: Builder(
              builder: (context) => Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                spacing: FHSpace.small,
                children: [
                  Text(
                    group
                        ? l10n.rolloutImpactDeleteGroup(count)
                        : l10n.rolloutImpactDeleteStrategy(count),
                  ),
                  _Affected(
                    impact,
                    says: (t) => t.featureKey,
                    where: switch (of) {
                      RolloutImpactOf.applicationStrategy => (
                        t,
                      ) => t.environmentName,
                      RolloutImpactOf.portfolioStrategy => (
                        t,
                      ) => '${t.applicationName} · ${t.environmentName}',
                      // it is only in the one environment
                      RolloutImpactOf.featureGroup => null,
                    },
                    colour: DefaultTextStyle.of(context).style.color,
                  ),
                  if (impact.others) Text(l10n.rolloutImpactDeleteHiddenToo),
                ],
              ),
            ),
          )
        : FHNotice(
            title: l10n.rolloutImpactUnknownTitle,
            child: Text(
              group
                  ? l10n.rolloutImpactDeleteGroupUnknown
                  : l10n.rolloutImpactDeleteStrategyUnknown,
            ),
          );
  }
}

/// Whether to go ahead with a save that has [impact]: they are only asked if there is something to warn of. Closing
/// the question in any way is a no.
Future<bool> confirmRolloutImpact(
  ManagementRepositoryClientBloc client,
  RolloutImpact impact,
) {
  if (!impact.needsWarning) return Future.value(true);
  final answer = Completer<bool>();
  client.addOverlay(
    (_) => _ImpactDialog(client: client, impact: impact, answer: answer),
  );
  return answer.future;
}

class _ImpactDialog extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final RolloutImpact impact;
  final Completer<bool> answer;

  const _ImpactDialog({
    required this.client,
    required this.impact,
    required this.answer,
  });

  @override
  State<_ImpactDialog> createState() => _ImpactDialogState();
}

class _ImpactDialogState extends State<_ImpactDialog> {
  @override
  void dispose() {
    if (!widget.answer.isCompleted) widget.answer.complete(false);
    super.dispose();
  }

  void _go() {
    if (!widget.answer.isCompleted) widget.answer.complete(true);
    widget.client.removeOverlay();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final impact = widget.impact;
    final count = _count(impact);
    return FHAlertDialog(
      title: Row(
        spacing: 12.0,
        children: [
          Icon(Icons.warning, size: 28.0, color: FHColors.of(context).warning),
          Expanded(
            child: Text(
              impact.known
                  ? l10n.rolloutImpactTitle(count)
                  : l10n.rolloutImpactUnknownTitle,
            ),
          ),
        ],
      ),
      content: SizedBox(
        width: 480,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 12.0,
          children: [
            Text(
              impact.known
                  ? l10n.rolloutImpactHelp(count)
                  : l10n.rolloutImpactUnknown,
            ),
            if (impact.known)
              _Affected(
                impact,
                says: (t) => l10n.rolloutImpactTarget(
                  t.featureKey,
                  targetWords(l10n, t.target.type, t.target.strategyName),
                ),
              ),
          ],
        ),
      ),
      actions: [
        FHFlatButtonTransparent(
          title: l10n.rolloutImpactKeepEditing,
          keepCase: true,
          onPressed: widget.client.removeOverlay,
        ),
        FHTestId(
          'rollout-impact-save',
          child: FilledButton(
            onPressed: _go,
            child: Text(l10n.rolloutImpactSave),
          ),
        ),
      ],
    );
  }
}
