import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/feature-history/feature_history_bloc.dart';
import 'package:open_admin_app/widgets/features/feature-history/feature_history_changes.dart';
import 'package:open_admin_app/widgets/features/feature-value-page/feature_value_page_bloc.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/features/strategy_rule_text.dart';

/// The History tab of the page of a feature's value: what was changed in the environment the page is on, or in all of
/// those they can see. It is read each time the tab is opened.
class FeatureHistoryTab extends StatefulWidget {
  final FeatureValuePageBloc bloc;
  final FeatureValuePage page;
  final EnvironmentFeatureValues environment;

  const FeatureHistoryTab({
    super.key,
    required this.bloc,
    required this.page,
    required this.environment,
  });

  @override
  State<FeatureHistoryTab> createState() => _FeatureHistoryTabState();
}

class _FeatureHistoryTabState extends State<FeatureHistoryTab> {
  late final FeatureHistoryBloc _history;
  bool _all = false;
  final _open = <String>{};

  @override
  void initState() {
    super.initState();
    _history = FeatureHistoryBloc(
      widget.bloc.mrClient,
      widget.bloc.applicationId,
      widget.page.feature.id!,
    );
    _read();
  }

  @override
  void dispose() {
    _history.dispose();
    super.dispose();
  }

  /// those whose value they can see
  List<EnvironmentFeatureValues> get _environments => [
    for (final e in widget.page.environments)
      if (widget.page.value(e) != null) e,
  ];

  void _read() => _history.show([
    if (_all)
      for (final e in _environments) e.environmentId,
    if (!_all) widget.environment.environmentId,
  ]);

  void _show(bool all) {
    if (_all == all) return;
    setState(() => _all = all);
    _read();
  }

