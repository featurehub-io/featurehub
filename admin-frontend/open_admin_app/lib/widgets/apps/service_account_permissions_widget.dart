import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access/access_controller.dart';
import 'package:open_admin_app/widgets/access/access_page.dart';
import 'package:open_admin_app/widgets/access/access_route_mixin.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_info_card.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/common/fh_underline_button.dart';

/// What the portfolio's service accounts may do in the current application.
class ServiceAccountPermissionsWidget extends StatefulWidget {
  const ServiceAccountPermissionsWidget({super.key});

  @override
  State<ServiceAccountPermissionsWidget> createState() => _ServiceAccountPermissionsState();
}

class _ServiceAccountPermissionsState extends State<ServiceAccountPermissionsWidget> with AutomaticKeepAliveClientMixin, AccessRouteMixin {
  @override
  String get tab => 'service-accounts';

  @override
  String get parameter => 'service-account';

  @override
  AccessController createController(ManageAppBloc bloc) => ServiceAccountAccessController(bloc);

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final l10n = AppLocalizations.of(context)!;
    return AccessPage(
      controller: controller!,
      words: AccessWords(
        intro: l10n.accessServiceAccountsIntro,
        find: l10n.accessFindServiceAccount,
        backToAll: l10n.accessAllServiceAccounts,
        production: l10n.accessProductionServiceAccount,
        saved: l10n.serviceAccountUpdated,
        testId: 'sa',
        switchTestId: 'sa-permissions-service-account',
        machines: true,
      ),
      links: [
        FHInfoCardWidget(message: l10n.serviceAccountInfoMessage),
        FHExternalLinkWidget(
          tooltipMessage: l10n.viewDocumentation,
          link: 'https://docs.featurehub.io/featurehub/latest/service-accounts.html#_service_account_permissions',
          icon: const Icon(Icons.arrow_outward_outlined),
          label: l10n.serviceAccountsDocumentation,
        ),
      ],
      empty: Padding(
        padding: const EdgeInsets.all(20.0),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: 20.0, children: [
          FHSelectableText(l10n.noServiceAccountsInPortfolio(controller!.bloc.portfolio?.name ?? '')),
          FHUnderlineButton(
            title: l10n.goToServiceAccountSettings,
            onPressed: () => ManagementRepositoryClientBloc.router.navigateTo('/service-accounts'),
          ),
        ]),
      ),
    );
  }
}
