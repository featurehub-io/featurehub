import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations_en.dart';
import 'package:open_admin_app/widgets/strategyeditor/editing_rollout_strategy.dart';
import 'package:open_admin_app/widgets/strategyeditor/individual_strategy_bloc.dart';
import 'package:open_admin_app/widgets/strategyeditor/matchers.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editing_widget.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_editor_provider.dart';
import 'package:open_admin_app/widgets/strategyeditor/strategy_never_matches_icon.dart';

typedef C = RolloutStrategyAttributeConditional;
typedef T = RolloutStrategyFieldType;

final l10n = AppLocalizationsEn();

class _FakeProvider extends StrategyEditorProvider {
  final RolloutStrategyValidationResponse? response;
  int validations = 0;

  _FakeProvider(this.response);

  @override
  Future<RolloutStrategyValidationResponse?> validateStrategy(
      EditingRolloutStrategy rs) async {
    validations++;
    return response;
  }

  @override
  Future<void> updateStrategy(EditingRolloutStrategy rs) async {}
}

RolloutStrategyValidationResponse _response(
        {List<CustomRolloutStrategyViolation> custom = const []}) =>
    RolloutStrategyValidationResponse(
        customStategyViolations: custom,
        sharedStrategyViolations: [],
        violations: []);

RolloutStrategyAttribute _rule(T type, C conditional, List values) =>
    RolloutStrategyAttribute(
        id: 'ling',
        fieldName: 'kwong',
        type: type,
        conditional: conditional,
        values: values);

EditingRolloutStrategy _saved(RolloutStrategyAttribute rule) =>
    RolloutStrategy(id: 'orm', name: 'kwong pastry', attributes: [rule])
        .toEditing();

Future<void> _show(WidgetTester tester, EditingRolloutStrategy strategy,
    StrategyEditorProvider provider) async {
  tester.view.physicalSize = const Size(2400, 1600);
  tester.view.devicePixelRatio = 1.0;
  addTearDown(tester.view.reset);

  await tester.pumpWidget(MaterialApp(
    localizationsDelegates: AppLocalizations.localizationsDelegates,
    supportedLocales: AppLocalizations.supportedLocales,
    home: Scaffold(
      body: BlocProvider.builder(
        creator: (c, b) => StrategyEditorBloc(strategy, provider),
        builder: (c, b) => StrategyEditingWidget(bloc: b, editable: true),
      ),
    ),
  ));
  await tester.pumpAndSettle();
}

/// The editor lays itself out at a fixed width that the test font overflows;
/// overflow is all that is ignored, any other error still fails the test.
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
  group('local validation', () {
    test('a rule whose condition never matches its type is a violation', () {
      final strategy = _saved(_rule(T.NUMBER, C.INCLUDES, [5]));
      expect(strategy.violations().map((v) => v.violation),
          contains(RolloutStrategyViolationType.attrConditionalNeverMatches));
      expect(strategy.violations().first.id, 'ling');
    });

    test('a rule that can match is not', () {
      expect(_saved(_rule(T.NUMBER, C.GREATER, [5])).violations(), isEmpty);
    });

    test('a strategy with a rule that never matches is detected', () {
      expect(
          strategyHasRuleThatNeverMatches([
            _rule(T.STRING, C.EQUALS, ['chago']),
            _rule(T.BOOLEAN, C.INCLUDES, [true])
          ]),
          isTrue);
      expect(
          strategyHasRuleThatNeverMatches([
            _rule(T.IP_ADDRESS, C.INCLUDES, ['10.0.0.0/8'])
          ]),
          isFalse);
      expect(strategyHasRuleThatNeverMatches(null), isFalse);
    });

    test('dates and date-times are offered every string conditional', () {
      expect(defineMatchers(T.DATE, null), defineMatchers(T.STRING, null));
      expect(defineMatchers(T.DATETIME, null), defineMatchers(T.STRING, null));
    });
  });

  group('opening a saved strategy', () {
    testEditor(
        'one with a rule that never matches says why it cannot be updated',
        (tester) async {
      final provider = _FakeProvider(_response());
      await _show(tester, _saved(_rule(T.NUMBER, C.INCLUDES, [5])), provider);

      expect(find.text(l10n.strategySavedInvalid), findsOneWidget);
      expect(
          find.text(l10n.strategyAttrConditionalNeverMatches), findsOneWidget);
      expect(provider.validations, 0, reason: 'local validation found it');
    });

    testEditor('one the server no longer accepts says why it cannot be updated',
        (tester) async {
      final provider = _FakeProvider(_response(custom: [
        CustomRolloutStrategyViolation(
            strategy: RolloutStrategy(id: 'orm', name: 'kwong pastry'),
            violations: [
              RolloutStrategyViolation(
                  violation:
                      RolloutStrategyViolationType.attrValNotSemanticVersion,
                  id: 'ling')
            ])
      ]));
      await _show(tester, _saved(_rule(T.SEMANTIC_VERSION, C.EQUALS, ['2.0'])),
          provider);

      expect(provider.validations, 1);
      expect(find.text(l10n.strategySavedInvalid), findsOneWidget);
      expect(find.text(l10n.strategyAttrValNotSemanticVersion), findsOneWidget);
    });

    testEditor('a valid one shows no warning', (tester) async {
      final provider = _FakeProvider(_response());
      await _show(tester, _saved(_rule(T.NUMBER, C.GREATER, [5])), provider);

      expect(provider.validations, 1);
      expect(find.text(l10n.strategySavedInvalid), findsNothing);
    });

    testEditor('a new strategy is not checked until it is saved',
        (tester) async {
      final provider = _FakeProvider(_response());
      await _show(
          tester, EditingRolloutStrategy.newStrategy(name: 'fwend'), provider);

      expect(provider.validations, 0);
      expect(find.text(l10n.strategySavedInvalid), findsNothing);
    });
  });

  group('strategy lists', () {
    Widget wrap(Widget child) => MaterialApp(
          localizationsDelegates: AppLocalizations.localizationsDelegates,
          supportedLocales: AppLocalizations.supportedLocales,
          home: Scaffold(body: Center(child: child)),
        );

    testWidgets('warn about a strategy that can no longer be updated',
        (tester) async {
      await tester.pumpWidget(wrap(StrategyNeverMatchesIcon(attributes: [
        _rule(T.BOOLEAN, C.EXCLUDES, [true])
      ])));

      expect(find.byIcon(Icons.warning_amber_rounded), findsOneWidget);
      expect(find.byTooltip(l10n.strategyInvalidCantUpdate), findsOneWidget);
    });

    testWidgets('show nothing for a valid strategy', (tester) async {
      await tester.pumpWidget(wrap(StrategyNeverMatchesIcon(attributes: [
        _rule(T.BOOLEAN, C.EQUALS, [true])
      ])));

      expect(find.byIcon(Icons.warning_amber_rounded), findsNothing);
    });
  });
}
