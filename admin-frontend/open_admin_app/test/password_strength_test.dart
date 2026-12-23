import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/utils/password_strength.dart';

// The deferred download itself only happens in the JavaScript build: on the VM these run on, loading always succeeds
// at once. So the tests of loading give the checker a download of their own.
void main() {
  test('scores weak and strong passwords', () async {
    expect(await passwordStrength('orm'), 0);
    expect(await passwordStrength('lingling'), lessThan(2));
    expect(await passwordStrength('kwong pastry, omu&co and always wonder at chago'), 4);
  });

  test('nothing typed has no score', () async {
    expect(await passwordStrength(''), isNull);
  });

  test('a failed download gives no score, and the next password tries again', () async {
    var downloads = 0;
    final checker = PasswordStrengthChecker(load: () async {
      if (++downloads == 1) {
        throw Exception('keep silent');
      }
      await PasswordStrengthChecker.loadZxcvbn();
    });

    expect(await checker.score('orm'), isNull);
    expect(await checker.score('orm'), 0);
    expect(downloads, 2);
  });

  test('passwords typed while it downloads wait for the one download', () async {
    var downloads = 0;
    final downloaded = Completer<void>();
    final checker = PasswordStrengthChecker(load: () async {
      downloads++;
      await downloaded.future;
      await PasswordStrengthChecker.loadZxcvbn();
    });

    final scores = [checker.score('o'), checker.score('or'), checker.score('orm')];
    downloaded.complete();

    expect(await Future.wait(scores), [0, 0, 0]);
    expect(await checker.score('ormkorn'), isNotNull);
    expect(downloads, 1);
  });
}
