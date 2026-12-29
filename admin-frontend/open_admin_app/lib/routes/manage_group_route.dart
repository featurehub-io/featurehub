import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_mark.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';
import 'package:open_admin_app/widgets/group/group_members_widget.dart';
import 'package:open_admin_app/widgets/group/group_update_widget.dart';

/// Every user has access to portfolios, they can only see the ones they have access to
/// and their access will be limited based on whether they are a site admin.
///
/// The portfolio's groups are listed beside the one that is picked, or in a dropdown above it where there isn't room.
class ManageGroupRoute extends StatefulWidget {
  final bool createGroup;

  const ManageGroupRoute({super.key, required this.createGroup});

  @override
  ManageGroupRouteState createState() => ManageGroupRouteState();
}

class ManageGroupRouteState extends State<ManageGroupRoute> {
  GroupBloc? bloc;

  @override
  void initState() {
    bloc = BlocProvider.of<GroupBloc>(context);
    super.initState();
  }

  @override
  Widget build(BuildContext context) {
    final bloc = this.bloc!;
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView("group-management");
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: <Widget>[
        Container(
            padding: const EdgeInsets.fromLTRB(0, 0, 30, 10),
            child: FHHeader(
              title: l10n.manageGroupMembers,
              children: [
                FHExternalLinkWidget(
                  tooltipMessage: l10n.viewDocumentation,
                  link: "https://docs.featurehub.io/featurehub/latest/users.html#_user_groups",
                  icon: const Icon(Icons.arrow_outward_outlined),
                  label: l10n.userGroupsDocumentation,
                ),
              ],
            )),
        const FHPageDivider(),
        StreamBuilder<List<Group>>(
            stream: bloc.mrClient.streamValley.currentPortfolioGroupsStream,
            builder: (context, groupsSnapshot) {
              final groups = groupsSnapshot.data;
              if (groups == null) {
                return Padding(padding: const EdgeInsets.all(FHSpace.small), child: Text(l10n.fetchingGroups));
              }
              return StreamBuilder<Group?>(
                  stream: bloc.groupLoaded,
                  builder: (context, snapshot) => Padding(
                        padding: const EdgeInsets.only(top: FHSpace.large, bottom: FHSpace.large),
                        child: _page(groups, snapshot.data, l10n),
                      ));
            }),
      ],
    );
  }

  Widget _page(List<Group> groups, Group? group, AppLocalizations l10n) {
    final create = bloc!.mrClient.isPortfolioOrSuperAdminForCurrentPid()
        ? FilledButton.icon(
            icon: const Icon(Icons.add), label: Text(l10n.createNewGroup), onPressed: () => _createGroup(bloc!))
        : null;
    final detail = group == null ? const SizedBox.shrink() : _detail(group, l10n);
    return LayoutBuilder(
      builder: (context, box) => box.maxWidth >= FHWindow.expanded
          ? Row(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: FHSpace.large,
              children: [
                SizedBox(
                  width: 300.0,
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    spacing: FHSpace.extraSmall,
                    children: [
                      if (create != null)
                        Padding(
                            padding: const EdgeInsets.only(bottom: 12.0),
                            child: Align(alignment: Alignment.centerLeft, child: create)),
                      if (groups.isEmpty) Text(l10n.noGroupsFound),
                      for (final g in groups)
                        _GroupTile(
                            group: g,
                            members: bloc!.memberCount(g),
                            picked: g.id == group?.id,
                            onPicked: () => bloc!.selectGroup(g)),
                    ],
                  ),
                ),
                Expanded(child: detail),
              ],
            )
          : Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              spacing: FHSpace.medium,
              children: [
                ?create,
                if (groups.isEmpty)
                  Text(l10n.noGroupsFound)
                else
                  Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                    Text(l10n.portfolioGroups, style: Theme.of(context).textTheme.bodySmall),
                    ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 360.0),
                      child: FHTestId('group-selector',
                          child: FHDropdownButton<String>(
                            isExpanded: true,
                            items: [
                              for (final g in groups)
                                DropdownMenuItem(value: g.id, child: Text(g.name, overflow: TextOverflow.ellipsis))
                            ],
                            hint: Text(l10n.selectGroup),
                            onChanged: (id) {
                              if (id != null) bloc!.selectGroup(groups.firstWhere((g) => g.id == id));
                            },
                            // the groups and the one that is picked don't change at the same moment
                            value: groups.any((g) => g.id == group?.id) ? group?.id : null,
                          )),
                    ),
                  ]),
                detail,
              ],
            ),
    );
  }

  Widget _detail(Group group, AppLocalizations l10n) {
    final bloc = this.bloc!;
    final text = Theme.of(context).textTheme;
    final role = group.portfolioRoles?.firstOrNull;
    return Card(
      margin: EdgeInsets.zero,
      shape: const RoundedRectangleBorder(borderRadius: FHRadius.extraLarge),
      child: Padding(
        padding: const EdgeInsets.all(FHSpace.large),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          spacing: FHSpace.medium,
          children: [
            Row(spacing: FHSpace.small, children: [
              Expanded(
                child: Wrap(
                  spacing: 12.0,
                  runSpacing: FHSpace.extraSmall,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    Text(group.name, style: text.headlineSmall),
                    if (role != null) FHMark(portfolioRoleName(l10n, role)),
                    if (bloc.hasMembers(group))
                      Text(l10n.membersCount(group.simpleMembers.length), style: text.bodySmall),
                  ],
                ),
              ),
              if (bloc.mrClient.isPortfolioOrSuperAdminForCurrentPid()) ...[
                FHIconButton(
                    tooltip: l10n.editNamed(group.name),
                    icon: const Icon(Icons.edit),
                    onPressed: () => bloc.mrClient
                        .addOverlay((BuildContext context) => GroupUpdateDialogWidget(bloc: bloc, group: group))),
                //hide the delete button for Admin groups
                if (group.admin != true)
                  FHIconButton(
                      tooltip: l10n.deleteNamed(group.name),
                      icon: const Icon(Icons.delete),
                      onPressed: () => bloc.mrClient
                          .addOverlay((BuildContext context) => GroupDeleteDialogWidget(bloc: bloc, group: group))),
              ],
            ]),
            GroupMembersWidget(key: ValueKey(group.id), bloc: bloc, group: group),
          ],
        ),
      ),
    );
  }

  @override
  void didUpdateWidget(ManageGroupRoute oldWidget) {
    super.didUpdateWidget(oldWidget);
    _createGroupCheck();
  }

  void _createGroupCheck() {
    if (widget.createGroup && bloc != null) {
      WidgetsBinding.instance.addPostFrameCallback((timeStamp) {
        _createGroup(bloc!);
      });
    }
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _createGroupCheck();
  }

  void _createGroup(GroupBloc bloc) {
    bloc.mrClient.addOverlay((BuildContext context) {
      return GroupUpdateDialogWidget(
        bloc: bloc,
      );
    });
  }
}