  void _toggle(String id) =>
      setState(() => _open.remove(id) ? null : _open.add(id));

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<FeatureHistoryShown?>(
      stream: _history.shown,
      builder: (context, snapshot) {
        final shown = snapshot.data;
        return Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            _heading(l10n, shown),
            if (snapshot.hasError)
              Padding(
                padding: const EdgeInsets.all(FHSpace.large),
                child: FHLoadingError(error: snapshot.error, onRetry: _read),
              )
            else if (shown == null)
              const Padding(
                padding: EdgeInsets.all(FHSpace.large),
                child: FHLoadingIndicator(),
              )
            else
              _list(l10n, shown),
          ],
        );
      },
    );
  }

  Widget _heading(AppLocalizations l10n, FeatureHistoryShown? shown) {
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsets.fromLTRB(12, 4, 4, 8),
      child: Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: FHSpace.medium,
        runSpacing: FHSpace.small,
        children: [
          Wrap(
            spacing: FHSpace.small,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              Text(
                _all
                    ? widget.page.environments.every(widget.page.hasAccess)
                          ? l10n.historyChangesInAll
                          : l10n.historyChangesInAllSeen
                    : l10n.historyChangesIn(widget.environment.environmentName),
                style: text.titleMedium,
              ),
              if (shown != null)
                Text(
                  l10n.historyChangeCount(shown.total),
                  style: text.bodySmall?.copyWith(
                    color: FeaturesPalette.of(context).muted,
                  ),
                ),
            ],
          ),
          if (_environments.length > 1)
            Semantics(
              container: true,
              explicitChildNodes: true,
              label: l10n.historyShowFrom,
              child: SegmentedButton<bool>(
                showSelectedIcon: false,
                segments: [
                  ButtonSegment(
                    value: false,
                    label: ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 160),
                      child: Text(
                        widget.environment.environmentName,
                        maxLines: 1,
                        overflow: TextOverflow.ellipsis,
                      ),
                    ),
                  ),
                  ButtonSegment(
                    value: true,
                    label: Text(l10n.historyAllEnvironments, maxLines: 1),
                  ),
                ],
                selected: {_all},
                onSelectionChanged: (s) => _show(s.single),
              ),
            ),
        ],
      ),
    );
  }

  Widget _list(AppLocalizations l10n, FeatureHistoryShown shown) {
    final palette = FeaturesPalette.of(context);
    return Card(
      elevation: 0,
      color: palette.card,
      clipBehavior: Clip.antiAlias,
      shape: RoundedRectangleBorder(
        side: BorderSide(color: palette.border),
        borderRadius: FHRadius.medium,
      ),
      child: shown.entries.isEmpty
          ? Padding(
              padding: const EdgeInsets.all(FHSpace.medium),
              child: Text(l10n.historyEmpty),
            )
          : LayoutBuilder(
              builder: (context, constraints) {
                final columns = constraints.maxWidth >= FHWindow.medium;
                String? day;
                return Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    if (columns) _columnNames(l10n, palette),
                    for (final entry in shown.entries) ...[
                      if (_day(l10n, entry) case final its when its != day)
                        _dayHeading(palette, day = its),
                      _Entry(
                        key: ValueKey(entry.id),
                        entry: entry,
                        type: widget.page.feature.valueType,
                        environment: _all
                            ? widget.page.environment(entry.environmentId)
                            : null,
                        policy: widget.page.policies[entry.environmentId],
                        columns: columns,
                        open: _open.contains(entry.id),
                        onToggle: () => _toggle(entry.id),
                      ),
                    ],
                    if (shown.hasOlder) _older(l10n, palette, shown.olderError != null),
                  ],
                );
              },
            ),
    );
  }

  Widget _older(
    AppLocalizations l10n,
    FeaturesPalette palette,
    bool failed,
  ) => Container(
    alignment: Alignment.centerLeft,
    decoration: BoxDecoration(
      border: Border(top: BorderSide(color: palette.border)),
    ),
    padding: const EdgeInsets.all(FHSpace.small),
    child: StreamBuilder<bool>(
      stream: _history.loading,
      builder: (context, loading) => Wrap(
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          if (failed)
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 12),
              child: Text(
                l10n.errorLoadingData,
                style: TextStyle(color: Theme.of(context).colorScheme.error),
              ),
            ),
          FHTestId(
            'feature-history-older',
            child: TextButton(
              onPressed: loading.data == true ? null : _history.older,
              child: Text(failed ? l10n.retry : l10n.historyShowOlder),
            ),
          ),
        ],
      ),
    ),
  );

  Widget _columnNames(AppLocalizations l10n, FeaturesPalette palette) =>
      Container(
        color: palette.header,
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 12),
        child: DefaultTextStyle.merge(
          style: const TextStyle(fontWeight: FontWeight.bold),
          child: _columns(
            time: const Text('UTC'),
            environment: _all ? Text(l10n.historyEnvironment) : null,
            changes: Text(l10n.historyWhatChanged),
            who: Text(l10n.historyWho),
          ),
        ),
      );

  Widget _dayHeading(FeaturesPalette palette, String day) => Container(
    decoration: BoxDecoration(
      border: Border(top: BorderSide(color: palette.border)),
    ),
    padding: const EdgeInsets.fromLTRB(20, 14, 20, 4),
    child: Semantics(
      header: true,
      child: Text(
        day,
        style: Theme.of(context).textTheme.titleSmall?.copyWith(
          color: palette.muted,
        ),
      ),
    ),
  );

  String _day(AppLocalizations l10n, FeatureHistoryEntry entry) {
    final when = entry.value.when_.toUtc();
    final now = DateTime.now().toUtc();
    final day = DateTime.utc(when.year, when.month, when.day);
    final ago = DateTime.utc(now.year, now.month, now.day).difference(day);
    final date =
        (when.year == now.year
                ? DateFormat.MMMMd(l10n.localeName)
                : DateFormat.yMMMMd(l10n.localeName))
            .format(when);
    return switch (ago.inDays) {
      0 => l10n.historyToday(date),
      1 => l10n.historyYesterday(date),
      _ => date,
    };
  }
}

Widget _columns({
  required Widget time,
  required Widget? environment,
  required Widget changes,
  required Widget who,
  Widget? button,
}) => Row(
  crossAxisAlignment: CrossAxisAlignment.start,
  spacing: FHSpace.medium,
  children: [
    SizedBox(width: 44, child: time),
    if (environment != null) Expanded(flex: 2, child: environment),
    Expanded(flex: 5, child: changes),
    Expanded(flex: 3, child: who),
    SizedBox(width: 120, child: button),
  ],
);

class _Entry extends StatelessWidget {
  final FeatureHistoryEntry entry;
  final FeatureValueType type;

  /// null when only one environment is shown
  final EnvironmentFeatureValues? environment;
  final EnvironmentPolicy? policy;

  /// whether there is room for columns
  final bool columns;
  final bool open;
  final VoidCallback onToggle;

