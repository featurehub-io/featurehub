import 'dart:math';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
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
        expect(theme.listTileTheme.selectedTileColor, scheme.tertiaryContainer);
        expect(theme.navigationRailTheme.indicatorColor, scheme.tertiaryContainer);
        expect(theme.snackBarTheme.backgroundColor, colors.warning);
        // secondary text is muted by the theme, so pages don't fade it themselves
        expect(theme.textTheme.bodySmall?.color, scheme.onSurfaceVariant);
      });
    });
  }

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
