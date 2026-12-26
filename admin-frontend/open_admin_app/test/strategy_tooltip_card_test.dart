import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_tooltip.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

Widget _wrap(Widget child) => MaterialApp(
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(body: Center(child: child)),
    );

void main() {
  testWidgets('renders percentage, override note and rules', (tester) async {
    await tester.pumpWidget(_wrap(StrategyTooltipCard(
      name: 'Beta users in Europe',
      kind: StrategyTooltipKind.application,
      accent: Colors.purpleAccent,
      details: StrategyTooltipDetails(
          percentage: 250000,
          percentageOverridden: true,
          attributes: [
            RolloutStrategyAttribute(
                conditional: RolloutStrategyAttributeConditional.INCLUDES,
                fieldName: 'country',
                values: ['united_kingdom', 'france'],
                type: RolloutStrategyFieldType.STRING),
            RolloutStrategyAttribute(
                conditional: RolloutStrategyAttributeConditional.EQUALS,
                fieldName: 'warehouse-id',
                values: List.generate(12, (i) => 'wh-$i'),
                type: RolloutStrategyFieldType.STRING),
          ]),
    )));

    expect(tester.takeException(), isNull);
    expect(find.text('Beta users in Europe'), findsOneWidget);
    expect(find.text('Application Strategy'), findsOneWidget);
    expect(find.text('25.0%'), findsOneWidget);
    expect(find.text('Overridden for this feature'), findsOneWidget);
    expect(find.text('united kingdom'), findsOneWidget);
    expect(find.text('+4'), findsOneWidget);
  });

  testWidgets('shows unavailable when definition is unknown', (tester) async {
    await tester.pumpWidget(_wrap(StrategyTooltipCard(
      name: 'Shared',
      kind: StrategyTooltipKind.portfolio,
      accent: FHColors.light.portfolioStrategy,
      details: null,
    )));

    expect(tester.takeException(), isNull);
    expect(find.text('Portfolio Strategy'), findsOneWidget);
    expect(find.text('Rule details unavailable'), findsOneWidget);
  });

  testWidgets('shows loading while details are being fetched',
      (tester) async {
    await tester.pumpWidget(_wrap(StrategyTooltipCard(
      name: 'Checkout group',
      kind: StrategyTooltipKind.group,
      accent: FHColors.light.groupStrategy,
      details: null,
      loading: true,
    )));

    expect(tester.takeException(), isNull);
    expect(find.text('Loading rule details…'), findsOneWidget);
    expect(find.text('Rule details unavailable'), findsNothing);
  });

  testWidgets('labels group strategies', (tester) async {
    await tester.pumpWidget(_wrap(StrategyTooltipCard(
      name: 'Checkout group',
      kind: StrategyTooltipKind.group,
      accent: FHColors.light.groupStrategy,
      details: StrategyTooltipDetails(percentage: 500000),
    )));

    expect(tester.takeException(), isNull);
    expect(find.text('Checkout group'), findsOneWidget);
    expect(find.text('Group Strategy'), findsOneWidget);
    expect(find.text('50.0%'), findsOneWidget);
  });

  testWidgets('labels feature strategies', (tester) async {
    await tester.pumpWidget(_wrap(StrategyTooltipCard(
      name: 'Internal testers',
      kind: StrategyTooltipKind.custom,
      accent: FHColors.light.rolloutStrategy,
      details: StrategyTooltipDetails(),
    )));

    expect(tester.takeException(), isNull);
    expect(find.text('Feature Strategy'), findsOneWidget);
    expect(find.text('No targeting rules'), findsOneWidget);
  });
}
