import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

/// Pages take their colours from the theme (see the comment at the top of lib/theme/theme_data.dart), so they look
/// alike and work in both light and dark. Their text styles, corners, field borders, dropdowns and window widths are
/// shared in the same way. This fails on one written into a page instead.

/// A colour that isn't the theme's: a Material palette colour (other than transparent) or a hand-written value.
final _fixedColour = RegExp(
    r'\bColors\.(?!transparent\b)\w+|\bColor\(0x|\bColor\.fromARGB\(|\bColor\.fromRGBO\(');

/// ThemeData's older colour names. They aren't ColorScheme roles, and some mean something else in dark
/// (primaryColor is the page's background there): use the colorScheme role instead.
final _oldThemeName = RegExp(r'\.(primaryColor|primaryColorLight|primaryColorDark|dividerColor|canvasColor|'
    r'cardColor|scaffoldBackgroundColor|hintColor|highlightColor|splashColor|unselectedWidgetColor|'
    r'secondaryHeaderColor|indicatorColor|focusColor|hoverColor|shadowColor)\b');

/// A corner or a window width that isn't one of FHRadius's or FHWindow's. The width may come first or second, and what it
/// is compared with, or where it comes from, may be on the next line.
/// The space after a ( is taken there only before a name or another (, as it could otherwise be the space before a ) too:
/// with two ways to read each pair, a long chain of calls takes far too long.
final _fixedSize = RegExp(r'\bRadius\.circular\(|\bBorderRadius\.circular\(|'
    r'\b(?:width|maxWidth)\s*[<>]=?\s*\d+(?:\.\d+)?(?:[eE]\+?\d+)?|'
    r'\b\d+(?:\.\d+)?(?:[eE]\+?\d+)?\s*[<>]=?\s*(?:(?:[\w!?]|\((?:\s*(?=[\w!?(]))?|,?\s*\)|\s*\.\s*)*\s*\.\s*)?(?:width|maxWidth)\b');

/// A field's border, which the theme gives, or Material 2's dropdown, which has no theme: use FHDropdownButton, or
/// DropdownButtonFormField in a form.
final _ownField = RegExp(r'\bOutlineInputBorder\(|\bDropdownButton[<(]');

/// A size of text, or a weight other than bold, which is for emphasis within text: use a textTheme style, which has both.
/// The app has no font between medium (500, the title and label styles) and bold, so 600 is drawn as bold.
final _ownText = RegExp(r'\bfontSize\s*:|\bFontWeight\.(?!bold\b|normal\b)\w+');

/// Where a page may still do this, and why. Each is a file and what it may contain; one that is no longer needed
/// fails the test too, so the list stays short.
const _allowed = <String, ({Pattern what, String why})>{
  'lib/widgets/stepper/custom_stepper.dart':
      (what: '', why: "a copy of Flutter's own Stepper, kept close to it"),
  'lib/widgets/features/cell-view/strategy_tooltip.dart': (
    what: 'Colors.white|Colors.black87',
    why: "black or white text, whichever reads better on the strategy's own colour"
  ),
  'lib/widgets/common/fh_shape_avatar.dart': (what: 'fontSize:', why: "its letter is as big as the avatar allows"),
  'lib/widgets/common/fh_dropdown_button.dart': (what: 'DropdownButton<', why: 'the shared dropdown itself'),
  'lib/widgets/common/fh_key_value_table.dart': (
    what: 'OutlineInputBorder(',
    why: "a table's cell is a field with no border until it is being typed in"
  ),
  'lib/widgets/common/fh_appbar.dart': (what: 'width > 1280', why: 'what fits in the top bar, not a kind of window'),
  'lib/routes/api_keys_route.dart': (what: 'width >= 1350', why: 'what fits beside an API key, not a kind of window'),
  'lib/routes/environment_policies_route.dart': (
    what: 'maxWidth >= 400',
    why: "the width a card has for an environment's name beside its picker, not the width of the window"
  ),
  'lib/routes/scheduled_rollouts_route.dart': (
    what: 'maxWidth < 480',
    why: 'the width a row has for its words beside its buttons, not the width of the window'
  ),
  'lib/widgets/systemconfig/mcp/mcp_system_config_widget.dart': (
    what: 'maxWidth >= 720',
    why: 'the width a section has for its text beside its settings, not the width of the window'
  ),
};

/// Whether [found] is what [what] allows: the whole of it, so that allowing a width doesn't allow a longer number too.
/// 720.0 is 720, and it may be written over two lines.
bool _isAllowed(Pattern what, String found) {
  final written = found
      .replaceAll(RegExp(r'\s+'), ' ')
      .replaceAllMapped(RegExp(r'(\d)\.0+\b'), (m) => m[1]!);
  return what == '' || (what as String).split('|').contains(written);
}

/// What [rule] finds in [source], with the line each starts on, leaving out lines that are comments.
Iterable<({int line, String found})> _find(RegExp rule, String source) {
  final code = source.split('\n').map((l) => l.trimLeft().startsWith('//') ? '' : l).join('\n');
  return rule
      .allMatches(code)
      .map((m) => (line: '\n'.allMatches(code.substring(0, m.start)).length + 1, found: m[0]!));
}

bool _isTheme(String path) =>
    path.startsWith('lib/theme/') || path.startsWith('lib/generated/');

