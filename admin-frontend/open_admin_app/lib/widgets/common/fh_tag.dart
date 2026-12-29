import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

enum TagStatus { active, inactive, disabled }

class FHTagWidget extends StatelessWidget {
  final TagStatus state;
  final String text;
  final TextStyle? style;

  const FHTagWidget(
      {super.key, required this.text, required this.state, this.style});

  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    // each background with the text colour that goes with it
    final (labelColor, textColor) = switch (state) {
      TagStatus.active => (scheme.primary, scheme.onPrimary),
      TagStatus.inactive || TagStatus.disabled => (
          scheme.surfaceContainerHighest,
          scheme.onSurfaceVariant
        ),
    };

    return Align(
      alignment: Alignment.topCenter,
      child: Container(
        width: 100,
        height: 30,
        margin: const EdgeInsets.all(8.0),
        decoration: BoxDecoration(
          borderRadius: FHRadius.medium,
          color: labelColor,
        ),
        alignment: Alignment.center,
        padding:
            const EdgeInsets.only(top: 5.0, left: 8, right: 8, bottom: 5.0),
        child: Text(
          text,
          style: style ??
              Theme.of(context).textTheme.bodyMedium!.copyWith(
                    color: textColor,
                    fontSize: 13,
                  ),
          overflow: TextOverflow.ellipsis,
        ),
      ),
    );
  }
}
