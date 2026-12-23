import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';

import 'fh_circle_icon_button.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';

class NavRail extends StatelessWidget {
  final ManagementRepositoryClientBloc mrBloc;

  const NavRail({super.key, required this.mrBloc});
  @override
  Widget build(BuildContext context) {
    return Padding(
      padding: const EdgeInsets.only(left: 8.0, top: 16.0),
      child: CircleIconButton(
          tooltip: AppLocalizations.of(context)!.openMenu,
          icon: const Icon(Icons.menu, size: 20.0),
          onTap: () => mrBloc.menuOpened.add(true)),
    );
  }
}
