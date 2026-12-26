import 'package:material_ui/material_ui.dart';

class FHLabelContainer extends StatelessWidget {
  final String text;
  /// the label's background, and the colour of its text: secondaryContainer and onSecondaryContainer by default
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
          borderRadius: const BorderRadius.all(Radius.circular(6.0)),
          color: color ?? Theme.of(context).colorScheme.secondaryContainer,
        ),
        child: Text(text,
            style: Theme.of(context).textTheme.labelSmall?.copyWith(
                color: textColor ??
                    Theme.of(context).colorScheme.onSecondaryContainer)));
  }
}
