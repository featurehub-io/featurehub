abstract class AbstractWebInterface {
  Uri? originUri;

  String homeUrl(bool overrideOrigin);

  void setOrigin() {}

  void authenticateViaProvider(String redirectUrl);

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
  static bool isSafeRedirect(String? url) {
    if (url == null) return false;
    final uri = Uri.tryParse(url.trim());
    return uri != null && (uri.scheme == 'https' || uri.scheme == 'http') && uri.host.isNotEmpty;
  }
}
