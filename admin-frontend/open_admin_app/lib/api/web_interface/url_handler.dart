import 'package:logging/logging.dart';

final _log = Logger('AbstractWebInterface');

abstract class AbstractWebInterface {
  Uri? originUri;

  String homeUrl(bool overrideOrigin);

  void setOrigin() {}

  /// Sends the browser to the identity provider's sign-in page. Returns false, and goes nowhere, when the address
  /// is refused by [isSafeRedirect].
  bool authenticateViaProvider(String redirectUrl);

  /// What to tell someone when a sign-in address is refused: it can be refused for more than not being https
  /// (a javascript: address, a relative address, no host), so it doesn't say why.
  static const refusedSignInMessage =
      'The server gave a sign-in address that is not an allowed sign-in address. Check the identity provider configuration.';

  static var bearerToken = 'bearer-token';

  String? getStoredAuthToken();

  void setStoredAuthToken(String token);

  void clearStoredAuthToken();

  /// The cookie that keeps the bearer token across reloads. It is read by this app's JavaScript so it can't be
  /// HttpOnly, but it is only sent by the browser with same-site requests (SameSite=Lax), and only over https when
  /// the page was loaded over https (Secure).
  static String bearerTokenCookie(String token, {required bool secure}) {
    return '$bearerToken=$token; path=/; SameSite=Lax${secure ? '; Secure' : ''}';
  }

  /// Expires the bearer token cookie. The path must match the one it was set with.
  static String expiredBearerTokenCookie({required bool secure}) {
    return '$bearerToken=; expires=Thu, 01 Jan 1970 00:00:00 UTC; path=/; SameSite=Lax${secure ? '; Secure' : ''}';
  }

  /// The bearer token from a document.cookie string, if there is one.
  static String? bearerTokenFrom(String? cookies) {
    if (cookies == null) return null;

    final prefix = '$bearerToken=';
    for (final cookie in cookies.split(';')) {
      final trimmed = cookie.trim();
      if (trimmed.startsWith(prefix)) {
        final token = trimmed.substring(prefix.length);
        if (token.isNotEmpty) return token;
      }
    }

    return null;
  }

  /// Whether the browser may be sent to this URL: the server gives us these (an identity provider's login page, for
  /// example), and we never navigate to anything but an absolute http or https one (no javascript:, data: and so on).
  /// From a page loaded over https only https is allowed, so a misconfigured provider can't downgrade the sign-in.
  /// A refused URL is logged, so a misconfigured provider can be diagnosed.
  static bool isSafeRedirect(String? url, {bool fromSecurePage = false}) {
    if (url == null) return false;
    final uri = Uri.tryParse(url.trim());
    final safe = uri != null &&
        uri.host.isNotEmpty &&
        (uri.scheme == 'https' || (uri.scheme == 'http' && !fromSecurePage));
    if (!safe) {
      _log.warning('refusing to redirect to "$url": only absolute https urls'
          '${fromSecurePage ? '' : ' (or http ones)'} are followed');
    }
    return safe;
  }

  /// Whether the current page was loaded over https.
  static bool get pageIsSecure => Uri.base.scheme == 'https';
}
