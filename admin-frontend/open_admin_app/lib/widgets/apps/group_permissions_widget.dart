import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_footer_button_bar.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_underline_button.dart';

import 'manage_app_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/utils/environment_permissions.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

class GroupPermissionsWidget extends StatelessWidget {
  const GroupPermissionsWidget({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ManageAppBloc>(context);
    final mrBloc = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    return StreamBuilder<List<Group>>(
        stream: bloc.groupsStream,
        builder: (context, snapshot) {
          if (snapshot.connectionState == ConnectionState.waiting) {
            return const FHLoadingIndicator();
          } else if (snapshot.connectionState == ConnectionState.active ||
              snapshot.connectionState == ConnectionState.done) {
            if (snapshot.hasError) {
              return const FHLoadingError();
            } else if (snapshot.hasData) {
              return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  mainAxisAlignment: MainAxisAlignment.end,
                  children: <Widget>[
                    const SizedBox(
                      height: 16.0,
                    ),
                    Row(
                      children: [
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            Text(
                              AppLocalizations.of(context)!.group,
                              style: Theme.of(context).textTheme.bodySmall,
                            ),
                            _GroupsDropdown(groups: snapshot.data!, bloc: bloc),
                          ],
                        ),
                        const SizedBox(width: 16.0),
                        FHUnderlineButton(
                          title: AppLocalizations.of(context)!
                              .goToManageGroupMembers,
                          onPressed: () {
                            ManagementRepositoryClientBloc.router
                                .navigateTo('/groups', params: {
                              'id': [bloc.selectedGroup!]
                            });
                          },
                        ),
                        FHExternalLinkWidget(
                          tooltipMessage:
                              AppLocalizations.of(context)!.viewDocumentation,
                          link:
                              "https://docs.featurehub.io/featurehub/latest/users.html#_group_permissions",
                          icon: const Icon(Icons.arrow_outward_outlined),
                          label: AppLocalizations.of(context)!
                              .groupPermissionsDocumentation,
                        ),
                      ],
                    ),
                    _GroupPermissionDetailWidget(bloc: bloc, mr: mrBloc)
                  ]);
            }
          }
          return const SizedBox.shrink();
        });
  }
}

class _GroupsDropdown extends StatefulWidget {
  final List<Group> groups;
  final ManageAppBloc bloc;

  const _GroupsDropdown({required this.groups, required this.bloc});

  @override
  __GroupsDropdownState createState() => __GroupsDropdownState();
}

class __GroupsDropdownState extends State<_GroupsDropdown> {
  @override
  Widget build(BuildContext context) {
    return Container(
      constraints: const BoxConstraints(maxWidth: 250),
      child: InkWell(
        mouseCursor: SystemMouseCursors.click,
        child: FHTestId('group-permissions-group', child: FHDropdownButton(
          isExpanded: true,
          items: widget.groups.map((Group group) {
            return DropdownMenuItem<String>(
                value: group.id,
                child: Text(
                  group.name,
                  style: Theme.of(context).textTheme.bodyMedium,
                  overflow: TextOverflow.ellipsis,
                ));
          }).toList(),
          hint: Text(AppLocalizations.of(context)!.selectGroup),
          onChanged: (String? value) {
            if (value != null) {
              setState(() {
                widget.bloc.selectedGroup = value;
              });
            }
          },
          value: widget.bloc.selectedGroup)),
      ),
    );
  }
}

class _GroupPermissionDetailWidget extends StatefulWidget {
  final ManagementRepositoryClientBloc mr;
  final ManageAppBloc bloc;

  const _GroupPermissionDetailWidget({
    required this.mr,
    required this.bloc,
  });

  @override
  _GroupPermissionDetailState createState() => _GroupPermissionDetailState();
}

class _AppRole {
  String id;
  String name;
  List<ApplicationRoleType> roles;

  _AppRole(this.id, this.name, this.roles);

  bool matches(List<ApplicationRoleType> matchRoles) {
    return roles.length == matchRoles.length &&
        !roles.none((role) => matchRoles.contains(role));
  }

  @override
  bool operator ==(Object other) =>
      identical(this, other) ||
      other is _AppRole && runtimeType == other.runtimeType && id == other.id;

  @override
  int get hashCode => id.hashCode;

  @override
  String toString() {
    return "id: $id, name: $name, roles: $roles";
  }
}

