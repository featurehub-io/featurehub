import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_table.dart';
import 'package:open_admin_app/widgets/access_tokens/create_access_token_dialog.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/notifications/notification_banner.dart';

/// The signed-in person's own access tokens.
class AccessTokensRoute extends StatelessWidget {
  const AccessTokensRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<AccessTokensBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView('access-tokens');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 8.0),
        FHHeader(title: l10n.accessTokens),
        const SizedBox(height: 8.0),
        Text(l10n.accessTokensDescription),
        const SizedBox(height: 8.0),
        const FHPageDivider(),
        const SizedBox(height: 16.0),
        if (bloc.mrClient.identityProviders.notificationsSupported)
          NotificationBanner(
              mrClient: bloc.mrClient,
              matches: NotificationBanner.ownTokens,
              refreshOn: bloc.tokens),
        StreamBuilder<AccessTokens>(
            stream: bloc.tokens,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                return FHLoadingError(
                    error: snapshot.error, onRetry: bloc.load);
              }
              if (!snapshot.hasData) return const FHLoadingIndicator();
              return _content(context, l10n, bloc, snapshot.data!);
            }),
      ],
    );
  }

  Widget _content(BuildContext context, AppLocalizations l10n,
      AccessTokensBloc bloc, AccessTokens found) {
    final availability = found.availability!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (!availability.enabled)
          _Notice(l10n.accessTokensTurnedOff)
        else if (!availability.inAnyGroup)
          _Notice(l10n.accessTokensNeedGroup)
        else
          FHTestId('access-token-new',
              child: FilledButton.icon(
                icon: const Icon(Icons.add),
                label: Text(l10n.createAccessToken),
                onPressed: () => bloc.mrClient.addOverlay((_) =>
                    CreateAccessTokenDialog(bloc: bloc, scopes: found.scopes)),
              )),
        const SizedBox(height: 16.0),
        LabelledCheckbox(
            testId: 'access-tokens-show-ended',
            label: l10n.showEndedTokens,
            value: found.includesEnded,
            onChanged: bloc.showEnded),
        const SizedBox(height: 8.0),
        if (found.tokens.isEmpty)
          Text(l10n.noAccessTokens)
        else
          AccessTokensTable(
              tokens: found.tokens,
              onRevoke: (token) => confirmRevoke(bloc.mrClient,
                  title: (l10n) => l10n.revokeTokenTitle(token.name),
                  revoke: () => bloc.revoke(token))),
      ],
    );
  }
}

class _Notice extends StatelessWidget {
  final String message;

  const _Notice(this.message);

  @override
  Widget build(BuildContext context) => Row(children: [
        const Icon(Icons.info_outline),
        const SizedBox(width: 8.0),
        Flexible(child: Text(message)),
      ]);
}
