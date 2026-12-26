import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

class FlagOnOffColoredIndicator extends StatelessWidget {
  final bool on;

  const FlagOnOffColoredIndicator({super.key, this.on = false});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return on
        ? Text(l10n.featureOn,
            style: Theme.of(context).textTheme.bodyMedium!.copyWith(
                    color: FHColors.of(context).featureOn,
            ))
        : Text(l10n.featureOff,
            style: Theme.of(context).textTheme.bodyMedium!.copyWith(
                    color: FHColors.of(context).featureOff,
            ));
  }
}
