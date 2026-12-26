import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/common/stream_valley.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/common/application_drop_down.dart';
import 'package:open_admin_app/widgets/common/copy_to_clipboard_html.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_underline_button.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/service-accounts/api_keys_extension.dart';
import 'package:open_admin_app/widgets/service-accounts/service_accounts_env_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';

class ApiKeysRoute extends StatefulWidget {
  const ApiKeysRoute({super.key});

  @override
  State<ApiKeysRoute> createState() => _ApiKeysRouteState();
}

class _ApiKeysRouteState extends State<ApiKeysRoute> {
  // what the host adds to this screen, for as long as it is shown
  ApiKeysExtension? _extension;
  bool _extensionCreated = false;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!_extensionCreated) {
      _extensionCreated = true;
      _extension = widgetCreator
          .apiKeysExtension(BlocProvider.of<ServiceAccountEnvBloc>(context).mrClient);
    }
  }

  @override
  void dispose() {
    _extension?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ServiceAccountEnvBloc>(context);
    FHAnalytics.sendScreenView("api-keys");
    return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: <Widget>[
          Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: <Widget>[
              Wrap(
                children: [
                  FHHeader(
                      title: AppLocalizations.of(context)!.apiKeys,
                      children: [
                        FHExternalLinkWidget(
                          tooltipMessage:
                              AppLocalizations.of(context)!.viewDocumentation,
                          link:
                              "https://docs.featurehub.io/featurehub/latest/service-accounts.html#_api_keys",
                          icon: const Icon(Icons.arrow_outward_outlined),
                          label: AppLocalizations.of(context)!
                              .apiKeysDocumentation,
                        )
                      ]),
                ],
              ),
              Padding(
                padding:
                    const EdgeInsets.symmetric(vertical: 16.0, horizontal: 8.0),
                child: Row(
                  children: [
                    StreamBuilder<List<Application>>(
                        stream: bloc.mrClient.streamValley
                            .currentPortfolioApplicationsStream,
                        builder: (context, snapshot) {
                          if (snapshot.hasData && snapshot.data!.isNotEmpty) {
                            return ApplicationDropDown(
                                applications: snapshot.data!, bloc: bloc);
                          } else {
                            return const SizedBox.shrink();
                          }
                        }),
                    StreamBuilder<ReleasedPortfolio?>(
                        stream:
                            bloc.mrClient.streamValley.currentPortfolioStream,
                        builder: (context, snapshot) {
                          if (snapshot.data != null &&
                              (snapshot.data!.currentPortfolioOrSuperAdmin ==
                                  true)) {
                            return Padding(
                              padding: const EdgeInsets.only(left: 8.0),
                              child: FHUnderlineButton(
                                  title: AppLocalizations.of(context)!
                                      .goToServiceAccountsSettings,
                                  onPressed: () => {
                                        ManagementRepositoryClientBloc.router
                                            .navigateTo(
                                          '/service-accounts',
                                        )
                                      }),
                            );
                          } else {
                            return const SizedBox.shrink();
                          }
                        }),
                  ],
                ),
              ),
              const SizedBox(
                height: 8.0,
              ),
              const FHPageDivider(),
              const SizedBox(
                height: 16.0,
              ),
              StreamBuilder<ServiceAccountEnvironments>(
                  stream: bloc.serviceAccountEnvironmentsStream,
                  builder: (context, envSnapshot) {
                    if (envSnapshot.connectionState ==
                        ConnectionState.waiting) {
                      return const FHLoadingIndicator();
                    } else if (envSnapshot.connectionState ==
                            ConnectionState.active ||
                        envSnapshot.connectionState == ConnectionState.done) {
                      if (envSnapshot.hasError) {
                        return const FHLoadingError();
                      } else if (envSnapshot.hasData) {
                        if (envSnapshot.data!.serviceAccounts.isEmpty) {
                          return Text(
                              AppLocalizations.of(context)!
                                  .noServiceAccountsAvailable,
                              style: Theme.of(context).textTheme.bodySmall);
                        } else {
                          // the applications can load after the service accounts
                          return StreamBuilder<List<Application>>(
                              // when they already have, the header is there from the first frame
                              initialData: bloc.mrClient.streamValley
                                  .currentPortfolioApplications,
                              stream: bloc.mrClient.streamValley
                                  .currentPortfolioApplicationsStream,
                              builder: (context, appSnapshot) =>
                                  ApiKeysDisplayWidget(
                                      serviceAccountEnvs: envSnapshot.data!,
                                      application: _application(
                                          appSnapshot.data ?? const [],
                                          envSnapshot.data!.environments),
                                      extension: _extension,
                                      leading: widgetCreator
                                          .edgeUrlCopyWidget(bloc.mrClient)));
                        }
                      }
                    }
                    return const SizedBox.shrink();
                  }),
            ],
          ),
        ]);
  }

  /// the application whose environments these are, if it is known
  Application? _application(
      List<Application> applications, List<Environment> environments) {
    if (environments.isEmpty) {
      return null;
    }

    final appId = environments.first.applicationId;
    for (final app in applications) {
      if (app.id == appId) {
        return app;
      }
    }

    return null;
  }
}

