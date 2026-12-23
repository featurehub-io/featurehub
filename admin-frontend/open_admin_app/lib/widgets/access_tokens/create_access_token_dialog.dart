import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/access_token_reveal_dialog.dart';
import 'package:open_admin_app/widgets/access_tokens/access_token_scopes.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:openapi_dart_common/openapi.dart';

/// how long a token may last, in days. The server allows a year at most.
const tokenLifetimes = [7, 30, 60, 90, 365];
const defaultTokenLifetime = 30;

/// Asks for a new token's name, scopes and lifetime, creates it, and then shows its value.
class CreateAccessTokenDialog extends StatefulWidget {
  final AccessTokensBloc bloc;
  final List<PersonalAccessTokenScopeInfo> scopes;

  const CreateAccessTokenDialog(
      {super.key, required this.bloc, required this.scopes});

  @override
  State<CreateAccessTokenDialog> createState() =>
      _CreateAccessTokenDialogState();
}

class _CreateAccessTokenDialogState extends State<CreateAccessTokenDialog> {
  final _formKey = GlobalKey<FormState>();
  final _name = TextEditingController();
  late AccessTokenScopeSelection _selection =
      AccessTokenScopeSelection(widget.scopes);
  int _days = defaultTokenLifetime;
  bool _creating = false;
  String? _error;

  @override
  void dispose() {
    _name.dispose();
    super.dispose();
  }

  Future<void> _create() async {
    if (_creating || !_formKey.currentState!.validate()) return;
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    final session = client.session;
    setState(() {
      _creating = true;
      _error = null;
    });
    try {
      final created = await widget.bloc.create(_name.text.trim(),
          _selection.requested, DateTime.now().add(Duration(days: _days)));
      // signed out meanwhile: the value must not be shown to whoever uses this browser now. The token is in its
      // owner's list, to revoke.
      if (client.session != session) return;
      // whatever has happened to this dialog, the token exists now and this is the only chance to see its value
      client.addOverlay(
          (_) => AccessTokenRevealDialog(client: client, token: created));
    } catch (e, s) {
      if (!mounted) {
        if (client.session == session) client.dialogError(e, s);
        return;
      }
      // the server says why in words: the name is in use, there are too many tokens, a scope isn't allowed
      final reason = e is ApiException && e.code >= 400 && e.code < 500
          ? e.message?.trim() ?? ''
          : '';
      setState(() {
        _creating = false;
        _error = reason.isEmpty ? l10n.unableToCreateToken : reason;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return Form(
      key: _formKey,
      child: FHAlertDialog(
        title: Text(l10n.createAccessToken),
        content: SizedBox(
          width: 560,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              FHTestId('access-token-name',
                  child: TextFormField(
                    controller: _name,
                    autofocus: true,
                    maxLength: 100,
                    // once it has complained, it stops as soon as there is a name
                    autovalidateMode: AutovalidateMode.onUserInteractionIfError,
                    decoration: InputDecoration(
                        border: const OutlineInputBorder(),
                        labelText: l10n.tokenNameLabel,
                        helperText: l10n.tokenNameHelp),
                    validator: (v) => (v ?? '').trim().isEmpty
                        ? l10n.tokenNameRequired
                        : null,
                    onFieldSubmitted: (_) => _create(),
                  )),
              const SizedBox(height: 16.0),
              FHTestId('access-token-lifetime',
                  child: DropdownButtonFormField<int>(
                    initialValue: _days,
                    decoration: InputDecoration(
                        border: const OutlineInputBorder(),
                        labelText: l10n.tokenExpires),
                    items: [
                      for (final days in tokenLifetimes)
                        DropdownMenuItem(
                            value: days, child: Text(l10n.inDays(days)))
                    ],
                    onChanged: (days) => setState(() => _days = days ?? _days),
                  )),
              const SizedBox(height: 16.0),
              Text(l10n.tokenScopes, style: theme.textTheme.titleSmall),
              const SizedBox(height: 8.0),
              Wrap(spacing: 8.0, runSpacing: 8.0, children: [
                for (final preset in AccessTokenPreset.values)
                  FHTestId('access-token-preset-${preset.name}',
                      child: ChoiceChip(
                        label: Text(_presetName(l10n, preset)),
                        selected: _selection.preset == preset,
                        onSelected: _selection.canUse(preset)
                            ? (_) => setState(
                                () => _selection = _selection.use(preset))
                            : null,
                      )),
              ]),
              const SizedBox(height: 8.0),
              for (final scope in widget.scopes)
                FHTestId('access-token-scope-${scope.name}',
                    child: CheckboxListTile(
                      dense: true,
                      contentPadding: EdgeInsets.zero,
                      controlAffinity: ListTileControlAffinity.leading,
                      title: Text(scope.name),
                      subtitle: Text(scope.allowed
                          ? scope.description
                          : l10n.scopeNotAllowed),
                      value: _selection.covers(scope.name) && scope.allowed,
                      onChanged: _selection.canChange(scope.name)
                          ? (ticked) => setState(() => _selection =
                              _selection.change(scope.name, ticked ?? false))
                          : null,
                    )),
              if (_error != null)
                Padding(
                  padding: const EdgeInsets.only(top: 8.0),
                  child: Semantics(
                      liveRegion: true,
                      child: Text(_error!,
                          style: TextStyle(color: theme.colorScheme.error))),
                ),
            ],
          ),
        ),
        actions: [
          FHFlatButtonTransparent(
              title: l10n.cancel,
              keepCase: true,
              onPressed: widget.bloc.mrClient.removeOverlay),
          FHTestId('access-token-create',
              child: FilledButton(
                  onPressed: _creating ? null : _create,
                  child: Text(l10n.create))),
        ],
      ),
    );
  }

  static String _presetName(AppLocalizations l10n, AccessTokenPreset preset) =>
      switch (preset) {
        AccessTokenPreset.readOnly => l10n.scopePresetReadOnly,
        AccessTokenPreset.features => l10n.scopePresetFeatures,
        AccessTokenPreset.limited => l10n.scopePresetLimited,
        AccessTokenPreset.full => l10n.scopePresetFull,
      };
}
