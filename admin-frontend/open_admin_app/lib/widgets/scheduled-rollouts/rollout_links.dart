import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_match.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_pull_plan.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_table.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

/// Whether a copy has changes to pull, in words, colour and icon.
class RolloutPullTag extends StatelessWidget {
  final bool changes;

  const RolloutPullTag({super.key, required this.changes});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final colours = FHColors.of(context);
    final scheme = Theme.of(context).colorScheme;
    return changes
        ? RolloutTag(
            icon: Icons.sync,
            text: l10n.rolloutPullTag,
            background: scheme.primaryContainer,
            foreground: scheme.onPrimaryContainer,
          )
        : RolloutTag(
            icon: Icons.check,
            text: l10n.rolloutPullUpToDate,
            background: colours.successContainer,
            foreground: colours.onSuccessContainer,
          );
  }
}

/// Says what something does before doing it, and every reason the server gives for refusing it.
class RolloutConfirmDialog extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final String title;
  final List<String> says;
  final String confirm;

  /// what the button that does nothing says, if not to cancel
  final String? keep;
  final Future<void> Function() onConfirm;

  /// called once it has been tried, with what went wrong if it was refused. They may have left by then
  final void Function(Object? error)? onTried;

  /// whether what it asks is out of date, so that it closes when it is refused for that
  final bool Function(Object error)? closesOn;

  const RolloutConfirmDialog({
    super.key,
    required this.client,
    required this.title,
    required this.says,
    required this.confirm,
    this.keep,
    required this.onConfirm,
    this.onTried,
    this.closesOn,
  });

  @override
  State<RolloutConfirmDialog> createState() => _RolloutConfirmDialogState();
}

class _RolloutConfirmDialogState extends State<RolloutConfirmDialog> {
  bool _running = false;
  List<String> _errors = const [];

  Future<void> _run() async {
    if (_running) return;
    setState(() => _running = true);
    Object? failed;
    try {
      await widget.onConfirm();
      // closed meanwhile, it isn't the one that is showing
      if (mounted) widget.client.removeOverlay();
    } catch (e) {
      failed = e;
      if (!mounted) return;
      if (widget.closesOn?.call(e) ?? false) {
        return widget.client.removeOverlay();
      }
      final reasons = refusalReasons(e);
      setState(() {
        _running = false;
        _errors = reasons.isEmpty
            ? [AppLocalizations.of(context)!.rolloutActionFailed]
            : [for (final r in reasons) r.message];
      });
    } finally {
      widget.onTried?.call(failed);
    }
  }

  @override
  Widget build(BuildContext context) => FHAlertDialog(
    title: Text(widget.title),
    content: SizedBox(
      width: 480.0,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12.0,
        children: [
          for (final s in widget.says) Text(s),
          for (final e in _errors)
            Text(
              e,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
        ],
      ),
    ),
    actions: [
      FHFlatButtonTransparent(
        title: widget.keep ?? AppLocalizations.of(context)!.cancel,
        keepCase: true,
        onPressed: widget.client.removeOverlay,
      ),
      FHTestId(
        'rollout-confirm-ok',
        child: FilledButton(
          onPressed: _running ? null : _run,
          child: Text(widget.confirm),
        ),
      ),
    ],
  );
}

/// Asks whether to leave the changes made up to [revision] of what [rollout] was copied from.
void askToSkip(
  AppLocalizations l10n,
  ScheduledRolloutsBloc bloc,
  ScheduledRollout rollout,
  int revision, {
  required void Function(Object? error) onTried,
  bool Function(Object error)? closesOn,
}) => bloc.mrClient.addOverlay(
  (_) => RolloutConfirmDialog(
    client: bloc.mrClient,
    title: l10n.rolloutPullSkipTitle,
    says: [l10n.rolloutPullSkipHelp(bloc.environmentOf(rollout))],
    confirm: l10n.rolloutPullSkip,
    onConfirm: () => bloc.skipPull(rollout, revision),
    onTried: onTried,
    closesOn: closesOn,
  ),
);

/// Says that what [rollout] was copied from has changed since, and what can be done about it.
class RolloutPullBanner extends StatelessWidget {
  final ScheduledRolloutsBloc bloc;
  final ScheduledRollout rollout;

  /// null until they have been read
  final ScheduledRolloutLinked? original;
  final ScheduledRolloutPullPreview? preview;

  /// called when it may have changed
  final VoidCallback onTried;

  const RolloutPullBanner({
    super.key,
    required this.bloc,
    required this.rollout,
    required this.original,
    required this.preview,
    required this.onTried,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final by = original?.whoUpdated?.name;
    final at = original?.whenUpdated;
    final differs = preview == null ? '' : differsWords(l10n, preview!);
    return FHNotice(
      kind: FHNoticeKind.info,
      title: l10n.rolloutPullChanged(rollout.upstream?.environmentName ?? ''),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: FHSpace.small,
        children: [
          Text(
            [
              if (by != null && at != null)
                l10n.rolloutPullUpdated(by, pointText(at)),
              if (differs.isNotEmpty) l10n.rolloutPullDiffers(differs),
              l10n.rolloutPullNotYet,
              if (!rollout.canEdit) l10n.rolloutPullOnlyEditors,
            ].join(' '),
          ),
          if (rollout.canEdit)
            Wrap(
              spacing: FHSpace.small,
              runSpacing: FHSpace.small,
              children: [
                FHTestId(
                  'rollout-pull-review',
                  child: FilledButton(
                    onPressed: () => bloc
                        .reviewPull(rollout)
                        .catchError(
                          (Object e, StackTrace s) =>
                              bloc.mrClient.dialogError(e, s),
                        ),
                    child: Text(l10n.rolloutPullReview),
                  ),
                ),
                FHTestId(
                  'rollout-pull-skip',
                  child: TextButton(
                    // only what they have been shown can be skipped
                    onPressed: preview == null
                        ? null
                        : () => askToSkip(
                            l10n,
                            bloc,
                            rollout,
                            preview!.upstreamRevision,
                            onTried: (_) => onTried(),
                          ),
                    child: Text(l10n.rolloutPullSkip),
                  ),
                ),
              ],
            ),
        ],
      ),
    );
  }
}

