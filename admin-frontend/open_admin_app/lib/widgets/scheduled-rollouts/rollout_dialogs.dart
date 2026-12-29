import 'dart:convert';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/percentage_utils.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';

/// a percentage as it is stored, or null if [text] isn't one from 0 to 100
int? percentFrom(String text) {
  final number = double.tryParse(text.trim());
  return number == null || number.isNaN || number < 0 || number > 100
      ? null
      : percentageFromText('$number');
}

class _RolloutDialog extends StatelessWidget {
  final ManagementRepositoryClientBloc client;
  final String title;
  final String confirm;
  final String testId;
  final VoidCallback onConfirm;
  final List<Widget> children;

  const _RolloutDialog({
    required this.client,
    required this.title,
    required this.confirm,
    required this.testId,
    required this.onConfirm,
    required this.children,
  });

  @override
  Widget build(BuildContext context) {
    return FHAlertDialog(
      title: Text(title),
      content: SizedBox(
        width: 480,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: children,
        ),
      ),
      actions: [
        FHFlatButtonTransparent(
          title: AppLocalizations.of(context)!.cancel,
          keepCase: true,
          onPressed: client.removeOverlay,
        ),
        FHTestId(
          testId,
          child: FilledButton(onPressed: onConfirm, child: Text(confirm)),
        ),
      ],
    );
  }
}

/// Asks when a point is, in the browser's time zone.
class PointDialog extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final String title;

  /// what the button that takes the time says
  final String confirm;
  final DateTime initial;

  /// why [DateTime] won't do, or null when it has been taken
  final String? Function(DateTime at) onPoint;

  const PointDialog({
    super.key,
    required this.client,
    required this.title,
    required this.confirm,
    required this.initial,
    required this.onPoint,
  });

  @override
  State<PointDialog> createState() => _PointDialogState();
}

class _PointDialogState extends State<PointDialog> {
  late final _at = TextEditingController(text: pointText(widget.initial));
  String? _error;

  @override
  void dispose() {
    _at.dispose();
    super.dispose();
  }

  void _confirm() {
    final at = pointFromText(_at.text);
    final error = at == null
        ? AppLocalizations.of(context)!.rolloutTimeInvalid
        : widget.onPoint(at);
    if (error == null) return widget.client.removeOverlay();
    setState(() => _error = error);
  }

  @override
  Widget build(BuildContext context) {
    return _RolloutDialog(
      client: widget.client,
      title: widget.title,
      confirm: widget.confirm,
      testId: 'rollout-point-ok',
      onConfirm: _confirm,
      children: [
        FHTestId(
          'rollout-point-at',
          child: _TimeField(
            controller: _at,
            error: _error,
            autofocus: true,
            onSubmitted: _confirm,
          ),
        ),
      ],
    );
  }
}

class _TimeField extends StatelessWidget {
  final TextEditingController controller;
  final String? error;
  final bool autofocus;
  final VoidCallback onSubmitted;

  const _TimeField({
    required this.controller,
    this.error,
    this.autofocus = false,
    required this.onSubmitted,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return TextField(
      controller: controller,
      autofocus: autofocus,
      decoration: InputDecoration(
        labelText: l10n.rolloutTime,
        helperText: l10n.rolloutTimeHelp,
        errorText: error,
        errorMaxLines: 3,
      ),
      onEditingComplete: onSubmitted,
    );
  }
}

/// What a target is changed to at a point.
class StepDialog extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final FeatureValueType type;
  final DraftTarget target;
  final String title;

  /// null when the cell is empty, which isn't the same as one that sets something to null
  final DraftStep? step;
  final void Function(DraftStep step) onStep;

  const StepDialog({
    super.key,
    required this.client,
    required this.type,
    required this.target,
    required this.title,
    required this.step,
    required this.onStep,
  });

  @override
  State<StepDialog> createState() => _StepDialogState();
}

class _StepDialogState extends State<StepDialog> {
  // an empty cell starts with what is most likely wanted
  late bool _setsValue = widget.step?.setsValue ?? !widget.target.hasPercentage;
  late bool _setsPercentage =
      widget.step?.setsPercentage ?? widget.target.hasPercentage;
  // a boolean is always on or off
  late bool _noValue =
      widget.type != FeatureValueType.BOOLEAN &&
      widget.step?.setsValue == true &&
      widget.step?.value == null;
  late bool _on = widget.step?.value == true;
  late bool _noOverride =
      widget.target.percentageIsOverride &&
      widget.step?.setsPercentage == true &&
      widget.step?.percentage == null;
  late final _text = TextEditingController(
    text: widget.step?.value is num
        ? valueText(AppLocalizations.of(context)!, widget.step?.value)
        : '${widget.step?.value ?? ''}',
  );
  late final _percent = TextEditingController(
    text: widget.step?.percentage == null
        ? ''
        : percentText(widget.step!.percentage!).replaceAll('%', ''),
  );
  String? _valueError;
  String? _percentError;

