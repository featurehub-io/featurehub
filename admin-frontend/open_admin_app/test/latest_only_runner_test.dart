import 'dart:async';

import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/utils/latest_only_runner.dart';

void main() {
  late List<String> started;
  late Map<String, Completer<void>> saves;
  late List<Object> errors;
  late LatestOnlyRunner<String> runner;

  setUp(() {
    started = [];
    saves = {};
    errors = [];
    runner = LatestOnlyRunner<String>((value) {
      started.add(value);
      return saves.putIfAbsent(value, () => Completer<void>()).future;
    }, onError: (e, s) => errors.add(e));
  });

  test(
      'a second click while a save runs waits for it, and only the latest waiting value is saved',
      () async {
    runner.run('ling');
    runner.run('orm');
    final done = runner.run('kwong');
    await pumpEventQueue();

    expect(started, ['ling'],
        reason: 'nothing else starts while the first save runs');
    expect(runner.hasPending, isTrue);

    saves['ling']!.complete();
    await pumpEventQueue();
    expect(started, ['ling', 'kwong'],
        reason: 'orm was replaced by kwong before it could start');

    saves['kwong']!.complete();
    await done;
    expect(started, ['ling', 'kwong']);
    expect(runner.hasPending, isFalse);
  });

  test('a failed save is reported, and the next one still runs', () async {
    runner.run('chago');
    final done = runner.run('fiona');
    await pumpEventQueue();

    saves['chago']!.completeError(StateError('uni'));
    await pumpEventQueue();
    saves['fiona']!.complete();
    await done;

    expect(started, ['chago', 'fiona']);
    expect(errors.single, isA<StateError>());
  });

  test('once idle, a new value runs straight away', () async {
    final first = runner.run('tofu');
    saves['tofu']!.complete();
    await first;

    runner.run('juad');
    await pumpEventQueue();
    expect(started, ['tofu', 'juad']);
  });

  group('one queue per key', () {
    late List<String> keyedStarted;
    late Map<String, Completer<void>> keyedSaves;
    late KeyedLatestOnlyRunner<String, String> keyed;

    setUp(() {
      keyedStarted = [];
      keyedSaves = {};
      keyed = KeyedLatestOnlyRunner<String, String>((key, value) {
        keyedStarted.add('$key:$value');
        return keyedSaves
            .putIfAbsent('$key:$value', () => Completer<void>())
            .future;
      }, onError: (e, s) => errors.add(e));
    });

    test(
        'a value waiting for one key is kept, and saved for that key, when another key is used',
        () async {
      keyed.run('app-ling', 'dev');
      keyed.run('app-ling', 'production');
      final orm = keyed.run('app-orm', 'staging');
      await pumpEventQueue();

      expect(keyedStarted, ['app-ling:dev', 'app-orm:staging'],
          reason: 'different keys run side by side; the same key waits');
      expect(keyed.hasPending('app-ling'), isTrue);
      expect(keyed.hasPending('app-orm'), isFalse);

      keyedSaves['app-ling:dev']!.complete();
      await pumpEventQueue();
      expect(keyedStarted.last, 'app-ling:production',
          reason: 'the waiting value is saved for its own key');

      keyedSaves['app-ling:production']!.complete();
      keyedSaves['app-orm:staging']!.complete();
      await orm;
      expect(keyedStarted,
          ['app-ling:dev', 'app-orm:staging', 'app-ling:production']);
    });
  });
}