  const _Entry({
    super.key,
    required this.entry,
    required this.type,
    required this.environment,
    required this.policy,
    required this.columns,
    required this.open,
    required this.onToggle,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    final when = entry.value.when_.toUtc();

    final time = Tooltip(
      message: '${DateFormat('yyyy-MM-dd HH:mm:ss').format(when)} UTC',
      child: Text(
        // the heading of its column says so too
        '${DateFormat('HH:mm').format(when)}${columns ? '' : ' UTC'}',
        style: TextStyle(color: palette.muted),
      ),
    );
    final where = environment == null
        ? null
        : Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              PolicyMark(policy),
              const SizedBox(width: FHSpace.small),
              Flexible(
                child: Text(
                  environment!.environmentName,
                  style: const TextStyle(fontWeight: FontWeight.bold),
                ),
              ),
            ],
          );
    final changes = Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.extraSmall,
      children: [
        for (final change in historyChanges(
          l10n,
          type,
          entry.before,
          entry.value,
        ))
          Text(change),
      ],
    );
    final button = FHTestId(
      'feature-history-details',
      child: Semantics(
        expanded: open,
        child: TextButton(
          onPressed: onToggle,
          child: Text(
            open ? l10n.historyHideDetails : l10n.historyShowDetails,
          ),
        ),
      ),
    );

    return Semantics(
      container: true,
      explicitChildNodes: true,
      identifier: 'feature-history-entry',
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 8),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            if (columns)
              _columns(
                time: time,
                environment: where,
                changes: changes,
                who: _who(context, l10n, palette),
                button: button,
              )
            else ...[
              Row(
                spacing: FHSpace.medium,
                children: [time, if (where != null) Flexible(child: where)],
              ),
              const SizedBox(height: FHSpace.extraSmall),
              changes,
              const SizedBox(height: FHSpace.extraSmall),
              _who(context, l10n, palette),
              Align(alignment: Alignment.centerLeft, child: button),
            ],
            if (open) _Details(entry: entry.value, type: type),
          ],
        ),
      ),
    );
  }

  Widget _who(BuildContext context, AppLocalizations l10n, FeaturesPalette palette) {
    final who = entry.value.who;
    final rollout = entry.value.scheduledRollout;
    final about = rollout?.name != null
        ? (rollout!.stepBack
              ? l10n.historyByRolloutStepBack(rollout.name!)
              : l10n.historyByRollout(rollout.name!))
        : rollout != null
        ? l10n.featureRolloutBadge
        : who.type == PersonType.person
        ? who.email ?? ''
        : l10n.serviceAccount;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(who.name),
        if (about.isNotEmpty)
          Text(
            about,
            style: Theme.of(
              context,
            ).textTheme.bodySmall?.copyWith(color: palette.muted),
          ),
      ],
    );
  }
}

/// All of a feature value as it was after a change.
class _Details extends StatelessWidget {
  final FeatureHistoryValue entry;
  final FeatureValueType type;

  const _Details({required this.entry, required this.type});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    final muted = TextStyle(color: palette.muted);
    final strategies = historyStrategies(entry);
    String yesNo(bool yes) => yes ? l10n.historyYes : l10n.historyNo;

    return Semantics(
      container: true,
      explicitChildNodes: true,
      identifier: 'feature-history-value',
      child: Container(
        margin: const EdgeInsets.symmetric(vertical: FHSpace.small),
        padding: const EdgeInsets.all(FHSpace.medium),
        decoration: BoxDecoration(
          color: palette.header,
          borderRadius: FHRadius.small,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 14,
          children: [
            Wrap(
              spacing: 40,
              runSpacing: 12,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                for (final (name, value) in [
                  (l10n.defaultValue, _value(l10n, entry.value)),
                  (l10n.historyColumnLocked, Text(yesNo(entry.locked))),
                  (l10n.retired, Text(yesNo(entry.retired))),
                ])
                  Wrap(
                    spacing: FHSpace.small,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [Text(name, style: muted), value],
                  ),
              ],
            ),
            if (strategies.isEmpty) Text(l10n.historyNoStrategies),
            for (final s in strategies)
              Row(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Padding(
                    padding: const EdgeInsets.only(top: 4, right: 8),
                    child: Tooltip(
                      message: historyStrategyKind(s).label(l10n),
                      child: StrategyKindBar(historyStrategyKind(s)),
                    ),
                  ),
                  Expanded(
                    child: Wrap(
                      spacing: FHSpace.small,
                      runSpacing: FHSpace.extraSmall,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [
                        Text(
                          s.name,
                          style: const TextStyle(fontWeight: FontWeight.bold),
                        ),
                        _value(l10n, s.value),
                        Text(
                          strategyRuleText(
                            l10n,
                            percentage: s.percentage,
                            attributes: s.attributes,
                            maxValues: 50,
                          ),
                          style: muted,
                        ),
                      ],
                    ),
                  ),
                ],
              ),
          ],
        ),
      ),
    );
  }

  /// a flag as it looks elsewhere, and anything else in full
  Widget _value(AppLocalizations l10n, dynamic value) {
    final its = entry.type ?? type;
    final text = value?.toString() ?? '';
    return its == FeatureValueType.BOOLEAN && value is! String || text.isEmpty
        ? FeatureValuePill(type: its, value: value)
        : Text(text, style: const TextStyle(fontFamily: 'SourceCodePro'));
  }
}
