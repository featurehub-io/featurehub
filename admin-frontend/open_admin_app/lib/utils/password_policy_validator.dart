import 'dart:convert';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:openapi_dart_common/openapi.dart';

/// The policy applied when the server has not told us what it is (an old backend, or the setup
/// call failed). These must stay in step with the defaults in the backend's PasswordPolicy - it is
/// better to validate against stale-but-reasonable rules than against nothing, and the server
/// revalidates regardless.
PasswordPolicy get defaultPasswordPolicy => PasswordPolicy(
      minLength: 8,
      maxLength: 40,
      requireUppercase: true,
      requireLowercase: true,
      requireNumeric: true,
      requireSymbol: false,
    );

/// Returns every rule [password] fails, in the same order the rules are presented to the user.
/// Empty means it passes.
///
/// This mirrors the server's validator (PasswordPolicy.java): whitespace around the password is stored with it, so
/// it counts toward the maximum length, but it doesn't help meet any other rule.
List<PasswordPolicyRule> validatePassword(
    String? password, PasswordPolicy? policy) {
  final p = policy ?? defaultPasswordPolicy;
  final stored = password ?? '';
  final runes = _trimmed(stored.runes.toList());

  final violations = <PasswordPolicyRule>[];

  if (runes.length < p.minLength) {
    violations.add(PasswordPolicyRule.MIN_LENGTH);
  }

  // in UTF-16 units, as the server counts it
  if (stored.length > p.maxLength) {
    violations.add(PasswordPolicyRule.MAX_LENGTH);
  }

  if (p.requireUppercase && !runes.any(_isUppercase)) {
    violations.add(PasswordPolicyRule.REQUIRE_UPPERCASE);
  }

  if (p.requireLowercase && !runes.any(_isLowercase)) {
    violations.add(PasswordPolicyRule.REQUIRE_LOWERCASE);
  }

  if (p.requireNumeric && !runes.any(_isDigit)) {
    violations.add(PasswordPolicyRule.REQUIRE_NUMERIC);
  }

  if (p.requireSymbol && !runes.any((r) => !_isLetter(r) && !_isDigit(r))) {
    violations.add(PasswordPolicyRule.REQUIRE_SYMBOL);
  }

  return violations;
}

/// The rules the active policy actually imposes, in display order, for showing the user what is
/// expected before they start typing.
List<PasswordPolicyRule> activeRules(PasswordPolicy? policy) {
  final p = policy ?? defaultPasswordPolicy;

  return [
    PasswordPolicyRule.MIN_LENGTH,
    if (p.requireUppercase) PasswordPolicyRule.REQUIRE_UPPERCASE,
    if (p.requireLowercase) PasswordPolicyRule.REQUIRE_LOWERCASE,
    if (p.requireNumeric) PasswordPolicyRule.REQUIRE_NUMERIC,
    if (p.requireSymbol) PasswordPolicyRule.REQUIRE_SYMBOL,
  ];
}

/// Localised description of a single rule. The server sends rules as enums precisely so that this
/// text can be translated here.
String describeRule(
    PasswordPolicyRule rule, PasswordPolicy? policy, AppLocalizations l10n) {
  final p = policy ?? defaultPasswordPolicy;

  switch (rule) {
    case PasswordPolicyRule.MIN_LENGTH:
      return l10n.passwordRuleMinLength(p.minLength);
    case PasswordPolicyRule.MAX_LENGTH:
      return l10n.passwordRuleMaxLength(p.maxLength);
    case PasswordPolicyRule.REQUIRE_UPPERCASE:
      return l10n.passwordRuleUppercase;
    case PasswordPolicyRule.REQUIRE_LOWERCASE:
      return l10n.passwordRuleLowercase;
    case PasswordPolicyRule.REQUIRE_NUMERIC:
      return l10n.passwordRuleNumeric;
    case PasswordPolicyRule.REQUIRE_SYMBOL:
      return l10n.passwordRuleSymbol;
  }
}

/// A single line summarising everything wrong with the password, for use as a form field's
/// validator result. Null when the password is acceptable.
String? passwordValidationMessage(
    String? password, PasswordPolicy? policy, AppLocalizations l10n) {
  final violations = validatePassword(password, policy);

  if (violations.isEmpty) return null;

  return violations.map((r) => describeRule(r, policy, l10n)).join('\n');
}

/// [policy] with the lengths the server gave when it rejected a password. They can differ from the policy this page
/// loaded, if the server's was changed since.
PasswordPolicy rejectingPolicy(
    PasswordPolicyViolationReport rejection, PasswordPolicy? policy) {
  final p = policy ?? defaultPasswordPolicy;
  return p.copyWith(
      minLength: rejection.minLength ?? p.minLength,
      maxLength: rejection.maxLength ?? p.maxLength);
}

/// Pulls the violated rules, and the lengths they were checked against, out of a failed API call, or null if [e] was
/// not a password policy rejection. The server sends a PasswordPolicyViolationReport with a 400 on every password-setting
/// endpoint.
PasswordPolicyViolationReport? passwordPolicyRejection(Object e) {
  if (e is! ApiException || e.code != 400 || e.message == null) return null;

  try {
    final report = LocalApiClient.deserialize(
        jsonDecode(e.message!), 'PasswordPolicyViolationReport');

    if (report is PasswordPolicyViolationReport &&
        report.violatedRules.isNotEmpty) {
      return report;
    }
  } catch (_) {
    // a 400 that is not a policy report - some other bad request. Let the caller handle it.
  }

  return null;
}

/// As Java's String.trim(), which the server uses: Dart's own also removes other whitespace, such as a no-break space.
List<int> _trimmed(List<int> runes) {
  final start = runes.indexWhere((r) => r > 0x20);
  if (start < 0) return const [];
  return runes.sublist(start, runes.lastIndexWhere((r) => r > 0x20) + 1);
}

// These are what Java's Character.isUpperCase, isLowerCase, isDigit and isLetter, which the server uses, look at
final _uppercase = RegExp(r'^\p{Uppercase}$', unicode: true);
final _lowercase = RegExp(r'^\p{Lowercase}$', unicode: true);
final _digit = RegExp(r'^\p{Nd}$', unicode: true);
final _letter = RegExp(r'^\p{L}$', unicode: true);

bool _isUppercase(int rune) => _uppercase.hasMatch(String.fromCharCode(rune));

bool _isLowercase(int rune) => _lowercase.hasMatch(String.fromCharCode(rune));

bool _isDigit(int rune) => _digit.hasMatch(String.fromCharCode(rune));

bool _isLetter(int rune) => _letter.hasMatch(String.fromCharCode(rune));
