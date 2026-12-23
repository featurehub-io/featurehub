import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

import 'admin_sa_access_key_display_widget.dart';

class AdminSAKeyResetDialogWidget extends StatelessWidget {
  final SearchPerson person;
  final ListUsersBloc bloc;

  const AdminSAKeyResetDialogWidget(
      {super.key, required this.bloc, required this.person});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FHDeleteThingWarningWidget(
      bloc: bloc.mrClient,
      removeOverlay: false,
      wholeWarning: l10n.adminSaResetTokenWarning,
      isResetThing: true,
      deleteSelected: () async {
        try {
          final reset = await bloc.resetApiKey(person);

          bloc.mrClient.addOverlay((context) => FHAlertDialog(
                title: Text(l10n.adminSdkTokenReset),
                content: AdminSAKeyShowDialogWidget(
                    token: reset.token, expires: reset.whenTokenExpires),
                actions: [
                  FHFlatButtonTransparent(
                    keepCase: true,
                    title: l10n.close,
                    onPressed: () {
                      bloc.mrClient.removeOverlay();
                    },
                  ),
                ],
              ));
          bloc.mrClient.addSnackbar(Text(l10n.adminSdkTokenResetSnackbar));
        } catch (e) {
          // the server says why it refused: tokens are turned off, or only a Super Admin may reset this account's
          final reason = e is ApiException && e.code >= 400 && e.code < 500
              ? e.message?.trim() ?? ''
              : '';
          bloc.mrClient.customError(
              messageTitle: l10n.unableToResetToken, messageBody: reason);
        }

        return true;
      },
    );
  }
}

class AdminSAKeyShowDialogWidget extends StatelessWidget {
  const AdminSAKeyShowDialogWidget(
      {super.key, required this.token, this.expires});
  final String token;
  final DateTime? expires;

  @override
  Widget build(BuildContext context) {
    return AdminAccessKeyDisplayWidget(token: token, expires: expires);
  }
}