final _appFeatureRoles = [
  _AppRole('none', 'No feature permissions', []),
  _AppRole('creator', 'Create features', [ApplicationRoleType.FEATURE_CREATE]),
  _AppRole('editor', 'Create / Edit / Delete features', [
    ApplicationRoleType.FEATURE_CREATE,
    ApplicationRoleType.FEATURE_EDIT_AND_DELETE,
  ]),
  _AppRole('none', 'No app strategy permissions', []),
  _AppRole('creator', 'Create app strategy',
      [ApplicationRoleType.APP_STRATEGY_CREATE]),
  _AppRole('editor', 'Create / Edit / Delete app strategies', [
    ApplicationRoleType.APP_STRATEGY_CREATE,
    ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE
  ])
];

final _noFeaturePermissionRole = _appFeatureRoles[0];
final _editorFeaturePermissionRole = _appFeatureRoles[2];

final _noAppStrategyPermissionRole = _appFeatureRoles[3];
final _editorStrategyPermissionRole = _appFeatureRoles[5];

_AppRole _discoverAdminRoleType(Group currentGroup, String applicationId) {
  final roles = currentGroup.applicationRoles
          .firstWhereOrNull((element) => element.applicationId == applicationId)
          ?.roles ??
      [];
  if (roles.contains(ApplicationRoleType.FEATURE_EDIT)) {
    return _editorFeaturePermissionRole;
  }
  if (roles.contains(ApplicationRoleType.FEATURE_CREATE) &&
      !roles.contains(ApplicationRoleType.FEATURE_EDIT_AND_DELETE)) {
    return _appFeatureRoles[1];
  }
  if (roles.contains(ApplicationRoleType.FEATURE_EDIT_AND_DELETE)) {
    return _appFeatureRoles[2];
  }
  if (!roles.contains(ApplicationRoleType.FEATURE_EDIT_AND_DELETE) &&
      !roles.contains(ApplicationRoleType.FEATURE_CREATE) &&
      !roles.contains(ApplicationRoleType.FEATURE_EDIT)) {
    return _noFeaturePermissionRole;
  }
  return _noFeaturePermissionRole;
}

_AppRole _discoverAppStrategyRoleType(
    Group currentGroup, String applicationId) {
  final roles = currentGroup.applicationRoles
          .firstWhereOrNull((element) => element.applicationId == applicationId)
          ?.roles ??
      [];
  if (roles.contains(ApplicationRoleType.APP_STRATEGY_EDIT)) {
    return _editorStrategyPermissionRole;
  }
  if (roles.contains(ApplicationRoleType.APP_STRATEGY_CREATE) &&
      !roles.contains(ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE)) {
    return _appFeatureRoles[4];
  }
  if (roles.contains(ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE)) {
    return _appFeatureRoles[5];
  }
  if (!roles.contains(ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE) &&
      !roles.contains(ApplicationRoleType.APP_STRATEGY_CREATE) &&
      !roles.contains(ApplicationRoleType.APP_STRATEGY_EDIT)) {
    return _noAppStrategyPermissionRole;
  }
  return _noAppStrategyPermissionRole;
}

class _GroupPermissionDetailState extends State<_GroupPermissionDetailWidget> {
  Map<String, EnvironmentGroupRole> newEnvironmentRoles = {};
  Group? currentGroup;
  String? applicationId;
  _AppRole? appFeatureRole;
  _AppRole? originalAppFeatureRole;
  _AppRole? appStrategyRole;
  _AppRole? originalAppStrategyRole;

