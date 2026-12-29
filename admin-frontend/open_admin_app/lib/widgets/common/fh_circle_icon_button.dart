import 'package:material_ui/material_ui.dart';

class CircleIconButton extends StatelessWidget {
  final VoidCallback onTap;
  final Icon icon;
  final String? tooltip;

  const CircleIconButton(
      {super.key, required this.onTap, required this.icon, this.tooltip});
  @override
  Widget build(BuildContext context) {
    final scheme = Theme.of(context).colorScheme;
    final button = ClipOval(
      child: Material(
        color: scheme.secondaryContainer,
        child: InkWell(
          mouseCursor: SystemMouseCursors.click,
          splashColor: scheme.primary.withAlpha(60),
          onTap: onTap,
          child: IconTheme.merge(
              data: IconThemeData(color: scheme.onSecondaryContainer),
              child: SizedBox(width: 32, height: 32, child: icon)),
        ),
      ),
    );
    return tooltip == null ? button : Tooltip(message: tooltip!, child: button);
  }
}
