import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/admin_sdk_service_account/admin_sa_access_key_display_widget.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_inline_confirm.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Above this many, there is a field to find one.
const _findAbove = 10;

enum _Asking { reset, delete }

/// A card for each admin service account, with the groups it is in. Resetting its token and deleting it are asked about
/// in its card, and a new token is shown there.
class AdminServiceAccountsListWidget extends StatefulWidget {
  const AdminServiceAccountsListWidget({super.key});

  @override
  State<AdminServiceAccountsListWidget> createState() => _AdminServiceAccountsListState();
}

class _AdminServiceAccountsListState extends State<AdminServiceAccountsListWidget> {
  late final ListUsersBloc _bloc = BlocProvider.of<ListUsersBloc>(context);
  List<Person>? _accounts;
  Object? _error;
  int _reads = 0;
  String _find = '';

  /// the one that is being asked about: only one at a time
  String? _askingId;
  _Asking _asking = _Asking.reset;

  /// New tokens that haven't been put away, by account. They are here rather than in the cards, as this is the only time
  /// each can be seen, and finding another account takes a card off the page.
  final _newTokens = <String, AdminServiceResetTokenResponse>{};

  @override
  void initState() {
    super.initState();
    _read();
  }

  Future<void> _read() async {
    final read = ++_reads;
    try {
      final found = await _bloc.findAdminServiceAccounts();
      if (!mounted || read != _reads) return;
      setState(() {
        _accounts = found;
        _error = null;
      });
    } catch (e, s) {
      if (!mounted || read != _reads) return;
      // what was read before is still right to show
      if (_accounts != null) {
        await _bloc.mrClient.dialogError(e, s);
      } else {
        setState(() => _error = e);
      }
    }
  }

  void _ask(String id, _Asking what) => setState(() {
        final close = _askingId == id && _asking == what;
        _askingId = close ? null : id;
        _asking = what;
      });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final all = _accounts;
    if (all == null) {
      return _error == null ? const FHLoadingIndicator() : FHLoadingError(error: _error, onRetry: _read);
    }
    final canFind = all.length > _findAbove;
    final find = canFind ? _find.trim().toLowerCase() : '';
    final shown = all.where((a) => (a.name ?? '').toLowerCase().contains(find)).toList();
    return StreamBuilder<List<Portfolio>>(
        stream: _bloc.mrClient.streamValley.portfolioListStream,
        builder: (context, portfolios) {
          final names = {for (final p in portfolios.data ?? const <Portfolio>[]) p.id: p.name};
          return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            if (canFind)
              Padding(
                padding: const EdgeInsets.all(FHSpace.small),
                child: ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 360.0),
                  child: FHTestId('admin-sa-find',
                      child: TextField(
                        decoration: InputDecoration(
                            labelText: l10n.accessFindServiceAccount, prefixIcon: const Icon(Icons.search)),
                        onChanged: (text) => setState(() => _find = text),
                      )),
                ),
              ),
            if (shown.isEmpty && find.isNotEmpty)
              Padding(padding: const EdgeInsets.all(FHSpace.medium), child: Text(l10n.saNoneFound(_find.trim()))),
            for (final account in shown)
              _AdminAccountCard(
                key: ValueKey(account.id!.id),
                account: account,
                portfolioNames: names,
                bloc: _bloc,
                asking: _askingId == account.id!.id ? _asking : null,
                newToken: _newTokens[account.id!.id],
                onAsk: (what) => _ask(account.id!.id, what),
                onKeep: () => setState(() => _askingId = null),
                onNewToken: (token) {
                  if (!mounted) return;
                  setState(() {
                    if (token == null) {
                      _newTokens.remove(account.id!.id);
                    } else {
                      _newTokens[account.id!.id] = token;
                      if (_askingId == account.id!.id) _askingId = null;
                    }
                  });
                },
                onDeleted: _read,
              ),
          ]);
        });
  }
}

class _AdminAccountCard extends StatefulWidget {
  final Person account;
  final Map<String, String> portfolioNames;
  final ListUsersBloc bloc;
  final _Asking? asking;
  final AdminServiceResetTokenResponse? newToken;
  final void Function(_Asking what) onAsk;
  final VoidCallback onKeep;

  /// the token it was just given, or null once that has been put away
  final void Function(AdminServiceResetTokenResponse? token) onNewToken;
  final Future<void> Function() onDeleted;

  const _AdminAccountCard({
    super.key,
    required this.account,
    required this.portfolioNames,
    required this.bloc,
    required this.asking,
    required this.newToken,
    required this.onAsk,
    required this.onKeep,
    required this.onNewToken,
    required this.onDeleted,
  });

  @override
  State<_AdminAccountCard> createState() => _AdminAccountCardState();
}

class _AdminAccountCardState extends State<_AdminAccountCard> {
  bool _busy = false;

  String get _id => widget.account.id!.id;
  String get _name => widget.account.name ?? '';

  Future<void> _do(Future<void> Function() action) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await action();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  Future<void> _reset() async {
    final l10n = AppLocalizations.of(context)!;
    try {
      widget.onNewToken(await widget.bloc.resetApiKey(_id));
    } catch (e) {
      // the server says why it refused: tokens are turned off, or only a Super Admin may reset this account's
      final reason = e is ApiException && e.code >= 400 && e.code < 500 ? e.message?.trim() ?? '' : '';
      widget.bloc.mrClient.customError(messageTitle: l10n.unableToResetToken, messageBody: reason);
    }
  }

