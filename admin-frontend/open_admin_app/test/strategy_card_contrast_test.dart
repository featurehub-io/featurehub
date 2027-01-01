import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/features_palette.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/strategies/strategy_card_widget.dart';

double _contrast(Color a, Color b) {
  final la = a.computeLuminance(), lb = b.computeLuminance();
  return (max(la, lb) + 0.05) / (min(la, lb) + 0.05);
}

void main() {
  for (final (name, theme, palette) in [
    ('light', myTheme, FeaturesPalette.light),
    ('dark', darkTheme, FeaturesPalette.dark),
  ]) {
    testWidgets('the name of the default value\'s card can be read in the $name theme (4.5:1)', (tester) async {
      await tester.pumpWidget(MaterialApp(
          theme: theme,
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: const Scaffold(
              body: NullRolloutStrategyCardWidget(strBloc: null, editableHolderWidget: Text('char-siu')))));

      final card = Color.alphaBlend(tester.widget<Card>(find.byType(Card)).color!, palette.card);
      final text = tester.widget<Text>(find.text('default'));
      expect(_contrast(text.style!.color!, card), greaterThanOrEqualTo(4.5));
    });
  }
}
