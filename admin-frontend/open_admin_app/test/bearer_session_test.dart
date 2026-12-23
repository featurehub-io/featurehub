import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/api/bearer_session.dart';

void main() {
  test('signing in, out, or in as someone else is a new session', () {
    final s = BearerSession();
    final start = s.session;
    s.tokenSet('ling');
    expect(s.session, isNot(start));
    final signedIn = s.session;
    s.tokenSet(null);
    expect(s.session, isNot(signedIn));
    final signedOut = s.session;
    s.tokenSet('orm');
    expect(s.session, isNot(signedOut));
  });

  test('setting the same token again, as recovering from maintenance does, is the same session', () {
    final s = BearerSession()..tokenSet('ling');
    final signedIn = s.session;
    s.tokenSet('ling');
    expect(s.session, signedIn);
  });

  test('clearing a token that was never set is the same session', () {
    final s = BearerSession();
    final start = s.session;
    s.tokenSet(null);
    expect(s.session, start);
  });
}
