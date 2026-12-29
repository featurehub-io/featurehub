import 'package:material_ui/material_ui.dart';

class FHPageDivider extends StatelessWidget {
  const FHPageDivider({super.key});

  @override
  Widget build(BuildContext context) {
    return Container(
        decoration: BoxDecoration(
            border: Border(
                bottom: BorderSide(
                    color: Theme.of(context).colorScheme.outlineVariant, width: 0.5))));
  }
}
