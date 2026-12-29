import 'package:cupertino_ui/cupertino_ui.dart';
import 'package:flutter/widgets.dart';
import 'package:open_admin_app/utils/utils.dart';
import 'package:open_admin_app/widgets/common/external_docs_links_widget.dart';
import 'package:open_admin_app/widgets/common/fh_drawer.dart';
import 'package:open_admin_app/widgets/navigation/nav_pages.dart';
import 'package:open_admin_app/widgets/common/fh_error_message_details_widget.dart';
import 'package:open_admin_app/widgets/service-accounts/api_keys_extension.dart';
import 'package:open_admin_app/widgets/user/common/select_portfolio_group_bloc.dart';
import 'package:open_admin_app/widgets/user/edit/edit_user_bloc.dart';
import 'package:open_admin_app/widgets/user/signin/signin_widget.dart';
import 'package:open_admin_app/widgets/version-check/version_check_widget.dart';

import 'api/client_api.dart';
import 'config/build_flavour.dart';

class WidgetCreator {
  bool canSeeOrganisationMenuDrawer(ManagementRepositoryClientBloc client) =>
      client.userIsSuperAdmin;
  // the SaaS build replaces the sign-in widget with its own; leaving this one out drops the local sign-in, and the
  // password reset it can lead to, from that build
  Widget createSigninWidget(ManagementRepositoryClientBloc client) => saasBuild
      ? throw UnsupportedError('the SaaS build provides its own sign-in widget')
      : SigninWidget(client);
  Widget orgNameContainer(ManagementRepositoryClientBloc client) =>
      const SizedBox.shrink();
  Widget setBillingAdminCheckbox() => const SizedBox.shrink();
  /// what the help menu in the top bar links to
  List<HelpLink> helpLinks() => defaultHelpLinks();
  List<Widget> extraApplicationMenuItems(
          ManagementRepositoryClientBloc client) =>
      [];
  List<Widget> extraPortfolioMenuItems(ManagementRepositoryClientBloc client) =>
      [];
  List<Widget> extraGlobalMenuItems(ManagementRepositoryClientBloc client) =>
      [];

  /// Pages beyond open-source FeatureHub's that the search box can offer. Each is still only shown to someone the
  /// router lets use its route.
  List<NavPage> extraNavPages(
          BuildContext context, ManagementRepositoryClientBloc client) =>
      [];

  /// What sits at the foot of the side menu: the Admin UI's version.
  Widget menuFooter(ManagementRepositoryClientBloc client) =>
      const MenuVersionFooter();

  String externalOrganisationUrl(String urlPrefix, String urlPartial,
          ManagementRepositoryClientBloc client) =>
      "";

  Widget errorMessageDetailsWidget({required FHError fhError}) {
    return FHErrorMessageDetailsWidget(fhError: fhError);
  }

  Widget edgeUrlCopyWidget(ManagementRepositoryClientBloc mrClient) =>
      const SizedBox.shrink();

  /// Extra content for the API Keys screen. Open-source FeatureHub has none.
  ApiKeysExtension? apiKeysExtension(ManagementRepositoryClientBloc client) =>
      null;

  EditUserBloc createEditUserBloc(ManagementRepositoryClientBloc mrBloc, String? personId,
      {required SelectPortfolioGroupBloc selectGroupBloc}) {
    return EditUserBloc(mrBloc, personId, selectGroupBloc: selectGroupBloc);
  }

  // must leave as widget
  Widget adminSdkBaseUrlWidget(ManagementRepositoryClientBloc mrClient) {
    return const SizedBox.shrink();
  }

  /// the address a tool uses a personal access token with, before /mr-api
  String accessTokenBaseUrl(ManagementRepositoryClientBloc client) =>
      client.apiClient.basePath;

  Widget newVersionCheckWidget() => const VersionCheckWidget();
}

WidgetCreator widgetCreator = WidgetCreator();
