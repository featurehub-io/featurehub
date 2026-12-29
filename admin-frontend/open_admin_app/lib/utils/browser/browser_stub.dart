/// Sends the browser to [url], replacing the app.
void navigateTo(String url) {}

/// Opens [url] in the browser window (tab) named [windowName].
void openWindow(String url, String windowName) {}

/// The path of the page the browser is on, if there is a browser.
String? get locationPathname => null;

/// The origin of the page the browser is on, if there is a browser.
String? get locationOrigin => null;

/// The page's base URL (from its `<base>` tag, else its own URL), if there is a browser.
String? get documentBaseUri => null;

/// Sets (or, given null, removes) an attribute of the page's root element, if there is a browser.
void setRootAttribute(String name, String? value) {}

/// Loads the page again from the server.
void reloadPage() {}

/// A value kept for this browser tab until it is closed, if there is a browser and it lets us.
String? sessionValue(String key) => null;

/// Keeps a value for this browser tab until it is closed, if there is a browser and it lets us.
void setSessionValue(String key, String value) {}

/// The browser's time zone, such as Asia/Bangkok, if there is a browser and it says.
String? get timeZone => null;