  @override
  void dispose() {
    _text.dispose();
    _percent.dispose();
    super.dispose();
  }

  void _confirm() {
    final l10n = AppLocalizations.of(context)!;
    Object? value;
    String? valueError;
    if (_setsValue && !_noValue) {
      switch (widget.type) {
        case FeatureValueType.BOOLEAN:
          value = _on;
        case FeatureValueType.NUMBER:
          value = num.tryParse(_text.text.trim());
          if (value == null) valueError = l10n.rolloutNotANumber;
        case FeatureValueType.STRING:
          value = _text.text;
        case FeatureValueType.JSON:
          try {
            jsonDecode(_text.text);
            value = _text.text;
          } on FormatException {
            valueError = l10n.rolloutNotJson;
          }
      }
    }
    final percentage = _setsPercentage && !_noOverride
        ? percentFrom(_percent.text)
        : null;
    final percentError = _setsPercentage && !_noOverride && percentage == null
        ? l10n.rolloutNotAPercentage
        : null;
    if (valueError != null || percentError != null) {
      return setState(() {
        _valueError = valueError;
        _percentError = percentError;
      });
    }
    widget.onStep(
      DraftStep(
        setsValue: _setsValue,
        value: value,
        setsPercentage: _setsPercentage,
        percentage: percentage,
      ),
    );
    widget.client.removeOverlay();
  }

  Widget _check(String id, String label, bool value, void Function(bool) to) =>
      FHTestId(
        id,
        child: CheckboxListTile(
          contentPadding: EdgeInsets.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(label),
          value: value,
          onChanged: (v) => setState(() => to(v == true)),
        ),
      );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return _RolloutDialog(
      client: widget.client,
      title: widget.title,
      confirm: l10n.rolloutSetChangeConfirm,
      testId: 'rollout-step-ok',
      onConfirm: _confirm,
      children: [
        if (widget.target.hasPercentage) ...[
          _check(
            'rollout-step-sets-percentage',
            l10n.rolloutSetPercentage,
            _setsPercentage,
            (v) => _setsPercentage = v,
          ),
          if (_setsPercentage) ...[
            if (widget.target.percentageIsOverride)
              _check(
                'rollout-step-no-override',
                l10n.rolloutRemoveOverride,
                _noOverride,
                (v) => _noOverride = v,
              ),
            if (!_noOverride)
              FHTestId(
                'rollout-step-percentage',
                child: TextField(
                  controller: _percent,
                  onEditingComplete: _confirm,
                  decoration: InputDecoration(
                    labelText: l10n.rolloutPercentage,
                    errorText: _percentError,
                  ),
                ),
              ),
          ],
        ],
        _check(
          'rollout-step-sets-value',
          l10n.rolloutSetValue,
          _setsValue,
          (v) => _setsValue = v,
        ),
        if (_setsValue) ...[
          if (widget.type != FeatureValueType.BOOLEAN)
            _check(
              'rollout-step-no-value',
              l10n.rolloutClearValue,
              _noValue,
              (v) => _noValue = v,
            ),
          if (!_noValue)
            if (widget.type == FeatureValueType.BOOLEAN)
              FHTestId(
                'rollout-step-on',
                child: SwitchListTile(
                  contentPadding: EdgeInsets.zero,
                  title: Text(_on ? l10n.rolloutOn : l10n.rolloutOff),
                  value: _on,
                  onChanged: (v) => setState(() => _on = v),
                ),
              )
            else
              FHTestId(
                'rollout-step-value',
                child: TextField(
                  controller: _text,
                  maxLines: widget.type == FeatureValueType.NUMBER ? 1 : 5,
                  // text and JSON can be of several lines, where Enter starts a new one
                  onEditingComplete: _confirm,
                  minLines: 1,
                  decoration: InputDecoration(
                    labelText: l10n.rolloutValue,
                    errorText: _valueError,
                  ),
                ),
              ),
        ],
      ],
    );
  }
}

/// Fills in a steady change of a strategy's percentage, adding the points it needs.
class RampDialog extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final RolloutDraft draft;
  final Map<DraftTarget, String> targets;
  final DateTime start;
  final VoidCallback onFilled;

  const RampDialog({
    super.key,
    required this.client,
    required this.draft,
    required this.targets,
    required this.start,
    required this.onFilled,
  });

  @override
  State<RampDialog> createState() => _RampDialogState();
}

class _RampDialogState extends State<RampDialog> {
  late DraftTarget _target = widget.targets.keys.first;
  final _from = TextEditingController(text: '10');
  final _to = TextEditingController(text: '100');
  final _count = TextEditingController(text: '4');
  final _hours = TextEditingController(text: '24');
  late final _start = TextEditingController(text: pointText(widget.start));
  String? _error;

