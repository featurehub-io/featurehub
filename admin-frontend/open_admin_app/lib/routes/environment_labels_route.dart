import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_info_card.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-labels/environment_label_dialog.dart';
import 'package:open_admin_app/widgets/environment-labels/environment_label_meaning.dart';
import 'package:open_admin_app/widgets/environment-labels/environment_labels_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Portfolio Settings, Environment Labels: the portfolio's labels, what each means for new features, and the
/// environments that have it. For portfolio admins and superusers.
class EnvironmentLabelsRoute extends StatefulWidget {
  const EnvironmentLabelsRoute({super.key});

  @override
  State<EnvironmentLabelsRoute> createState() => _EnvironmentLabelsRouteState();
}

class _EnvironmentLabelsRouteState extends State<EnvironmentLabelsRoute> {
  late EnvironmentLabelsBloc bloc;

  @override
  void initState() {
    super.initState();
    bloc = BlocProvider.of<EnvironmentLabelsBloc>(context);
    // the bloc isn't made again each time this page is shown, so can be out of date
    bloc.refresh();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView('environment-labels');

    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        FHHeader(title: l10n.environmentLabels),
        const FHPageDivider(),
        Padding(
          padding: const EdgeInsets.all(16.0),
          child: Wrap(
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 16.0,
            children: [
              FHTestId(
                'environment-label-create',
                child: FilledButton.icon(
                  onPressed: () => bloc.mrClient.addOverlay((context) => EnvironmentLabelDialog(bloc: bloc)),
                  icon: const Icon(Icons.add),
                  label: Text(l10n.createEnvironmentLabel),
                ),
              ),
              FHInfoCardWidget(message: l10n.environmentLabelsInfo),
            ],
          ),
        ),
        Flexible(
          fit: FlexFit.loose,
          child: StreamBuilder<List<EnvironmentLabel>?>(
            stream: bloc.labelsStream,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                return Padding(
                  padding: const EdgeInsets.all(16.0),
                  child: Wrap(
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: 16.0,
                    children: [
                      Text(l10n.envLabelsLoadFailed),
                      FHTestId(
                        'environment-labels-retry',
                        child: TextButton(onPressed: () => bloc.refresh(), child: Text(l10n.retry)),
                      ),
                    ],
                  ),
                );
              }
              if (!snapshot.hasData) {
                return const Center(child: CircularProgressIndicator());
              }

              final labels = snapshot.data!;
              if (labels.isEmpty) {
                return Padding(padding: const EdgeInsets.all(16.0), child: Text(l10n.noEnvironmentLabels));
              }

              return SingleChildScrollView(
                padding: const EdgeInsets.all(16.0),
                child: Card(
                  child: SingleChildScrollView(
                    scrollDirection: Axis.horizontal,
                    child: DataTable(
                      dataRowMinHeight: kMinInteractiveDimension,
                      dataRowMaxHeight: double.infinity,
                      columns: [
                        DataColumn(label: Text(l10n.columnName)),
                        DataColumn(label: Text(l10n.envLabelColumnNewFeatures)),
                        DataColumn(label: Text(l10n.envLabelColumnProduction)),
                        DataColumn(label: Text(l10n.envLabelColumnMcp)),
                        DataColumn(label: Text(l10n.environments)),
                        DataColumn(label: Text(l10n.columnActions)),
                      ],
                      rows: [for (final label in labels) _row(context, label, l10n)],
                    ),
                  ),
                ),
              );
            },
          ),
        ),
      ],
    );
  }

  DataRow _row(BuildContext context, EnvironmentLabel label, AppLocalizations l10n) {
    return DataRow(
      cells: [
        DataCell(
          ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 300),
            child: Padding(
              padding: const EdgeInsets.symmetric(vertical: 4.0),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(label.name, style: const TextStyle(fontWeight: FontWeight.bold)),
                  if (label.description?.isNotEmpty == true)
                    Text(label.description!, style: Theme.of(context).textTheme.bodySmall),
                ],
              ),
            ),
          ),
        ),
        DataCell(Text(describeLabel(label, l10n))),
        DataCell(Text(label.shownAsProduction ? l10n.envLabelProductionYes : l10n.envLabelProductionNo)),
        DataCell(Text(_mcpWrites(label.mcpWrites, l10n))),
        DataCell(_environments(label, l10n)),
        DataCell(
          Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              FHTestId(
                'environment-label-edit-${label.name}',
                child: FHIconButton(
                  tooltip: l10n.editNamed(label.name),
                  icon: const Icon(Icons.edit),
                  onPressed: () =>
                      bloc.mrClient.addOverlay((context) => EnvironmentLabelDialog(bloc: bloc, label: label)),
                ),
              ),
              // the portfolio's production label can't be removed
              if (!label.builtInProduction)
                FHTestId(
                  'environment-label-delete-${label.name}',
                  child: FHIconButton(
                    tooltip: l10n.deleteNamed(label.name),
                    icon: const Icon(Icons.delete),
                    onPressed: () => _delete(label, l10n),
                  ),
                ),
            ],
          ),
        ),
      ],
    );
  }

  String _mcpWrites(EnvironmentLabelMcpWrites? writes, AppLocalizations l10n) {
    switch (writes) {
      case EnvironmentLabelMcpWrites.ALLOW:
        return l10n.envLabelMcpAllow;
      case EnvironmentLabelMcpWrites.CONFIRM:
        return l10n.envLabelMcpConfirm;
      case EnvironmentLabelMcpWrites.DENY:
        return l10n.envLabelMcpDeny;
      case null:
        return '-';
    }
  }

  Widget _environments(EnvironmentLabel label, AppLocalizations l10n) {
    final environments = label.environments ?? [];
    if (environments.isEmpty) return const Text('-');

    return Padding(
      padding: const EdgeInsets.symmetric(vertical: 4.0),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: [for (final env in environments) Text(l10n.envLabelEnvironmentInApp(env.name, env.applicationName))],
      ),
    );
  }

  void _delete(EnvironmentLabel label, AppLocalizations l10n) {
    final count = label.environments?.length ?? 0;
    bloc.mrClient.addOverlay(
      (context) => FHDeleteThingWarningWidget(
        bloc: bloc.mrClient,
        thing: l10n.envLabelThing(label.name),
        content: count == 0 ? null : l10n.envLabelDeleteContent(count),
        // true closes this dialog, if it is still open, whether or not the label was deleted: the error is shown on its own
        deleteSelected: () async {
          try {
            await bloc.delete(label);
            bloc.mrClient.addSnackbar(Text(l10n.envLabelDeleted(label.name)));
          } catch (e, s) {
            if (e is ApiException && e.code == 409) {
              await bloc.refresh();
              bloc.mrClient.customError(messageTitle: l10n.envLabelConflict(label.name));
            } else {
              await bloc.mrClient.dialogError(e, s);
            }
          }
          return true;
        },
      ),
    );
  }
}
