import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/strategyeditor/matchers.dart';

/// A warning shown beside a saved strategy with a rule whose condition can
/// never match its value type: the strategy (and a feature value using it)
/// can't be updated until the rule is fixed. Nothing is shown otherwise.
class StrategyNeverMatchesIcon extends StatelessWidget {
  final List<RolloutStrategyAttribute>? attributes;

  const StrategyNeverMatchesIcon({super.key, required this.attributes});

  @override
  Widget build(BuildContext context) {
    if (!strategyHasRuleThatNeverMatches(attributes)) {
      return const SizedBox.shrink();
    }

    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: 8.0),
      child: Tooltip(
        message: AppLocalizations.of(context)!.strategyInvalidCantUpdate,
        child: Icon(Icons.warning_amber_rounded,
            color: Theme.of(context).colorScheme.error, size: 18),
      ),
    );
  }
}
