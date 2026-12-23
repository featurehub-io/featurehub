import 'package:material_ui/material_ui.dart';

class CircleIconButton extends StatelessWidget {
  final VoidCallback onTap;
  final Icon icon;
  final String? tooltip;

  const CircleIconButton(
      {super.key, required this.onTap, required this.icon, this.tooltip});
  @override
  Widget build(BuildContext context) {
    final button = ClipOval(
      child: Material(
        color: Theme.of(context).primaryColorLight, // button color
        child: InkWell(
          mouseCursor: SystemMouseCursors.click,
          splashColor: Theme.of(context).primaryColorDark,
          onTap: onTap, // inkwell color
          child: SizedBox(width: 32, height: 32, child: icon),
        ),
      ),
    );
    return tooltip == null ? button : Tooltip(message: tooltip!, child: button);
  }
}
