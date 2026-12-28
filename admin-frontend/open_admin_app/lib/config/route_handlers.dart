import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/routes/ai_agents_route.dart';
import 'package:open_admin_app/widgets/mcp/mcp_connections_bloc.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/maintenance/maintenance_mode_widget.dart';
import 'package:open_admin_app/routes/access_tokens_route.dart';
import 'package:open_admin_app/routes/admin_service_accounts_route.dart';
import 'package:open_admin_app/routes/api_keys_route.dart';
import 'package:open_admin_app/routes/application_strategies_route.dart';
import 'package:open_admin_app/routes/apps_route.dart';
import 'package:open_admin_app/routes/create_portfolio_strategy_route.dart';
import 'package:open_admin_app/routes/edit_portfolio_strategy_route.dart';
import 'package:open_admin_app/routes/organization_access_tokens_route.dart';
import 'package:open_admin_app/routes/scim_route.dart';
import 'package:open_admin_app/widgets/scim/scim_bloc.dart';
import 'package:open_admin_app/routes/portfolio_strategies_route.dart';
import 'package:open_admin_app/routes/create_admin_service_accounts_route.dart';
import 'package:open_admin_app/routes/create_application_strategy_route.dart';
import 'package:open_admin_app/routes/create_user_route.dart';
import 'package:open_admin_app/routes/edit_admin_service_account_route.dart';
import 'package:open_admin_app/routes/edit_application_strategy_route.dart';
import 'package:open_admin_app/routes/edit_user_route.dart';
import 'package:open_admin_app/routes/feature_group_settings_route.dart';
import 'package:open_admin_app/routes/feature_groups_route.dart';
import 'package:open_admin_app/routes/environment_policies_route.dart';
import 'package:open_admin_app/routes/feature_filters_route.dart';
import 'package:open_admin_app/routes/features_overview_route.dart';
import 'package:open_admin_app/routes/forgot_password_route.dart';
import 'package:open_admin_app/routes/home_route.dart';
import 'package:open_admin_app/routes/loading_route.dart';
import 'package:open_admin_app/routes/manage_app_route.dart';
import 'package:open_admin_app/routes/manage_group_route.dart';
import 'package:open_admin_app/routes/manage_portfolios_route.dart';
import 'package:open_admin_app/routes/manage_service_accounts_route.dart';
import 'package:open_admin_app/routes/manage_users_route.dart';
import 'package:open_admin_app/routes/not_found_route.dart';
import 'package:open_admin_app/routes/oauth2_fail_route.dart';
import 'package:open_admin_app/routes/redirect_route.dart';
import 'package:open_admin_app/routes/register_url_route.dart';
import 'package:open_admin_app/routes/setup_route.dart';
import 'package:open_admin_app/routes/copy_strategies_route.dart';
import 'package:open_admin_app/routes/scheduled_rollouts_route.dart';
import 'package:open_admin_app/routes/signin_route.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_strategies_bloc.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/organization_access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/application-strategies/application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/application-strategies/edit_application_strategy_bloc.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/edit_portfolio_strategy_bloc.dart';
import 'package:open_admin_app/widgets/portfolio_strategies/portfolio_strategy_bloc.dart';
import 'package:open_admin_app/widgets/apps/apps_bloc.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/apps/manage_service_accounts_bloc.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_bloc.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:open_admin_app/widgets/features/feature-value-page/feature_value_page_bloc.dart';
import 'package:open_admin_app/widgets/features/feature-value-page/feature_value_route.dart';
import 'package:open_admin_app/widgets/features/features_table_view.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/feature_filter_bloc.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policies_bloc.dart';
import 'package:open_admin_app/widgets/portfolio/portfolio_bloc.dart';
import 'package:open_admin_app/widgets/service-accounts/service_accounts_env_bloc.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_bloc.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_widget.dart';
import 'package:open_admin_app/widgets/user/common/select_portfolio_group_bloc.dart';
import 'package:open_admin_app/widgets/user/create/create_user_bloc.dart';
import 'package:open_admin_app/widgets/user/edit/edit_user_bloc.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:open_admin_app/widgets/user/register/register_url_bloc.dart';

import '../widget_creator.dart';

Handler handleRouteChangeRequest(
    Widget Function(ManagementRepositoryClientBloc,
            {Map<String, List<String>> params})
        builder) {
  return Handler(
      handlerFunc: (BuildContext context, Map<String, List<String>> params) {
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    return builder(mrBloc, params: params);
  });
}

