import 'dart:async';

import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_dialogs.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_player.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';

String targetText(AppLocalizations l10n, DraftTarget target) =>
    switch (target.type) {
      ScheduledRolloutTargetType.FV_DEFAULT => l10n.rolloutDefaultValue,
      ScheduledRolloutTargetType.FV_INLINE => l10n.rolloutTargetStrategy(
        target.name ?? '',
      ),
      ScheduledRolloutTargetType.FV_APP_LINK =>
        l10n.rolloutTargetApplicationStrategy(target.name ?? ''),
      ScheduledRolloutTargetType.FV_PORTFOLIO_LINK =>
        l10n.rolloutTargetPortfolioStrategy(target.name ?? ''),
      ScheduledRolloutTargetType.FG_VALUE => l10n.rolloutTargetGroup(
        target.name ?? '',
      ),
    };

/// Edits a scheduled rollout: the features it covers, a grid of what changes at each point, and a preview, worked out
/// by the server, of what each feature then serves.
class RolloutEditor extends StatefulWidget {
  /// how long to wait for the next change before asking for a preview
  static const settle = Duration(milliseconds: 400);

  final ScheduledRolloutsBloc bloc;
  final RolloutEdit edit;

  const RolloutEditor({super.key, required this.bloc, required this.edit});

  @override
  State<RolloutEditor> createState() => _RolloutEditorState();
}

class _RolloutEditorState extends State<RolloutEditor> {
  RolloutDraft get _draft => widget.edit.draft;

  late final _name = TextEditingController(text: _draft.name);
  late final _description = TextEditingController(text: _draft.description);
  final _gridScroll = ScrollController();
  late List<RolloutFrame> _frames = framesOf(_draft.now, null);
  Timer? _settling;
  int _previews = 0;
  bool _saving = false;
  bool _saidNotEnabled = false;
  List<String> _previewErrors = const [];
  List<String> _saveErrors = const [];

  @override
  void initState() {
    super.initState();
    _preview();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final refused = widget.edit.notEnabled;
    if (refused == null || _saidNotEnabled) return;
    _saidNotEnabled = true;
    _saveErrors = [
      AppLocalizations.of(context)!.rolloutSavedNotEnabled,
      ..._words(refused, (l10n) => l10n.rolloutActionFailed),
    ];
  }

  @override
  void dispose() {
    _settling?.cancel();
    _name.dispose();
    _description.dispose();
    _gridScroll.dispose();
    super.dispose();
  }

  void _changed() {
    setState(() => _saveErrors = const []);
    // whatever is being worked out is of an older draft
    _previews++;
    _settling?.cancel();
    _settling = Timer(RolloutEditor.settle, _preview);
  }

  Future<void> _preview() async {
    final asked = ++_previews;
    final request = _draft.previewRequest;
    List<RolloutFrame> frames = framesOf(_draft.now, null);
    List<String> errors = const [];
    try {
      if (request != null) {
        frames = framesOf(_draft.now, await widget.bloc.preview(request));
      }
    } catch (e) {
      errors = _words(e, (l10n) => l10n.rolloutPreviewFailed);
    }
    if (!mounted || asked != _previews) return;
    setState(() {
      _frames = frames;
      _previewErrors = errors;
    });
  }

  List<String> _words(
    Object error,
    String Function(AppLocalizations) otherwise,
  ) {
    if (!mounted) return const [];
    final reasons = refusalReasons(error);
    return reasons.isEmpty
        ? [otherwise(AppLocalizations.of(context)!)]
        : [for (final r in reasons) r.message];
  }

