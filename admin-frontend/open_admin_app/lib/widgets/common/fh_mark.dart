import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/theme_data.dart';

/// A word or two about what is beside it, such as "Not saved" or "Machine": to be read, not pressed.
class FHMark extends StatelessWidget {
  final String text;

  /// for something that needs attention
  final bool warning;

  const FHMark(this.text, {super.key, this.warning = false});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final colours = FHColors.ofTheme(theme);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 10.0, vertical: 3.0),
      decoration: BoxDecoration(
          color: warning ? colours.warningContainer : theme.colorScheme.secondaryContainer,
          borderRadius: FHRadius.small),
      child: Text(text,
          style: theme.textTheme.labelMedium?.copyWith(
              color: warning ? colours.onWarningContainer : theme.colorScheme.onSecondaryContainer)),
    );
  }
}
