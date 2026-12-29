import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// [child], with a bar that rises over the foot of it while there is something to save. [child] leaves [clearance] at
/// its end, so that the bar never covers the last of it.
class FHSaveBar extends StatelessWidget {
  static const clearance = 96.0;

  /// what there is to save, such as "2 changes", or null when there is nothing
  final String? changes;
  final bool saving;
  final VoidCallback onDiscard;
  final VoidCallback onSave;
  final String? discardTestId;
  final String? saveTestId;
  final Widget child;

  const FHSaveBar(
      {super.key,
      required this.changes,
      required this.saving,
      required this.onDiscard,
      required this.onSave,
      this.discardTestId,
      this.saveTestId,
      required this.child});

  @override
  Widget build(BuildContext context) {
    final motion = FHMotion.standard(context);
    return Stack(
      children: [
        Positioned.fill(child: child),
        Positioned(
          left: FHSpace.medium,
          right: FHSpace.medium,
          bottom: FHSpace.medium,
          child: AnimatedSwitcher(
            duration: motion.duration,
            reverseDuration: FHMotion.effects(context).duration,
            transitionBuilder: (child, animation) => FadeTransition(
              opacity: animation,
              child: SlideTransition(
                position: Tween(begin: const Offset(0.0, 1.0), end: Offset.zero)
                    .animate(CurvedAnimation(parent: animation, curve: motion.curve, reverseCurve: Curves.easeIn)),
                child: child,
              ),
            ),
            // one key whatever the words: a second change must not make the bar rise again
            child: changes == null
                ? const SizedBox.shrink()
                : Center(key: const ValueKey('save-bar'), heightFactor: 1.0, child: _bar(context, changes!)),
          ),
        ),
      ],
    );
  }

  Widget _bar(BuildContext context, String changes) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final discard = TextButton(onPressed: saving ? null : onDiscard, child: Text(l10n.discardChanges));
    final save = FilledButton(
      onPressed: saving ? null : onSave,
      child: saving
          ? SizedBox.square(dimension: 20.0, child: LoadingIndicator(semanticsLabel: l10n.saving))
          : Text(l10n.save),
    );
    return Material(
      elevation: 3.0,
      color: scheme.surfaceContainerHigh,
      borderRadius: FHRadius.full,
      child: Padding(
        padding: const EdgeInsets.fromLTRB(FHSpace.large, FHSpace.small, FHSpace.small, FHSpace.small),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          spacing: FHSpace.small,
          children: [
            Flexible(
              child: Semantics(
                liveRegion: true,
                child: Text(changes, style: theme.textTheme.labelLarge?.copyWith(color: scheme.onSurface)),
              ),
            ),
            discardTestId == null ? discard : FHTestId(discardTestId!, child: discard),
            saveTestId == null ? save : FHTestId(saveTestId!, child: save),
          ],
        ),
      ),
    );
  }
}