  Future<void> _save({bool enable = false}) async {
    if (_saving) return;
    setState(() {
      _saving = true;
      _saveErrors = const [];
    });
    try {
      await widget.bloc.save(_draft, enable: enable);
    } catch (e) {
      final errors = _words(e, (l10n) => l10n.rolloutSaveFailed);
      if (mounted) setState(() => _saveErrors = errors);
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  /// after the last point, or soon
  DateTime get _nextPoint {
    final last = _draft.points.lastOrNull;
    final soon = DateTime.now().toUtc().add(const Duration(hours: 1));
    if (last != null && last.isAfter(soon)) {
      return last.add(const Duration(days: 1));
    }
    return nextStart(DateTime.now());
  }

  void _addPoint(AppLocalizations l10n) => widget.bloc.mrClient.addOverlay(
    (_) => PointDialog(
      client: widget.bloc.mrClient,
      title: l10n.rolloutAddPoint,
      initial: _nextPoint,
      onPoint: (at) {
        if (!_draft.addPoint(at)) return l10n.rolloutTimeTaken;
        _changed();
        return null;
      },
    ),
  );

  void _movePoint(AppLocalizations l10n, DateTime from) =>
      widget.bloc.mrClient.addOverlay(
        (_) => PointDialog(
          client: widget.bloc.mrClient,
          title: l10n.rolloutMovePoint,
          initial: from,
          onPoint: (at) {
            if (!_draft.canMoveTo(from, at)) return l10n.rolloutTimeTaken;
            _draft.movePoint(from, at);
            _changed();
            return null;
          },
        ),
      );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final problems = _draft.problems;
    final ramps = {
      for (final f in _draft.featureValues)
        for (final t in f.targets)
          if (t.hasPercentage && !t.missing)
            t: '${f.name}: ${targetText(l10n, t)}',
    };
    final covered = _draft.featureValues.map((f) => f.id).toSet();
    final leftOut = widget.edit.leftOut;
    // only a draft can be enabled
    final canEnable =
        _draft.existing == null ||
        _draft.existing!.status == ScheduledRolloutStatus.DRAFT;
    final others = [
      for (final fv in widget.edit.environment.featureValues)
        if (fv.id != null && !covered.contains(fv.id))
          if (widget.edit.environment.features.firstWhereOrNull(
                (f) => f.key == fv.key,
              )
              case final feature?)
            (fv, feature),
    ];

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (leftOut != null) ...[
          Text(l10n.rolloutCopyHelp),
          if (leftOut.isNotEmpty) ...[
            Text(l10n.rolloutCopyLeftOut),
            for (final (feature, target) in leftOut)
              Text(
                target == null
                    ? '• $feature'
                    : '• $feature: ${targetText(l10n, target)}',
              ),
          ],
          const SizedBox(height: 16.0),
        ],
        SizedBox(
          width: 560,
          child: Column(
            children: [
              FHTestId(
                'rollout-name',
                child: TextField(
                  controller: _name,
                  maxLength: 120,
                  decoration: InputDecoration(
                    border: const OutlineInputBorder(),
                    labelText: l10n.rolloutName,
                  ),
                  onChanged: (v) => setState(() => _draft.name = v),
                ),
              ),
              const SizedBox(height: 8.0),
              FHTestId(
                'rollout-description',
                child: TextField(
                  controller: _description,
                  maxLength: 1000,
                  minLines: 1,
                  maxLines: 4,
                  decoration: InputDecoration(
                    border: const OutlineInputBorder(),
                    labelText: l10n.rolloutDescription,
                  ),
                  onChanged: (v) => _draft.description = v,
                ),
              ),
            ],
          ),
        ),
        const SizedBox(height: 16.0),
        Wrap(
          spacing: 16.0,
          runSpacing: 8.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            SizedBox(
              width: 280,
              child: FHTestId(
                'rollout-add-feature',
                child: DropdownButton<FeatureValue>(
                  // a fresh one each time, showing its hint again
                  key: ValueKey(covered.length),
                  isExpanded: true,
                  hint: Text(
                    others.isEmpty
                        ? l10n.rolloutNoMoreFeatures
                        : l10n.rolloutAddFeature,
                  ),
                  items: [
                    for (final (fv, feature) in others)
                      DropdownMenuItem(value: fv, child: Text(feature.name)),
                  ],
                  onChanged: (fv) {
                    if (fv == null) return;
                    final feature = others.firstWhere((o) => o.$1 == fv).$2;
                    _draft.featureValues.add(
                      DraftFeatureValue.from(fv, feature),
                    );
                    _changed();
                  },
                ),
              ),
            ),
            FHTestId(
              'rollout-add-point',
              child: OutlinedButton.icon(
                icon: const Icon(Icons.more_time),
                label: Text(l10n.rolloutAddPoint),
                onPressed: () => _addPoint(l10n),
              ),
            ),
            FHTestId(
              'rollout-fill-ramp',
              child: OutlinedButton.icon(
                icon: const Icon(Icons.trending_up),
                label: Text(l10n.rolloutFillRamp),
                onPressed: ramps.isEmpty
                    ? null
                    : () => widget.bloc.mrClient.addOverlay(
                        (_) => RampDialog(
                          client: widget.bloc.mrClient,
                          draft: _draft,
                          targets: ramps,
                          start: _nextPoint,
                          onFilled: _changed,
                        ),
                      ),
              ),
            ),
            FHTestId(
              'rollout-shift',
              child: OutlinedButton.icon(
                icon: const Icon(Icons.keyboard_double_arrow_right),
                label: Text(l10n.rolloutShift),
                onPressed: _draft.points.every(_draft.isApplied)
                    ? null
                    : () => widget.bloc.mrClient.addOverlay(
                        (_) => ShiftDialog(
                          client: widget.bloc.mrClient,
                          draft: _draft,
                          onShifted: _changed,
                        ),
                      ),
              ),
            ),
          ],
        ),
        const SizedBox(height: 16.0),
        if (_draft.featureValues.isNotEmpty) ...[
          Text(l10n.rolloutGridHelp, style: theme.textTheme.bodySmall),
          const SizedBox(height: 8.0),
          Scrollbar(
            controller: _gridScroll,
            thumbVisibility: true,
            child: SingleChildScrollView(
              controller: _gridScroll,
              scrollDirection: Axis.horizontal,
              padding: const EdgeInsets.only(bottom: 16.0),
              child: _grid(l10n, theme),
            ),
          ),
          for (final f in _draft.featureValues.where(
            (f) => f.locked || f.unlock,
          ))
            _unlocking(l10n, f),
          const SizedBox(height: 24.0),
          Text(l10n.rolloutPreview, style: theme.textTheme.titleLarge),
          Text(l10n.rolloutPreviewHelp, style: theme.textTheme.bodySmall),
          const SizedBox(height: 8.0),
          for (final e in _previewErrors) _error(theme, e),
          if (_draft.now.isNotEmpty)
            RolloutPlayer(
              frames: _frames,
              features: {for (final f in _draft.featureValues) f.id: f.name},
            ),
        ],
        const SizedBox(height: 24.0),
        for (final e in _saveErrors) _error(theme, e),
        for (final p in problems)
          Text(switch (p) {
            DraftProblem.noName => l10n.rolloutNeedsName,
            DraftProblem.noFeatures => l10n.rolloutNeedsFeature,
            DraftProblem.featureUnchanged => l10n.rolloutFeatureUnchanged,
            DraftProblem.pointEmpty => l10n.rolloutPointEmpty,
          }),
        const SizedBox(height: 8.0),
        Row(
          children: [
            FHFlatButtonTransparent(
              title: l10n.cancel,
              keepCase: true,
              onPressed: widget.bloc.close,
            ),
            const SizedBox(width: 16.0),
            FHTestId(
              'rollout-save',
              child: canEnable
                  ? OutlinedButton(
                      onPressed: problems.isNotEmpty || _saving ? null : _save,
                      child: Text(l10n.rolloutSaveDraft),
                    )
                  : FilledButton(
                      onPressed: problems.isNotEmpty || _saving ? null : _save,
                      child: Text(l10n.rolloutSave),
                    ),
            ),
            if (canEnable) ...[
              const SizedBox(width: 16.0),
              FHTestId(
                'rollout-save-enable',
                child: FilledButton(
                  onPressed: problems.isNotEmpty || _saving
                      ? null
                      : () => _save(enable: true),
                  child: Text(l10n.rolloutSaveEnable),
                ),
              ),
            ],
          ],
        ),
        if (canEnable) ...[
          const SizedBox(height: 8.0),
          Text(l10n.rolloutDraftHelp, style: theme.textTheme.bodySmall),
        ],
      ],
    );
  }

  Widget _error(ThemeData theme, String message) => Padding(
    padding: const EdgeInsets.symmetric(vertical: 4.0),
    child: Text(message, style: TextStyle(color: theme.colorScheme.error)),
  );

  Widget _unlocking(AppLocalizations l10n, DraftFeatureValue f) => Wrap(
    crossAxisAlignment: WrapCrossAlignment.center,
    children: [
      const Icon(Icons.lock_outline, size: 18.0),
      const SizedBox(width: 8.0),
      SizedBox(
        width: 420,
        child: FHTestId(
          'rollout-unlock-${f.key}',
          child: CheckboxListTile(
            controlAffinity: ListTileControlAffinity.leading,
            title: Text(l10n.rolloutUnlock(f.name)),
            value: f.unlock,
            onChanged: (v) => setState(() => f.unlock = v == true),
          ),
        ),
      ),
      if (f.unlock)
        SizedBox(
          width: 320,
          child: FHTestId(
            'rollout-relock-${f.key}',
            child: CheckboxListTile(
              controlAffinity: ListTileControlAffinity.leading,
              title: Text(l10n.rolloutRelock),
              value: f.relockAtEnd,
              onChanged: (v) => setState(() => f.relockAtEnd = v == true),
            ),
          ),
        ),
    ],
  );

  Widget _grid(AppLocalizations l10n, ThemeData theme) {
    final points = _draft.points;
    return DataTable(
      columns: [
        DataColumn(label: Text(l10n.rolloutWhatChanges)),
        for (final p in points) DataColumn(label: _pointHeader(l10n, p)),
      ],
      rows: [
        for (final f in _draft.featureValues) ...[
          DataRow(
            cells: [
              DataCell(
                Row(
                  children: [
                    Text(f.name, style: theme.textTheme.titleSmall),
                    IconButton(
                      icon: const Icon(Icons.close, size: 18.0),
                      tooltip: l10n.rolloutRemoveFeature(f.name),
                      onPressed: () {
                        _draft.featureValues.remove(f);
                        _changed();
                      },
                    ),
                  ],
                ),
              ),
              for (final _ in points) DataCell.empty,
            ],
          ),
          for (final t in f.targets)
            DataRow(
              cells: [
                DataCell(
                  Padding(
                    padding: const EdgeInsets.only(left: 16.0),
                    child: t.missing
                        ? Row(
                            children: [
                              Text(
                                l10n.rolloutTargetMissing(targetText(l10n, t)),
                              ),
                              IconButton(
                                icon: const Icon(Icons.close, size: 18.0),
                                tooltip: l10n.rolloutRemoveFeature(
                                  targetText(l10n, t),
                                ),
                                onPressed: () {
                                  _draft.removeTarget(f, t);
                                  _changed();
                                },
                              ),
                            ],
                          )
                        : Text(targetText(l10n, t)),
                  ),
                ),
                for (final p in points) DataCell(_cell(l10n, f, t, p)),
              ],
            ),
        ],
      ],
    );
  }

  Widget _pointHeader(AppLocalizations l10n, DateTime at) {
    if (_draft.isApplied(at)) {
      return Row(
        children: [
          Text(pointText(at)),
          const SizedBox(width: 4.0),
          Icon(Icons.check, size: 16.0, semanticLabel: l10n.rolloutApplied),
        ],
      );
    }
    return Row(
      children: [
        TextButton(
          onPressed: () => _movePoint(l10n, at),
          child: Tooltip(
            message: l10n.rolloutMovePoint,
            child: Text(pointText(at)),
          ),
        ),
        IconButton(
          icon: const Icon(Icons.close, size: 16.0),
          tooltip: l10n.rolloutRemovePoint(pointText(at)),
          onPressed: () {
            _draft.removePoint(at);
            _changed();
          },
        ),
      ],
    );
  }

  Widget _cell(
    AppLocalizations l10n,
    DraftFeatureValue f,
    DraftTarget t,
    DateTime at,
  ) {
    final step = t.steps[at];
    final text = step == null
        ? ''
        : [
            if (step.setsPercentage)
              step.percentage == null
                  ? l10n.rolloutOwnPercentage
                  : percentText(step.percentage!),
            if (step.setsValue) valueText(l10n, step.value),
          ].join(' · ');
    final type = f.type;
    if (type == null || t.missing || _draft.isApplied(at)) return Text(text);

    final title = '${f.name}: ${targetText(l10n, t)}, ${pointText(at)}';
    return Semantics(
      // an empty cell's icon says it, as it is all there is to name the button
      label: step == null ? null : title,
      child: TextButton(
        onPressed: () => widget.bloc.mrClient.addOverlay(
          (_) => StepDialog(
            client: widget.bloc.mrClient,
            type: type,
            target: t,
            title: title,
            step: step,
            onStep: (s) {
              _draft.setStep(t, at, s);
              _changed();
            },
          ),
        ),
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 200),
          child: step == null
              ? Tooltip(
                  message: l10n.rolloutSetChange,
                  excludeFromSemantics: true,
                  child: Icon(Icons.add, size: 16.0, semanticLabel: title),
                )
              : Text(text, maxLines: 1, overflow: TextOverflow.ellipsis),
        ),
      ),
    );
  }
}
