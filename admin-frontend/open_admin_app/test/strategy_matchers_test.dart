import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/strategyeditor/matchers.dart';

typedef C = RolloutStrategyAttributeConditional;
typedef T = RolloutStrategyFieldType;

void main() {
  group('the strategy editor offers only conditionals that can match', () {
    test('no type is offered a conditional that never matches it', () {
      for (final type in T.values) {
        for (final conditional in defineMatchers(type, null)) {
          expect(conditionalNeverMatches(type, conditional), isFalse,
              reason: '$type offers $conditional, which never matches');
        }
      }
    });

    test('numbers are compared, never treated as strings', () {
      expect(defineMatchers(T.NUMBER, null), [
        C.EQUALS,
        C.NOT_EQUALS,
        C.LESS,
        C.LESS_EQUALS,
        C.GREATER,
        C.GREATER_EQUALS,
      ]);
      for (final c in [
        C.INCLUDES,
        C.EXCLUDES,
        C.STARTS_WITH,
        C.ENDS_WITH,
        C.REGEX
      ]) {
        expect(conditionalNeverMatches(T.NUMBER, c), isTrue, reason: '$c');
      }
    });

    test('booleans are only equal or not equal', () {
      expect(defineMatchers(T.BOOLEAN, null), [C.EQUALS, C.NOT_EQUALS]);
      expect(conditionalNeverMatches(T.BOOLEAN, C.INCLUDES), isTrue);
      expect(conditionalNeverMatches(T.BOOLEAN, C.EXCLUDES), isTrue);
      expect(conditionalNeverMatches(T.BOOLEAN, C.EQUALS), isFalse);
    });

    test('semantic versions and IP addresses have no string conditionals', () {
      for (final type in [T.SEMANTIC_VERSION, T.IP_ADDRESS]) {
        for (final c in [C.STARTS_WITH, C.ENDS_WITH, C.REGEX]) {
          expect(conditionalNeverMatches(type, c), isTrue, reason: '$type $c');
        }
      }
      expect(conditionalNeverMatches(T.IP_ADDRESS, C.GREATER), isTrue);
      expect(conditionalNeverMatches(T.SEMANTIC_VERSION, C.GREATER), isFalse);
    });

    test('strings, dates and date-times can use every conditional', () {
      for (final type in [T.STRING, T.DATE, T.DATETIME]) {
        for (final c in C.values) {
          expect(conditionalNeverMatches(type, c), isFalse, reason: '$type $c');
        }
      }
    });

    test('a rule with no type or no conditional is not flagged', () {
      expect(conditionalNeverMatches(null, C.REGEX), isFalse);
      expect(conditionalNeverMatches(T.NUMBER, null), isFalse);
    });
  });
}
