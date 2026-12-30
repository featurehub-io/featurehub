import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// Asks before something that can't be undone, inside the card it is about: it unfolds there and says what will stop
/// working, with nothing else covered. [actions] do it, and are off while [busy]; [keep] is the way out.
class FHInlineConfirm extends StatelessWidget {
  final bool open;
  final String title;
  final String? detail;

  /// anything needed before it can be done, such as a name to type
  final Widget? child;
  final List<FHConfirmAction> actions;
  final String keep;
  final VoidCallback onKeep;
  final bool busy;

  const FHInlineConfirm({
    super.key,
    required this.open,
    required this.title,
    this.detail,
    this.child,
    required this.actions,
    required this.keep,
    required this.onKeep,
    this.busy = false,
  });

  @override
  Widget build(BuildContext context) {
    // nothing below the card may go past where it stops and come back
    final motion = FHMotion.effects(context);
    return AnimatedSize(
      duration: motion.duration,
      curve: motion.curve,
      alignment: Alignment.topCenter,
      child: open ? _panel(context) : const SizedBox(width: double.infinity),
    );
  }

  Widget _panel(BuildContext context) {
    final theme = Theme.of(context);
    final colours = theme.colorScheme;
    return Semantics(
      container: true,
      liveRegion: true,
      child: Container(
        width: double.infinity,
        margin: const EdgeInsets.only(top: FHSpace.medium),
        padding: const EdgeInsets.all(FHSpace.medium),
        decoration: BoxDecoration(color: colours.errorContainer, borderRadius: FHRadius.medium),
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Icon(Icons.warning_amber_rounded, color: colours.onErrorContainer),
            const SizedBox(width: FHSpace.small),
            Expanded(
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Text(title, style: theme.textTheme.titleSmall?.copyWith(color: colours.onErrorContainer)),
                if (detail != null)
                  Text(detail!, style: theme.textTheme.bodyMedium?.copyWith(color: colours.onErrorContainer)),
              ]),
            ),
          ]),
          if (child != null) Padding(padding: const EdgeInsets.only(top: FHSpace.medium), child: child),
          const SizedBox(height: FHSpace.medium),
          Wrap(spacing: FHSpace.small, runSpacing: FHSpace.small, children: [
            for (final action in actions)
              FHTestId(action.testId,
                  child: FilledButton(
                    style: FilledButton.styleFrom(backgroundColor: colours.error, foregroundColor: colours.onError),
                    onPressed: busy ? null : action.onPressed,
                    child: Text(action.label),
                  )),
            FHTestId('confirm-keep',
                child: TextButton(
                  style: TextButton.styleFrom(foregroundColor: colours.onErrorContainer),
                  onPressed: busy ? null : onKeep,
                  child: Text(keep),
                )),
          ]),
        ]),
      ),
    );
  }
}

/// A button of [FHInlineConfirm]. It is off while [onPressed] is null.
class FHConfirmAction {
  final String testId;
  final String label;
  final VoidCallback? onPressed;

  const FHConfirmAction({required this.testId, required this.label, required this.onPressed});
}
