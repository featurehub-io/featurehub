import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/api/requests_in_flight.dart';

void main() {
  late Map<String, String?> root;
  late RequestsInFlight requests;

  setUp(() {
    root = {};
    requests = RequestsInFlight(write: (name, value) => root[name] = value);
  });

  test('it starts idle', () {
    expect(root, {'data-fh-requests': '0', 'data-fh-busy': 'false'});
  });

  test('it is busy until every request has finished', () {
    requests.started();
    requests.started();
    expect(root, {'data-fh-requests': '2', 'data-fh-busy': 'true'});
    requests.finished();
    expect(root, {'data-fh-requests': '1', 'data-fh-busy': 'true'});
    requests.finished();
    expect(root, {'data-fh-requests': '0', 'data-fh-busy': 'false'});
  });

  test('a finish reported twice never makes the count negative', () {
    requests.started();
    requests.finished();
    requests.finished();
    expect(requests.count, 0);
    expect(root['data-fh-busy'], 'false');
  });
}
