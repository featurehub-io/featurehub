import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_bloc.dart';
import 'package:open_admin_app/widgets/access_tokens/person_access_tokens_widget.dart';
import 'package:open_admin_app/widgets/common/fh_card.dart';
import 'package:open_admin_app/widgets/common/fh_filled_input_decoration.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_footer_button_bar.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/notifications/notification_banner.dart';
import 'package:open_admin_app/widgets/user/common/admin_checkbox.dart';
import 'package:open_admin_app/widgets/user/common/portfolio_group_selector_widget.dart';
import 'package:open_admin_app/widgets/user/edit/edit_user_bloc.dart';

class EditAdminServiceAccountRoute extends StatelessWidget {
  const EditAdminServiceAccountRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<EditUserBloc>(context);

    return FHCardWidget(
        width: 800,
        child: StreamBuilder(
            stream: bloc.formState,
            builder: (context, snapshot) {
              if (snapshot.data == EditUserForm.initialState) {
                return EditAdminServiceAccountFormWidget(person: bloc.person!);
              }
              return Container();
            }));
  }
}

class EditAdminServiceAccountFormWidget extends StatefulWidget {
  final Person person;

  const EditAdminServiceAccountFormWidget({super.key, required this.person});

  @override
  EditUserFormState createState() => EditUserFormState();
}

class EditUserFormState extends State<EditAdminServiceAccountFormWidget> {
  final _formKey = GlobalKey<FormState>();
  final _name = TextEditingController();

  bool isAddButtonDisabled = true;

  /// the account's tokens, which the banner above the form follows as well as the list below it
  AccessTokensBloc? _tokens;

  @override
  void initState() {
    super.initState();
    final client = BlocProvider.of<EditUserBloc>(context).mrClient;
    if (client.identityProviders.accessTokensSupported) {
      _tokens = AccessTokensBloc(client,
          personId: widget.person.id!.id, serviceAccount: true);
    }
    if (_name.text == '') {
      _name.text = widget.person.name!;
    }
  }

  @override
  void dispose() {
    _tokens?.dispose();
    _name.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<EditUserBloc>(context);
    final l10n = AppLocalizations.of(context)!;

    return Form(
      key: _formKey,
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        mainAxisAlignment: MainAxisAlignment.start,
        mainAxisSize: MainAxisSize.min,
        children: <Widget>[
          Row(
            mainAxisAlignment: MainAxisAlignment.spaceBetween,
            children: <Widget>[
              FHHeader(
                title: l10n.editAdminSdkServiceAccount,
                children: const <Widget>[],
              ),
            ],
          ),
          const SizedBox(height: 8.0),
          if (bloc.mrClient.identityProviders.notificationsSupported)
            NotificationBanner(
                mrClient: bloc.mrClient,
                matches: NotificationBanner.serviceAccountTokens(
                    widget.person.id?.id ?? ""),
                // creating or revoking one here can settle what the banner says
                refreshOn: _tokens?.tokens),
          Container(
            constraints: const BoxConstraints(maxWidth: 400),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: <Widget>[
                Padding(
                  padding: const EdgeInsets.only(top: 30),
                  child: TextFormField(
                    controller: _name,
                    decoration:
                        fhFilledInputDecoration(labelText: l10n.nameLabel),
                    validator: (v) =>
                        (v?.isEmpty == true) ? l10n.editName : null,
                  ),
                ),
                Padding(
                  padding: const EdgeInsets.only(top: 30.0),
                  child: Text(
                    l10n.removeOrAddAdminSaToGroup,
                    style: Theme.of(context).textTheme.bodySmall,
                  ),
                ),
              ],
            ),
          ),
          const PortfolioGroupSelector(),
          if (bloc.mrClient.personState.userIsSuperAdmin)
            AdminCheckboxWidget(person: bloc.person),
          FHButtonBar(children: <Widget>[
            FHFlatButtonTransparent(
                onPressed: () {
                  _formKey.currentState!.reset;
                  ManagementRepositoryClientBloc.router
                      .navigateTo('/admin-service-accounts');
                },
                title: l10n.cancel,
                keepCase: true),
            Padding(
                padding: const EdgeInsets.only(left: 8.0),
                child: FHFlatButton(
                    onPressed: () {
                      if (_formKey.currentState!.validate()) {
                        _formKey.currentState!.save();
                        try {
                          bloc.updateApiKeyDetails(_name.text);
                          bloc.mrClient.addSnackbar(
                              Text(l10n.adminSaUpdated(bloc.person!.name!)));
                          ManagementRepositoryClientBloc.router
                              .navigateTo('/admin-service-accounts');
                        } catch (e, s) {
                          bloc.mrClient.dialogError(e, s);
                        }
                      }
                    },
                    title: l10n.saveAndClose,
                    keepCase: true))
          ]),
          // the server says whether this admin may manage the account's tokens
          if (_tokens != null)
            PersonAccessTokensWidget(
                client: bloc.mrClient,
                personId: widget.person.id!.id,
                personName: widget.person.name ?? '',
                serviceAccount: true,
                bloc: _tokens),
        ],
      ),
    );
  }
}
