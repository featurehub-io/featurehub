import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/api/web_interface/url_handler.dart';

void main() {
  group('bearer token cookie', () {
    test('is SameSite=Lax, and Secure only over https', () {
      expect(AbstractWebInterface.bearerTokenCookie('ling-orm', secure: true),
          'bearer-token=ling-orm; path=/; SameSite=Lax; Secure');
      expect(AbstractWebInterface.bearerTokenCookie('ling-orm', secure: false),
          'bearer-token=ling-orm; path=/; SameSite=Lax');
    });

    test('is expired on the same path', () {
      expect(AbstractWebInterface.expiredBearerTokenCookie(secure: true),
          'bearer-token=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/; SameSite=Lax; Secure');
    });

    test('is found among the other cookies', () {
      expect(AbstractWebInterface.bearerTokenFrom('kwong=pastry; bearer-token=ling-orm; tofu=1'), 'ling-orm');
      expect(AbstractWebInterface.bearerTokenFrom('bearer-token=ling-orm'), 'ling-orm');
    });

    test('is not found when it is missing or empty', () {
      expect(AbstractWebInterface.bearerTokenFrom(null), isNull);
      expect(AbstractWebInterface.bearerTokenFrom(''), isNull);
      expect(AbstractWebInterface.bearerTokenFrom('kwong=pastry'), isNull);
      expect(AbstractWebInterface.bearerTokenFrom('bearer-token='), isNull);
      expect(AbstractWebInterface.bearerTokenFrom('xbearer-token=nope'), isNull);
    });

    test('uses the configured cookie name', () {
      final original = AbstractWebInterface.bearerToken;
      try {
        AbstractWebInterface.bearerToken = 'mf-bearer-token';
        expect(AbstractWebInterface.bearerTokenFrom('bearer-token=os; mf-bearer-token=saas'), 'saas');
        expect(AbstractWebInterface.bearerTokenCookie('saas', secure: true), startsWith('mf-bearer-token=saas;'));
      } finally {
        AbstractWebInterface.bearerToken = original;
      }
    });
  });

  group('redirects', () {
    test('only absolute http and https urls are followed', () {
      expect(AbstractWebInterface.isSafeRedirect('https://login.example.com/authorize?state=1'), isTrue);
      expect(AbstractWebInterface.isSafeRedirect('http://localhost:8085/oauth/auth'), isTrue);

      expect(AbstractWebInterface.isSafeRedirect(null), isFalse);
      expect(AbstractWebInterface.isSafeRedirect(''), isFalse);
      expect(AbstractWebInterface.isSafeRedirect('javascript:alert(1)'), isFalse);
      expect(AbstractWebInterface.isSafeRedirect(' JavaScript:alert(1)'), isFalse);
      expect(AbstractWebInterface.isSafeRedirect('data:text/html,hi'), isFalse);
      expect(AbstractWebInterface.isSafeRedirect('/relative/path'), isFalse);
      expect(AbstractWebInterface.isSafeRedirect('https:///no-host'), isFalse);
    });

    test('from an https page only https urls are followed', () {
      expect(AbstractWebInterface.isSafeRedirect('https://login.example.com/authorize', fromSecurePage: true), isTrue);
      expect(AbstractWebInterface.isSafeRedirect('http://login.example.com/authorize', fromSecurePage: true), isFalse);
      expect(AbstractWebInterface.isSafeRedirect('http://login.example.com/authorize', fromSecurePage: false), isTrue);
    });
  });
}
