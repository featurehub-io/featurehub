import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/apps/webhook/track_events_panel_widget.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_env_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';

class SlackPanelWidget extends StatefulWidget {
  final WebhookEnvironmentBloc bloc;
  final EnvironmentAndWebhookType env;

  const SlackPanelWidget(this.env, this.bloc, {super.key});

  @override
  State<StatefulWidget> createState() {
    return SlackPanelWidgetState();
  }
}

class SlackPanelWidgetState extends State<SlackPanelWidget> {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _token = TextEditingController();
  final TextEditingController _channelName = TextEditingController();
  bool _enabled = false;

  @override
  void initState() {
    super.initState();

    _setup();
  }

  @override
  void didUpdateWidget(SlackPanelWidget oldWidget) {
    super.didUpdateWidget(oldWidget);

    _setup();
  }

  void _setup() {
    final env = widget.env.environment?.webhookEnvironmentInfo ?? {};
    final prefix = widget.env.type!.envPrefix;
    _enabled = env['$prefix.enabled'] == 'true';
    _token.text = env['$prefix.token'] ?? '';
    _channelName.text = env['$prefix.channel_name'] ?? '';
  }

  @override
  Widget build(BuildContext context) {
    return Card(
        margin: const EdgeInsets.all(8.0),
        child: Padding(
          padding: const EdgeInsets.all(8.0),
          child: Column(mainAxisAlignment: MainAxisAlignment.start, children: [
            const SizedBox(
              height: 24.0,
            ),
            Row(
              children: [
                Text(
                  AppLocalizations.of(context)!.slackChannelSettings,
                  style: Theme.of(context).textTheme.titleLarge,
                ),
                FHExternalLinkWidget(
                  tooltipMessage: AppLocalizations.of(context)!.viewDocumentation,
                  link:
                      "https://docs.featurehub.io/featurehub/latest/slack-integration.html",
                  icon: const Icon(Icons.arrow_outward_outlined),
                  label: AppLocalizations.of(context)!.slackIntegrationDocumentation,
                ),
              ],
            ),
            const SizedBox(
              height: 16.0,
            ),
            _form(),
            if (widget.env.environment?.id != null)
              TrackingEventPanelListViewWidget(
                  bloc: widget.bloc,
                  envId: widget.env.environment!.id,
                  cloudEventType: widget.env.type!.messageType)
          ]),
        ));
  }

  Form _form() {
    final l10n = AppLocalizations.of(context)!;
    return Form(
      key: _formKey,
      child: Column(children: <Widget>[
        Row(
          children: [
            LabelledCheckbox(
              testId: 'slack-enabled',
              label: l10n.enabled,
              autofocus: true,
              value: _enabled,
              onChanged: (value) => setState(() {
                _enabled = value;
              }),
            )
          ],
        ),
        const SizedBox(height: 24.0),
        Row(children: [
          Container(
              constraints: const BoxConstraints(maxWidth: 600),
              child: TextFormField(
                controller: _channelName,
                autofocus: true,
                textInputAction: TextInputAction.next,
                decoration: InputDecoration(
                  hintText: l10n.slackChannelIdExample,
                  labelText: l10n.slackChannelId,
                ),
              )),
        ]),
        const SizedBox(
          height: 24.0,
        ),
        const SizedBox(width: 16.0),
        Row(
          children: [
            FilledButton(
                onPressed: () async {
                  if (_formKey.currentState!.validate()) {
                    _formKey.currentState!.save();
                    await _updateData();
                  }
                },
                child: Text(l10n.save)),
          ],
        )
      ]),
    );
  }

  Future<void> _updateData() async {
    final mrBloc = widget.bloc.mrBloc;
    final updated = AppLocalizations.of(context)!.slackSettingsUpdated;
    final prefix = widget.env.type!.envPrefix;
    // a copy, as the environment only has these once they are saved
    final env = {
      ...?widget.env.environment?.webhookEnvironmentInfo,
      '$prefix.enabled': _enabled.toString(),
      '$prefix.token': _token.text,
      '$prefix.channel_name': _channelName.text,
      '$prefix.encrypt': '$prefix.token',
    };

    try {
      await widget.bloc.updateEnvironmentWithWebhookData(
          widget.env.environment!, env, "$prefix.");
      mrBloc.addSnackbar(Text(updated));
    } catch (e, s) {
      await mrBloc.dialogError(e, s);
    }
  }
}
