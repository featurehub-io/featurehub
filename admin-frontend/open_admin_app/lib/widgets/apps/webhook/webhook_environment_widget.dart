import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/apps/webhook/slack_panel_widget.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_env_bloc.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_environment_table_widget.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';

class WebhookEnvironment extends StatefulWidget {
  const WebhookEnvironment({super.key});

  @override
  State<WebhookEnvironment> createState() => _WebhookEnvironmentState();
}

class _WebhookEnvironmentState extends State<WebhookEnvironment> {
  late WebhookEnvironmentBloc bloc;
  String? _envId;

  @override
  void initState() {
    super.initState();

    bloc = BlocProvider.of<WebhookEnvironmentBloc>(context);
    _envId = bloc.current?.id;
  }

  @override
  Widget build(BuildContext context) {
    return Stack(children: [
      Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          const SizedBox(height: 16.0),
          Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  AppLocalizations.of(context)!.environmentLabel,
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                if (bloc.environments.isNotEmpty == true)
                  selectEnvironment(bloc.environments),
                if (bloc.environments.isNotEmpty != true)
                  Text(AppLocalizations.of(context)!.noEnvironments)
              ],
            ),
            const SizedBox(
              width: 16.0,
            ),
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  AppLocalizations.of(context)!.integrationTypeLabel,
                  style: Theme.of(context).textTheme.bodySmall,
                ),
                selectWebhookTypeDetail(),
              ],
            ),
            const SizedBox(
              width: 32,
            ),
          ]),
          StreamBuilder<EnvironmentAndWebhookType>(
            stream: bloc.environmentStream,
            builder: (context, snapshot) {
              final type = snapshot.data?.type;
              if (type == null) {
                return const SizedBox.shrink();
              }

              if (type.messageType ==
                  "webhook-environment-result-v1") {
                return WebhookEnvironmentTable(snapshot.data!, bloc);
              }

              if (type.messageType == "integration/slack-v1") {
                return SlackPanelWidget(snapshot.data!, bloc);
              }

              return const SizedBox.shrink();
            },
          ),
        ],
      ),
    ]);
  }

  Widget selectWebhookTypeDetail() {
    return Container(
      constraints: const BoxConstraints(maxWidth: 300),
      child: InkWell(
        mouseCursor: SystemMouseCursors.click,
        child: StreamBuilder<List<WebhookTypeDetail>?>(
          stream: bloc.mrBloc.streamValley.webhookTypeStream,
          builder: (context, snapshot) {
            if (snapshot.connectionState == ConnectionState.waiting) {
              return const FHLoadingIndicator();
            } else if (snapshot.connectionState == ConnectionState.active ||
                snapshot.connectionState == ConnectionState.done) {
              if (snapshot.hasError) {
                return const FHLoadingError();
              } else if (snapshot.hasData) {
                return StreamBuilder<EnvironmentAndWebhookType>(
                    stream: bloc.environmentStream,
                    builder: (context, current) =>
                        webhookDetail(snapshot.data!, current.data?.type));
              }
            }

            return const SizedBox.shrink();
          },
        ),
      ),
    );
  }

  Widget webhookDetail(
      List<WebhookTypeDetail> details, WebhookTypeDetail? selected) {
    return DropdownButton<WebhookTypeDetail>(
      hint: Text(
        AppLocalizations.of(context)!.selectWebhookType,
        textAlign: TextAlign.end,
      ),
      icon: const Padding(
        padding: EdgeInsets.only(left: 8.0),
        child: Icon(
          Icons.keyboard_arrow_down,
          size: 18,
        ),
      ),
      isDense: true,
      isExpanded: true,
      items: details.map((WebhookTypeDetail whType) {
        return DropdownMenuItem<WebhookTypeDetail>(
            value: whType,
            child: Text(
              whType.description,
              style: Theme.of(context).textTheme.bodyMedium,
              overflow: TextOverflow.ellipsis,
            ));
      }).toList(),
      onChanged: (WebhookTypeDetail? value) {
        bloc.webhookType = value;
      },
      value: selected,
    );
  }

  Widget selectEnvironment(List<Environment> environments) {
    return Container(
      constraints: const BoxConstraints(maxWidth: 300),
      child: InkWell(
        mouseCursor: SystemMouseCursors.click,
        child: DropdownButton<String>(
          hint: Text(
            AppLocalizations.of(context)!.selectEnvironment,
            textAlign: TextAlign.end,
          ),
          icon: const Padding(
            padding: EdgeInsets.only(left: 8.0),
            child: Icon(
              Icons.keyboard_arrow_down,
              size: 18,
            ),
          ),
          isDense: true,
          isExpanded: true,
          items: bloc.environments.map((Environment environment) {
            return DropdownMenuItem<String>(
                value: environment.id,
                child: Text(
                  environment.name,
                  style: Theme.of(context).textTheme.bodyMedium,
                  overflow: TextOverflow.ellipsis,
                ));
          }).toList(),
          onChanged: (String? value) {
            setState(() {
              bloc.current =
                  bloc.environments.firstWhereOrNull((e) => e.id == value);
              _envId = value;
            });
          },
          value: _envId,
        ),
      ),
    );
  }
}