class RouteCreator {
  Widget loading(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return const LoadingRoute();
  }

  Widget maintenance(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return MaintenanceModeWidget(mrBloc: mrBloc);
  }

  Widget notFound(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return const NotFoundRoute();
  }

  Widget root(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return const HomeRoute(title: 'FeatureHub');
  }

  Widget login(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return const SigninWrapperWidget();
  }

  Widget setup(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return const SetupWrapperWidget();
    // return LandingRoute(title: 'FeatureHub');
  }

  Widget oauth2Fail(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return Oauth2FailRoute(
        reason: params['reason']?.elementAt(0),
        detail: params['detail']?.elementAt(0));
  }

  Widget portfolios(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<PortfolioBloc>(
        creator: (context, bag) =>
            PortfolioBloc(params['search']?.elementAt(0), mrBloc),
        child: const PortfolioRoute());
  }

  Widget featureFilters(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<FeatureFilterBloc>(
        creator: (context, bag) => FeatureFilterBloc(mrBloc),
        child: const FeatureFiltersRoute());
  }

  Widget environmentPolicies(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<EnvironmentPoliciesBloc>(
        creator: (context, bag) => EnvironmentPoliciesBloc(mrBloc, readEnvironmentsWithoutPolicy: true),
        child: const EnvironmentPoliciesRoute());
  }

  Widget users(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<ListUsersBloc>(
        creator: (context, bag) =>
            ListUsersBloc(params['search']?.elementAt(0), mrBloc),
        child: const ManageUsersRoute());
  }

  Widget group(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<GroupBloc>(
        creator: (context, bag) =>
            GroupBloc(params['id']?.elementAt(0), mrBloc),
        child: ManageGroupRoute(
          createGroup: _actionCreate(params),
        ));
  }

  Widget forgotPassword(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    // without passwords there is nothing to reset
    return mrBloc.identityProviders.hasLocal
        ? const ForgotPasswordRoute()
        : const RedirectRoute(from: '/forgot-password', to: '/login', child: SigninWrapperWidget());
  }

  Widget registerUrl(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (params['token'] == null) {
      return notFound(mrBloc);
    }

    return BlocProvider<RegisterBloc>(
        creator: (context, bag) =>
            RegisterBloc(mrBloc)..getDetails(params['token']![0]),
        child: RegisterURLRoute(params['token']![0]));
  }

  Widget createUser(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<SelectPortfolioGroupBloc>.builder(
        creator: (context, bag) => SelectPortfolioGroupBloc(mrBloc),
        builder: (context, select) {
          return BlocProvider<CreateUserBloc>.builder(
              creator: (context, bag) =>
                  CreateUserBloc(mrBloc, selectGroupBloc: select),
              builder: (context, bloc) =>
                  const CreateUserRoute(title: 'Create User'));
        });
  }

  Widget createAdminApiKey(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<SelectPortfolioGroupBloc>.builder(
        creator: (context, bag) => SelectPortfolioGroupBloc(mrBloc),
        builder: (context, select) => BlocProvider<CreateUserBloc>.builder(
            creator: (context, bag) =>
                CreateUserBloc(mrBloc, selectGroupBloc: select),
            builder: (context, bloc) => const CreateAdminServiceAccountsRoute(
                title: 'Create Admin Service Account')));
  }

  Widget manageUser(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    final select = SelectPortfolioGroupBloc(mrBloc);
    return BlocProvider<SelectPortfolioGroupBloc>(
        creator: (context, bag) => select,
        child: BlocProvider<EditUserBloc>(
            creator: (context, bag) => widgetCreator.createEditUserBloc(
                mrBloc, params['id']?.elementAt(0),
                selectGroupBloc: select),
            child: const EditUserRoute()));
  }

  Widget editAdminApiKey(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    final select = SelectPortfolioGroupBloc(mrBloc);
    return BlocProvider<SelectPortfolioGroupBloc>(
        // a notification can lead from one account's page to another's: that is a new page, not the same one kept
        key: ValueKey('edit-admin-service-account-${params['id']?.elementAt(0)}'),
        creator: (context, bag) => select,
        child: BlocProvider<EditUserBloc>(
            creator: (context, bag) => EditUserBloc(
                mrBloc, params['id']?.elementAt(0),
                selectGroupBloc: select),
            child: const EditAdminServiceAccountRoute()));
  }

  Widget adminServiceAccount(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<ListUsersBloc>(
        creator: (context, bag) =>
            ListUsersBloc(params['search']?.elementAt(0), mrBloc),
        child: const ManageAdminServiceAccountsRoute());
  }