/// A group in the list. The one that is picked rounds out.
class _GroupTile extends StatelessWidget {
  final Group group;

  /// how many there are, or null if that isn't known
  final int? members;
  final bool picked;
  final VoidCallback onPicked;

  const _GroupTile({required this.group, required this.members, required this.picked, required this.onPicked});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final motion = FHMotion.fast(context);
    final radius = picked ? FHRadius.extraLarge : FHRadius.small;
    final foreground = picked ? scheme.onSecondaryContainer : scheme.onSurface;
    final role = group.portfolioRoles?.firstOrNull;
    final about = [
      if (members != null) l10n.membersCount(members!),
      if (group.admin == true) l10n.membersAdministrators else if (role != null) portfolioRoleName(l10n, role),
    ];
    return FHTestId('group-select-${group.name}',
        child: Semantics(
          button: true,
          selected: picked,
          child: AnimatedContainer(
            duration: motion.duration,
            curve: motion.curve,
            decoration: BoxDecoration(
                color: picked ? scheme.secondaryContainer : scheme.surfaceContainerLow, borderRadius: radius),
            child: Material(
              type: MaterialType.transparency,
              child: InkWell(
                borderRadius: radius,
                onTap: onPicked,
                child: Padding(
                  padding: const EdgeInsets.symmetric(horizontal: FHSpace.medium, vertical: 12.0),
                  child: Row(spacing: 12.0, children: [
                    FHShapeAvatar(group.name, size: 36.0),
                    Expanded(
                      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                        Text(group.name,
                            style: theme.textTheme.titleSmall?.copyWith(color: foreground),
                            maxLines: 2,
                            overflow: TextOverflow.ellipsis),
                        if (about.isNotEmpty)
                          Text(about.join(' · '), style: theme.textTheme.bodySmall?.copyWith(color: foreground)),
                      ]),
                    ),
                  ]),
                ),
              ),
            ),
          ),
        ));
  }
}