  Future<void> _delete() async {
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    try {
      await widget.bloc.deletePerson(_id, true);
      client.addSnackbar(Text(l10n.adminSADeleted(_name)));
      await widget.onDeleted();
    } catch (e, s) {
      await client.dialogError(e, s);
    }
  }

  void _edit() => ManagementRepositoryClientBloc.router.navigateTo('/edit-admin-service-account', params: {
        'id': [_id]
      });

  /// Each group with the portfolio it is in, as groups in different portfolios can have the same name. A portfolio's
  /// administrators are named after it already.
  List<String> _groups() => [
        for (final group in widget.account.groups)
          if (widget.portfolioNames[group.portfolioId] case final portfolio? when !group.name.startsWith(portfolio))
            '$portfolio: ${group.name}'
          else
            group.name
      ]..sort((a, b) => a.toLowerCase().compareTo(b.toLowerCase()));

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final groups = _groups();
    final reset = widget.asking != _Asking.delete;
    return Card(
      margin: const EdgeInsets.all(FHSpace.small),
      child: Padding(
        padding: const EdgeInsets.all(FHSpace.medium),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          SizedBox(
            width: double.infinity,
            child: Wrap(
              spacing: FHSpace.medium,
              runSpacing: FHSpace.small,
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              children: [
                Row(mainAxisSize: MainAxisSize.min, children: [
                  FHShapeAvatar(_name, machine: true, size: 48.0),
                  const SizedBox(width: FHSpace.medium),
                  Flexible(child: SelectionArea(child: Text(_name, style: theme.textTheme.titleMedium))),
                ]),
                _actions(l10n),
              ],
            ),
          ),
          const SizedBox(height: FHSpace.medium),
          if (groups.isEmpty)
            Wrap(spacing: FHSpace.small, crossAxisAlignment: WrapCrossAlignment.center, children: [
              Icon(Icons.info_outline, size: 18.0, color: theme.colorScheme.onSurfaceVariant),
              Text(l10n.adminSaNoGroups),
              FHTestId('admin-sa-add-group-$_name',
                  child: TextButton(onPressed: _edit, child: Text(l10n.adminSaAddToGroup))),
            ])
          else
            Wrap(
                spacing: FHSpace.small,
                runSpacing: FHSpace.small,
                children: [for (final group in groups) Chip(label: Text(group))]),
          FHInlineConfirm(
            open: widget.asking != null,
            title: reset ? l10n.adminSaResetQuestion : l10n.adminSaDeleteQuestion,
            detail: reset ? l10n.adminSaResetDetail : l10n.adminSaDeleteDetail,
            busy: _busy,
            actions: [
              reset
                  ? FHConfirmAction(
                      testId: 'admin-sa-confirm-reset', label: l10n.adminSaResetConfirm, onPressed: () => _do(_reset))
                  : FHConfirmAction(
                      testId: 'admin-sa-confirm-delete', label: l10n.delete, onPressed: () => _do(_delete)),
            ],
            keep: reset ? l10n.adminSaKeepTokens : l10n.adminSaKeepIt,
            onKeep: widget.onKeep,
          ),
          _token(l10n, theme),
        ]),
      ),
    );
  }

  Widget _actions(AppLocalizations l10n) => Wrap(crossAxisAlignment: WrapCrossAlignment.center, children: [
        FHTestId('admin-sa-reset-$_name',
            child: FilledButton.tonalIcon(
              icon: const Icon(Icons.restart_alt),
              label: Text(l10n.adminSaResetToken),
              onPressed: _busy ? null : () => widget.onAsk(_Asking.reset),
            )),
        const SizedBox(width: FHSpace.small),
        FHTestId('admin-sa-edit-$_name',
            child: FHIconButton(tooltip: l10n.editNamed(_name), icon: const Icon(Icons.edit), onPressed: _edit)),
        FHTestId('admin-sa-delete-$_name',
            child: FHIconButton(
                tooltip: l10n.deleteNamed(_name),
                icon: const Icon(Icons.delete),
                onPressed: () {
                  if (!_busy) widget.onAsk(_Asking.delete);
                })),
      ]);

  /// The only time a new token is shown. It stays until it is put away.
  Widget _token(AppLocalizations l10n, ThemeData theme) {
    final token = widget.newToken;
    final motion = FHMotion.effects(context);
    return AnimatedSize(
      duration: motion.duration,
      curve: motion.curve,
      alignment: Alignment.topCenter,
      child: token == null
          ? const SizedBox(width: double.infinity)
          : Container(
              width: double.infinity,
              margin: const EdgeInsets.only(top: FHSpace.medium),
              padding: const EdgeInsets.fromLTRB(FHSpace.medium, 0.0, FHSpace.medium, FHSpace.medium),
              decoration: BoxDecoration(
                  color: theme.colorScheme.surface,
                  borderRadius: FHRadius.medium,
                  border: Border.all(color: theme.colorScheme.primary)),
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                AdminAccessKeyDisplayWidget(
                    token: token.token, expires: token.whenTokenExpires, note: l10n.adminSaTokenOnce),
                const SizedBox(height: FHSpace.small),
                FHTestId('admin-sa-token-done',
                    child: FilledButton(
                        onPressed: () => widget.onNewToken(null), child: Text(l10n.adminSaTokenCopied))),
              ]),
            ),
    );
  }
}
