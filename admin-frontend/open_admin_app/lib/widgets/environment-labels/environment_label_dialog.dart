import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-labels/environment_labels_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

const _yes = 'yes';
const _no = 'no';
const _unsaid = 'unsaid';

String _choiceOf(bool? setting) => setting == null ? _unsaid : (setting ? _yes : _no);

bool? _settingOf(String? choice) => choice == _yes ? true : (choice == _no ? false : null);

/// Creates a label, or edits [label]: its name and description, how a new feature's value starts in an environment that
/// has it, whether such an environment is shown as production, and what AI assistants may change there. The portfolio's
/// production label is always shown as production, so that can't be changed.
class EnvironmentLabelDialog extends StatefulWidget {
  final EnvironmentLabelsBloc bloc;
  final EnvironmentLabel? label;

  const EnvironmentLabelDialog({super.key, required this.bloc, this.label});

  @override
  State<EnvironmentLabelDialog> createState() => _EnvironmentLabelDialogState();
}

class _EnvironmentLabelDialogState extends State<EnvironmentLabelDialog> {
  final _formKey = GlobalKey<FormState>();
  late final TextEditingController _name;
  late final TextEditingController _description;
  late String _lock;
  late String _retire;
  late bool _shownAsProduction;
  late String _mcpWrites;
  bool _saving = false;

  bool get _builtInProduction => widget.label?.builtInProduction == true;

  @override
  void initState() {
    super.initState();
    final label = widget.label;
    _name = TextEditingController(text: label?.name ?? '');
    _description = TextEditingController(text: label?.description ?? '');
    _lock = _choiceOf(label?.lockDefault);
    _retire = _choiceOf(label?.retireDefault);
    _shownAsProduction = label?.shownAsProduction == true || _builtInProduction;
    _mcpWrites = label?.mcpWrites?.name ?? _unsaid;
  }

  @override
  void dispose() {
    _name.dispose();
    _description.dispose();
    super.dispose();
  }

  Widget _choice(
    String testId,
    String label,
    String value,
    Map<String, String> options,
    ValueChanged<String> onChanged, {
    String? help,
  }) {
    return Padding(
      padding: const EdgeInsets.only(top: 16.0),
      child: FHTestId(
        testId,
        child: DropdownButtonFormField<String>(
          initialValue: value,
          isExpanded: true,
          decoration: InputDecoration(
            border: const OutlineInputBorder(),
            labelText: label,
            helperText: help,
            helperMaxLines: 4,
          ),
          items: [
            for (final e in options.entries)
              DropdownMenuItem(
                value: e.key,
                child: Text(e.value, overflow: TextOverflow.ellipsis),
              ),
          ],
          onChanged: (val) => setState(() => onChanged(val ?? _unsaid)),
        ),
      ),
    );
  }

