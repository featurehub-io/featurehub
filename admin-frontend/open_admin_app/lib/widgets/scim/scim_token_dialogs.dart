import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/admin_sdk_service_account/admin_sa_access_key_display_widget.dart';
import 'package:open_admin_app/widgets/common/copy_to_clipboard_html.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scim/scim_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

/// how long a SCIM token may last, in days. The server allows a year at most, and identity providers are set up once,
/// so a year is the default.
const scimTokenLifetimes = [30, 90, 180, 365];
const defaultScimTokenLifetime = 365;

/// Asks for a SCIM token's name and lifetime, creates it, and then shows its value.
class CreateScimTokenDialog extends StatefulWidget {
  final ScimBloc bloc;

  const CreateScimTokenDialog({super.key, required this.bloc});

  @override
  State<CreateScimTokenDialog> createState() => _CreateScimTokenDialogState();
}

class _CreateScimTokenDialogState extends State<CreateScimTokenDialog> {
  final _formKey = GlobalKey<FormState>();
  final _name = TextEditingController();
  int _days = defaultScimTokenLifetime;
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
      final created = await widget.bloc.createToken(
          _name.text.trim(), DateTime.now().add(Duration(days: _days)));
      // signed out meanwhile: whoever uses this browser now mustn't see the value. The token is listed, to revoke.
      if (client.session != session) return;
      client.addOverlay((_) => ScimTokenRevealDialog(bloc: widget.bloc, token: created));
    } catch (e, s) {
      if (!mounted) {
        if (client.session == session) client.dialogError(e, s);
        return;
      }
      // two are active already (409), or the name is refused (400): the server says which in words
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
        title: Text(l10n.scimCreateToken),
        content: SizedBox(
          width: 520,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            mainAxisSize: MainAxisSize.min,
            children: [
              FHTestId('scim-token-name',
                  child: TextFormField(
                    controller: _name,
                    autofocus: true,
                    maxLength: 100,
                    autovalidateMode: AutovalidateMode.onUserInteractionIfError,
                    decoration: InputDecoration(
                        border: const OutlineInputBorder(),
                        labelText: l10n.tokenNameLabel,
                        helperText: l10n.scimTokenNameHelp,
                        helperMaxLines: 8,
                        errorMaxLines: 8),
                    validator: (v) => (v ?? '').trim().isEmpty
                        ? l10n.tokenNameRequired
                        : null,
                    onFieldSubmitted: (_) => _create(),
                  )),
              const SizedBox(height: 16.0),
              FHTestId('scim-token-lifetime',
                  child: DropdownButtonFormField<int>(
                    initialValue: _days,
                    decoration: InputDecoration(
                        border: const OutlineInputBorder(),
                        labelText: l10n.tokenExpires),
                    items: [
                      for (final days in scimTokenLifetimes)
                        DropdownMenuItem(
                            value: days, child: Text(l10n.inDays(days)))
                    ],
                    onChanged: (days) => setState(() => _days = days ?? _days),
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
          FHTestId('scim-token-create-confirm',
              child: FilledButton(
                  onPressed: _creating ? null : _create,
                  child: Text(l10n.create))),
        ],
      ),
    );
  }
}

/// Shows a new SCIM token's value, the only time it can be seen, with the address the identity provider needs.
class ScimTokenRevealDialog extends StatelessWidget {
  final ScimBloc bloc;
  final CreatedScimToken token;

  const ScimTokenRevealDialog(
      {super.key, required this.bloc, required this.token});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return StreamBuilder<ScimConfig>(
        stream: bloc.config,
        builder: (context, snapshot) {
          final baseUrl = snapshot.data?.baseUrl;
          return FHAlertDialog(
            title: Text(l10n.accessTokenCreated(token.name)),
            // the value can't be shown again, so a stray Escape doesn't throw it away
            escKey: () {},
            content: SizedBox(
              width: 560,
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  AdminAccessKeyDisplayWidget(token: token.token),
                  if (baseUrl != null) ...[
                    const SizedBox(height: 16.0),
                    Text(l10n.scimBaseUrl,
                        style: Theme.of(context).textTheme.titleSmall),
                    Row(children: [
                      Flexible(child: SelectableText(baseUrl)),
                      FHCopyToClipboard(
                          tooltipMessage: l10n.copyUrlToClipboard,
                          copyString: baseUrl),
                    ]),
                  ],
                ],
              ),
            ),
            actions: [
              FHTestId('scim-token-reveal-close',
                  child: FHFlatButton(
                      title: l10n.close, onPressed: bloc.mrClient.removeOverlay)),
            ],
          );
        });
  }
}
