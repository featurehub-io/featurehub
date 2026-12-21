import 'package:flutter/material.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_table.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// Someone else's access tokens, for a superuser to see and revoke.
class PersonAccessTokensWidget extends StatefulWidget {
  final ManagementRepositoryClientBloc client;
  final String personId;
  final String personName;

  /// for tests
  final AccessTokensBloc? bloc;

  const PersonAccessTokensWidget(
      {super.key,
      required this.client,
      required this.personId,
      required this.personName,
      this.bloc});

  @override
  State<PersonAccessTokensWidget> createState() =>
      _PersonAccessTokensWidgetState();
}

class _PersonAccessTokensWidgetState extends State<PersonAccessTokensWidget> {
  late final AccessTokensBloc _bloc = widget.bloc ??
      AccessTokensBloc(widget.client, personId: widget.personId);

  @override
  void dispose() {
    _bloc.dispose();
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
                return FHLoadingError(
                    error: snapshot.error, onRetry: _bloc.load);
              }
              if (!snapshot.hasData) return const FHLoadingIndicator();
              final tokens = snapshot.data!.tokens;
              if (tokens.isEmpty) return Text(l10n.noAccessTokensForPerson);
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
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