/// The service accounts and their API keys for each environment, with what [extension] adds when it is enabled for
/// the server's settings ([ServiceAccountEnvironments.config]).
class ApiKeysDisplayWidget extends StatelessWidget {
  final ServiceAccountEnvironments serviceAccountEnvs;
  final Application? application;
  final ApiKeysExtension? extension;

  /// shown above everything else
  final Widget leading;

  const ApiKeysDisplayWidget(
      {super.key,
      required this.serviceAccountEnvs,
      this.application,
      this.extension,
      this.leading = const SizedBox.shrink()});

  @override
  Widget build(BuildContext context) {
    final ext = enabledApiKeysExtension(extension, serviceAccountEnvs.config);
    final extColumnHeader = ext?.columnHeader(context);

    // filter out SA that don't have any permissions

    return Column(
      children: [
        leading,
        if (ext != null && application != null)
          ext.header(context, application!, serviceAccountEnvs),
        Padding(
          padding: const EdgeInsets.all(8.0),
          child: Row(
            children: [
              Expanded(
                flex: 3,
                child: Align(
                  alignment: Alignment.centerLeft,
                  child: SelectionArea(
                    child: Text(AppLocalizations.of(context)!.saNameLabel,
                        style: const TextStyle(fontWeight: FontWeight.bold)),
                  ),
                ),
              ),
              Expanded(
                flex: 2,
                child: FHSelectableText(
                    AppLocalizations.of(context)!.environments,
                    style: const TextStyle(fontWeight: FontWeight.bold)),
              ),
              Expanded(
                  flex: 3,
                  child: Text(AppLocalizations.of(context)!.permissions,
                      style: const TextStyle(fontWeight: FontWeight.bold))),
              if (extColumnHeader != null)
                Expanded(flex: 2, child: extColumnHeader),
              Expanded(
                  flex: 4,
                  child: Text(AppLocalizations.of(context)!.clientServerApiKeys,
                      style: const TextStyle(fontWeight: FontWeight.bold)))
            ],
          ),
        ),
        ListView.builder(
            shrinkWrap: true,
            itemCount: serviceAccountEnvs.serviceAccounts.length,
            itemBuilder: (context, index) {
              final serviceAccount = serviceAccountEnvs.serviceAccounts[index];

              if (!serviceAccount.permissions
                  .every((element) => element.permissions.isEmpty)) {
                return Card(
                  elevation: 4.0,
                  shadowColor: Colors.transparent,
                  child: Padding(
                    padding: const EdgeInsets.all(8.0),
                    child: Row(
                      children: [
                        Expanded(
                          flex: 3,
                          child: Align(
                            alignment: Alignment.centerLeft,
                            child: SelectionArea(
                              child: Text(serviceAccount.name,
                                  overflow: TextOverflow.ellipsis),
                            ),
                          ),
                        ),
                        // the flexes of the headings after the name: 2 + 3 + 4, and 2
                        // more with the extension's column
                        Expanded(
                            flex: extColumnHeader != null ? 11 : 9,
                            child: Column(
                              children: [
                                for (var env in serviceAccountEnvs.environments)
                                  if (serviceAccount.permissions
                                      .firstWhere(
                                          (p) => p.environmentId == env.id,
                                          orElse: () =>
                                              ServiceAccountPermission(
                                                  permissions: [],
                                                  environmentId: env.id))
                                      .permissions
                                      .isNotEmpty)
                                    _EnvironmentRow(
                                        // so that being expanded goes with the row
                                        key: ValueKey(
                                            (serviceAccount.id, env.id)),
                                        env: env,
                                        sa: serviceAccount,
                                        extension: ext,
                                        extraColumn: extColumnHeader != null)
                              ],
                            )),
                      ],
                    ),
                  ),
                );
              } else {
                return Container();
              }
            }),
      ],
    );
  }
}

/// a service account's permissions and API keys in one environment
class _EnvironmentRow extends StatefulWidget {
  final Environment env;
  final ServiceAccount sa;
  final ApiKeysExtension? extension;
  final bool extraColumn;

  const _EnvironmentRow(
      {super.key,
      required this.env,
      required this.sa,
      required this.extension,
      required this.extraColumn});

  @override
  State<_EnvironmentRow> createState() => _EnvironmentRowState();
}

class _EnvironmentRowState extends State<_EnvironmentRow> {
  bool _expanded = false;