  @override
  void dispose() {
    for (final c in [_from, _to, _count, _hours, _start]) {
      c.dispose();
    }
    super.dispose();
  }

  void _confirm() {
    final l10n = AppLocalizations.of(context)!;
    final from = percentFrom(_from.text);
    final to = percentFrom(_to.text);
    final count = int.tryParse(_count.text.trim());
    final hours = double.tryParse(_hours.text.trim());
    final start = pointFromText(_start.text);
    final error = from == null || to == null
        ? l10n.rolloutNotAPercentage
        : count == null || count < 1 || count > 100
        ? l10n.rolloutRampCountInvalid
        // a minute is as close together as points can be
        : hours == null || !hours.isFinite || hours * 60 < 1
        ? l10n.rolloutRampGapInvalid
        : start == null
        ? l10n.rolloutTimeInvalid
        : widget.draft.isApplied(start.toUtc())
        ? l10n.rolloutTimeTaken
        : null;
    if (error != null) return setState(() => _error = error);
    widget.draft.fillRamp(
      _target,
      from: from!,
      to: to!,
      start: start!,
      every: Duration(minutes: (hours! * 60).round()),
      count: count!,
    );
    widget.onFilled();
    widget.client.removeOverlay();
  }

  Widget _field(String id, String label, TextEditingController controller) =>
      Expanded(
        child: FHTestId(
          id,
          child: TextField(
            controller: controller,
            onEditingComplete: _confirm,
            decoration: InputDecoration(labelText: label),
          ),
        ),
      );

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return _RolloutDialog(
      client: widget.client,
      title: l10n.rolloutFillRamp,
      confirm: l10n.rolloutFill,
      testId: 'rollout-ramp-ok',
      onConfirm: _confirm,
      children: [
        FHTestId(
          'rollout-ramp-target',
          child: DropdownButtonFormField<DraftTarget>(
            isExpanded: true,
            initialValue: _target,
            decoration: InputDecoration(labelText: l10n.rolloutStrategy),
            items: [
              for (final t in widget.targets.entries)
                DropdownMenuItem(value: t.key, child: Text(t.value)),
            ],
            onChanged: (t) => setState(() => _target = t ?? _target),
          ),
        ),
        const SizedBox(height: 16.0),
        Row(
          children: [
            _field('rollout-ramp-from', l10n.rolloutRampFrom, _from),
            const SizedBox(width: 16.0),
            _field('rollout-ramp-to', l10n.rolloutRampTo, _to),
          ],
        ),
        const SizedBox(height: 16.0),
        Row(
          children: [
            _field('rollout-ramp-count', l10n.rolloutRampCount, _count),
            const SizedBox(width: 16.0),
            _field('rollout-ramp-gap', l10n.rolloutRampGap, _hours),
          ],
        ),
        const SizedBox(height: 16.0),
        FHTestId('rollout-ramp-start', child: _TimeField(controller: _start, onSubmitted: _confirm)),
        if (_error != null)
          Padding(
            padding: const EdgeInsets.only(top: 8.0),
            child: Text(
              _error!,
              style: TextStyle(color: Theme.of(context).colorScheme.error),
            ),
          ),
      ],
    );
  }
}

/// Moves every point not yet applied by the same amount.
class ShiftDialog extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final RolloutDraft draft;
  final VoidCallback onShifted;

  const ShiftDialog({
    super.key,
    required this.client,
    required this.draft,
    required this.onShifted,
  });

  @override
  State<ShiftDialog> createState() => _ShiftDialogState();
}

class _ShiftDialogState extends State<ShiftDialog> {
  final _hours = TextEditingController(text: '1');
  String? _error;

  @override
  void dispose() {
    _hours.dispose();
    super.dispose();
  }

  void _confirm() {
    final l10n = AppLocalizations.of(context)!;
    final hours = double.tryParse(_hours.text.trim());
    final error = hours == null || !hours.isFinite
        ? l10n.rolloutNotANumber
        : widget.draft.shift(Duration(minutes: (hours * 60).round()))
        ? null
        : l10n.rolloutShiftTooFar;
    if (error != null) return setState(() => _error = error);
    widget.onShifted();
    widget.client.removeOverlay();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return _RolloutDialog(
      client: widget.client,
      title: l10n.rolloutShift,
      confirm: l10n.rolloutShiftConfirm,
      testId: 'rollout-shift-ok',
      onConfirm: _confirm,
      children: [
        FHTestId(
          'rollout-shift-hours',
          child: TextField(
            controller: _hours,
            autofocus: true,
            decoration: InputDecoration(
              labelText: l10n.rolloutShiftHours,
              helperText: l10n.rolloutShiftHelp,
              helperMaxLines: 3,
              errorText: _error,
              errorMaxLines: 3,
            ),
            onEditingComplete: _confirm,
          ),
        ),
      ],
    );
  }
}