void main() {
  test('pages take their colours and shapes from the theme, not written into them', () {
    final found = <String>[];
    final used = <String>{};

    final files = Directory('lib')
        .listSync(recursive: true)
        .whereType<File>()
        .where((f) => f.path.endsWith('.dart'))
        .map((f) => f.path.replaceAll(r'\', '/'))
        .where((p) => !_isTheme(p));

    for (final path in files) {
      final source = File(path).readAsStringSync();
      for (final rule in [_fixedColour, _oldThemeName, _fixedSize, _ownField, _ownText]) {
        for (final match in _find(rule, source)) {
          final allowed = _allowed[path];
          if (allowed != null && _isAllowed(allowed.what, match.found)) {
            used.add(path);
            continue;
          }
          found.add('$path:${match.line}: ${match.found}');
        }
      }
    }

    expect(found, isEmpty,
        reason: 'use a colorScheme role, a textTheme style, FHColors, FHRadius, FHWindow or FHDropdownButton (lib/theme/theme_data.dart says '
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
    for (final fixed in [
      'BorderRadius.circular(6)',
      'Radius.circular(4.0)',
      'size.width > 400',
      'maxWidth<600',
      '600 < constraints.maxWidth',
      '400.0 >= MediaQuery.of(context).size.width',
      'constraints.maxWidth >=\n    720',
      'constraints.maxWidth\n    >= 720',
      'constraints.maxWidth >= 720e3',
      '720e3 > constraints.maxWidth',
      '600 < MediaQuery.of(\n    context).size.width',
      '600 < MediaQuery.of(\n  context,\n)\n    .size\n    .width',
      '400 < f(\n  (a).b).width',
      '600 < MediaQuery.of( (context)).size.width',
    ]) {
      expect(_fixedSize.hasMatch(fixed), isTrue, reason: fixed);
    }
    expect(_fixedSize.hasMatch('borderRadius: FHRadius.small'), isFalse);
    expect(_fixedSize.hasMatch('size.width >= FHWindow.medium'), isFalse);
    expect(_fixedSize.hasMatch('FHWindow.medium <= size.width'), isFalse);
    expect(_fixedSize.hasMatch('if (0 < tofu) return size.width;'), isFalse);
    for (final own in ['fontSize: 12', 'fontSize: small ? 11 : 13', 'FontWeight.w500', 'FontWeight.w600']) {
      expect(_ownText.hasMatch(own), isTrue, reason: own);
    }
    for (final shared in ['FontWeight.bold', 'FontWeight.normal', 'textTheme.bodySmall']) {
      expect(_ownText.hasMatch(shared), isFalse, reason: shared);
    }
    expect(_ownField.hasMatch('border: const OutlineInputBorder()'), isTrue);
    expect(_ownField.hasMatch('child: DropdownButton<String>('), isTrue);
    expect(_ownField.hasMatch('child: FHDropdownButton<String>('), isFalse);
    expect(_ownField.hasMatch('child: DropdownButtonFormField<String>('), isFalse);
    expect(_oldThemeName.hasMatch('Theme.of(context).primaryColor'), isTrue);
    expect(_oldThemeName.hasMatch('Theme.of(context).colorScheme.primary'), isFalse);
  });

  test('a long chain of calls over many lines is checked quickly', () {
    // each more line used to take four times as long: these took seconds
    final chain = '0 < tofu${'.foo(\n  )' * 12}';
    final time = Stopwatch()..start();
    expect(_fixedSize.hasMatch(chain), isFalse);
    expect(_fixedSize.hasMatch('$chain.width'), isTrue);
    expect(time.elapsed, lessThan(const Duration(seconds: 1)));
  });

  test('what is found over two lines is said to be on its first, and a comment is not looked at', () {
    expect(_find(_fixedSize, 'a;\n// size.width > 400\nmaxWidth >=\n  720;\n'),
        [(line: 3, found: 'maxWidth >=\n  720')]);
  });

  test('an exception allows only the number it names', () {
    expect(_isAllowed('maxWidth >= 720', 'maxWidth >= 720'), isTrue);
    expect(_isAllowed('maxWidth >= 720', 'maxWidth >= 720.0'), isTrue);
    expect(_isAllowed('maxWidth >= 720', 'maxWidth >=\n  720'), isTrue);
    expect(_isAllowed('maxWidth >= 720', 'maxWidth >= 7200'), isFalse);
    expect(_isAllowed('maxWidth >= 720', 'maxWidth >= 720.5'), isFalse);
    expect(_isAllowed('maxWidth >= 720', 'maxWidth >= 720.05'), isFalse);
    expect(_isAllowed('720 <= box.maxWidth', '720.0 <= box.maxWidth'), isTrue);
    expect(_isAllowed('720 <= box.maxWidth', '720.5 <= box.maxWidth'), isFalse);
    for (final large in ['720e3', '720.0e3']) {
      expect(_find(_fixedSize, 'maxWidth >= $large').where((m) => _isAllowed('maxWidth >= 720', m.found)), isEmpty,
          reason: large);
    }
    expect(_isAllowed('Colors.white|Colors.black87', 'Colors.black87'), isTrue);
    expect(_isAllowed('Colors.white|Colors.black87', 'Colors.white70'), isFalse);
  });
}