  Widget accessTokens(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (!mrBloc.identityProviders.accessTokensSupported) {
      return SizedBox(height: 600, child: notFound(mrBloc));
    }
    return BlocProvider<AccessTokensBloc>(
        creator: (context, bag) => AccessTokensBloc(mrBloc),
        child: const AccessTokensRoute());
  }

  Widget aiAgents(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (!mrBloc.identityProviders.mcpSupported) {
      return SizedBox(height: 600, child: notFound(mrBloc));
    }
    return BlocProvider<McpConnectionsBloc>(
        creator: (context, bag) => McpConnectionsBloc(mrBloc),
        child: const AiAgentsRoute());
  }

  Widget organizationAiAgents(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (!mrBloc.identityProviders.mcpSupported) {
      return SizedBox(height: 600, child: notFound(mrBloc));
    }
    return BlocProvider<McpConnectionsBloc>(
        creator: (context, bag) => McpConnectionsBloc(mrBloc, everyone: true),
        child: const AiAgentsRoute());
  }

  Widget organizationAccessTokens(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (!mrBloc.identityProviders.accessTokensSupported) {
      return SizedBox(height: 600, child: notFound(mrBloc));
    }
    return BlocProvider<OrganizationAccessTokensBloc>(
        creator: (context, bag) => OrganizationAccessTokensBloc(mrBloc),
        child: const OrganizationAccessTokensRoute());
  }

  Widget scim(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (!mrBloc.identityProviders.scimSupported) {
      return SizedBox(height: 600, child: notFound(mrBloc));
    }
    return BlocProvider<ScimBloc>(
        creator: (context, bag) => ScimBloc(mrBloc),
        child: const ScimRoute());
  }

  Widget systemConfig(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<SystemConfigBloc>(
        creator: (context, bag) => SystemConfigBloc(mrBloc),
        child: const SystemConfigPanel());
  }

  Widget serviceAccount(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<FeatureFilterBloc>(
      creator: (c, b) => FeatureFilterBloc(mrBloc),
      child: BlocProvider<ManageServiceAccountsBloc>(
          creator: (context, bag) =>
              ManageServiceAccountsBloc(params['pid']?.elementAt(0), mrBloc),
          child: ManageServiceAccountsRoute(
              createServiceAccount: _actionCreate(params))),
    );
  }

  Widget featureStatus(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<FeatureFilterBloc>(
      creator: (c, b) => FeatureFilterBloc(mrBloc),
      child: BlocProvider<PerApplicationFeaturesBloc>(
          creator: (c, b) => PerApplicationFeaturesBloc(mrBloc,
              view: FeaturesTableView.fromParams(params),
              viewApplicationId: FeaturesTableView.applicationIn(params)),
          child: Builder(
              builder: (context) => FeatureStatusRoute(
                    view: FeaturesTableView.fromParams(params),
                    applicationId: FeaturesTableView.applicationIn(params),
                    createFeature: _actionCreate(params),
                  ))),
    );
  }

  bool _actionCreate(Map<String, List<String?>> params) {
    return _paramEquals(params, 'action', 'create');
  }

  bool _paramEquals(
      Map<String, List<String?>> params, String field, String value) {
    final action = params[field];

    if (action != null) {
      return action.isNotEmpty && action[0] == value;
    }

    return false;
  }

  Widget apps(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<AppsBloc>(
        creator: (context, bag) => AppsBloc(mrBloc),
        child: AppsRoute(createApp: _actionCreate(params)));
  }

  Widget featureGroups(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<FeatureGroupsBloc>(
        creator: (context, bag) => FeatureGroupsBloc(mrBloc),
        child: FeatureGroupsRoute(createApp: _actionCreate(params)));
  }

  Widget scheduledRollouts(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<ScheduledRolloutsBloc>(
        creator: (context, bag) => ScheduledRolloutsBloc(mrBloc,
            startWith: params['feature'] ?? const [],
            open: rolloutAsked(params)),
        child: const ScheduledRolloutsRoute());
  }

  Widget copyStrategies(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (!mrBloc.identityProviders.copyStrategiesSupported) {
      return SizedBox(height: 600, child: notFound(mrBloc));
    }
    return Builder(builder: (context) {
      final l10n = AppLocalizations.of(context)!;
      return BlocProvider<CopyStrategiesBloc>(
          creator: (context, bag) =>
              CopyStrategiesBloc(mrBloc, nameOfCopy: l10n.copyNameOfCopy),
          child: const CopyStrategiesRoute());
    });
  }

