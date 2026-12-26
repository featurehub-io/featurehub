import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';

/// Shown beside a strategy that is turned off: it is still listed and can be
/// edited, but it isn't applied, and saving it leaves it off. Nothing is shown
/// for one that is on.
class StrategyDisabledIcon extends StatelessWidget {
  final bool? disabled;

  const StrategyDisabledIcon({super.key, required this.disabled});

  @override
  Widget build(BuildContext context) {
    if (disabled != true) {
      return const SizedBox.shrink();
    }

    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8.0),
      child: Tooltip(
        message: AppLocalizations.of(context)!.strategyTurnedOff,
        child: Icon(Icons.pause_circle_outline,
            color: Theme.of(context).disabledColor, size: 18),
      ),
    );
  }
}
