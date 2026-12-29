import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class FHLabelContainer extends StatelessWidget {
  final String text;
  /// the label's background, and the colour of its text: tertiaryContainer and onTertiaryContainer by default
  final Color? color;
  final Color? textColor;
  final EdgeInsets? margin;

  const FHLabelContainer(
      {super.key, required this.text, this.color, this.textColor, this.margin});

  @override
  Widget build(BuildContext context) {
    return Container(
        padding: const EdgeInsets.all(4.0),
        margin: margin ?? const EdgeInsets.all(8.0),
        decoration: BoxDecoration(
          borderRadius: FHRadius.small,
          color: color ?? Theme.of(context).colorScheme.tertiaryContainer,
        ),
        child: Text(text,
            style: Theme.of(context).textTheme.labelSmall?.copyWith(
                color: textColor ??
                    Theme.of(context).colorScheme.onTertiaryContainer)));
  }
}
