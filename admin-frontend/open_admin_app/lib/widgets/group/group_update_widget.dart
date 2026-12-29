import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_delete_thing.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:openapi_dart_common/openapi.dart';

import 'group_bloc.dart';

/// What the role is called, or that there is none.
String portfolioRoleName(AppLocalizations l10n, PortfolioGroupRoleType? role) {
  switch (role) {
    case PortfolioGroupRoleType.GROUP_MEMBER_MANAGER:
      return l10n.portfolioRoleGroupMemberManager;
    case PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT:
      return l10n.portfolioRolePortfolioStrategyEdit;
    case PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT_AND_DELETE:
      return l10n.portfolioRolePortfolioStrategyEditAndDelete;
    case null:
      return l10n.portfolioRoleNone;
  }
}

class GroupUpdateDialogWidget extends StatefulWidget {
  final Group? group;
  final GroupBloc bloc;

  const GroupUpdateDialogWidget({super.key, required this.bloc, this.group});

  @override
  State<StatefulWidget> createState() {
    return _GroupUpdateDialogWidgetState();
  }
}

class _GroupUpdateDialogWidgetState extends State<GroupUpdateDialogWidget>
    with SubmitsOnce {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _groupName = TextEditingController();
  PortfolioGroupRoleType? _portfolioRole;

  @override
  void initState() {
    super.initState();
    if (widget.group != null) {
      _groupName.text = widget.group!.name;
      _portfolioRole = widget.group!.portfolioRoles?.firstOrNull;
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Form(
      key: _formKey,
      child: FHAlertDialog(
        title: Text(widget.group == null ? l10n.createNewGroup : l10n.editGroup),
        content: SizedBox(
          width: 500,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: <Widget>[
              TextFormField(
                  autofocus: true,
                  controller: _groupName,
                  onEditingComplete: () => _handleSubmitted(l10n),
                  decoration: InputDecoration(labelText: l10n.groupNameLabel),
                  validator: ((v) {
                    if (v == null || v.isEmpty) {
                      return l10n.groupNameRequired;
                    }
                    if (v.length < 4) {
                      return l10n.groupNameTooShort;
                    }
                    return null;
                  })),
              const SizedBox(height: 16.0),
              Align(
                alignment: Alignment.centerLeft,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(l10n.portfolioRoleLabel,
                        style: Theme.of(context).textTheme.bodySmall),
                    FHDropdownButton<PortfolioGroupRoleType?>(
                      isExpanded: true,
                      value: _portfolioRole,
                      items: <PortfolioGroupRoleType?>[
                        null,
                        ...PortfolioGroupRoleType.values,
                      ].map((role) {
                        return DropdownMenuItem<PortfolioGroupRoleType?>(
                          value: role,
                          child: Text(
                            portfolioRoleName(l10n, role),
                            style: Theme.of(context).textTheme.bodyMedium,
                            overflow: TextOverflow.ellipsis,
                          ),
                        );
                      }).toList(),
                      onChanged: (value) {
                        setState(() => _portfolioRole = value);
                      }),
                  ],
                ),
              ),
            ],
          ),
        ),
        actions: <Widget>[
          FHFlatButtonTransparent(
            title: l10n.cancel,
            keepCase: true,
            onPressed: () {
              widget.bloc.mrClient.removeOverlay();
            },
          ),
          FHFlatButton(
              title: widget.group == null ? l10n.create : l10n.update,
              onPressed: () => _handleSubmitted(l10n))
        ],
      ),
    );
  }

  Future<void> _handleSubmitted(AppLocalizations l10n) => submitOnce(() async {
        if (!_formKey.currentState!.validate()) return;
        final group = widget.group;
        final name = _groupName.text.trim();
        final portfolioRoles =
            _portfolioRole == null ? <PortfolioGroupRoleType>{} : {_portfolioRole!};
        try {
          if (group == null) {
            await widget.bloc.createGroup(name, portfolioRoles: portfolioRoles);
          } else if (!await widget.bloc.updateGroupName(group, name, portfolioRoles: portfolioRoles)) {
            return;
          }
          // only this dialog: it may have been closed, and another opened, while it saved
          if (mounted) widget.bloc.mrClient.removeOverlay();
          widget.bloc.mrClient
              .addSnackbar(Text(group == null ? l10n.groupCreated(name) : l10n.groupUpdated(name)));
        } catch (e, s) {
          if (e is ApiException && e.code == 409) {
            widget.bloc.mrClient.customError(messageTitle: l10n.groupAlreadyExists(name));
          } else {
            await widget.bloc.mrClient.dialogError(e, s);
          }
        }
      });
}

class GroupDeleteDialogWidget extends StatelessWidget {
  final Group group;
  final GroupBloc bloc;

  const GroupDeleteDialogWidget(
      {super.key, required this.group, required this.bloc});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FHDeleteThingWarningWidget(
      bloc: bloc.mrClient,
      wholeWarning: l10n.groupDeleteTitle(group.name),
      content: l10n.groupDeleteContent,
      deleteSelected: () async {
        try {
          await bloc.deleteGroup(group.id, true);
          bloc.mrClient.addSnackbar(Text(l10n.groupDeleted(group.name)));
          return true;
        } catch (e, s) {
          if (e is ApiException && e.code >= 400) {
            bloc.mrClient.customError(
                messageTitle: l10n.couldNotDeleteGroup(group.name));
          } else {
            await bloc.mrClient.dialogError(e, s);
          }
          return false;
        }
      },
    );
  }
}
