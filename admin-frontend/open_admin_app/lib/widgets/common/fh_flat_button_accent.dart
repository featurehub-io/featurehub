import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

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
      style: TextButton.styleFrom(
          backgroundColor: FHColors.of(context).success,
          foregroundColor: FHColors.of(context).onSuccess),
      child: Text(
        keepCase ? title : title.toUpperCase(),
      ),
    );
  }
}
