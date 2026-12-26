import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/maintenance/maintenance_info.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

/// The yellow banner announcing an upcoming maintenance window. It appears as soon as a response carries the
/// x-maintenance-* headers and disappears when they stop arriving.
class MaintenanceBannerWidget extends StatelessWidget {
  final ManagementRepositoryClientBloc mrBloc;

  const MaintenanceBannerWidget({super.key, required this.mrBloc});

  @override
  Widget build(BuildContext context) {
    return StreamBuilder<MaintenanceInfo?>(
        stream: mrBloc.pendingMaintenanceStream,
        builder: (BuildContext context, AsyncSnapshot<MaintenanceInfo?> snapshot) {
          final message = snapshot.data?.message;
          if (message == null) return const SizedBox.shrink();

          return Container(
            color: FHColors.of(context).warningContainer,
            padding: const EdgeInsets.symmetric(vertical: 2.0),
            child: Center(
              child: Text(
                message,
                style: Theme.of(context).textTheme.titleMedium?.copyWith(
                    color: FHColors.of(context).onWarningContainer,
                    fontWeight: FontWeight.bold),
              ),
            ),
          );
        });
  }
}
