import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// Pages take their colours from the theme (see the comment at the top of lib/theme/theme_data.dart), so they look
/// alike and work in both light and dark. This fails on a colour written into a page instead.

/// A colour that isn't the theme's: a Material palette colour (other than transparent) or a hand-written value.
final _fixedColour = RegExp(
    r'\bColors\.(?!transparent\b)\w+|\bColor\(0x|\bColor\.fromARGB\(|\bColor\.fromRGBO\(');

/// ThemeData's older colour names. They aren't ColorScheme roles, and some mean something else in dark
/// (primaryColor is the page's background there): use the colorScheme role instead.
final _oldThemeName = RegExp(r'\.(primaryColor|primaryColorLight|primaryColorDark|dividerColor|canvasColor|'
    r'cardColor|scaffoldBackgroundColor|hintColor|highlightColor|splashColor|unselectedWidgetColor|'
    r'secondaryHeaderColor|indicatorColor|focusColor|hoverColor|shadowColor)\b');

/// Where a page may still do this, and why. Each is a file and what it may contain; one that is no longer needed
/// fails the test too, so the list stays short.
const _allowed = <String, ({Pattern what, String why})>{
  'lib/widgets/stepper/custom_stepper.dart':
      (what: '', why: "a copy of Flutter's own Stepper, kept close to it"),
  'lib/widgets/features/cell-view/strategy_tooltip.dart': (
    what: 'Colors.white|Colors.black87',
    why: "black or white text, whichever reads better on the strategy's own colour"
  ),
};

bool _isTheme(String path) =>
    path.startsWith('lib/theme/') || path.startsWith('lib/generated/');

void main() {
  test('pages take their colours from the theme, not written into them', () {
    final found = <String>[];
    final used = <String>{};

    final files = Directory('lib')
        .listSync(recursive: true)
        .whereType<File>()
        .where((f) => f.path.endsWith('.dart'))
        .map((f) => f.path.replaceAll(r'\', '/'))
        .where((p) => !_isTheme(p));

    for (final path in files) {
      final lines = File(path).readAsLinesSync();
      for (var i = 0; i < lines.length; i++) {
        final line = lines[i];
        if (line.trimLeft().startsWith('//')) continue;
        for (final rule in [_fixedColour, _oldThemeName]) {
          for (final match in rule.allMatches(line)) {
            final allowed = _allowed[path];
            if (allowed != null &&
                (allowed.what == '' ||
                    (allowed.what as String).split('|').any((w) => match[0]!.startsWith(w)))) {
              used.add(path);
              continue;
            }
            found.add('$path:${i + 1}: ${match[0]}');
          }
        }
      }
    }

    expect(found, isEmpty,
        reason: 'use a colorScheme role, a text theme style or FHColors instead (lib/theme/theme_data.dart says '
            'which is for what), or, if it really has to stay, add it to _allowed with the reason');
    expect(used, _allowed.keys.toSet(),
        reason: 'an entry in _allowed no longer matches anything: take it out');
  });

  test('the check finds what it is meant to', () {
    for (final fixed in [
      'color: Colors.orange',
      'Colors.grey.shade400',
      'const Color(0xff2DCD7A)',
      'Color.fromARGB(255, 1, 2, 3)'
    ]) {
      expect(_fixedColour.hasMatch(fixed), isTrue, reason: fixed);
    }
    expect(_fixedColour.hasMatch('barrierColor: Colors.transparent'), isFalse);
    expect(_fixedColour.hasMatch('FHColors.of(context).success'), isFalse);
    expect(_oldThemeName.hasMatch('Theme.of(context).primaryColor'), isTrue);
    expect(_oldThemeName.hasMatch('Theme.of(context).colorScheme.primary'), isFalse);
  });
}
