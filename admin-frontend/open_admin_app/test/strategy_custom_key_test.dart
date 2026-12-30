import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/gestures.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_outline_button.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/matchers.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editor_provider.dart';

typedef C = RolloutStrategyAttributeConditional;
typedef T = RolloutStrategyFieldType;
typedef W = StrategyAttributeWellKnownNames;

final l10n = AppLocalizationsEn();

final wellKnownLabels = {
  W.country: l10n.wellKnownCountry,
  W.device: l10n.wellKnownDevice,
  W.platform: l10n.wellKnownPlatform,
  W.version: l10n.wellKnownVersion,
  W.userkey: l10n.wellKnownUserKey,
};

class _Saves extends StrategyEditorProvider {
  final List<EditingRolloutStrategy> saved = [];

  /// what the server says is wrong with the rule, if anything
  RolloutStrategyViolationType? refusal;

  @override
  Future<RolloutStrategyValidationResponse?> validateStrategy(EditingRolloutStrategy rs) async =>
      RolloutStrategyValidationResponse(customStategyViolations: [
        if (refusal != null)
          CustomRolloutStrategyViolation(
              strategy: RolloutStrategy(id: rs.id, name: 'kwong pastry'),
              violations: [RolloutStrategyViolation(violation: refusal!, id: rs.attributes.first.id)])
      ], sharedStrategyViolations: [], violations: []);

  @override
  Future<bool> updateStrategy(EditingRolloutStrategy rs) async {
    saved.add(rs);
    return true;
  }
}

late _Saves _provider;
late StrategyEditorBloc bloc;

EditingRolloutStrategyAttribute get rule => bloc.currentAttributes.first;

/// Opens the editor, on a route of its own so that it can close, with one custom rule.
Future<void> _open(WidgetTester tester,
    {String? key, T? type, C? conditional, List<dynamic> values = const []}) async {
  tester.view.physicalSize = const Size(1440, 1600);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);

  _provider = _Saves();
  bloc = StrategyEditorBloc(
      EditingRolloutStrategy(id: 'orm', saved: false, name: 'kwong pastry', attributes: [
        EditingRolloutStrategyAttribute(
            id: 'ling', fieldName: key, type: type, conditional: conditional, values: [...values])
      ]),
      _provider);

  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Builder(
        builder: (context) => TextButton(
            onPressed: () => Navigator.push(
                context,
                MaterialPageRoute(
                    builder: (_) => Scaffold(
                          body: BlocProvider.builder(
                            creator: (c, b) => bloc,
                            builder: (c, b) => StrategyEditingWidget(bloc: b, editable: true),
                          ),
                        ))),
            child: const Text('open'))),
  ));
  await tester.tap(find.text('open'));
  await tester.pumpAndSettle();
}

final keyField = find.widgetWithText(TextFormField, l10n.customKey);
final typeDropdown = find.byType(DropdownButton<T>);
final conditionDropdown = find.byType(DropdownButton<C>);
final editor = find.byType(StrategyEditingWidget);

/// Types [text] as someone does, a character at a time with the page drawn in between. The field has to stay.
Future<void> _type(WidgetTester tester, String text) async {
  await tester.showKeyboard(keyField);
  for (var end = 1; end <= text.length; end++) {
    tester.testTextInput.enterText(text.substring(0, end));
    await tester.pumpAndSettle();
    expect(keyField, findsOneWidget, reason: 'the field went after "${text.substring(0, end)}"');
  }
}

/// Clicks with a mouse that is held down for a moment, so the page is drawn between the press and the release.
Future<void> _click(WidgetTester tester, Finder what, {PointerDeviceKind kind = PointerDeviceKind.mouse}) async {
  final mouse = await tester.startGesture(tester.getCenter(what), kind: kind);
  await tester.pump(const Duration(milliseconds: 50));
  await tester.pump(const Duration(milliseconds: 50));
  await mouse.up();
  await tester.pumpAndSettle();
}