  @override
  Widget build(BuildContext context) {
    return StreamBuilder<ApplicationGroupRoles?>(
        stream: widget.bloc.groupRoleStream,
        builder: (context, groupSnapshot) {
          if (!groupSnapshot.hasData) {
            return Container(
                padding: const EdgeInsets.all(20),
                child: FHSelectableText(AppLocalizations.of(context)!
                    .selectGroupToEditPermissions));
          }

          return StreamBuilder<List<Environment>>(
              stream: widget.bloc.environmentsStream,
              builder: (context, envSnapshot) {
                if (!envSnapshot.hasData || envSnapshot.data!.isEmpty) {
                  return Row(
                    mainAxisAlignment: MainAxisAlignment.start,
                    children: <Widget>[
                      Container(
                          padding: const EdgeInsets.all(20),
                          child: FHSelectableText(AppLocalizations.of(context)!
                              .needToCreateEnvironmentsFirst)),
                    ],
                  );
                }

                if (currentGroup == null ||
                    (currentGroup!.id != groupSnapshot.data!.group.id) ||
                    (applicationId != groupSnapshot.data!.applicationId)) {
                  newEnvironmentRoles =
                      createMap(envSnapshot.data!, groupSnapshot.data!.group);
                  currentGroup = groupSnapshot.data?.group;
                  applicationId = groupSnapshot.data!.applicationId;

                  appFeatureRole = _discoverAdminRoleType(
                      currentGroup!, widget.bloc.applicationId!);
                  originalAppFeatureRole = appFeatureRole;

                  appStrategyRole = _discoverAppStrategyRoleType(
                      currentGroup!, widget.bloc.applicationId!);
                  originalAppStrategyRole = appStrategyRole;
                }

                final rows = <TableRow>[];
                rows.add(getHeader());
                for (var env in envSnapshot.data!) {
                  rows.add(TableRow(children: [
                    Padding(
                      padding: const EdgeInsets.all(8.0),
                      child: EnvironmentName(name: env.name, policy: env.policy),
                    ),
                    PermissionsCheckbox(
                        envName: env.name,
                        envId: env.id,
                        newEnvironmentRoles: newEnvironmentRoles,
                        roleType: RoleType.READ),
                    PermissionsCheckbox(
                        envName: env.name,
                        envId: env.id,
                        newEnvironmentRoles: newEnvironmentRoles,
                        roleType: RoleType.LOCK),
                    PermissionsCheckbox(
                        envName: env.name,
                        envId: env.id,
                        newEnvironmentRoles: newEnvironmentRoles,
                        roleType: RoleType.UNLOCK),
                    PermissionsCheckbox(
                        envName: env.name,
                        envId: env.id,
                        newEnvironmentRoles: newEnvironmentRoles,
                        roleType: RoleType.SET_VALUE),
                    PermissionsCheckbox(
                        envName: env.name,
                        envId: env.id,
                        newEnvironmentRoles: newEnvironmentRoles,
                        roleType: RoleType.RETIRE),
                    if (widget.bloc.mrClient.identityProviders
                        .featurePropertyExtendedDataEnabled)
                      PermissionsCheckbox(
                        envName: env.name,
                        envId: env.id,
                        newEnvironmentRoles: newEnvironmentRoles,
                        roleType: RoleType.EXTENDED_DATA,
                      ),
                  ]));
                }

                return Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: <Widget>[
                    const SizedBox(height: 24),
                    Row(
                      children: [
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            FHSelectableText(
                                AppLocalizations.of(context)!
                                    .setFeatureLevelPermissions,
                                style: Theme.of(context).textTheme.bodySmall),
                            // SizedBox(height: 4.0),
                            Row(
                              children: <Widget>[
                                FHTestId('group-permissions-feature-role', child: FHDropdownButton<_AppRole>(
                                  items: _appFeatureRoles.take(3).map((role) {
                                    return DropdownMenuItem<_AppRole>(
                                        value: role,
                                        child: Text(
                                          role.name,
                                          style: Theme.of(context)
                                              .textTheme
                                              .bodyMedium,
                                          overflow: TextOverflow.ellipsis,
                                        ));
                                  }).toList(),
                                  value: appFeatureRole,
                                  onChanged: currentGroup?.admin != true
                                      ? (value) =>
                                          setState(() => appFeatureRole = value)
                                      : null)),
                              ],
                            ),
                          ],
                        ),
                        const SizedBox(
                          width: 32.0,
                        ),
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.start,
                          children: [
                            FHSelectableText(
                                AppLocalizations.of(context)!
                                    .setAppStrategyPermissions,
                                style: Theme.of(context).textTheme.bodySmall),
                            // SizedBox(height: 4.0),
                            Row(
                              children: <Widget>[
                                FHTestId('group-permissions-strategy-role', child: FHDropdownButton<_AppRole>(
                                  items: _appFeatureRoles
                                      .getRange(3, 6)
                                      .map((role) {
                                    return DropdownMenuItem<_AppRole>(
                                        value: role,
                                        child: Text(
                                          role.name,
                                          style: Theme.of(context)
                                              .textTheme
                                              .bodyMedium,
                                          overflow: TextOverflow.ellipsis,
                                        ));
                                  }).toList(),
                                  value: appStrategyRole,
                                  onChanged: currentGroup?.admin != true
                                      ? (value) => setState(
                                          () => appStrategyRole = value)
                                      : null)),
                              ],
                            ),
                          ],
                        ),
                      ],
                    ),
                    Center(
                      child: Container(
                          padding: const EdgeInsets.fromLTRB(0, 32, 0, 8),
                          child: FHSelectableText(
                              AppLocalizations.of(context)!
                                  .setFeatureValuePermissions,
                              style: Theme.of(context).textTheme.bodySmall)),
                    ),
                    Card(
                        child: Table(
                            defaultVerticalAlignment:
                                TableCellVerticalAlignment.middle,
                            border: TableBorder(
                                horizontalInside: BorderSide(
                                    color: Theme.of(context)
                                        .colorScheme
                                        .outlineVariant
                                        .withAlpha(128))),
                            children: rows)),
                    FHButtonBar(children: [
                      FHTestId('group-permissions-cancel', child: FHFlatButtonTransparent(
                        onPressed: () {
                          currentGroup = null;
                          widget.bloc.resetGroup(groupSnapshot.data!.group);
                        },
                        title: AppLocalizations.of(context)!.cancel,
                        keepCase: true,
                      )),
                      FHTestId('group-permissions-update', child: ValueListenableBuilder(
                        valueListenable: widget.bloc.selectedGroupId,
                        builder: (context, chosen, _) => FHFlatButton(
                          // another group is chosen before its permissions are read: until they are shown, this would
                          // save those of the group before it
                          enabled: chosen == groupSnapshot.data!.group.id,
                          onPressed: () async {
                            final saving = currentGroup;
                            final savingAppId = applicationId;
                            final newList = <EnvironmentGroupRole>[];
                            newEnvironmentRoles.forEach((key, value) {
                              newList.add(value);
                            });
                            // a copy, as the server may refuse it
                            final newGroup = Group(
                                id: currentGroup!.id,
                                name: currentGroup!.name,
                                version: currentGroup!.version,
                                applicationRoles: [
                                  for (final agr in currentGroup!.applicationRoles)
                                    ApplicationGroupRole(
                                        applicationId: agr.applicationId,
                                        groupId: agr.groupId,
                                        roles: [...agr.roles])
                                ],
                                environmentRoles: newList);
                            if ((appFeatureRole != null &&
                                    originalAppFeatureRole != null &&
                                    originalAppFeatureRole?.id !=
                                        appFeatureRole?.id) ||
                                appStrategyRole != null &&
                                    originalAppStrategyRole != null &&
                                    originalAppStrategyRole?.id !=
                                        appStrategyRole?.id) {
                              replaceGroupRoles(
                                  newGroup,
                                  applicationId!,
                                  originalAppFeatureRole!,
                                  appFeatureRole!,
                                  originalAppStrategyRole!,
                                  appStrategyRole!);
                            }
                            await widget.bloc
                                .updateGroupWithEnvironmentRoles(
                                    newGroup.id, newGroup)
                                .then((group) {
                              // refused, and the bloc has said so: keep what was chosen
                              if (group == null) return;
                              if (identical(currentGroup, saving)) {
                                currentGroup = group;
                                originalAppFeatureRole = _discoverAdminRoleType(
                                    group, savingAppId!);
                                originalAppStrategyRole =
                                    _discoverAppStrategyRoleType(
                                        group, savingAppId);
                              } else if (mounted &&
                                  currentGroup?.id == group.id &&
                                  applicationId == savingAppId) {
                                // chosen again since, and perhaps read before
                                // this was saved: show what was saved
                                setState(() => currentGroup = null);
                              }
                              if (context.mounted) {
                                widget.bloc.mrClient.addSnackbar(Text(
                                    AppLocalizations.of(context)!.groupUpdated(
                                        group.name)));
                              }
                            }).catchError((e, s) {
                              widget.bloc.mrClient.dialogError(e, s);
                            });
                            widget.bloc.mrClient.streamValley.triggerRocket();
                          },
                          title: AppLocalizations.of(context)!.update))),
                    ])
                  ],
                );
              });
        });
  }

  TableRow getHeader() {
    final l10n = AppLocalizations.of(context)!;
    var headerStyle = Theme.of(context)
        .textTheme
        .titleSmall!
        .copyWith(fontWeight: FontWeight.bold);
    return TableRow(children: [
      const Text(''),
      Center(
          child: Padding(
              padding: const EdgeInsets.all(12.0),
              child: Text(l10n.permRead, style: headerStyle))),
      Center(
          child: Padding(
              padding: const EdgeInsets.all(12.0),
              child: Text(l10n.permLock, style: headerStyle))),
      Center(
          child: Padding(
              padding: const EdgeInsets.all(12.0),
              child: Text(l10n.permUnlock, style: headerStyle))),
      Center(
          child: Padding(
              padding: const EdgeInsets.all(12.0),
              child: Text(l10n.permSetValue, style: headerStyle))),
      Center(
          child: Padding(
              padding: const EdgeInsets.all(12.0),
              child: Text(l10n.permRetire, style: headerStyle))),
      if (widget
          .bloc.mrClient.identityProviders.featurePropertyExtendedDataEnabled)
        Center(
            child: Padding(
                padding: const EdgeInsets.all(12.0),
                child: Text(l10n.permReadExtendedData, style: headerStyle))),
    ]);
  }

  bool hasEditPermission(Group group, String aid) {
    final agr = group.applicationRoles.firstWhereOrNull(
        (item) => item.applicationId == aid && item.groupId == group.id);

    if (agr == null ||
        !(agr.roles.contains(ApplicationRoleType.FEATURE_EDIT) ||
            agr.roles.contains(ApplicationRoleType.FEATURE_EDIT_AND_DELETE))) {
      return false;
    }
    return true;
  }

  Group addEditPermission(Group group, String aid) {
    if (!hasEditPermission(group, aid)) {
      final agr = ApplicationGroupRole(
          applicationId: aid,
          groupId: group.id,
          roles: [
            ApplicationRoleType.FEATURE_EDIT_AND_DELETE,
            ApplicationRoleType.FEATURE_CREATE
          ]);
      group.applicationRoles.add(agr);
    }
    return group;
  }

  Group removeEditPermission(Group group, String aid) {
    group.applicationRoles.removeWhere(
        (item) => item.applicationId == aid && item.groupId == group.id);
    return group;
  }

  Map<String, EnvironmentGroupRole> createMap(
      List<Environment> environments, Group group) {
    final retMap = <String, EnvironmentGroupRole>{};
    for (var environment in environments) {
      var egr = group.environmentRoles.firstWhereOrNull(
          (environmentRole) => environmentRole.environmentId == environment.id);

      if (egr == null) {
        egr = EnvironmentGroupRole(
            environmentId: environment.id, groupId: group.id, roles: []);
      } else {
        egr.environmentId = environment.id;
        egr.groupId = group.id;
      }

      retMap[environment.id] = egr;
    }
    return retMap;
  }

  void replaceGroupRoles(
      Group newGroup,
      String appId,
      _AppRole originalAdminFeatureRole,
      _AppRole adminFeatureRole,
      _AppRole originalAppStrategyRole,
      _AppRole appStrategyRole) {
    final agr = newGroup.applicationRoles.firstWhereOrNull(
        (appGroupRole) => appGroupRole.applicationId == appId);
    if (agr != null) {
      // these are the roles they have
      final roles = [...agr.roles];
      // if the new feature
      roles.removeWhere((role) =>
          originalAdminFeatureRole.roles.contains(role) ||
          adminFeatureRole.roles.contains(role));
      roles.removeWhere((role) =>
          originalAppStrategyRole.roles.contains(role) ||
          appStrategyRole.roles.contains(role));
      roles.addAll(adminFeatureRole.roles + appStrategyRole.roles);
      agr.roles = roles;
    } else {
      newGroup.applicationRoles.add(ApplicationGroupRole(
          applicationId: appId,
          groupId: newGroup.id,
          roles: adminFeatureRole.roles + appStrategyRole.roles));
    }
  }
}

class PermissionsCheckbox extends StatefulWidget {
  final Map<String, EnvironmentGroupRole> newEnvironmentRoles;
  final String envId;
  final String envName;
  final RoleType roleType;
  const PermissionsCheckbox(
      {super.key,
      required this.envId,
      required this.envName,
      required this.newEnvironmentRoles,
      required this.roleType});

  @override
  State<PermissionsCheckbox> createState() => _PermissionsCheckboxState();
}

class _PermissionsCheckboxState extends State<PermissionsCheckbox> {
  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.all(8.0),
      child: FHTestId('group-permission-${widget.envName}-${widget.roleType.name}', child: Checkbox(
        value: widget.newEnvironmentRoles.containsKey(widget.envId) &&
            widget.newEnvironmentRoles[widget.envId]!.roles
                .allows(widget.roleType),
        onChanged: (value) {
          setState(() {
            widget.newEnvironmentRoles[widget.envId]!.roles
                .setAllowed(widget.roleType, value == true);
          });
        },
      )),
    );
  }
}
