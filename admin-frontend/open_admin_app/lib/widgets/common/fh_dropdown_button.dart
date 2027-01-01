import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/theme_data.dart';

/// A dropdown that looks like the text fields beside it: Material 3's border, text and arrow. Material's own
/// [DropdownButton] is from Material 2 and has no theme, so each page would have to give it all of these.
///
/// In a form, or where it needs a label in its border, use a [DropdownButtonFormField], which takes the look of a field
/// from the theme.
class FHDropdownButton<T> extends StatelessWidget {
  final T? value;
  final List<DropdownMenuItem<T>>? items;
  final ValueChanged<T?>? onChanged;
  final Widget? hint;
  final Widget? disabledHint;

  /// as wide as what it is in, rather than as its longest choice
  final bool isExpanded;
  final bool autofocus;
  final FocusNode? focusNode;

  /// false for one that is in a box already, or in a line of text
  final bool bordered;

  /// behind it, when what is chosen has a colour
  final Color? background;

  const FHDropdownButton({
    super.key,
    required this.items,
    required this.onChanged,
    this.value,
    this.hint,
    this.disabledHint,
    this.isExpanded = false,
    this.autofocus = false,
    this.focusNode,
    this.bordered = true,
    this.background,
  });

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final enabled = onChanged != null && (items?.isNotEmpty ?? false);
    final button = DropdownButtonHideUnderline(
      child: DropdownButton<T>(
        value: value,
        items: items,
        onChanged: onChanged,
        hint: hint,
        disabledHint: disabledHint,
        isExpanded: isExpanded,
        autofocus: autofocus,
        focusNode: focusNode,
        isDense: true,
        style: theme.textTheme.bodyMedium,
        icon: const Icon(Icons.arrow_drop_down),
        iconEnabledColor: scheme.onSurfaceVariant,
        borderRadius: FHRadius.extraSmall,
        // inside the button, so all of the box can be clicked
        padding: bordered
            ? const EdgeInsets.fromLTRB(12.0, 10.0, 8.0, 10.0)
            : null,
      ),
    );
    // a control of its own to a screen reader, else it is read out as one with whatever is beside it
    if (!bordered) return Semantics(container: true, child: button);
    return Semantics(
      container: true,
      child: DecoratedBox(
        decoration: BoxDecoration(
          color: background,
          // as Material draws the border of a field that can't be used
          border: Border.all(
            color: enabled
                ? scheme.outline
                : scheme.onSurface.withValues(alpha: 0.12),
          ),
          borderRadius: FHRadius.extraSmall,
        ),
        child: button,
      ),
    );
  }
}
