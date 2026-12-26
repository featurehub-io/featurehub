import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/admin_ui_level.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// The `builder` of the app's [MaterialApp], so that being asked to reload covers everything, open dialogs included.
Widget adminUiReloadBuilder(BuildContext context, Widget? child) =>
    AdminUiReloadWidget(
        check: BlocProvider.of<ManagementRepositoryClientBloc>(context)
            .adminUiLevelCheck,
        child: child ?? const SizedBox.shrink());

/// Covers [child] and asks for the page to be reloaded, once the server needs a newer Admin UI than this one. What was
/// on the page can still be seen, so that someone can note down what they hadn't saved.
class AdminUiReloadWidget extends StatelessWidget {
  final AdminUiLevelCheck check;
  final Widget child;

  const AdminUiReloadWidget(
      {super.key, required this.check, required this.child});

  @override
  Widget build(BuildContext context) {
    return StreamBuilder<AdminUiReload>(
        stream: check.stream,
        initialData: check.current,
        builder: (context, snapshot) {
          final state = snapshot.data!;
          final blocked = state != AdminUiReload.notNeeded;
          return Stack(
            fit: StackFit.expand,
            children: [
              // always in the same place, so the page keeps its state when it is covered
              ExcludeSemantics(
                  excluding: blocked,
                  child: ExcludeFocus(excluding: blocked, child: child)),
              if (blocked) ...[
                ModalBarrier(
                    dismissible: false,
                    color: Theme.of(context)
                        .colorScheme
                        .scrim
                        .withValues(alpha: 0.54)),
                _message(context, state),
              ]
            ],
          );
        });
  }

  Widget _message(BuildContext context, AdminUiReload state) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final stillOld = state == AdminUiReload.didNotHelp;

    // in the corner, as panels open on the right and dialogs in the middle, and what was typed there may be needed
    return Align(
      alignment: Alignment.bottomLeft,
      child: SingleChildScrollView(
        padding: const EdgeInsets.all(16),
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 380),
          child: Card(
            child: Padding(
              padding: const EdgeInsets.all(24),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Text(
                      stillOld
                          ? l10n.adminUiStillOldTitle
                          : l10n.adminUiReloadTitle,
                      textAlign: TextAlign.center,
                      style: theme.textTheme.headlineSmall),
                  const SizedBox(height: 16),
                  Text(
                      stillOld
                          ? l10n.adminUiStillOldMessage
                          : l10n.adminUiReloadMessage,
                      textAlign: TextAlign.center,
                      style: theme.textTheme.bodyMedium),
                  const SizedBox(height: 24),
                  FHTestId('admin-ui-reload',
                      child: FilledButton.icon(
                          autofocus: true,
                          onPressed: check.reload,
                          icon: const Icon(Icons.refresh_rounded),
                          label: Text(l10n.adminUiReloadButton))),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}
