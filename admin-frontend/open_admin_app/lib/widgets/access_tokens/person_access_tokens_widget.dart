import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_table.dart';
import 'package:open_admin_app/widgets/access_tokens/create_access_token_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Someone else's access tokens, for a superuser to see and revoke, or an admin service account's, which the admins
/// who manage it can also create.
class PersonAccessTokensWidget extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final String personId;
  final String personName;

  /// whether this is an admin service account, whose tokens can be created here
  final bool serviceAccount;

  /// the tokens, when something else on the page follows them too. Whoever made it disposes of it; without one the
  /// widget has its own.
  final AccessTokensBloc? bloc;

  const PersonAccessTokensWidget(
      {super.key,
      required this.client,
      required this.personId,
      required this.personName,
      this.serviceAccount = false,
      this.bloc});

  @override
  State<PersonAccessTokensWidget> createState() =>
      _PersonAccessTokensWidgetState();
}

class _PersonAccessTokensWidgetState extends State<PersonAccessTokensWidget> {
  late final AccessTokensBloc _bloc = widget.bloc ??
      AccessTokensBloc(widget.client,
          personId: widget.personId, serviceAccount: widget.serviceAccount);

  @override
  void dispose() {
    if (widget.bloc == null) _bloc.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 24.0),
        Text(l10n.accessTokens, style: Theme.of(context).textTheme.titleMedium),
        const SizedBox(height: 8.0),
        StreamBuilder<AccessTokens>(
            stream: _bloc.tokens,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                // the server decides who may manage an account's tokens: say why, rather than "forbidden"
                if (widget.serviceAccount &&
                    snapshot.error is ApiException &&
                    (snapshot.error as ApiException).code == 403) {
                  return FHTestId('access-tokens-refused',
                      child: Text(l10n.adminSaTokensSuperAdminOnly));
                }
                return FHLoadingError(
                    error: snapshot.error, onRetry: _bloc.load);
              }
              if (!snapshot.hasData) return const FHLoadingIndicator();
              final found = snapshot.data!;
              final tokens = found.tokens;
              final create = widget.serviceAccount
                  ? FHTestId('access-token-new',
                      child: FilledButton.icon(
                        icon: const Icon(Icons.add),
                        label: Text(l10n.createAccessToken),
                        onPressed: () => widget.client.addOverlay((_) =>
                            CreateAccessTokenDialog(
                                bloc: _bloc, scopes: found.scopes)),
                      ))
                  : null;
              if (tokens.isEmpty) {
                return Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      if (create != null) ...[create, const SizedBox(height: 8.0)],
                      Text(widget.serviceAccount
                          ? l10n.noAccessTokensForAccount
                          : l10n.noAccessTokensForPerson),
                    ]);
              }
              final legacy = _activeLegacy(tokens);
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  if (legacy != null)
                    FHTestId('access-tokens-legacy-notice',
                        child: Padding(
                          padding: const EdgeInsets.only(bottom: 8.0),
                          child: Row(children: [
                            Icon(Icons.warning_amber_outlined,
                                color: Theme.of(context).colorScheme.error),
                            const SizedBox(width: 8.0),
                            Flexible(
                                child: Text(l10n.legacyTokenNotice(
                                    DateFormat.yMMMd()
                                        .format(legacy.whenExpires.toLocal())))),
                          ]),
                        )),
                  if (create != null) ...[create, const SizedBox(height: 8.0)],
                  AccessTokensTable(
                      tokens: tokens,
                      onRevoke: (token) => confirmRevoke(widget.client,
                          title: (l10n) => l10n.revokeTokenTitle(token.name),
                          revoke: () => _bloc.revoke(token))),
                  FHTestId('access-tokens-revoke-all',
                      child: TextButton(
                          onPressed: () => confirmRevoke(widget.client,
                              title: (l10n) =>
                                  l10n.revokeAllTokensTitle(widget.personName),
                              revoke: _bloc.revokeAll),
                          child: Text(l10n.revokeAllTokens))),
                ],
              );
            }),
      ],
    );
  }
}

/// the legacy token that expires first, of those that still work
PersonalAccessToken? _activeLegacy(List<PersonalAccessToken> tokens) {
  final now = DateTime.now();
  final legacy = tokens
      .where((t) =>
          t.legacy == true && t.whenRevoked == null && t.whenExpires.isAfter(now))
      .toList()
    ..sort((a, b) => a.whenExpires.compareTo(b.whenExpires));
  return legacy.isEmpty ? null : legacy.first;
}
