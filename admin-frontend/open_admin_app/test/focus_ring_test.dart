import 'dart:io';
import 'dart:math';
import 'dart:ui' as ui;

import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/dynamic-theme/fh_dynamic_theme.dart';
import 'package:shared_preferences/shared_preferences.dart';

// Someone using a keyboard can always see where they are, and can get to everything that can be clicked

double _contrast(Color a, Color b) {
  final la = a.computeLuminance(), lb = b.computeLuminance();
  return (max(la, lb) + 0.05) / (min(la, lb) + 0.05);
}

void main() {
  final page = GlobalKey();

  Future<void> show(WidgetTester tester, Widget child, {Brightness brightness = Brightness.light}) async {
    SharedPreferences.setMockInitialValues({'isDark': brightness == Brightness.dark});
    await tester.pumpWidget(RepaintBoundary(
      key: page,
      child: DynamicTheme(
        data: (b) => b == Brightness.light ? myTheme : darkTheme,
        themedWidgetBuilder: (context, theme) => MaterialApp(
          debugShowCheckedModeBanner: false,
          theme: theme,
          home: Scaffold(body: Center(child: child)),
        ),
      ),
    ));
    await tester.pumpAndSettle();
  }

  /// the colours along a line going out to the left of [finder], from its edge
  Future<List<Color>> outside(WidgetTester tester, Finder finder) async {
    final box = tester.getRect(finder);
    return (await tester.runAsync(() async {
      final boundary = page.currentContext!.findRenderObject()! as RenderRepaintBoundary;
      final image = await boundary.toImage();
      final pixels = (await image.toByteData(format: ui.ImageByteFormat.rawRgba))!;
      Color at(int x, int y) {
        final i = (y * image.width + x) * 4;
        return Color.fromARGB(255, pixels.getUint8(i), pixels.getUint8(i + 1), pixels.getUint8(i + 2));
      }

      return [for (var out = 1; out <= 4; out++) at(box.left.round() - out, box.center.dy.round())];
    }))!;
  }

  Future<bool> hasRing(WidgetTester tester, Finder finder, ColorScheme scheme) async =>
      (await outside(tester, finder)).any((c) => _contrast(c, scheme.surface) >= 3);

  for (final (brightness, theme) in [(Brightness.light, myTheme), (Brightness.dark, darkTheme)]) {
    final controls = <String, Widget>{
      'a filled button': FilledButton(
          style: FilledButton.styleFrom(tapTargetSize: MaterialTapTargetSize.shrinkWrap),
          onPressed: () {},
          child: const Text('Tofu')),
      'a text button': TextButton(
          style: TextButton.styleFrom(tapTargetSize: MaterialTapTargetSize.shrinkWrap),
          onPressed: () {},
          child: const Text('Tofu')),
      'an icon button': IconButton(
          style: IconButton.styleFrom(tapTargetSize: MaterialTapTargetSize.shrinkWrap),
          onPressed: () {},
          icon: const Icon(Icons.add)),
      'something of our own': SizedBox(width: 80, height: 40, child: InkWell(onTap: () {})),
    };
    for (final MapEntry(key: what, value: control) in controls.entries) {
      testWidgets('$what has a ring round it in the ${brightness.name} theme once Tab reaches it', (tester) async {
        await show(tester, control, brightness: brightness);
        final it = find.byWidget(control);
        expect(await hasRing(tester, it, theme.colorScheme), isFalse);

        await tester.sendKeyEvent(LogicalKeyboardKey.tab);
        await tester.pumpAndSettle();
        expect(await hasRing(tester, it, theme.colorScheme), isTrue);
      });
    }

    test('one of the two colours of the ring stands out from anything in the ${brightness.name} theme', () {
      final scheme = theme.colorScheme;
      final colours = theme.extension<FHColors>()!;
      for (final behind in [
        scheme.surface, scheme.surfaceContainerLow, scheme.surfaceContainer, scheme.surfaceContainerHigh,
        scheme.surfaceContainerHighest, scheme.primary, scheme.primaryContainer, scheme.secondaryContainer,
        scheme.error, scheme.errorContainer, scheme.inverseSurface, colours.success, colours.warning,
      ]) {
        expect(max(_contrast(scheme.onSurface, behind), _contrast(scheme.surface, behind)), greaterThanOrEqualTo(3.0),
            reason: '$behind');
      }
    });
  }

  testWidgets('the ring goes at a click, and comes back with the next key', (tester) async {
    final button = FilledButton(
        style: FilledButton.styleFrom(tapTargetSize: MaterialTapTargetSize.shrinkWrap),
        onPressed: () {},
        child: const Text('Char siu'));
    await show(tester, button);
    await tester.sendKeyEvent(LogicalKeyboardKey.tab);
    await tester.pumpAndSettle();
    expect(await hasRing(tester, find.byWidget(button), myTheme.colorScheme), isTrue);

    await tester.tapAt(const Offset(5, 5));
    await tester.pumpAndSettle();
    expect(await hasRing(tester, find.byWidget(button), myTheme.colorScheme), isFalse);

    await tester.sendKeyEvent(LogicalKeyboardKey.shiftLeft);
    await tester.pumpAndSettle();
    expect(await hasRing(tester, find.byWidget(button), myTheme.colorScheme), isTrue);
  });

  testWidgets('the ring follows what it is round as it scrolls, and goes with it', (tester) async {
    final scroll = ScrollController();
    addTearDown(scroll.dispose);
    final button = SizedBox(width: 80, height: 40, child: InkWell(onTap: () {}));
    await show(
        tester,
        SizedBox(
          height: 300,
          child: SingleChildScrollView(
            controller: scroll,
            child: Padding(padding: const EdgeInsets.fromLTRB(20, 100, 20, 800), child: button),
          ),
        ));
    await tester.sendKeyEvent(LogicalKeyboardKey.tab);
    await tester.pumpAndSettle();
    expect(await hasRing(tester, find.byWidget(button), myTheme.colorScheme), isTrue);

    scroll.jumpTo(60);
    await tester.pumpAndSettle();
    expect(await hasRing(tester, find.byWidget(button), myTheme.colorScheme), isTrue);

    scroll.jumpTo(130);
    await tester.pumpAndSettle();
    expect(await hasRing(tester, find.byWidget(button), myTheme.colorScheme), isFalse);
  });

  testWidgets('a text field has no ring, as it has a border and a cursor', (tester) async {
    const field = SizedBox(width: 200, child: TextField(autofocus: true));
    await show(tester, field);
    await tester.sendKeyEvent(LogicalKeyboardKey.shiftLeft);
    await tester.pumpAndSettle();
    expect(await hasRing(tester, find.byWidget(field), myTheme.colorScheme), isFalse);
  });

  test('nothing that can be clicked is kept from the keyboard', () {
    // each file that may, and why
    const allowed = {
      'lib/widgets/scheduled-rollouts/rollout_match.dart': 'the radio button in it takes the focus',
      'lib/widgets/systemconfig/mcp/mcp_system_config_widget.dart': 'the radio button in it takes the focus',
      'lib/widgets/features/cell-view/value_cell.dart': 'the value above it does the same, and takes the focus',
      'lib/widgets/copy-strategies/copy_search.dart': 'only listens for the focus leaving: the field takes it',
      'lib/widgets/features/feature-data-table/filter_menu.dart': 'closes what is open, as Escape does',
      'lib/widgets/common/fh_error.dart': 'closes what is open, as Escape and its button do',
    };
    final rule = RegExp(r'canRequestFocus:\s*false|\bGestureDetector\(');
    final found = {
      for (final file in Directory('lib').listSync(recursive: true).whereType<File>())
        if (file.path.endsWith('.dart') && rule.hasMatch(file.readAsStringSync())) file.path.replaceAll(r'\', '/'),
    };
    expect(found, allowed.keys.toSet(),
        reason: 'use an InkWell or a button, which Tab reaches, or say here why the keyboard has another way');
  });
}
