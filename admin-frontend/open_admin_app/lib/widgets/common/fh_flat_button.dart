import 'package:material_ui/material_ui.dart';

class FHFlatButton extends StatelessWidget {
  final Function onPressed;
  final String title;
  final bool keepCase;
  final bool enabled;

  const FHFlatButton(
      {super.key,
      required this.onPressed,
      required this.title,
      this.keepCase = false,
      this.enabled = true});

  @override
  Widget build(BuildContext context) {
    return FilledButton(
      onPressed: enabled ? () => onPressed.call() : null,
      child: Text(title),
    );
  }
}
