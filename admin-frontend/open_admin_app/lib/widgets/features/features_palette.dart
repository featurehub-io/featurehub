import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/features_palette.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

export 'package:open_admin_app/theme/features_palette.dart';

/// The badge beside the name of a production environment.
class ProductionBadge extends StatelessWidget {
  final String text;

  const ProductionBadge(this.text, {super.key});

  @override
  Widget build(BuildContext context) {
    final palette = FeaturesPalette.of(context);
    return Container(
      padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 2),
      decoration: BoxDecoration(
          color: palette.productionBadge,
          borderRadius: FHRadius.extraSmall),
      child: Text(text,
          style: TextStyle(
              fontSize: 10,
              fontWeight: FontWeight.w600,
              letterSpacing: 0.6,
              color: palette.productionText)),
    );
  }
}
