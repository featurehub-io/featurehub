import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/theme/features_palette.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_tag.dart';


double _contrast(Color a, Color b) {
  final la = a.computeLuminance(), lb = b.computeLuminance();
  return (max(la, lb) + 0.05) / (min(la, lb) + 0.05);
}

void main() {
  for (final (name, theme) in [('light', myTheme), ('dark', darkTheme)]) {
    group('the $name theme', () {
      final scheme = theme.colorScheme;
      final colors = theme.extension<FHColors>()!;

      test('text and icons on each of its colours meet WCAG AA (4.5:1)', () {
        final pairs = <String, (Color, Color)>{
          'onSurface on surface': (scheme.onSurface, scheme.surface),
          'onSurfaceVariant on surface': (scheme.onSurfaceVariant, scheme.surface),
          'onSurfaceVariant on the menu': (scheme.onSurfaceVariant, scheme.surfaceContainer),
          'onSurface on cards': (scheme.onSurface, scheme.surfaceContainerLow),
          'onSurfaceVariant on cards': (scheme.onSurfaceVariant, scheme.surfaceContainerLow),
          'onSurface on dialogs': (scheme.onSurface, scheme.surfaceContainerHigh),
          'onPrimary on primary': (scheme.onPrimary, scheme.primary),
          'links (primary) on the page': (scheme.primary, scheme.surface),
          'links (primary) on the menu': (scheme.primary, scheme.surfaceContainer),
          'links (primary) on cards': (scheme.primary, scheme.surfaceContainerLow),
          'onTertiaryContainer on the selected item': (scheme.onTertiaryContainer, scheme.tertiaryContainer),
          'success on surface': (colors.success, scheme.surface),
          'success on cards': (colors.success, scheme.surfaceContainerLow),
          'success on the top bar and menu': (colors.success, scheme.surfaceContainer),
          'success on surfaceContainerHighest': (colors.success, scheme.surfaceContainerHighest),
          'warning on cards': (colors.warning, scheme.surfaceContainerLow),
          'warning on the top bar and menu (the version notice)': (colors.warning, scheme.surfaceContainer),
          'warning on surfaceContainerHighest': (colors.warning, scheme.surfaceContainerHighest),
          'onErrorContainer on errorContainer (a failed webhook delivery)':
              (scheme.onErrorContainer, scheme.errorContainer),
          'onSurfaceVariant on surfaceContainerHighest (a disabled tag)':
              (scheme.onSurfaceVariant, scheme.surfaceContainerHighest),
          'onSecondary on secondary': (scheme.onSecondary, scheme.secondary),
          'onTertiary on tertiary': (scheme.onTertiary, scheme.tertiary),
          'onError on error': (scheme.onError, scheme.error),
          'onPrimaryContainer on primaryContainer': (scheme.onPrimaryContainer, scheme.primaryContainer),
          'onSecondaryContainer on secondaryContainer': (scheme.onSecondaryContainer, scheme.secondaryContainer),
          'links (primary) on surfaceContainerHigh': (scheme.primary, scheme.surfaceContainerHigh),
          'error on cards': (scheme.error, scheme.surfaceContainerLow),
          'onSuccess on success': (colors.onSuccess, colors.success),
          'onSuccessContainer on successContainer': (colors.onSuccessContainer, colors.successContainer),
          'warning on surface': (colors.warning, scheme.surface),
          'onWarning on warning': (colors.onWarning, colors.warning),
          'onWarningContainer on warningContainer': (colors.onWarningContainer, colors.warningContainer),
        };
        for (final MapEntry(key: what, value: (fg, bg)) in pairs.entries) {
          expect(_contrast(fg, bg), greaterThanOrEqualTo(4.5), reason: what);
        }
      });

      test('every environment policy colour can be read (4.5:1), and its mark told from what it is on (3:1)', () {
        for (final colour in EnvironmentPolicyColour.values) {
          final policy = colors.policies[colour];
          expect(policy, isNotNull, reason: '$colour');
          expect(_contrast(policy!.onContainer, policy.container), greaterThanOrEqualTo(4.5), reason: '$colour');
          for (final (what, behind) in [
            ('the page', scheme.surface),
            ('a card', scheme.surfaceContainerLow),
            ('a menu', scheme.surfaceContainer),
          ]) {
            expect(_contrast(policy.strong, behind), greaterThanOrEqualTo(3.0), reason: '$colour on $what');
          }
        }
      });

      test('what is on the card of each kind of strategy can be read', () {
        final palette = theme.brightness == Brightness.light ? FeaturesPalette.light : FeaturesPalette.dark;
        for (final (what, tint) in [
          ('the default value', colors.defaultValue),
          ('a custom strategy', colors.rolloutStrategy),
          ('a group strategy', colors.groupStrategy),
          ('an application strategy', colors.applicationStrategy),
          ('a portfolio strategy', colors.portfolioStrategy),
        ]) {
          // as strategy_card_widget.dart draws them
          final card = Color.alphaBlend(tint.withAlpha(38), palette.card);
          expect(_contrast(scheme.onSurface, card), greaterThanOrEqualTo(4.5), reason: what);
          expect(_contrast(scheme.onSurfaceVariant, card), greaterThanOrEqualTo(4.5), reason: what);
        }
      });

      test('the border of a field can be told from what it is on (3:1), and stands out more than a divider', () {
        for (final (what, behind) in [
          ('the page', scheme.surface), ('a card', scheme.surfaceContainerLow),
          ('the top bar', scheme.surfaceContainer), ('a dialog', theme.dialogTheme.backgroundColor!),
        ]) {
          expect(_contrast(scheme.outline, behind), greaterThanOrEqualTo(3.0), reason: what);
          expect(_contrast(scheme.outlineVariant, behind), lessThan(_contrast(scheme.outline, behind)), reason: what);
          expect(_contrast(scheme.outlineVariant, behind), greaterThan(1.3), reason: 'a divider shows on $what');
        }
      });

      test('each background level is a step further from the page than the last', () {
        final levels = [
          scheme.surface, scheme.surfaceContainerLow, scheme.surfaceContainer, scheme.surfaceContainerHigh,
          scheme.surfaceContainerHighest,
        ].map((c) => _contrast(c, scheme.surface)).toList();
        for (var i = 1; i < levels.length; i++) {
          expect(levels[i], greaterThan(levels[i - 1]), reason: 'level $i');
        }
      });

      testWidgets('something selected can be told from the rest by more than a faint background (3:1)', (tester) async {
        await tester.pumpWidget(MaterialApp(
            theme: theme,
            home: Scaffold(
                body: Column(children: [
              SegmentedButton<String>(
                  segments: const [
                    ButtonSegment(value: 'tofu', label: Text('Tofu')),
                    ButtonSegment(value: 'char-siu', label: Text('Char siu')),
                  ],
                  selected: const {'tofu'},
                  onSelectionChanged: (_) {}),
              ChoiceChip(label: const Text('Ling'), selected: true, onSelected: (_) {}),
              FilterChip(label: const Text('Orm'), selected: true, onSelected: (_) {}),
              ChoiceChip(label: const Text('Fiona'), selected: false, onSelected: (_) {}),
            ]))));

        Iterable<Material> materials(Finder of) =>
            tester.widgetList<Material>(find.descendant(of: of, matching: find.byType(Material)));
        BorderSide side(String label) => materials(find.ancestor(
                of: find.text(label), matching: find.byWidgetPredicate((w) => w is ChoiceChip || w is FilterChip)))
            .map((m) => m.shape)
            .whereType<OutlinedBorder>()
            .first
            .side;

        final behind = [scheme.surface, scheme.surfaceContainer, theme.dialogTheme.backgroundColor!];
        final segment = materials(find.byType(SegmentedButton<String>)).map((m) => m.color);
        expect(segment, contains(scheme.primary));
        for (final label in ['Ling', 'Orm']) {
          expect(side(label), BorderSide(color: scheme.primary, width: 2), reason: label);
        }
        expect(side('Fiona').color, isNot(scheme.primary));
        for (final colour in behind) {
          expect(_contrast(scheme.primary, colour), greaterThanOrEqualTo(3.0));
        }
      });

      for (final state in TagStatus.values) {
        testWidgets('a ${state.name} tag can be read', (tester) async {
          await tester.pumpWidget(MaterialApp(
              theme: theme,
              home: Scaffold(body: FHTagWidget(text: 'NO ACCESS', state: state))));
          final text = tester.widget<Text>(find.text('NO ACCESS'));
          final box = tester.widget<Container>(
              find.ancestor(of: find.text('NO ACCESS'), matching: find.byType(Container)).first);
          final background = (box.decoration as BoxDecoration).color!;
          expect(_contrast(text.style!.color!, background), greaterThanOrEqualTo(4.5));
        });
      }

      test('its components take their colours from its scheme', () {
        // the top bar, the menu and the rail are one background
        expect(theme.appBarTheme.backgroundColor, scheme.surfaceContainer);
        expect(theme.drawerTheme.backgroundColor, scheme.surfaceContainer);
        expect(theme.navigationRailTheme.backgroundColor, scheme.surfaceContainer);
        // something selected looks the same in a list and in the rail
        expect(theme.listTileTheme.selectedTileColor, scheme.secondaryContainer);
        expect(theme.navigationRailTheme.indicatorColor, scheme.secondaryContainer);
        expect(theme.dividerTheme.color, scheme.outlineVariant);
        // secondary text is muted by the theme, so pages don't fade it themselves
        expect(theme.textTheme.bodySmall?.color, scheme.onSurfaceVariant);
      });
    });
  }

  test('one theme can fade into the other', () {
    expect(ThemeData.lerp(myTheme, darkTheme, 0.5), isNotNull);
    expect(ThemeData.lerp(darkTheme, myTheme, 0.5), isNotNull);
  });

  testWidgets('a selected chip keeps its border while one theme fades into the other', (tester) async {
    Future<void> show(ThemeData theme) => tester.pumpWidget(MaterialApp(
        theme: theme,
        home: Scaffold(
            body: Column(children: [
          ChoiceChip(label: const Text('Ling'), selected: true, onSelected: (_) {}),
          FilterChip(label: const Text('Orm'), selected: true, onSelected: (_) {}),
          const FilterChip(label: Text('Char siu'), selected: true, onSelected: null),
          ChoiceChip(label: const Text('Fiona'), selected: false, onSelected: (_) {}),
          const Chip(label: Text('Tofu')),
        ]))));
    BorderSide side(String label) => tester
        .widgetList<Material>(find.ancestor(of: find.text(label), matching: find.byType(Material)))
        .map((m) => m.shape)
        .whereType<OutlinedBorder>()
        .first
        .side;

    final light = myTheme.colorScheme, dark = darkTheme.colorScheme;
    Matcher between(Color a, Color b, double t, {double width = 1}) => isA<BorderSide>()
        .having((s) => s.color, 'color', isSameColorAs(Color.lerp(a, b, t)!, threshold: 0.01))
        .having((s) => s.width, 'width', width);
    await show(myTheme);
    await show(darkTheme);
    for (final t in [0.0, 0.25, 0.5, 0.75, 1.0]) {
      if (t > 0) await tester.pump(kThemeAnimationDuration * 0.25);
      expect(side('Ling'), between(light.primary, dark.primary, t, width: 2), reason: 'at $t');
      expect(side('Orm'), between(light.primary, dark.primary, t, width: 2), reason: 'at $t');
      expect(side('Char siu'), between(light.outline, dark.outline, t, width: 2), reason: 'at $t');
      expect(side('Fiona'), between(light.outlineVariant, dark.outlineVariant, t), reason: 'at $t');
      expect(side('Tofu'), between(light.outlineVariant, dark.outlineVariant, t), reason: 'at $t');
    }
  });

  test('the two themes differ only in their colours', () {
    expect(myTheme.textTheme.bodyMedium?.fontSize, darkTheme.textTheme.bodyMedium?.fontSize);
    expect(myTheme.dividerTheme.space, darkTheme.dividerTheme.space);
    expect(myTheme.cardTheme.elevation, darkTheme.cardTheme.elevation);
    expect(myTheme.dataTableTheme.headingTextStyle?.fontWeight,
        darkTheme.dataTableTheme.headingTextStyle?.fontWeight);
  });

  testWidgets('a page in a theme without FHColors still gets the colours for its brightness', (tester) async {
    late FHColors found;
    await tester.pumpWidget(MaterialApp(
      theme: ThemeData(brightness: Brightness.dark),
      home: Builder(builder: (context) {
        found = FHColors.of(context);
        return const SizedBox.shrink();
      }),
    ));
    expect(found, same(FHColors.dark));
  });

  test('a theme\'s own FHColors are used, and a theme without them gets those for its brightness', () {
    final own = FHColors.light.copyWith(warning: const Color(0xff9a4507));
    expect(FHColors.ofTheme(ThemeData(extensions: [own])), same(own));
    expect(FHColors.ofTheme(myTheme), same(myTheme.extension<FHColors>()));
    expect(FHColors.ofTheme(ThemeData(brightness: Brightness.light)), same(FHColors.light));
    expect(FHColors.ofTheme(ThemeData(brightness: Brightness.dark)), same(FHColors.dark));
  });
}
