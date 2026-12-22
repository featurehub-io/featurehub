// zxcvbn's dictionaries are about 0.8MB of the web build, and only the password screens need them, so the library is
// deferred: the JavaScript build downloads it the first time a password is scored.
import 'package:flutter/foundation.dart';
import 'package:logging/logging.dart';
import 'package:zxcvbn/zxcvbn.dart' deferred as zxcvbn;

final _log = Logger('password-strength');

/// Scores [password] from 0 (weak) to 4 (strong), loading zxcvbn first if need be. Null if it could not be scored, as
/// when zxcvbn could not be downloaded (the next call tries again).
Future<double?> passwordStrength(String password) => passwordStrengthChecker.score(password);

@visibleForTesting
PasswordStrengthChecker passwordStrengthChecker = PasswordStrengthChecker();

/// Use [passwordStrength]. This is separate so that a test can stand in for the download, which only the JavaScript
/// build really does.
class PasswordStrengthChecker {
  final Future<void> Function() _load;
  Future<void>? _loading;

  PasswordStrengthChecker({Future<void> Function() load = loadZxcvbn})
      : _load = load;

  static Future<void> loadZxcvbn() => zxcvbn.loadLibrary();

  Future<double?> score(String password) async {
    if (password.isEmpty) return null;
    try {
      await (_loading ??= _load());
    } catch (e) {
      _log.warning('Unable to load the password strength checker', e);
      _loading = null;
      return null;
    }
    try {
      return zxcvbn.Zxcvbn().evaluate(password).score;
    } catch (e) {
      // it throws on some input it can't handle: hide the strength rather than break the page
      _log.warning('Unable to score the password', e);
      return null;
    }
  }
}
