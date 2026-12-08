import 'dart:async';
import 'dart:convert';
import 'dart:js_interop' as js;
import 'dart:js_interop_unsafe';
import 'package:web/web.dart';

import 'package:logging/logging.dart';

import 'analytics_event.dart';
import 'g4_analytics_service.dart';

final _urlTemplate = Uri.parse('https://www.googletagmanager.com/gtag/js');
const _eventNameParam = 'eventName';

/// The global JS function to submit analytics data.
const _function = 'gtag';

var _logger = Logger("google-tag");

G4AnalyticsService createGoogleAnalytics4Service({
  required String measurementId,
}) =>
    GoogleAnalytics4ServiceWeb(measurementId: measurementId);

/// Submits data to a Google Analytics 4 property using JavaScript.
class GoogleAnalytics4ServiceWeb extends G4AnalyticsService {
  final String measurementId;
  final _readyCompleter = Completer<void>();

  GoogleAnalytics4ServiceWeb({
    required this.measurementId,
  }) : super.create() {
    _loadGoogleJs();
  }

  /// Google's install snippet, minus loading gtag.js. It has to be JavaScript, as gtag.js only accepts the
  /// `arguments` object of a call pushed onto dataLayer. It is constant, so a Content-Security-Policy can allow it by
  /// hash: nothing is ever passed to eval, and no measurement id or event data is ever turned into code.
  static const _gtagStub =
      'window.dataLayer = window.dataLayer || [];'
      'window.$_function = window.$_function || function () { dataLayer.push(arguments); };';

  void _loadGoogleJs() {
    final stub = document.createElement('script') as ScriptElement;
    stub.text = _gtagStub;
    document.head!.append(stub); // an inline script runs as it is added

    _gtag('js', [(js.globalContext['Date'] as js.JSFunction).callAsConstructor<js.JSObject>()]);
    _log('config', [measurementId]);

    final url = _urlTemplate.replace(queryParameters: {'id': measurementId});
    final element = HTMLScriptElement()
      ..async = true
      ..src = url.toString();
    element.addEventListener(
        'load', ((Event _) => _readyCompleter.complete()).toJS);
    document.head!.append(element);
  }

  /// gtag(command, ...arguments), with the arguments as JSON values
  void _log(String command, List<Object?> arguments) {
    _gtag(command, arguments.map((a) => (jsonDecode(jsonEncode(a)) as Object?).jsify()).toList());
  }

  static void _gtag(String command, List<js.JSAny?> arguments) {
    _logger.finer('gtag: $command');
    js.globalContext.callMethodVarArgs(_function.toJS, [command.toJS, ...arguments]);
  }

  @override
  Future<void> sendProtected(AnalyticsEvent event) async {
    await _readyCompleter.future;

    // Google Analytics cannot use event names as a dimension,
    // so also add the event name as a parameter.
    final params = {
      ...defaultEventParameters,
      _eventNameParam: event.name,
      ...event.toJson(),
    };

    _log('event', [event.name, params]);
  }
}
