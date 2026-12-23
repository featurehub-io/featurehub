import 'package:material_ui/material_ui.dart';

class FHFlatButtonAccent extends StatelessWidget {
  final Function onPressed;
  final String title;
  final bool keepCase;

  const FHFlatButtonAccent(
      {super.key,
      required this.onPressed,
      required this.title,
      this.keepCase = false});

  @override
  Widget build(BuildContext context) {
    return TextButton(
      onPressed: () => onPressed.call(),
      style: TextButton.styleFrom(backgroundColor: Colors.green),
      child: Text(
        keepCase ? title : title.toUpperCase(),
        style: TextStyle(
            color: Theme.of(context).brightness == Brightness.light
                ? Colors.white
                : Colors.black),
      ),
    );
  }
}
