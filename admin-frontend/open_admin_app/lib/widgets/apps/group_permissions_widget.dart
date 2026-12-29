import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access/access_controller.dart';
import 'package:open_admin_app/widgets/access/access_page.dart';
import 'package:open_admin_app/widgets/access/access_route_mixin.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/common/fh_underline_button.dart';

/// What the portfolio's groups may do in the current application.
class GroupPermissionsWidget extends StatefulWidget {
  const GroupPermissionsWidget({super.key});

  @override
  State<GroupPermissionsWidget> createState() => _GroupPermissionsState();
}

class _GroupPermissionsState extends State<GroupPermissionsWidget> with AutomaticKeepAliveClientMixin, AccessRouteMixin {
  @override
  String get tab => 'group-permissions';

  @override
  String get parameter => 'group';

  @override
  AccessController createController(ManageAppBloc bloc) => GroupAccessController(bloc);

  @override
  Widget build(BuildContext context) {
    super.build(context);
    final l10n = AppLocalizations.of(context)!;
    return AccessPage(
      controller: controller!,
      words: AccessWords(
        intro: l10n.accessGroupsIntro,
        find: l10n.accessFindGroup,
        backToAll: l10n.accessAllGroups,
        production: l10n.accessProductionGroup,
        saved: l10n.groupUpdated,
        testId: 'group',
        switchTestId: 'group-permissions-group',
        machines: false,
      ),
      links: [
        FHExternalLinkWidget(
          tooltipMessage: l10n.viewDocumentation,
          link: 'https://docs.featurehub.io/featurehub/latest/users.html#_group_permissions',
          icon: const Icon(Icons.arrow_outward_outlined),
          label: l10n.groupPermissionsDocumentation,
        ),
      ],
      subjectLinks: (group) => [
        FHUnderlineButton(
          title: l10n.goToManageGroupMembers,
          onPressed: () => ManagementRepositoryClientBloc.router.navigateTo('/groups', params: {
            'id': [group.id]
          }),
        ),
      ],
      empty: Padding(padding: const EdgeInsets.all(20.0), child: FHSelectableText(l10n.noGroupsFound)),
    );
  }
}
