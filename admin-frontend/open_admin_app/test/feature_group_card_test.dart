import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_group_card_widget.dart';
import 'package:open_admin_app/widgets/feature-groups/feature_groups_bloc.dart';
import 'package:rxdart/rxdart.dart';

class _Groups implements FeatureGroupsBloc {
  @override
  final BehaviorSubject<List<RoleType>> envRoleTypeStream = BehaviorSubject.seeded([]);

  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

double _contrast(Color a, Color b) {
  final la = a.computeLuminance(), lb = b.computeLuminance();
  return (max(la, lb) + 0.05) / (min(la, lb) + 0.05);
}

void main() {
  for (final (name, theme) in [('light', myTheme), ('dark', darkTheme)]) {
    for (final hasStrategy in [true, false]) {
      testWidgets(
          'all the text on a feature group\'s card can be read (4.5:1), ${hasStrategy ? 'with' : 'without'} a strategy, '
          'in the $name theme', (tester) async {
        // the test font is wider than the real one, which the card is laid out for
        final report = FlutterError.onError;
        FlutterError.onError = (e) => '${e.exception}'.contains('overflowed') ? null : report?.call(e);
        addTearDown(() => FlutterError.onError = report);

        await tester.pumpWidget(MaterialApp(
            theme: theme,
            localizationsDelegates: AppLocalizations.localizationsDelegates,
            supportedLocales: AppLocalizations.supportedLocales,
            home: Scaffold(
                body: Align(
                    child: FeatureGroupCard(
                        bloc: _Groups(),
                        featureGroup: FeatureGroupListGroup(
                            id: 'g',
                            name: 'fwend',
                            description: 'keep silent',
                            environmentId: 'e',
                            environmentName: 'isaan',
                            order: 1,
                            version: 1,
                            hasStrategy: hasStrategy,
                            features: [FeatureGroupListFeature(key: 'kwong_pastry')]))))));
        await tester.pumpAndSettle();
        FlutterError.onError = report;

        final card = tester
            .widget<Material>(find.descendant(of: find.byType(Card), matching: find.byType(Material)).first)
            .color!;
        double contrastOf(String text) {
          final shown =
              tester.widget<RichText>(find.descendant(of: find.text(text), matching: find.byType(RichText)));
          // text that lets the card through is seen as the two mixed
          return _contrast(Color.alphaBlend(shown.text.style!.color!, card), card);
        }

        final texts = ['fwend', 'keep silent', 'Features', '1', 'Strategy', hasStrategy ? 'active' : 'not set'];
        expect({
          for (final text in texts)
            if (contrastOf(text) < 4.5) text: contrastOf(text)
        }, isEmpty);
      });
    }
  }
}
