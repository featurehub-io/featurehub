import 'dart:convert';

import 'package:dio/dio.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/maintenance/maintenance_info.dart';

void main() {
  const message = 'ling and orm are keeping silent between 10:15 and 11:15';
  const start = '2026-11-20T10:15:30.00Z';
  const end = '2026-11-20T11:15:30.00Z';

  Headers headers(Map<String, String> values) =>
      Headers.fromMap(values.map((k, v) => MapEntry(k, [v])));

  test('complete maintenance headers produce maintenance info', () {
    final info = MaintenanceInfo.fromHeaders(headers({
      'x-maintenance-start': start,
      'x-maintenance-end': end,
      'x-maintenance-message': message,
    }));

    expect(info, isNotNull);
    expect(info!.message, message);
    expect(info.start, DateTime.parse(start));
    expect(info.end, DateTime.parse(end));
  });

  test('no maintenance headers produce no maintenance info', () {
    expect(MaintenanceInfo.fromHeaders(headers({'etag': 'kwong-pastry'})), isNull);
  });

  test('incomplete maintenance headers produce no maintenance info', () {
    expect(
        MaintenanceInfo.fromHeaders(
            headers({'x-maintenance-end': end, 'x-maintenance-message': message})),
        isNull);
    expect(
        MaintenanceInfo.fromHeaders(headers({
          'x-maintenance-start': 'always wonder',
          'x-maintenance-end': end,
          'x-maintenance-message': message,
        })),
        isNull);
  });

  test('the same announcement from two servers is equal so streams do not re-emit', () {
    final fromCustomerService = MaintenanceInfo.fromHeaders(headers({
      'x-maintenance-start': start,
      'x-maintenance-end': end,
      'x-maintenance-message': message,
    }));
    final fromManagementRepository = MaintenanceInfo(
        message: message, start: DateTime.parse(start), end: DateTime.parse(end));

    expect(fromCustomerService, fromManagementRepository);
    expect(fromCustomerService.hashCode, fromManagementRepository.hashCode);
    expect(fromCustomerService == MaintenanceInfo(message: 'chago', start: DateTime.parse(start), end: DateTime.parse(end)),
        isFalse);
  });

  group('activeAfterSuccess', () {
    final now = DateTime.now().toUtc();
    final inWindow = MaintenanceInfo(
        message: 'orm is upgrading the database',
        start: now.subtract(const Duration(minutes: 5)),
        end: now.add(const Duration(minutes: 55)));
    final upcoming = MaintenanceInfo(
        message: 'lingling kwong will be back after tofu time',
        start: now.add(const Duration(days: 2)),
        end: now.add(const Duration(days: 2, hours: 1)));
    final finished = MaintenanceInfo(
        message: 'fwend has finished',
        start: now.subtract(const Duration(hours: 2)),
        end: now.subtract(const Duration(hours: 1)));
    // what a maintenance responder 503 produces (from Retry-After)
    final fromResponder = MaintenanceInfo(
        message: 'กรณ์นภัส เศรษฐรัตนพงศ์ is migrating', end: now.add(const Duration(minutes: 55)));

    test('a successful response inside the window does not start maintenance', () {
      expect(MaintenanceInfo.activeAfterSuccess(inWindow, null), isNull);
    });

    test('a successful response before or after the window, or without headers, does not start maintenance', () {
      expect(MaintenanceInfo.activeAfterSuccess(upcoming, null), isNull);
      expect(MaintenanceInfo.activeAfterSuccess(finished, null), isNull);
      expect(MaintenanceInfo.activeAfterSuccess(null, null), isNull);
    });

    test('once in maintenance, a successful response inside the window keeps it', () {
      expect(MaintenanceInfo.activeAfterSuccess(inWindow, fromResponder), same(fromResponder));
    });

    test('once in maintenance, a successful response outside the window or without headers ends it', () {
      expect(MaintenanceInfo.activeAfterSuccess(finished, fromResponder), isNull);
      expect(MaintenanceInfo.activeAfterSuccess(upcoming, fromResponder), isNull);
      expect(MaintenanceInfo.activeAfterSuccess(null, fromResponder), isNull);
    });
  });


  group('an error response', () {
    Response<ResponseBody> errorResponse(int status, String body,
        [Map<String, String> extraHeaders = const {}]) {
      final headers = extraHeaders.map((k, v) => MapEntry(k, [v]));
      return Response<ResponseBody>(
          requestOptions: RequestOptions(path: '/mr-api/setup'),
          statusCode: status,
          headers: Headers.fromMap(headers),
          data: ResponseBody.fromString(body, status, headers: headers));
    }

    Future<String> bodyOf(Response response) =>
        utf8.decodeStream((response.data as ResponseBody).stream);

    DateTime? noEnd(List<String> retryAfter) => null;

    test('that is not maintenance keeps its body for the caller', () async {
      const setupMissing = '{"providers":["oauth2-kwong"]}';
      final response = errorResponse(404, setupMissing);

      expect(await MaintenanceInfo.startedBy(response, noEnd), isNull);
      expect(await bodyOf(response), setupMissing);
    });

    test('a 503 without a Retry-After is not maintenance, and keeps its body',
        () async {
      final response = errorResponse(503, 'chago is busy');

      expect(await MaintenanceInfo.startedBy(response, noEnd), isNull);
      expect(await bodyOf(response), 'chago is busy');
    });

    test('the maintenance 503 starts maintenance, and its body can still be read',
        () async {
      final end = DateTime.utc(2026, 11, 20, 11, 15);
      final response =
          errorResponse(503, message, {'retry-after': '3600'});

      final info = await MaintenanceInfo.startedBy(response, (_) => end);

      expect(info, isNotNull);
      expect(info!.message, message);
      expect(info.end, end);
      expect(await bodyOf(response), message);
    });
  });
}