  @override
  Widget build(BuildContext context) {
    final ext = widget.extension;
    final hasDetail = ext != null && ext.hasRowDetail(widget.sa, widget.env);

    final row = Row(
      children: [
        Expanded(
          flex: 2,
          child: Row(
            children: [
              if (hasDetail)
                IconButton(
                  key: Key('api-keys-expand-${widget.sa.id}-${widget.env.id}'),
                  icon: Icon(_expanded ? Icons.expand_less : Icons.expand_more),
                  iconSize: 20,
                  tooltip: _expanded
                      ? AppLocalizations.of(context)!
                          .apiKeysHideDetails(widget.env.name)
                      : AppLocalizations.of(context)!
                          .apiKeysShowDetails(widget.env.name),
                  onPressed: () => setState(() => _expanded = !_expanded),
                ),
              Expanded(child: FHSelectableText(widget.env.name)),
            ],
          ),
        ),
        Expanded(
            flex: 3,
            child: _ServiceAccountPermissionWidget(
                env: widget.env, sa: widget.sa)),
        if (ext != null && widget.extraColumn)
          Expanded(flex: 2, child: ext.rowCell(context, widget.sa, widget.env)),
        Expanded(
            flex: 4,
            child: _ServiceAccountCopyWidget(
                env: widget.env, sa: widget.sa, extension: ext))
      ],
    );

    return Padding(
      padding: const EdgeInsets.all(8.0),
      child: hasDetail && _expanded
          ? Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                  row,
                  ext.rowDetail(context, widget.sa, widget.env)
                ])
          : row,
    );
  }
}

class _ServiceAccountPermissionWidget extends StatelessWidget {
  final Environment env;
  final ServiceAccount sa;

  const _ServiceAccountPermissionWidget({required this.env, required this.sa});

  @override
  Widget build(BuildContext context) {
    final account = sa.permissions.firstWhere((p) => p.environmentId == env.id,
        orElse: () => ServiceAccountPermission(
              environmentId: env.id,
              permissions: <RoleType>[],
            ));
    final perms = account.permissions;

    return Align(
      alignment: Alignment.centerLeft,
      child: SelectionArea(
        child: Container(
            child: perms.isNotEmpty
                ? Text(perms.map((p) => p.name).join(', '),
                    style: const TextStyle(
                        fontFamily: 'SourceCodePro',
                        fontSize: 12,
                        letterSpacing: 1.0))
                : Text(AppLocalizations.of(context)!.noPermissionsDefined,
                    style: Theme.of(context).textTheme.bodySmall)),
      ),
    );
  }
}

class _ServiceAccountCopyWidget extends StatelessWidget {
  final ServiceAccount sa;
  final Environment env;
  final ApiKeysExtension? extension;

  const _ServiceAccountCopyWidget(
      {required this.sa, required this.env, required this.extension});

  @override
  Widget build(BuildContext context) {
    final saPermission = sa.permissions.firstWhere(
        (p) => p.environmentId == env.id,
        orElse: () => ServiceAccountPermission(
            permissions: <RoleType>[], environmentId: env.id));
    var isScreenWide = MediaQuery.of(context).size.width >= 1350;

    return Align(
      alignment: Alignment.centerLeft,
      child: Flex(
          direction: isScreenWide ? Axis.horizontal : Axis.vertical,
          children: [
            if (saPermission.sdkUrlClientEval != null)
              FittedBox(
                child: Row(
                  children: [
                    Text(
                      AppLocalizations.of(context)!.clientEvalApiKey,
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                    FHCopyToClipboard(
                        copyString: saPermission.sdkUrlClientEval!,
                        tooltipMessage: saPermission.sdkUrlClientEval!,
                        tooltipExtra:
                            extension?.keyTooltip(context, sa, env, true)),
                  ],
                ),
              ),
            if (saPermission.sdkUrlServerEval != null)
              const SizedBox(width: 16.0),
            if (saPermission.sdkUrlServerEval != null)
              FittedBox(
                child: Row(
                  children: [
                    Text(
                      AppLocalizations.of(context)!.serverEvalApiKey,
                      style: Theme.of(context).textTheme.bodySmall,
                    ),
                    FHCopyToClipboard(
                        copyString: saPermission.sdkUrlServerEval!,
                        tooltipMessage: saPermission.sdkUrlServerEval!,
                        tooltipExtra:
                            extension?.keyTooltip(context, sa, env, false)),
                  ],
                ),
              ),
            if (saPermission.sdkUrlClientEval == null)
              Tooltip(
                message: AppLocalizations.of(context)!.apiKeyUnavailable,
                child: Icon(
                  Icons.error_outline,
                  size: 24.0,
                  color: Theme.of(context).colorScheme.error,
                ),
              ),
            if (saPermission.sdkUrlServerEval == null)
              Tooltip(
                message: AppLocalizations.of(context)!.apiKeyUnavailable,
                child: Icon(
                  Icons.error_outline,
                  size: 24.0,
                  color: Theme.of(context).colorScheme.error,
                ),
              )
          ]),
    );
  }
}
