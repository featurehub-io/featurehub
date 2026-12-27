import 'dart:io';
import 'dart:typed_data';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/theme_data.dart';

/// Text in a weight the app has no font for is drawn in the nearest one it has, with nothing to say so: headings,
/// buttons and labels were all drawn as regular text while there was no medium.

/// The Roboto fonts in pubspec.yaml: the weight each is declared as, and its file.
Map<int, String> _roboto() {
  final family = RegExp(r'- family: Roboto\n\s+fonts:\n((?:\s+(?:- asset|weight|style): .*\n)+)')
      .firstMatch(File('pubspec.yaml').readAsStringSync())!
      .group(1)!;
  return {
    for (final font in RegExp(r'- asset: (\S+)\n\s+weight: (\d+)').allMatches(family))
      int.parse(font.group(2)!): font.group(1)!
  };
}

/// The weight a TrueType file says it is: usWeightClass in its OS/2 table.
int _weightOf(String file) {
  final data = ByteData.sublistView(File(file).readAsBytesSync());
  for (var table = 0; table < data.getUint16(4); table++) {
    final entry = 12 + 16 * table;
    if (data.getUint32(entry) == 0x4F532F32) return data.getUint16(data.getUint32(entry + 8) + 4);
  }
  throw StateError('$file has no OS/2 table');
}

void main() {
  test('each Roboto font is the weight it is declared as', () {
    final fonts = _roboto();
    expect(fonts.keys, containsAll([400, 500, 700]));
    fonts.forEach((weight, file) => expect(_weightOf(file), weight, reason: file));
  });

  for (final (name, theme) in [('light', myTheme), ('dark', darkTheme)]) {
    testWidgets('the $name theme has a font for the weight of every text style', (tester) async {
      late TextTheme text;
      // the styles only have their weights once they are localized, which Theme.of does
      await tester.pumpWidget(MaterialApp(
          theme: theme,
          home: Builder(builder: (context) {
            text = Theme.of(context).textTheme;
            return const SizedBox();
          })));
      final styles = {
        'displayLarge': text.displayLarge, 'displayMedium': text.displayMedium, 'displaySmall': text.displaySmall,
        'headlineLarge': text.headlineLarge, 'headlineMedium': text.headlineMedium,
        'headlineSmall': text.headlineSmall, 'titleLarge': text.titleLarge, 'titleMedium': text.titleMedium,
        'titleSmall': text.titleSmall, 'bodyLarge': text.bodyLarge, 'bodyMedium': text.bodyMedium,
        'bodySmall': text.bodySmall, 'labelLarge': text.labelLarge, 'labelMedium': text.labelMedium,
        'labelSmall': text.labelSmall,
      };
      final weights = _roboto().keys;
      styles.forEach((style, value) => expect(weights, contains(value!.fontWeight!.value), reason: style));
      expect(text.titleMedium!.fontWeight, FontWeight.w500);
    });
  }
}