  Widget applicationStrategies(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<ApplicationStrategyBloc>(
        creator: (context, bag) => ApplicationStrategyBloc(mrBloc),
        child: ApplicationStrategyRoute(createApp: _actionCreate(params)));
  }

  Widget createApplicationStrategy(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (params['appid'] == null) {
      return SizedBox(
        height: 600,
        child: notFound(mrBloc),
      );
    } else {
      return BlocProvider<EditApplicationStrategyBloc>(
          creator: (context, bag) => EditApplicationStrategyBloc(mrBloc,
              applicationId: params['appid']!.elementAt(0)),
          child: const CreateApplicationStrategyRoute());
    }
  }

  Widget editApplicationStrategy(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (params['appid'] == null || params['id'] == null) {
      return SizedBox(
        height: 600,
        child: notFound(mrBloc),
      );
    } else {
      return BlocProvider<EditApplicationStrategyBloc>(
          creator: (context, bag) => EditApplicationStrategyBloc(mrBloc,
              strategyId: params['id']!.elementAt(0),
              applicationId: params['appid']!.elementAt(0)),
          child: const EditApplicationStrategyRoute());
    }
  }

  Widget portfolioStrategies(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    return BlocProvider<PortfolioStrategyBloc>(
        creator: (context, bag) => PortfolioStrategyBloc(mrBloc),
        child: const PortfolioStrategyRoute());
  }

  Widget createPortfolioStrategy(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (params['pid'] == null) {
      return SizedBox(
        height: 600,
        child: notFound(mrBloc),
      );
    } else {
      return BlocProvider<EditPortfolioStrategyBloc>(
          creator: (context, bag) => EditPortfolioStrategyBloc(mrBloc,
              portfolioId: params['pid']!.elementAt(0)),
          child: const CreatePortfolioStrategyRoute());
    }
  }

  Widget editPortfolioStrategy(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    if (params['pid'] == null || params['id'] == null) {
      return SizedBox(
        height: 600,
        child: notFound(mrBloc),
      );
    } else {
      return BlocProvider<EditPortfolioStrategyBloc>(
          creator: (context, bag) => EditPortfolioStrategyBloc(mrBloc,
              strategyId: params['id']!.elementAt(0),
              portfolioId: params['pid']!.elementAt(0)),
          child: const EditPortfolioStrategyRoute());
    }
  }

  Widget editFeatureGroupStrategyValues(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>> params = const {}}) {
    final fgBloc = FeatureGroupsBloc(mrBloc);
    if (params['appid'] == null ||
        params['groupid'] == null ||
        params['envid'] == null) {
      return SizedBox(
        height: 600,
        child: notFound(mrBloc),
      );
    } else {
      return BlocProvider<FeatureGroupsBloc>(
          creator: (BuildContext context, BlocCreatorBag bag) => fgBloc,
          child: BlocProvider<FeatureGroupBloc>(
            creator: (context, bag) => FeatureGroupBloc(
                fgBloc,
                params['groupid']![0],
                params['envid']![0],
                params['appid']![0]),
            child: const FeatureGroupSettingsRoute(),
          ));
    }
  }

  Widget serviceEnvsHandler(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String>>? params}) {
    return BlocProvider<ServiceAccountEnvBloc>(
      creator: (c, b) => ServiceAccountEnvBloc(mrBloc),
      child: const ApiKeysRoute(),
    );
  }

  Widget manageApp(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String?>> params = const {}}) {
    return BlocProvider<ManageAppBloc>(
        creator: (context, bag) => ManageAppBloc(mrBloc),
        child: ManageAppRoute(_actionCreate(params) &&
            _paramEquals(params, 'tab', 'environments')));
  }

  Widget featureValues(ManagementRepositoryClientBloc mrBloc,
      {Map<String, List<String?>> params = const {}}) {
    final applicationId = params['appid']?.firstOrNull ?? '';
    final featureKey = params['key']?.firstOrNull ?? '';
    return BlocProvider<FeatureValuePageBloc>.builder(
        key: ValueKey('$applicationId/$featureKey'),
        creator: (c, b) =>
            FeatureValuePageBloc(mrBloc, applicationId, featureKey),
        builder: (context, bloc) => FeatureValueRoute(
            bloc: bloc, environmentId: params['envid']?.firstOrNull));
  }
}

var routeCreator = RouteCreator();