  Future<void> _save(AppLocalizations l10n) async {
    if (!_formKey.currentState!.validate()) return;

    final mrClient = widget.bloc.mrClient;
    final changes = CreateEnvironmentLabel(
      name: _name.text.trim(),
      description: _description.text.trim().isEmpty ? null : _description.text.trim(),
      lockDefault: _settingOf(_lock),
      retireDefault: _settingOf(_retire),
      shownAsProduction: _builtInProduction || _shownAsProduction,
      mcpWrites: _mcpWrites == _unsaid ? null : EnvironmentLabelMcpWritesExtension.type(_mcpWrites),
    );

    setState(() => _saving = true);
    try {
      final saved = widget.label == null
          ? await widget.bloc.create(changes)
          : await widget.bloc.update(widget.label!, changes);
      // only this editor: it may have been closed, and another opened, while it saved
      if (mounted) mrClient.removeOverlay();
      mrClient.addSnackbar(
        Text(widget.label == null ? l10n.envLabelCreated(saved.name) : l10n.envLabelUpdated(saved.name)),
      );
    } catch (e, s) {
      if (e is ApiException && e.code == 409) {
        // the name is taken, or someone else changed the label: show it as it now is
        final reread = await widget.bloc.refresh();
        final label = widget.label;
        final now = label == null ? null : widget.bloc.labels?.firstWhereOrNull((l) => l.id == label.id);
        if (!reread) {
          // the labels couldn't be read again, or another read overtook this one, so they can't say which it was
          mrClient.customError(messageTitle: l10n.envLabelConflictNotReread(changes.name));
        } else if (label != null && now?.version != label.version) {
          // someone else changed (or removed) it: saving again from here would be refused again, so it is opened again
          // from what they saved
          if (mounted) mrClient.removeOverlay();
          mrClient.customError(messageTitle: l10n.envLabelChangedElsewhere(label.name));
        } else {
          mrClient.customError(messageTitle: l10n.envLabelConflict(changes.name));
        }
      } else {
        await mrClient.dialogError(e, s);
      }
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final isEditing = widget.label != null;

    return Form(
      key: _formKey,
      child: FHAlertDialog(
        title: Text(isEditing ? l10n.editEnvironmentLabel : l10n.createEnvironmentLabel),
        content: SizedBox(
          width: 500,
          // the dialog scrolls
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              FHTestId(
                'environment-label-name',
                child: TextFormField(
                  controller: _name,
                  autofocus: true,
                  maxLength: 60,
                  decoration: InputDecoration(labelText: l10n.envLabelName),
                  validator: (v) => (v == null || v.trim().isEmpty) ? l10n.envLabelNameRequired : null,
                ),
              ),
              FHTestId(
                'environment-label-description',
                child: TextFormField(
                  controller: _description,
                  maxLength: 300,
                  decoration: InputDecoration(labelText: l10n.envLabelDescription),
                ),
              ),
              _choice('environment-label-lock-default', l10n.envLabelLockDefault, _lock, {
                _yes: l10n.envLabelLocked,
                _no: l10n.envLabelUnlocked,
                _unsaid: l10n.envLabelLockUnsaid,
              }, (v) => _lock = v),
              _choice(
                'environment-label-retire-default',
                l10n.envLabelRetireDefault,
                _retire,
                {_yes: l10n.envLabelRetired, _no: l10n.envLabelNotRetired, _unsaid: l10n.envLabelRetireUnsaid},
                (v) => _retire = v,
                help: l10n.envLabelDefaultsHelp,
              ),
              Padding(
                padding: const EdgeInsets.only(top: 8.0),
                child: FHTestId(
                  'environment-label-shown-as-production',
                  child: CheckboxListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.envLabelShownAsProduction),
                    subtitle: _builtInProduction ? Text(l10n.envLabelBuiltInProduction) : null,
                    value: _shownAsProduction,
                    // the portfolio's production label is always shown as production
                    onChanged: _builtInProduction ? null : (val) => setState(() => _shownAsProduction = val == true),
                  ),
                ),
              ),
              _choice(
                'environment-label-mcp-writes',
                l10n.envLabelMcpWrites,
                _mcpWrites,
                {
                  'ALLOW': l10n.envLabelMcpAllow,
                  'CONFIRM': l10n.envLabelMcpConfirm,
                  'DENY': l10n.envLabelMcpDeny,
                  _unsaid: l10n.envLabelMcpUnsaid,
                },
                (v) => _mcpWrites = v,
                help: l10n.envLabelMcpWritesHelp,
              ),
            ],
          ),
        ),
        actions: [
          FHFlatButtonTransparent(
            title: l10n.cancel,
            keepCase: true,
            onPressed: () => widget.bloc.mrClient.removeOverlay(),
          ),
          FHTestId(
            'environment-label-save',
            child: FHFlatButton(
              title: isEditing ? l10n.update : l10n.create,
              keepCase: true,
              onPressed: () {
                if (!_saving) _save(l10n);
              },
            ),
          ),
        ],
      ),
    );
  }
}