/// What a scheduled rollout was copied from, and the copies made from it.
class RolloutLinksPanel extends StatelessWidget {
  final ScheduledRolloutsBloc bloc;
  final ScheduledRollout rollout;
  final ScheduledRolloutLinks links;

  /// called when it may have changed
  final VoidCallback onTried;

  const RolloutLinksPanel({
    super.key,
    required this.bloc,
    required this.rollout,
    required this.links,
    required this.onTried,
  });

  void _unlink(AppLocalizations l10n, ScheduledRolloutLinked original) {
    final name = original.name;
    final environment = original.environmentName ?? '';
    bloc.mrClient.addOverlay(
      (_) => RolloutConfirmDialog(
        client: bloc.mrClient,
        title: name == null
            ? l10n.rolloutUnlinkTitleUnseen
            : l10n.rolloutUnlinkTitle(environment),
        says: [
          name == null
              ? l10n.rolloutUnlinkHelpUnseen
              : l10n.rolloutUnlinkHelp(name, environment),
          l10n.rolloutUnlinkForGood,
        ],
        confirm: l10n.rolloutUnlink,
        keep: l10n.rolloutUnlinkKeep,
        onConfirm: () => bloc.unlink(rollout),
        onTried: (_) => onTried(),
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final original = links.upstream;
    final copies = links.copies;
    return RolloutPanel(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: 12.0,
        children: [
          Row(
            spacing: FHSpace.small,
            children: [
              Icon(
                Icons.link,
                size: 20.0,
                color: theme.colorScheme.onSurfaceVariant,
              ),
              Flexible(
                child: Text(
                  l10n.rolloutLinked,
                  style: theme.textTheme.titleMedium,
                ),
              ),
            ],
          ),
          if (original != null) ...[
            Text(
              original.id == null
                  ? l10n.rolloutLinkedUnseen
                  : l10n.rolloutLinkedOriginalHelp,
            ),
            _linked(
              context,
              original,
              above: l10n.rolloutLinkedOriginal,
              // it is this one that would pull them
              copyStatus: rollout.status,
              copyArchived: rollout.archivedAt != null,
              action: !rollout.canEdit || rollout.archivedAt != null
                  ? null
                  : FHTestId(
                      'rollout-unlink',
                      child: TextButton(
                        onPressed: () => _unlink(l10n, original),
                        child: Text(l10n.rolloutUnlink),
                      ),
                    ),
            ),
          ],
          if (original != null && copies.isNotEmpty) const Divider(),
          if (copies.isNotEmpty) Text(l10n.rolloutLinkedCopies(copies.length)),
          for (final c in copies)
            _linked(
              context,
              c,
              below: switch (c.owner?.name) {
                null => null,
                final owner => l10n.rolloutOwnedBy(owner),
              },
              copyStatus: c.status,
              copyArchived: c.archived == true,
            ),
        ],
      ),
    );
  }

  Widget _linked(
    BuildContext context,
    ScheduledRolloutLinked linked, {
    String? above,
    String? below,
    required ScheduledRolloutStatus? copyStatus,
    required bool copyArchived,
    Widget? action,
  }) {
    final l10n = AppLocalizations.of(context)!;
    final small = Theme.of(context).textTheme.bodySmall;
    final environment = bloc.environments.firstWhereOrNull(
      (e) => e.id == linked.environmentId,
    );
    final status = linked.status;
    return Wrap(
      spacing: FHSpace.medium,
      runSpacing: FHSpace.extraSmall,
      crossAxisAlignment: WrapCrossAlignment.center,
      children: [
        if (linked.id != null) ...[
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              if (above != null) Text(above, style: small),
              FHTestId(
                'rollout-linked-${linked.environmentName}-${linked.name}',
                child: TextButton(
                  style: TextButton.styleFrom(
                    padding: EdgeInsets.zero,
                    alignment: Alignment.centerLeft,
                  ),
                  onPressed: () => bloc
                      .viewLinked(linked)
                      .catchError(
                        (Object e, StackTrace s) =>
                            bloc.mrClient.dialogError(e, s),
                      ),
                  child: Text(linked.name ?? ''),
                ),
              ),
              if (below != null) Text(below, style: small),
            ],
          ),
          EnvironmentName(
            name: linked.environmentName ?? '',
            policy: environment?.policy,
          ),
          if (status != null)
            Text(
              linked.archived == true
                  ? l10n.rolloutStatusArchived
                  : statusText(l10n, status),
              style: small,
            ),
          // one that can't take changes any more is neither
          if (takesChanges(copyStatus) && !copyArchived)
            RolloutPullTag(changes: linked.changesToPull == true),
        ],
        ?action,
      ],
    );
  }
}
