// StreamValley reaches client_api.dart, which only compiles for the web (under the VM universal_html's own Text and
// Response clash with Flutter's and Dio's), so run with: flutter test --platform chrome test/stream_valley_test.dart
@TestOn('browser')
library;

import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/person_state.dart';
import 'package:open_admin_app/common/stream_valley.dart';

// Shared preferences are deliberately not available here: on start up the stored application often isn't known, so
// switching portfolio has to pick an application itself.

// the fakes answer through noSuchMethod, so they don't depend on the generated methods' optional parameters
class FakePortfolioApi implements PortfolioServiceApi {
  final List<Portfolio> portfolios;

  FakePortfolioApi(this.portfolios);

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #findPortfolios) {
      return Future.value(portfolios);
    }
    return super.noSuchMethod(invocation);
  }
}

class FakeApplicationApi implements ApplicationServiceApi {
  final Map<String, Completer<Application>> requests = {};

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #getApplication) {
      final appId = invocation.positionalArguments.first as String;
      return requests.putIfAbsent(appId, () => Completer<Application>()).future;
    }
    if (invocation.memberName == #findApplications) {
      return Future.value(<Application>[]);
    }
    return super.noSuchMethod(invocation);
  }
}

Application app(String id) =>
    Application(id: id, name: 'app-$id', version: 1, portfolioId: 'p');

void main() {
  late StreamValley valley;
  late FakeApplicationApi applications;

  StreamValley makeValley(List<Portfolio> portfolios) {
    final v = StreamValley(PersonState());
    applications = FakeApplicationApi();
    v.applicationServiceApi = applications;
    v.portfolioServiceApi = FakePortfolioApi(portfolios);
    return v;
  }

  test(
      'switching to a portfolio whose applications have no environments selects its first application, '
      'and does not keep the last portfolio\'s service accounts', () async {
    final portfolio = Portfolio(
        id: 'orm', name: 'Ormkorn', version: 1, applications: [app('juad')]);
    valley = makeValley([portfolio]);
    valley.currentPortfolioServiceAccounts = [
      ServiceAccount(id: 'sa', name: 'from-the-ling-portfolio')
    ];
    final accounts = <List<ServiceAccount>>[];
    final sub = valley.currentPortfolioServiceAccountsStream.listen(accounts.add);

    await valley.loadPortfolios();
    await pumpEventQueue();
    applications.requests['juad']!.complete(app('juad'));
    await pumpEventQueue();

    expect(valley.currentPortfolioId, 'orm');
    expect(valley.currentAppId, 'juad');
    expect(accounts.last, isEmpty);
    await sub.cancel();
  });

  test('a slow response for an application switched away from does not replace the one switched to',
      () async {
    valley = makeValley([]);

    valley.currentAppId = 'tofu';
    valley.currentAppId = 'char-siu';
    applications.requests['char-siu']!.complete(app('char-siu'));
    await pumpEventQueue();
    applications.requests['tofu']!.complete(app('tofu'));
    await pumpEventQueue();

    expect(valley.currentAppId, 'char-siu');
  });

  test('switching back to the shown application while another loads keeps the shown one', () async {
    valley = makeValley([]);

    valley.currentAppId = 'tofu';
    applications.requests['tofu']!.complete(app('tofu'));
    await pumpEventQueue();

    valley.currentAppId = 'char-siu';
    valley.currentAppId = 'tofu';
    applications.requests['char-siu']!.complete(app('char-siu'));
    await pumpEventQueue();

    expect(valley.currentAppId, 'tofu');
  });
}
