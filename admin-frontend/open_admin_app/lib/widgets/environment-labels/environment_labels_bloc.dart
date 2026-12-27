import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// The current portfolio's environment labels, for the Environment Labels page (portfolio admins and superusers), with
/// the environments that have each.
class EnvironmentLabelsBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;

  /// null while the current portfolio's labels are being read, an error if they couldn't be
  final _labelsSource = BehaviorSubject<List<EnvironmentLabel>?>();
  Stream<List<EnvironmentLabel>?> get labelsStream => _labelsSource.stream;

  /// the labels last read, if they have been
  List<EnvironmentLabel>? get labels => _labelsSource.valueOrNull;

  StreamSubscription<String?>? _portfolioIdSubscription;

  /// counts the reads, so only the latest one is shown
  int _reads = 0;
  bool _disposed = false;
  String? _portfolioId;

  EnvironmentLabelsBloc(this.mrClient) {
    _portfolioIdSubscription = mrClient.streamValley.currentPortfolioIdStream.listen((pid) {
      // another portfolio's labels are never shown, not even while this one's are read
      if (pid != _portfolioId) {
        _portfolioId = pid;
        _labelsSource.add(null);
      }
      if (pid != null) {
        refresh();
      }
    });
  }

  EnvironmentLabelServiceApi get _api => mrClient.environmentLabelServiceApi;

  /// Reads the current portfolio's labels again. Returns whether this read's labels were published: false when it
  /// failed, or a later read, the portfolio changing or the page going overtook it, so [labels] may be older.
  Future<bool> refresh() async {
    final pid = mrClient.currentPid;
    if (pid == null || _disposed) return false;
    final read = ++_reads;
    // read again after failing: shown as being read
    if (_labelsSource.hasError) _labelsSource.add(null);

    // a read the page no longer wants (it has gone, the portfolio changed, or a later read was started)
    bool stale() => _disposed || read != _reads || mrClient.currentPid != pid;

    try {
      final list = await _api.listEnvironmentLabels(pid, includeEnvironments: true);
      if (!stale()) {
        _labelsSource.add(list.labels);
        return true;
      }
    } catch (e, s) {
      if (!stale()) {
        _labelsSource.addError(e, s);
        await mrClient.dialogError(e, s);
      }
    }
    return false;
  }

  /// Creates a label in the current portfolio. Errors are left to the caller, which shows them.
  Future<EnvironmentLabel> create(CreateEnvironmentLabel label) async {
    final created = await _api.createEnvironmentLabel(mrClient.currentPid!, label);
    await refresh();
    return created;
  }

  /// Replaces every setting of [label] with [changes]. Errors are left to the caller, which shows them.
  Future<EnvironmentLabel> update(EnvironmentLabel label, CreateEnvironmentLabel changes) async {
    final updated = await _api.updateEnvironmentLabel(
      mrClient.currentPid!,
      label.id,
      UpdateEnvironmentLabel(
        name: changes.name,
        description: changes.description,
        lockDefault: changes.lockDefault,
        retireDefault: changes.retireDefault,
        shownAsProduction: changes.shownAsProduction,
        mcpWrites: changes.mcpWrites,
        version: label.version,
      ),
    );
    await refresh();
    return updated;
  }

  /// Removes [label], which takes it off every environment that has it.
  Future<void> delete(EnvironmentLabel label) async {
    await _api.deleteEnvironmentLabel(mrClient.currentPid!, label.id, label.version);
    await refresh();
  }

  @override
  void dispose() {
    _disposed = true;
    _portfolioIdSubscription?.cancel();
    _labelsSource.close();
  }
}
