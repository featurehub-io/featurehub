import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

class FHFlatButtonGreen extends StatelessWidget {
  final Function onPressed;
  final String title;


  const FHFlatButtonGreen(
      {super.key,
        required this.onPressed,
        required this.title,
      });

  @override
  Widget build(BuildContext context) {
    return ElevatedButton(
      onPressed: () => onPressed.call(),
      style: ElevatedButton.styleFrom(
          backgroundColor: FHColors.of(context).success,
          foregroundColor: FHColors.of(context).onSuccess),
      child: Text(title),
    );
  }
}
