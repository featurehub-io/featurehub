import 'package:material_ui/material_ui.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/version-check/version_check_widget.dart';
import 'package:open_admin_app/widgets/version-check/version_compare.dart';
import 'package:releases/api.dart';

class _ReleasesFrom implements ReleaseServiceApi {
  final String latest;

  _ReleasesFrom(this.latest);

  @override
  Future<Releases> getReleases({options}) async =>
      Releases(latest: latest, versions: []);

  @override
  dynamic noSuchMethod(Invocation invocation) => super.noSuchMethod(invocation);
}

Future<void> _pump(WidgetTester tester,
    {required String latest,
    required String running,
    String language = 'en'}) async {
  await tester.pumpWidget(MaterialApp(
      locale: Locale(language),
      localizationsDelegates: AppLocalizations.localizationsDelegates,
      supportedLocales: AppLocalizations.supportedLocales,
      home: Scaffold(
          body: VersionCheckWidget(
              releaseServiceApi: _ReleasesFrom(latest),
              runningVersion: running))));
  await tester.pumpAndSettle();
}

void main() {
  group('versions in order', () {
    // oldest first
    const ordered = [
      '1.11.0',
      '1.12.0-RC',
      '1.12.0-RC1',
      '1.12.0-RC2',
      '1.12.0-RC10',
      '1.12.0',
      '1.12.1-RC',
      '1.13.0',
      '2.0.0-RC1',
      '2.0.0',
    ];

    for (var older = 0; older < ordered.length; older++) {
      for (var newer = older + 1; newer < ordered.length; newer++) {
        test('${ordered[older]} is older than ${ordered[newer]}', () {
          expect(isNewerVersion(ordered[newer], ordered[older]), isTrue);
          expect(isNewerVersion(ordered[older], ordered[newer]), isFalse);
        });
      }
    }

    test('a version is not newer than itself', () {
      for (final version in ordered) {
        expect(isNewerVersion(version, version), isFalse, reason: version);
      }
    });

    test('-RC is -RC0, and RC and a leading v are read in any case', () {
      expect(FeatureHubVersion.tryParse('1.12.0-RC')!.releaseCandidate, 0);
      expect(
          FeatureHubVersion.tryParse('v1.12.0-rc3')!
              .compareTo(FeatureHubVersion.tryParse('1.12.0-RC3')!),
          0);
    });

    test('something that is not a version is never offered an upgrade', () {
      expect(isNewerVersion('1.12.0', 'main'), isFalse);
      expect(isNewerVersion('1.12.0', '1.12'), isFalse);
      expect(isNewerVersion('1.12.0', '1.12.0-SNAPSHOT'), isFalse);
      expect(isNewerVersion('', '1.11.0'), isFalse);
      expect(isNewerVersion(null, '1.11.0'), isFalse);
    });
  });

  group('the header', () {
    testWidgets('offers a newer release', (tester) async {
      await _pump(tester, latest: '1.12.0', running: '1.11.0');
      expect(find.text('New version available v1.12.0'), findsOneWidget);
    });

    testWidgets('offers a newer release in Chinese', (tester) async {
      await _pump(tester, latest: '1.12.0', running: '1.11.0', language: 'zh');
      expect(find.text('有新版本 v1.12.0'), findsOneWidget);
      expect(find.textContaining('New version'), findsNothing);
    });

    testWidgets('offers a release to its own release candidate',
        (tester) async {
      await _pump(tester, latest: '1.12.0', running: '1.12.0-RC1');
      expect(find.text('New version available v1.12.0'), findsOneWidget);
    });

    testWidgets('offers nothing to a release candidate newer than the latest release',
        (tester) async {
      await _pump(tester, latest: '1.11.0', running: '1.12.0-RC');
      expect(find.textContaining('New version available'), findsNothing);
    });

    testWidgets('offers nothing to the latest release', (tester) async {
      await _pump(tester, latest: '1.12.0', running: '1.12.0');
      expect(find.textContaining('New version available'), findsNothing);
    });
  });
}
