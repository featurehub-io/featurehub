import 'dart:async';

/// Runs a task one at a time, and of the values given while it runs, only the latest. For saves a person can trigger
/// faster than they complete (clicking through a list of checkboxes, or a double click): they never overlap, none is
/// lost from the end, and the last one asked for is the last one saved.
class LatestOnlyRunner<T> {
  final Future<void> Function(T value) _task;
  final void Function(Object error, StackTrace stackTrace) _onError;

  T? _pending;
  bool _hasPending = false;
  Future<void>? _running;

  LatestOnlyRunner(this._task,
      {required void Function(Object error, StackTrace stackTrace) onError})
      : _onError = onError;

  /// is there a newer value waiting to run? a task can use this to skip work the next run will redo
  bool get hasPending => _hasPending;

  /// run the task with [value], after the one running now; it replaces any value already waiting. The future
  /// completes when nothing is left to run.
  Future<void> run(T value) {
    _pending = value;
    _hasPending = true;
    return _running ??= _drain();
  }

  Future<void> _drain() async {
    try {
      while (_hasPending) {
        final value = _pending as T;
        _pending = null;
        _hasPending = false;

        try {
          await _task(value);
        } catch (e, s) {
          _onError(e, s);
        }
      }
    } finally {
      _running = null;
    }
  }
}

/// A [LatestOnlyRunner] for each key: values for one key run one at a time and only the latest waiting is kept, while
/// those for different keys don't replace each other. For saves of something that belongs to whatever is shown (an
/// application's settings, say), where what is shown can change while a save waits.
class KeyedLatestOnlyRunner<K, T> {
  final Future<void> Function(K key, T value) _task;
  final void Function(Object error, StackTrace stackTrace) _onError;
  final _runners = <K, LatestOnlyRunner<T>>{};

  KeyedLatestOnlyRunner(this._task,
      {required void Function(Object error, StackTrace stackTrace) onError})
      : _onError = onError;

  /// is there a newer value for [key] waiting to run?
  bool hasPending(K key) => _runners[key]?.hasPending ?? false;

  /// run the task with [key] and [value], after any running for [key]; it replaces any value for [key] already waiting.
  /// The future completes when nothing is left to run for [key].
  Future<void> run(K key, T value) {
    // kept once made (one for each key used, which is small): one made afresh could run alongside one still running
    return _runners
        .putIfAbsent(key,
            () => LatestOnlyRunner<T>((v) => _task(key, v), onError: _onError))
        .run(value);
  }
}