List<C?> _conditions(WidgetTester tester) =>
    tester.widget<DropdownButton<C>>(conditionDropdown).items!.map((i) => i.value).toList();

/// The test font is wider than the real one, so the row of "add rule" buttons overflows with it: overflow is all that is
/// ignored, any other error still fails the test.
void testEditor(String description, Future<void> Function(WidgetTester) body) {
  testWidgets(description, (tester) async {
    final original = FlutterError.onError;
    FlutterError.onError = (details) {
      if (!details.exceptionAsString().contains('overflowed')) {
        original?.call(details);
      }
    };
    try {
      await body(tester);
    } finally {
      FlutterError.onError = original;
    }
  });
}

void main() {
  for (final key in ['country_code', 'device-owner', 'versions', 'session', 'session_id']) {
    testEditor('$key can be typed as a custom key', (tester) async {
      await _open(tester);
      await _type(tester, key);
      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await tester.pumpAndSettle();

      expect(tester.widget<TextFormField>(keyField).controller!.text, key);
      expect(rule.fieldName, key);
      expect(rule.wellKnown, isNull);
      expect(tester.widget<DropdownButton<T>>(typeDropdown).onChanged, isNotNull);
    });
  }

  for (final MapEntry(key: wellKnown, value: label) in wellKnownLabels.entries) {
    testEditor('leaving the field with ${wellKnown.name} in it gives what its button gives', (tester) async {
      await _open(tester);
      await _type(tester, wellKnown.name!);
      expect(find.text(label), findsNothing);
      await tester.sendKeyEvent(LogicalKeyboardKey.tab);
      await tester.pumpAndSettle();

      expect(keyField, findsNothing);
      expect(find.text(label), findsOneWidget);
      final (type, conditions) = (rule.type, _conditions(tester));
      final button = find.widgetWithText(FHOutlineButton, '+ ${wellKnown.name}'.toUpperCase());
      expect(button, findsNothing,
          reason: 'there is one of these rules now');

      bloc.deleteAttribute(rule);
      await tester.pumpAndSettle();
      await tester.tap(button);
      await tester.pumpAndSettle();
      expect(type, rule.type);
      expect(conditions, _conditions(tester));
    });
  }

  for (final (how, leave) in [
    ('Enter', (WidgetTester tester) => tester.testTextInput.receiveAction(TextInputAction.next)),
    ('Tab', (WidgetTester tester) => tester.sendKeyEvent(LogicalKeyboardKey.tab)),
  ]) {
    testEditor('$how goes from a well-known name to its condition', (tester) async {
      await _open(tester);
      await _type(tester, 'country');
      await leave(tester);
      await tester.pumpAndSettle();

      expect(find.text(l10n.wellKnownCountry), findsOneWidget);
      expect(tester.widget<DropdownButton<C>>(conditionDropdown).focusNode!.hasPrimaryFocus, isTrue);
    });

    testEditor('$how goes from a custom key to its type', (tester) async {
      await _open(tester);
      await _type(tester, 'chago');
      await leave(tester);
      await tester.pumpAndSettle();

      expect(tester.widget<DropdownButton<T>>(typeDropdown).focusNode!.hasPrimaryFocus, isTrue);
    });
  }

  for (final kind in [PointerDeviceKind.mouse, PointerDeviceKind.touch]) {
    group('leaving a well-known name with a ${kind.name} for', () {
      testEditor('the type: it is there, and is the one the rule has', (tester) async {
        await _open(tester);
        await _type(tester, 'version');
        final before = tester.getRect(typeDropdown);
        await _click(tester, typeDropdown, kind: kind);

        expect(find.text(l10n.wellKnownVersion), findsOneWidget);
        expect(tester.getRect(typeDropdown), before);
        final type = tester.widget<DropdownButton<T>>(typeDropdown);
        expect((type.value, type.onChanged), (T.SEMANTIC_VERSION, null));
        expect(find.text('number'), findsNothing, reason: 'no menu of types is left open');
      });

      testEditor('the condition: its menu has the conditions of the rule', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING);
        await _type(tester, 'country');
        await _click(tester, conditionDropdown, kind: kind);

        expect(find.text('regex'), findsNothing);
        await tester.tap(find.text('equals').last);
        await tester.pumpAndSettle();
        expect((rule.wellKnown, rule.conditional), (W.country, C.EQUALS));
      });

      testEditor('another rule: it is added', (tester) async {
        await _open(tester);
        await _type(tester, 'country');
        await _click(tester, find.widgetWithText(FHOutlineButton, '+ DEVICE'), kind: kind);

        expect(bloc.currentAttributes.map((a) => a.fieldName), ['country', 'device']);
      });

      testEditor('deleting the rule: it goes', (tester) async {
        await _open(tester);
        await _type(tester, 'country');
        await _click(tester, find.byTooltip(l10n.deleteRule), kind: kind);

        expect(bloc.currentAttributes, isEmpty);
      });

      testEditor('adding a value: it is added', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS);
        await tester.enterText(find.widgetWithText(TextFormField, l10n.customValues), 'thailand');
        await _type(tester, 'country');
        await _click(tester, find.byTooltip(l10n.addValue), kind: kind);
        bloc.settleKeys(); // a touch leaves the field only when something else takes the focus
        await tester.pumpAndSettle();

        expect(rule.wellKnown, W.country);
        expect(rule.values, ['thailand']);
        expect(find.widgetWithText(Chip, 'Thailand'), findsOneWidget);
      });

      testEditor('removing a value: that one goes', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['tofu', 'thailand']);
        await _type(tester, 'country');
        await _click(
            tester,
            find.descendant(of: find.widgetWithText(Chip, 'tofu'), matching: find.byIcon(Icons.cancel)),
            kind: kind);

        expect(rule.values, ['thailand']);
      });

      testEditor('Save: the rule is saved', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['thailand']);
        await _type(tester, 'country');
        await _click(tester, find.byType(FHFlatButton), kind: kind);

        final saved = _provider.saved.single.attributes.single;
        expect((saved.fieldName, saved.type, saved.conditional), ('country', T.STRING, C.EQUALS));
        expect(saved.values, ['thailand']);
        expect(editor, findsNothing);
      });

      testEditor('Cancel: it closes, saving nothing', (tester) async {
        await _open(tester);
        await _type(tester, 'country');
        await _click(tester, find.byType(FHFlatButtonTransparent), kind: kind);

        expect(editor, findsNothing);
        expect(_provider.saved, isEmpty);
      });
    });
  }

  testEditor('a screen reader opening the types from the field leaves no menu of them open', (tester) async {
    final handle = tester.ensureSemantics();
    await _open(tester);
    await _type(tester, 'country');
    // it presses the control without a pointer, and before the focus has moved
    tester.semantics.tap(find.semantics.byLabel(l10n.selectValueType).first);
    await tester.pumpAndSettle();

    expect(find.text(l10n.wellKnownCountry), findsOneWidget);
    expect(find.text('number'), findsNothing);
    handle.dispose();
  });

  testEditor('saving while still in the field saves what leaving it first does', (tester) async {
    await _open(tester, key: 'chago', type: T.DATE, conditional: C.EQUALS, values: ['1.2.0']);
    await _type(tester, 'version');
    expect(rule.type, T.DATE, reason: 'they have not left the field');
    tester.widget<FHFlatButton>(find.byType(FHFlatButton)).onPressed();
    await tester.pumpAndSettle();

    final saved = _provider.saved.single.attributes.single;
    expect((saved.type, saved.conditional), (T.SEMANTIC_VERSION, C.EQUALS));
    expect(saved.values, ['1.2.0']);
  });

  testEditor('saving a well-known name with nothing else says what is missing, which can be given', (tester) async {
    await _open(tester);
    await _type(tester, 'device');
    await _click(tester, find.byType(FHFlatButton));

    expect(_provider.saved, isEmpty);
    expect(find.text(l10n.strategyAttrMissingConditional), findsOneWidget);
    expect(rule.type, T.STRING);
    expect(defineMatchers(T.STRING, W.device), _conditions(tester));
  });

  testEditor('values the rule can\'t have are kept and shown, and are not saved', (tester) async {
    await _open(tester, key: 'chago', type: T.STRING, conditional: C.REGEX, values: ['tofu', 'thailand']);
    await _type(tester, 'country');
    await _click(tester, find.text(l10n.splitStrategyNameExample));

    expect(rule.values, ['tofu', 'thailand']);
    expect(rule.conditional, isNull, reason: 'a country rule has no regular expressions');
    expect(find.widgetWithText(Chip, 'tofu'), findsOneWidget);
    expect(find.widgetWithText(Chip, 'Thailand'), findsOneWidget);

    await _click(tester, conditionDropdown);
    await tester.tap(find.text('equals').last);
    await tester.pumpAndSettle();
    await _click(tester, find.byType(FHFlatButton));
    expect(_provider.saved, isEmpty);
    expect(find.text(l10n.strategyAttrInvalidWellKnownEnum), findsOneWidget);

    tester.widget<Chip>(find.widgetWithText(Chip, 'tofu')).onDeleted!();
    await tester.pumpAndSettle();
    await _click(tester, find.byType(FHFlatButton));
    expect(_provider.saved.single.attributes.single.values, ['thailand']);
  });

  testEditor('numbers become text for a user key', (tester) async {
    await _open(tester, key: 'chago', type: T.NUMBER, conditional: C.EQUALS, values: [5.5]);
    await _type(tester, 'userkey');
    await _click(tester, find.byType(FHFlatButton));

    final saved = _provider.saved.single.attributes.single;
    expect(saved.type, T.STRING);
    expect(saved.values, ['5.5']);
  });

  testEditor('a value typed but not added is kept when its field goes', (tester) async {
    await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS);
    await tester.enterText(find.widgetWithText(TextFormField, l10n.customValues), 'tofu');
    await _type(tester, 'country');
    await tester.testTextInput.receiveAction(TextInputAction.next);
    await tester.pumpAndSettle();

    expect(find.widgetWithText(Chip, 'tofu'), findsOneWidget);
  });

  group('a value typed but not added is saved by', () {
    final valueField = find.byWidgetPredicate((w) =>
        w is TextField && w.decoration?.helperText != null && w.decoration!.helperText != l10n.customKeyExample &&
        w.decoration!.helperText != l10n.splitStrategyNameExample);

    Future<void> enterInName(WidgetTester tester) async {
      await tester.showKeyboard(find.widgetWithText(TextFormField, l10n.splitStrategyName));
      await tester.testTextInput.receiveAction(TextInputAction.done);
      await tester.pumpAndSettle();
    }

    for (final (how, save) in <(String, Future<void> Function(WidgetTester))>[
      ('a mouse', (tester) => _click(tester, find.byType(FHFlatButton))),
      ('a touch', (tester) => _click(tester, find.byType(FHFlatButton), kind: PointerDeviceKind.touch)),
      ('Enter in the name', enterInName),
    ]) {
      testEditor('$how, straight from a key that is a well-known name', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['thailand']);
        await tester.enterText(valueField, 'vietnam');
        await _type(tester, 'country');
        await save(tester);

        expect(_provider.saved.single.attributes.single.values, ['thailand', 'vietnam']);
      });

      for (final (key, type, text, values) in <(String, T, String, List<dynamic>)>[
        ('chago', T.STRING, 'tofu, char-siu', ['tofu', 'char-siu']),
        ('chago', T.NUMBER, '5.5', [5.5]),
        ('chago', T.SEMANTIC_VERSION, '1.2.0', ['1.2.0']),
        ('chago', T.DATE, '2026-12-29', ['2026-12-29']),
        ('chago', T.DATETIME, '2026-12-29T09:00:00Z', ['2026-12-29T09:00:00Z']),
        ('chago', T.IP_ADDRESS, '10.0.0.0/8', ['10.0.0.0/8']),
        ('userkey', T.STRING, 'orm', ['orm']),
        ('version', T.SEMANTIC_VERSION, '1.2.0', ['1.2.0']),
      ]) {
        testEditor('$how, for a $key rule of type $type', (tester) async {
          await _open(tester, key: key, type: type, conditional: C.EQUALS);
          await tester.enterText(valueField, text);
          await save(tester);

          expect(_provider.saved.single.attributes.single.values, values);
        });
      }

      testEditor('$how, unless it isn\'t a number, which is said and stays to be corrected', (tester) async {
        await _open(tester, key: 'chago', type: T.NUMBER, conditional: C.EQUALS);
        await tester.enterText(valueField, '5.5, tofu');
        await save(tester);

        expect(_provider.saved, isEmpty);
        expect(find.text(l10n.strategyAttrValNotNumber), findsOneWidget);
        expect(rule.values, [5.5]);
        expect(tester.widget<TextField>(valueField).controller!.text, 'tofu');

        await tester.enterText(valueField, '6.5');
        await save(tester);
        expect(_provider.saved.single.attributes.single.values, [5.5, 6.5]);
      });
    }

    testEditor('nothing when the rule can\'t have it: it is shown among the values', (tester) async {
      await _open(tester, key: 'chago', type: T.NUMBER, conditional: C.EQUALS);
      await tester.enterText(valueField, 'tofu');
      await _type(tester, 'country');
      await _click(tester, find.byType(FHFlatButton));

      expect(_provider.saved, isEmpty);
      expect(find.widgetWithText(Chip, 'tofu'), findsOneWidget);
      expect(find.text(l10n.strategyAttrInvalidWellKnownEnum), findsOneWidget);
    });

    testEditor('nothing when the server refuses it: it is a value now, not text as well', (tester) async {
      await _open(tester, key: 'version', type: T.SEMANTIC_VERSION, conditional: C.EQUALS);
      _provider.refusal = RolloutStrategyViolationType.attrValNotSemanticVersion;
      await tester.enterText(valueField, '1.2');
      await _click(tester, find.byType(FHFlatButton));

      expect(_provider.saved, isEmpty);
      expect(find.text(l10n.strategyAttrValNotSemanticVersion), findsOneWidget);
      expect(find.widgetWithText(Chip, '1.2'), findsOneWidget);
      expect(tester.widget<TextField>(valueField).controller!.text, isEmpty);
    });
  });

  group('changing the type', () {
    Future<void> changeType(WidgetTester tester, String type) async {
      await _click(tester, typeDropdown);
      await tester.tap(find.text(type).last);
      await tester.pumpAndSettle();
    }

    Future<void> choose(WidgetTester tester, Finder dropdown, String choice) async {
      await _click(tester, dropdown);
      await tester.tap(find.text(choice).last);
      await tester.pumpAndSettle();
    }

    final booleanDropdown = find.byType(DropdownButton<String>);

    /// the values someone can see: the one chosen for a boolean, and the chips
    List<String> shown(WidgetTester tester) => [
          for (final d in tester.widgetList<DropdownButton<String>>(booleanDropdown))
            if (d.value != null) d.value!,
          for (final c in tester.widgetList<Chip>(find.byType(Chip))) (c.label as Text).data!.toLowerCase(),
        ];

    Future<void> remove(WidgetTester tester, String value) async {
      tester.widget<Chip>(find.widgetWithText(Chip, value)).onDeleted!();
      await tester.pumpAndSettle();
    }

    for (final (from, before, to, after) in <(T, List<dynamic>, String, List<dynamic>)>[
      (T.NUMBER, [5.5], 'string', ['5.5']),
      (T.STRING, ['7', '5.5'], 'number', [7, 5.5]),
      (T.STRING, ['7', '7.0'], 'number', [7]),
      (T.STRING, ['TRUE'], 'boolean', ['true']),
      (T.BOOLEAN, [true], 'string', ['true']),
      (T.STRING, ['2026-12-29'], 'date', ['2026-12-29']),
    ]) {
      testEditor('from $from to $to keeps the values that fit: $before', (tester) async {
        await _open(tester, key: 'chago', type: from, conditional: C.EQUALS, values: before);
        await changeType(tester, to);
        await choose(tester, conditionDropdown, 'equals');
        await _click(tester, find.byType(FHFlatButton));

        expect(_provider.saved.single.attributes.single.values, after);
      });
    }

    for (final (from, before, to, message) in <(T, List<dynamic>, String, String)>[
      (T.NUMBER, [5.5], 'boolean', l10n.strategyAttrInvalidWellKnownEnum),
      (T.STRING, ['tofu'], 'boolean', l10n.strategyAttrInvalidWellKnownEnum),
      (T.STRING, ['tofu'], 'number', l10n.strategyAttrValNotNumber),
      (T.BOOLEAN, ['true'], 'number', l10n.strategyAttrValNotNumber),
    ]) {
      testEditor('from $from to $to shows a value that doesn\'t fit, and doesn\'t save it: $before', (tester) async {
        await _open(tester, key: 'chago', type: from, conditional: C.EQUALS, values: before);
        await changeType(tester, to);
        await choose(tester, conditionDropdown, 'equals');
        await _click(tester, find.byType(FHFlatButton));

        expect(_provider.saved, isEmpty);
        expect(shown(tester), ['${before.single}']);
        expect(find.text(message), findsOneWidget);

        await remove(tester, '${before.single}');
        if (to == 'boolean') {
          await choose(tester, booleanDropdown, 'false');
        } else {
          await tester.enterText(find.widgetWithText(TextFormField, l10n.numbers), '7');
        }
        await _click(tester, find.byType(FHFlatButton));
        expect(_provider.saved.single.attributes.single.values, to == 'boolean' ? ['false'] : [7]);
      });
    }

    for (final (how, keep) in <(String, Future<void> Function(WidgetTester))>[
      ('removing the other', (tester) => remove(tester, 'false')),
      ('choosing the other', (tester) => choose(tester, booleanDropdown, 'false')),
    ]) {
      testEditor('to boolean with both true and false says it can have one, and $how saves one', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['true', 'false']);
        await changeType(tester, 'boolean');
        await choose(tester, conditionDropdown, 'equals');
        await _click(tester, find.byType(FHFlatButton));

        expect(_provider.saved, isEmpty);
        expect(shown(tester), ['true', 'false']);
        expect(find.text(l10n.strategyAttrBooleanBothValues), findsOneWidget);

        await keep(tester);
        await _click(tester, find.byType(FHFlatButton));
        expect(_provider.saved.single.attributes.single.values, [how.startsWith('removing') ? 'true' : 'false']);
      });
    }

    testEditor('a boolean rule saved with both, through the API, is left with the one chosen', (tester) async {
      await _open(tester, key: 'chago', type: T.BOOLEAN, conditional: C.EQUALS, values: [true, false]);
      await _click(tester, find.byType(FHFlatButton));
      expect(_provider.saved, isEmpty);
      expect(find.text(l10n.strategyAttrBooleanBothValues), findsOneWidget);

      await choose(tester, booleanDropdown, 'false');
      expect(shown(tester), ['false']);
      await _click(tester, find.byType(FHFlatButton));
      expect(_provider.saved.single.attributes.single.values, ['false']);
    });

    testEditor('to boolean with both and another value has them all sorted out before it is saved', (tester) async {
      await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['true', 'tofu', 'false']);
      await changeType(tester, 'boolean');
      await choose(tester, conditionDropdown, 'equals');
      await _click(tester, find.byType(FHFlatButton));
      expect(find.text(l10n.strategyAttrInvalidWellKnownEnum), findsOneWidget);

      await remove(tester, 'tofu');
      await _click(tester, find.byType(FHFlatButton));
      expect(_provider.saved, isEmpty);
      expect(find.text(l10n.strategyAttrBooleanBothValues), findsOneWidget);
    });

    testEditor('to boolean shows text that was typed but not added', (tester) async {
      await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS);
      await tester.enterText(find.widgetWithText(TextFormField, l10n.customValues), 'vietnam');
      await changeType(tester, 'boolean');
      expect(shown(tester), ['vietnam']);

      await _type(tester, 'country');
      await _click(tester, find.text(l10n.splitStrategyNameExample));
      expect(rule.wellKnown, W.country);
      expect(shown(tester), ['vietnam']);
    });

    testEditor('choosing a boolean replaces the one chosen, and leaves the others shown', (tester) async {
      await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['tofu', 'true']);
      await changeType(tester, 'boolean');
      expect(shown(tester), ['true', 'tofu']);
      await choose(tester, booleanDropdown, 'false');
      expect(shown(tester), ['false', 'tofu']);
      expect(rule.values, unorderedEquals(['false', 'tofu']));
    });

    testEditor('and the key, whatever the order, saves exactly what is shown', (tester) async {
      await _open(tester, key: 'chago', type: T.STRING, conditional: C.REGEX, values: ['5.5', 'tofu', 'true']);
      await tester.enterText(find.widgetWithText(TextFormField, l10n.customValues), 'orm');

      for (final type in ['number', 'boolean', 'string', 'date', 'ip address', 'number', 'semantic version', 'boolean']) {
        await changeType(tester, type);
        await choose(tester, conditionDropdown, 'equals');
        expect(shown(tester), unorderedEquals([for (final v in rule.values) '$v']), reason: 'as a $type');
        final before = _provider.saved.length;
        if (['number', 'boolean'].contains(type)) {
          await _click(tester, find.byType(FHFlatButton));
          expect(_provider.saved.length, before, reason: 'a $type can\'t be tofu');
        }
      }

      await _type(tester, 'platform');
      await _click(tester, find.text(l10n.splitStrategyNameExample));
      expect(shown(tester), unorderedEquals(['5.5', 'tofu', 'true', 'orm']));
      for (final value in ['5.5', 'tofu', 'true', 'orm']) {
        await _click(tester, find.byType(FHFlatButton));
        expect(_provider.saved, isEmpty, reason: '$value is still there');
        await remove(tester, value);
      }
      expect(rule.typedValues, isEmpty);
      await choose(tester, find.byType(DropdownButton<dynamic>), 'ios');
      expect(shown(tester), ['ios']);
      await _click(tester, find.byType(FHFlatButton));
      expect(_provider.saved.single.attributes.single.values, ['ios']);
    });
  });

  group('with the regex condition', () {
    final valueField = find.widgetWithText(TextFormField, l10n.customValues);
    const pattern = r'^kwong[,;]pastry$';

    Future<void> choose(WidgetTester tester, String condition) async {
      await _click(tester, conditionDropdown);
      await tester.tap(find.text(condition).last);
      await tester.pumpAndSettle();
    }

    for (final text in [pattern, 'ling.*, orm.*', 'o{1,3}rm', 'o,3}', ',']) {
      testEditor('what is typed is one pattern: $text', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.REGEX);
        await tester.enterText(valueField, text);
        await _click(tester, find.byTooltip(l10n.addValue));
        expect(rule.values, [text]);

        await tester.enterText(valueField, '^uni,\$');
        await _click(tester, find.byTooltip(l10n.addValue));
        expect(find.widgetWithText(Chip, text), findsOneWidget);
        expect(rule.values, [text, '^uni,\$']);
      });
    }

    testEditor('text that was not added is saved as one pattern, without the spaces around it', (tester) async {
      await _open(tester, key: 'chago', type: T.STRING, conditional: C.REGEX, values: ['ling, orm']);
      await tester.enterText(valueField, '  $pattern ');
      await _click(tester, find.byType(FHFlatButton));

      expect(_provider.saved.single.attributes.single.values, ['ling, orm', pattern]);
    });

    testEditor('an empty pattern is not added', (tester) async {
      await _open(tester, key: 'chago', type: T.STRING, conditional: C.REGEX);
      await tester.enterText(valueField, '   ');
      await _click(tester, find.byTooltip(l10n.addValue));
      expect(rule.values, isEmpty);
    });

    for (final byAdd in [true, false]) {
      final how = byAdd ? 'adding' : 'saving';
      Future<List<dynamic>> finish(WidgetTester tester) async {
        await _click(tester, byAdd ? find.byTooltip(l10n.addValue) : find.byType(FHFlatButton));
        return byAdd ? rule.values : _provider.saved.single.attributes.single.values;
      }

      testEditor('text typed for another condition is one pattern when $how', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['tofu', 'char-siu']);
        await tester.enterText(valueField, 'ling, orm');
        await choose(tester, 'regex');

        expect(await finish(tester), ['tofu', 'char-siu', 'ling, orm']);
      });

      testEditor('text typed for it is several values for another condition when $how', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.REGEX, values: [pattern]);
        await tester.enterText(valueField, 'ling, orm');
        await choose(tester, 'equals');

        expect(await finish(tester), [pattern, 'ling', 'orm']);
      });
    }

    for (final key in ['country', 'device', 'platform']) {
      testEditor('text still in the field stays one value when the rule becomes $key', (tester) async {
        await _open(tester, key: 'chago', type: T.STRING, conditional: C.REGEX);
        await tester.enterText(valueField, 'ling, orm');
        await _type(tester, key);
        await tester.testTextInput.receiveAction(TextInputAction.next);
        await tester.pumpAndSettle();

        expect(rule.values, ['ling, orm']);
        expect(find.byType(Chip), findsOneWidget);
      });
    }

    testEditor('the hint says to add patterns one at a time, all of it to be seen, and only then', (tester) async {
      await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS);
      final hint = find.textContaining('one at a time');
      expect(hint, findsNothing);
      expect(find.text(l10n.customValuesExample), findsOneWidget);

      await choose(tester, 'regex');
      expect(hint, findsOneWidget);
      expect(find.textContaining(r'^[a-z]{2,5}$'), findsOneWidget);
      expect(find.text(l10n.customValuesExample), findsNothing);
      final drawn = tester.renderObject<RenderParagraph>(find.descendant(of: hint, matching: find.byType(RichText)));
      expect(drawn.didExceedMaxLines, isFalse, reason: 'the hint is cut short');
    });

    testEditor('the hint is there for a user key too', (tester) async {
      await _open(tester, key: 'userkey', type: T.STRING, conditional: C.REGEX);
      expect(find.textContaining('one at a time'), findsOneWidget);
    });
  });

  testEditor('going to another window and back doesn\'t end the typing', (tester) async {
    await _open(tester);
    await _type(tester, 'country');
    for (final state in [AppLifecycleState.inactive, AppLifecycleState.resumed]) {
      tester.binding.handleAppLifecycleStateChanged(state);
      await tester.pumpAndSettle();
      expect(keyField, findsOneWidget);
    }
    await _type(tester, 'country_code');
    expect(rule.fieldName, 'country_code');
  });

  testEditor('choosing another type clears the condition that is saved, as well as the one shown', (tester) async {
    await _open(tester, key: 'chago', type: T.STRING, conditional: C.EQUALS, values: ['5']);
    await _click(tester, typeDropdown);
    await tester.tap(find.text('semantic version').last);
    await tester.pumpAndSettle();
    await _click(tester, find.byType(FHFlatButton));

    expect(_provider.saved, isEmpty);
    expect(find.text(l10n.strategyAttrMissingConditional), findsOneWidget);
  });

  test('a platform saved through the API that is not in the list can still be saved', () {
    final attribute = RolloutStrategyAttribute(
            id: 'ling', fieldName: 'platform', type: T.STRING, conditional: C.EQUALS, values: ['kwong-os']);
    expect(EditingRolloutStrategyAttribute.fromRolloutStrategyAttribute(attribute).violations(), isEmpty);
  });
}
