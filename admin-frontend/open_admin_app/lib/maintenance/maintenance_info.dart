import 'dart:convert';

import 'package:dio/dio.dart';

///
/// This class gets created and put in the stream in MRBloc if we get a response back from the server
/// indicating there is a pending maintenance event or an active maintenance event
///
class MaintenanceInfo {
  final String? message;
  final DateTime? start;
  final DateTime? end;

  bool isValid() {
    return message != null && start != null && end != null;
  }

  bool isActive() {
    final now = DateTime.now();
    return start != null && end != null && start!.isBefore(now) && end!.isAfter(now);
  }

  const MaintenanceInfo({this.message, this.start, this.end});

  /// The x-maintenance-* headers the server adds to every response while a maintenance window is announced.
  /// Returns null if they are missing or incomplete, which means there is no maintenance to tell the user about.
  static MaintenanceInfo? fromHeaders(Headers headers) {
    final endStr = headers.value('x-maintenance-end');
    if (endStr == null) return null;

    final info = MaintenanceInfo(
      message: headers.value('x-maintenance-message'),
      start: DateTime.tryParse(headers.value('x-maintenance-start') ?? ''),
      end: DateTime.tryParse(endStr),
    );

    return info.isValid() ? info : null;
  }

  /// The maintenance an error response starts: only the maintenance responder's 503 with a Retry-After does. Its
  /// body is the message, and a fresh copy of it is put back so the caller can still read it. The body of any other
  /// error is not touched: it is a stream that can only be read once, and the caller needs it (the error message, or
  /// the first-run setup check's 404).
  static Future<MaintenanceInfo?> startedBy(Response response,
      DateTime? Function(List<String> retryAfter) parseRetryAfter) async {
    final retryAfter = response.headers['retry-after'];
    if (response.statusCode != 503 ||
        retryAfter == null ||
        retryAfter.isEmpty) {
      return null;
    }

    String? message;
    final data = response.data;
    if (data is ResponseBody) {
      try {
        message = await utf8.decodeStream(data.stream);
      } catch (e) {
        message = null;
      }
      response.data = ResponseBody.fromString(message ?? '', 503,
          headers: data.headers, statusMessage: data.statusMessage);
    }

    return MaintenanceInfo(message: message, end: parseRetryAfter(retryAfter));
  }

  // equality lets the bloc only push to its streams when the maintenance state actually changes
  @override
  bool operator ==(Object other) =>
      other is MaintenanceInfo &&
      other.message == message &&
      other.start == start &&
      other.end == end;

  @override
  int get hashCode => Object.hash(message, start, end);

  /// The active maintenance state after a successful (2xx) response that carried [announced] (null if it had no
  /// maintenance headers), when [current] is the active state before it.
  ///
  /// A successful response means the server is operating, so it never puts the Admin app into maintenance, even
  /// inside the announced window: only the Maintenance Responder's 503 does that. So if the window starts before the
  /// Admin traffic is routed to the Maintenance Responder, the Admin app keeps working (with the banner) until it is.
  ///
  /// Once in maintenance (from a 503), a successful response inside the announced window keeps it there, so the
  /// overlay stays stable; the recovery check takes the app out. A successful response outside the window, or without
  /// the headers, ends it.
  static MaintenanceInfo? activeAfterSuccess(MaintenanceInfo? announced, MaintenanceInfo? current) {
    if (current == null) return null;
    return (announced != null && announced.isActive()) ? current : null;
  }
}
