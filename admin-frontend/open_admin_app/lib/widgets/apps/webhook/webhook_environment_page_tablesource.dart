import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_detail_table_widget.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_env_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_remote_table.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

class WebhookTableSource extends RemoteTableSource<WebhookSummaryItem> {
  final WebhookEnvironmentBloc bloc;
  String? _filter;
  String? _envId;
  late StreamSubscription<EnvironmentAndWebhookType?> environmentSub;

  WebhookTableSource(this.bloc) : super(rowsPerPage: 5, sortColumnIndex: 3) {
    environmentSub = bloc.environmentStream.listen((event) {
      _envId = event.environment?.id;
      _filter = event.type?.messageType;

      reload();
    });
  }

  @override
  void dispose() {
    super.dispose();
    environmentSub.cancel();
  }

  set filter(String? val) {
    _filter = val;
    reload();
  }

  @override
  Future<RemoteTablePage<WebhookSummaryItem>> fetchPage() async {
    if (_envId == null) {
      return RemoteTablePage(
        0,
        [],
      );
    }

    final data = await bloc.mrBloc.webhookServiceApi.listWebhooks(_envId!,
        max: rowsPerPage,
        startAt: firstRowIndex,
        filter: _filter);

    return RemoteTablePage(
      data.max,
      data.results,
    );
  }

  @override
  DataRow buildRow(int index, WebhookSummaryItem item) {
    return DataRow.byIndex(index: index, cells: [
      DataCell(Text(item.type)),
      DataCell(Text(item.method)),
      DataCell(Builder(builder: (context) {
        final l10n = AppLocalizations.of(context)!;
        return Text(item.status == 0 ? l10n.undelivered : item.status.toString());
      })),
      DataCell(Text(item.whenSent.toIso8601String())),
      DataCell(Builder(builder: (context) {
        final l10n = AppLocalizations.of(context)!;
        return FHIconButton(
            icon: Icon(Icons.info, color: FHColors.of(context).success),
            onPressed: () {
              bloc.viewItem = item.id;
              bloc.mrBloc.addOverlay((context) => StreamBuilder<WebhookDetail?>(
                  stream: bloc.viewWebhookStream,
                  builder: (context, snapshot) {
                    if (snapshot.data == null) {
                      return const SizedBox.shrink();
                    }
                    final l10n = AppLocalizations.of(context)!;
                    return FHAlertDialog(
                      content: WebhookDetailTable(snapshot.data!, bloc),
                      title: Text(l10n.webhookDetailsTitle),
                      actions: [
                        FHFlatButton(
                            onPressed: () => bloc.viewItem = null,
                            title: l10n.close),
                      ],
                    );
                  }));
            },
            tooltip: l10n.viewWebhookDetails);
      }))
    ]);
  }
}
