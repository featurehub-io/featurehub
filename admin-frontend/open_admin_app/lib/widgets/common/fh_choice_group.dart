import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

class FHChoice<T> {
  final T value;
  final String label;

  /// said under the label, in a group that is [FHChoiceGroup.vertical]
  final String? help;
  final String? testId;

  const FHChoice(this.value, this.label, {this.help, this.testId});
}

/// A few choices side by side, or one above the other, of which one is picked: Material 3's connected button group. The
/// one picked rounds out. To a screen reader, and a browser test, they are radio buttons.
class FHChoiceGroup<T> extends StatelessWidget {
  /// what is being chosen, for a screen reader
  final String label;
  final List<FHChoice<T>> choices;
  final T? value;

  /// null when it can't be changed
  final ValueChanged<T>? onChanged;
  final bool vertical;

  const FHChoiceGroup(
      {super.key,
      required this.label,
      required this.choices,
      required this.value,
      required this.onChanged,
      this.vertical = false});

  @override
  Widget build(BuildContext context) {
    final buttons = [
      for (final choice in choices)
        _Choice(
          choice: choice,
          picked: choice.value == value,
          wide: vertical,
          onPicked: onChanged == null ? null : () => onChanged!(choice.value),
        )
    ];
    return Semantics(
      container: true,
      explicitChildNodes: true,
      label: label,
      child: vertical
          ? Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: FHSpace.extraSmall, children: buttons)
          : Wrap(spacing: 2.0, runSpacing: FHSpace.extraSmall, children: buttons),
    );
  }
}

class _Choice<T> extends StatefulWidget {
  final FHChoice<T> choice;
  final bool picked;
  final bool wide;
  final VoidCallback? onPicked;

  const _Choice({required this.choice, required this.picked, required this.wide, required this.onPicked});

  @override
  State<_Choice<T>> createState() => _ChoiceState<T>();
}

class _ChoiceState<T> extends State<_Choice<T>> {
  bool _pressed = false;

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final motion = FHMotion.fast(context);
    final enabled = widget.onPicked != null;
    final radius = _pressed
        ? FHRadius.extraSmall
        : widget.picked
            ? FHRadius.extraLarge
            : FHRadius.small;
    var background = widget.picked ? scheme.primary : scheme.surfaceContainerHighest;
    var foreground = widget.picked ? scheme.onPrimary : scheme.onSurfaceVariant;
    if (!enabled) {
      // as Material draws a button that can't be used
      background = scheme.onSurface.withValues(alpha: widget.picked ? 0.2 : 0.08);
      foreground = scheme.onSurface.withValues(alpha: 0.6);
    }
    final help = widget.choice.help;

    final button = Semantics(
      checked: widget.picked,
      inMutuallyExclusiveGroup: true,
      enabled: enabled,
      child: AnimatedContainer(
        duration: motion.duration,
        curve: motion.curve,
        decoration: BoxDecoration(color: background, borderRadius: radius),
        child: Material(
          type: MaterialType.transparency,
          child: InkWell(
            borderRadius: radius,
            onTap: widget.onPicked,
            onHighlightChanged: (pressed) => setState(() => _pressed = pressed),
            child: Padding(
              padding: widget.wide
                  ? const EdgeInsets.symmetric(horizontal: FHSpace.medium, vertical: 14.0)
                  : const EdgeInsets.symmetric(horizontal: FHSpace.medium, vertical: 10.0),
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(widget.choice.label, style: theme.textTheme.labelLarge?.copyWith(color: foreground)),
                  if (help != null) Text(help, style: theme.textTheme.bodySmall?.copyWith(color: foreground)),
                ],
              ),
            ),
          ),
        ),
      ),
    );
    final id = widget.choice.testId;
    return id == null ? MergeSemantics(child: button) : FHTestId(id, child: button);
  }
}
