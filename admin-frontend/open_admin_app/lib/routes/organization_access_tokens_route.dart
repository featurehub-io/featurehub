import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/material.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_table.dart';
import 'package:open_admin_app/widgets/access_tokens/organization_access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// Everyone's active access tokens, for superusers.
class OrganizationAccessTokensRoute extends StatelessWidget {
  const OrganizationAccessTokensRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<OrganizationAccessTokensBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView('organization-access-tokens');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 8.0),
        FHHeader(title: l10n.organizationAccessTokens),
        const SizedBox(height: 8.0),
        Text(l10n.organizationAccessTokensDescription),
        const SizedBox(height: 8.0),
        const FHPageDivider(),
        const SizedBox(height: 16.0),
        StreamBuilder<PersonAccessTokensResult>(
            stream: bloc.people,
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
      OrganizationAccessTokensBloc bloc, PersonAccessTokensResult found) {
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(mainAxisSize: MainAxisSize.min, children: [
          FHTestId('access-tokens-expiring-soon',
              child: Checkbox(
                  value: bloc.expiringSoon,
                  semanticLabel: l10n.onlyTokensExpiringSoon(
                      OrganizationAccessTokensBloc.expiringSoonDays),
                  onChanged: (only) => bloc.showExpiringSoon(only ?? false))),
          Text(l10n.onlyTokensExpiringSoon(
              OrganizationAccessTokensBloc.expiringSoonDays)),
        ]),
        const SizedBox(height: 8.0),
        if (found.people.isEmpty) Text(l10n.noOrganizationAccessTokens),
        for (final entry in found.people) _person(context, l10n, bloc, entry),
        _pages(l10n, bloc, found.pagination),
      ],
    );
  }

  Widget _person(BuildContext context, AppLocalizations l10n,
      OrganizationAccessTokensBloc bloc, PersonAccessTokens entry) {
    final owner = entry.person;
    final name = owner.name?.trim() ?? '';
    return Padding(
      padding: const EdgeInsets.only(bottom: 24.0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Wrap(
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 16.0,
            children: [
              Text(name.isEmpty ? owner.email : '$name (${owner.email})',
                  style: Theme.of(context).textTheme.titleMedium),
              FHTestId('access-tokens-revoke-all-${owner.email}',
                  child: TextButton(
                      onPressed: () => confirmRevoke(bloc.mrClient,
                          title: (l10n) => l10n.revokeAllTokensTitle(
                              name.isEmpty ? owner.email : name),
                          revoke: () => bloc.revokeAll(owner)),
                      child: Text(l10n.revokeAllTokens))),
            ],
          ),
          AccessTokensTable(
              tokens: entry.tokens,
              onRevoke: (token) => confirmRevoke(bloc.mrClient,
                  title: (l10n) => l10n.revokeTokenTitle(token.name),
                  revoke: () => bloc.revoke(owner, token))),
        ],
      ),
    );
  }

  Widget _pages(AppLocalizations l10n, OrganizationAccessTokensBloc bloc,
      PaginationResult pagination) {
    final size = pagination.pageSize;
    final pages = (pagination.total + size - 1) ~/ size;
    if (pages <= 1) return const SizedBox.shrink();
    final page = pagination.page;
    return Row(mainAxisSize: MainAxisSize.min, children: [
      IconButton(
          tooltip: l10n.previousPage,
          icon: const Icon(Icons.chevron_left),
          onPressed: page > 0 ? () => bloc.showPage(page - 1) : null),
      Text(l10n.pageOf(page + 1, pages)),
      IconButton(
          tooltip: l10n.nextPage,
          icon: const Icon(Icons.chevron_right),
          onPressed: page + 1 < pages ? () => bloc.showPage(page + 1) : null),
    ]);
  }
}
