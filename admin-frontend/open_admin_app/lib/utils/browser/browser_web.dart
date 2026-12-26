import 'dart:js_interop';

import 'package:web/web.dart' as web;

/// Sends the browser to [url], replacing the app.
void navigateTo(String url) {
  web.window.location.href = url;
}

/// Opens [url] in the browser window (tab) named [windowName].
void openWindow(String url, String windowName) {
  web.window.open(url, windowName);
}

/// The path of the page the browser is on, if there is a browser.
String? get locationPathname => web.window.location.pathname;

/// The origin of the page the browser is on, if there is a browser.
String? get locationOrigin => web.window.location.origin;

/// The page's base URL (from its `<base>` tag, else its own URL), if there is a browser.
String? get documentBaseUri => web.document.baseURI;

/// Sets (or, given null, removes) an attribute of the page's root element, if there is a browser.
void setRootAttribute(String name, String? value) {
  final root = web.document.documentElement;
  if (value == null) {
    root?.removeAttribute(name);
  } else {
    root?.setAttribute(name, value);
  }
}

/// Loads the page again from the server.
void reloadPage() {
  web.window.location.reload();
}

/// A value kept for this browser tab until it is closed, if there is a browser and it lets us.
String? sessionValue(String key) {
  try {
    return web.window.sessionStorage.getItem(key);
  } catch (_) {
    return null; // the browser is set to refuse storage
  }
}

/// Keeps a value for this browser tab until it is closed, if there is a browser and it lets us.
void setSessionValue(String key, String value) {
  try {
    web.window.sessionStorage.setItem(key, value);
  } catch (_) {
    // the browser is set to refuse storage
  }
}

@JS('Intl.DateTimeFormat')
extension type _DateTimeFormat._(JSObject _) implements JSObject {
  external _DateTimeFormat();
  external _ResolvedOptions resolvedOptions();
}

extension type _ResolvedOptions._(JSObject _) implements JSObject {
  external String? get timeZone;
}

/// The browser's time zone, such as Asia/Bangkok, if there is a browser and it says.
String? get timeZone => _DateTimeFormat().resolvedOptions().timeZone;
