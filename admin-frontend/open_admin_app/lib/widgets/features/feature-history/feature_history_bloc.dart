import 'dart:math';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// One change to a feature value: what it was after it, and what it was before, if that is known.
class FeatureHistoryEntry {
  final String environmentId;
  final String featureValueId;
  final FeatureHistoryValue value;

  /// null for the oldest there is
  final FeatureHistoryValue? before;

  FeatureHistoryEntry(
    this.environmentId,
    this.featureValueId,
    this.value,
    this.before,
  );

  /// tells it from every other one
  String get id => '$featureValueId/${value.version}';
}

class FeatureHistoryShown {
  /// newest first
  final List<FeatureHistoryEntry> entries;

  /// how many there are, including those that aren't loaded
  final int total;
  final bool hasOlder;

  /// why the older ones that were asked for could not be read
  final Object? olderError;

  const FeatureHistoryShown(
    this.entries,
    this.total,
    this.hasOlder, [
    this.olderError,
  ]);
}

/// what has been read of the history in one environment
class _Read {
  final entries = <(String, FeatureHistoryValue)>[];
  int total = 0;
  int asked = 0;

  bool get hasOlder => asked < total;

  /// newest first. The oldest that was read is left out if there is one before it, as what it changed isn't known
  List<FeatureHistoryEntry> shown(String environmentId) => [
    for (final (i, (id, value)) in entries.indexed)
      if (i < entries.length - 1 || !hasOlder)
        FeatureHistoryEntry(
          environmentId,
          id,
          value,
          entries.skip(i + 1).firstWhereOrNull((e) => e.$1 == id)?.$2,
        ),
  ];
}

/// Reads the history of a feature in one or more environments, a page at a time.
class FeatureHistoryBloc implements Bloc {
  /// how many are read at a time in each environment
  static const page = 20;

  final ManagementRepositoryClientBloc mrClient;
  final String applicationId;
  final String featureId;

  final _shown = BehaviorSubject<FeatureHistoryShown?>.seeded(null);

  /// null until it has been read; an error when it could not be
  Stream<FeatureHistoryShown?> get shown => _shown.stream;

  final _loading = BehaviorSubject<bool>.seeded(false);
  Stream<bool> get loading => _loading.stream;

  var _reads = <String, _Read>{};
  int _asked = 0;

  FeatureHistoryBloc(this.mrClient, this.applicationId, this.featureId);

  /// Reads the newest of what was changed in [environmentIds], in place of what is shown.
  Future<void> show(List<String> environmentIds) {
    _reads = {for (final id in environmentIds) id: _Read()};
    _shown.add(null);
    return _read(environmentIds);
  }

  /// Reads the next page where there is more.
  Future<void> older() => _read([
    for (final MapEntry(:key, :value) in _reads.entries)
      if (value.hasOlder) key,
  ]);

  Future<void> _read(List<String> environmentIds) async {
    final asked = ++_asked;
    final reads = _reads;
    _loading.add(true);
    try {
      final api = FeatureHistoryServiceApi(mrClient.apiClient);
      // each on its own, as the server's pages of several mix them, and then the one before each isn't always there
      final lists = await Future.wait([
        for (final id in environmentIds)
          api.listFeatureHistory(
            applicationId,
            order: FeatureHistoryOrder.desc,
            environmentIds: [id],
            featureIds: [featureId],
            startAt: reads[id]!.asked,
            // one more than is shown, for what the last of those changed
            max: reads[id]!.asked == 0 ? page + 1 : page,
          ),
      ]);
      if (asked != _asked || _shown.isClosed) return;
      for (final (i, id) in environmentIds.indexed) {
        final read = reads[id]!;
        read.asked += read.asked == 0 ? page + 1 : page;
        read.total = lists[i].max;
        for (final item in lists[i].items) {
          for (final value in item.history) {
            // a change made since the last page was read moves the rest along
            final known = read.entries.any(
              (e) => e.$1 == item.featureValueId && e.$2.version == value.version,
            );
            if (!known) read.entries.add((item.featureValueId, value));
          }
        }
      }
      _shown.add(_together(reads));
    } catch (e, s) {
      if (asked != _asked || _shown.isClosed) return;
      // what was read before stays
      if (reads.values.any((r) => r.asked > 0)) {
        _shown.add(_together(reads, olderError: e));
      } else {
        _shown.addError(e, s);
      }
    } finally {
      if (asked == _asked && !_loading.isClosed) _loading.add(false);
    }
  }

  static FeatureHistoryShown _together(
    Map<String, _Read> reads, {
    Object? olderError,
  }) {
    var entries = <FeatureHistoryEntry>[];
    DateTime? from;
    for (final MapEntry(:key, :value) in reads.entries) {
      final shown = value.shown(key);
      entries.addAll(shown);
      // there may be some older than this that aren't loaded, so none of the other environments' are shown before it
      if (value.hasOlder && shown.isNotEmpty) {
        final oldest = shown.last.value.when_;
        if (from == null || oldest.isAfter(from)) from = oldest;
      }
    }
    if (from != null) {
      entries = [
        for (final e in entries)
          if (!e.value.when_.isBefore(from)) e,
      ];
    }
    mergeSort(entries, compare: (a, b) => b.value.when_.compareTo(a.value.when_));
    return FeatureHistoryShown(
      entries,
      max(entries.length, reads.values.map((r) => r.total).sum),
      reads.values.any((r) => r.hasOlder),
      olderError,
    );
  }

  @override
  void dispose() {
    _shown.close();
    _loading.close();
  }
}
