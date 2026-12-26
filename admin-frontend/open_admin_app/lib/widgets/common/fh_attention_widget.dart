import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

class FhAttentionWidget extends StatelessWidget {
  final String text;

  const FhAttentionWidget({super.key, required this.text});

  @override
  Widget build(BuildContext context) {
    return Row(
      children: [
        Icon(Icons.lightbulb_outline_sharp,
            size: 24.0, color: FHColors.of(context).warning),
        const SizedBox(width: 4.0),
        Text(text,
            style: Theme.of(context)
                .textTheme
                .bodyMedium
                ?.copyWith(color: FHColors.of(context).warning)),
      ],
    );
  }
}
