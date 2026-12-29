// StreamValley reaches client_api.dart, which only compiles for the web (under the VM universal_html's own Text and
// Response clash with Flutter's and Dio's), so run with: flutter test --platform chrome test/stream_valley_test.dart
@TestOn('browser')
library;

import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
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
  List<Application> portfolioApps = [];

  // the applications of a portfolio, when they aren't answered straight away
  final Map<String, Completer<List<Application>>> lists = {};

  @override
  dynamic noSuchMethod(Invocation invocation) {
    if (invocation.memberName == #getApplication) {
      final appId = invocation.positionalArguments.first as String;
      return requests.putIfAbsent(appId, () => Completer<Application>()).future;
    }
    if (invocation.memberName == #findApplications) {
      final portfolioId = invocation.positionalArguments.first as String;
      return lists[portfolioId]?.future ?? Future.value(portfolioApps);
    }
    return super.noSuchMethod(invocation);
  }
}

class FakeClient implements ManagementRepositoryClientBloc {
  final errors = <Object?>[];

  @override
  Future<void> dialogError(Object? e, StackTrace? s,
      {String? messageTitle, bool showDetails = true, String messageBody = ''}) async {
    errors.add(e);
  }

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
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
    v.mrClient = FakeClient();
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

  test('an application chosen as soon as its portfolio is switched to is not replaced by the first one', () async {
    valley = makeValley([
      Portfolio(id: 'isaan', name: 'Isaan', version: 1, applications: [app('juad')]),
      Portfolio(id: 'orm', name: 'Ormkorn', version: 1, applications: [app('tofu'), app('uni')]),
    ]);
    await valley.loadPortfolios();
    await pumpEventQueue();
    applications.portfolioApps = [app('tofu'), app('uni')];

    final switched = valley.currentPortfolioIdStream.firstWhere((p) => p == 'orm');
    valley.currentPortfolioId = 'orm';
    await switched;
    valley.currentAppId = 'uni';
    await pumpEventQueue();
    applications.requests['tofu']?.complete(app('tofu'));
    applications.requests['uni']!.complete(app('uni'));
    await pumpEventQueue();

    expect(valley.currentAppId, 'uni');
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

  test('an application that fails to load is told of, unless another has been chosen since', () async {
    valley = makeValley([]);
    final failed = <String>[];
    final sub = valley.applicationLoadFailures.listen(failed.add);

    valley.currentAppId = 'tofu';
    valley.currentAppId = 'char-siu';
    applications.requests['tofu']!.completeError(StateError('kwong'));
    await pumpEventQueue();
    expect(failed, isEmpty);

    applications.requests['char-siu']!.completeError(StateError('kwong'));
    await pumpEventQueue();
    expect(failed, ['char-siu']);
    expect((valley.mrClient as FakeClient).errors, hasLength(1));
    expect(valley.currentAppId, isNull);
    await sub.cancel();
  });

  test('a slow list of the last portfolio\'s applications does not take the new one\'s application away', () async {
    final ling = Portfolio(id: 'ling', name: 'Ling', version: 1, applications: [app('tofu')]);
    final orm = Portfolio(id: 'orm', name: 'Ormkorn', version: 1, applications: [app('juad')]);
    valley = makeValley([ling, orm]);
    applications.lists['ling'] = Completer();
    applications.lists['orm'] = Completer();

    await valley.loadPortfolios();
    await pumpEventQueue();
    final first = valley.currentPortfolioId;
    final (last, next, lastApp, nextApp) =
        first == 'ling' ? ('ling', 'orm', 'tofu', 'juad') : ('orm', 'ling', 'juad', 'tofu');
    valley.currentPortfolioId = next;
    await pumpEventQueue();
    applications.requests[nextApp]!.complete(app(nextApp));
    applications.lists[next]!.complete([app(nextApp)]);
    await pumpEventQueue();
    expect(valley.currentAppId, nextApp);

    applications.lists[last]!.complete([app(lastApp)]);
    applications.requests.putIfAbsent(lastApp, () => Completer());
    if (!applications.requests[lastApp]!.isCompleted) {
      applications.requests[lastApp]!.complete(app(lastApp));
    }
    await pumpEventQueue();

    expect(valley.currentPortfolioId, next);
    expect(valley.currentAppId, nextApp);
    expect((await valley.currentPortfolioApplicationsStream.first).map((a) => a.id), [nextApp]);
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

  group('refreshing the portfolio\'s applications', () {
    final juad = app('juad');
    final tofu = app('tofu');

    Future<void> inOrmkorn() async {
      valley = makeValley([
        Portfolio(id: 'orm', name: 'Ormkorn', version: 1, applications: [juad, tofu])
      ]);
      applications.portfolioApps = [juad, tofu];
      await valley.loadPortfolios();
      await pumpEventQueue();
      applications.requests['juad']!.complete(juad);
      await pumpEventQueue();
      expect(valley.currentAppId, 'juad');
    }

    test('keeps an application that is still loading, rather than picking the first one', () async {
      await inOrmkorn();
      // as a search result in another portfolio does: the portfolio switch clears the application, then the result's
      // is asked for, and the portfolio's list arrives before it
      valley.currentAppId = null;
      valley.currentAppId = 'tofu';
      await valley.getCurrentPortfolioApplications(findApp: (_) async => [juad, tofu]);
      applications.requests['tofu']!.complete(tofu);
      await pumpEventQueue();

      expect(valley.currentAppId, 'tofu');
    });

    test('lists the environments of the application shown, not of one still loading that then fails', () async {
      final juadWithEnvs = Application(id: 'juad', name: 'app-juad', version: 1, portfolioId: 'p',
          environments: [Environment(id: 'khon-kaen', name: 'Khon Kaen', applicationId: 'juad', version: 1)]);
      final tofuWithEnvs = Application(id: 'tofu', name: 'app-tofu', version: 1, portfolioId: 'p',
          environments: [Environment(id: 'isaan', name: 'Isaan', applicationId: 'tofu', version: 1)]);
      await inOrmkorn();
      final listed = <List<String?>>[];
      final sub = valley.currentApplicationEnvironmentsStream.listen((envs) => listed.add(envs.map((e) => e.id).toList()));

      valley.currentAppId = 'tofu';
      await valley.getCurrentPortfolioApplications(findApp: (_) async => [juadWithEnvs, tofuWithEnvs]);
      applications.requests['tofu']!.completeError(StateError('offline'));
      await pumpEventQueue();

      expect(valley.currentAppId, 'juad');
      expect(listed.last, ['khon-kaen']);
      expect(listed, isNot(contains(['isaan'])));
      await sub.cancel();
    });

    test('that fails keeps the applications and the one selected, and says so', () async {
      await inOrmkorn();

      await valley.getCurrentPortfolioApplications(
          findApp: (_) => Future.error(StateError('offline')));
      await pumpEventQueue();

      expect(valley.currentAppId, 'juad');
      expect(valley.currentPortfolioApplications.map((a) => a.id), ['juad', 'tofu']);
      expect((valley.mrClient as FakeClient).errors, hasLength(1));
    });
  });
}
