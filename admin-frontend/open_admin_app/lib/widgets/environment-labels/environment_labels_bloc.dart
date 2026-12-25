import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// The current portfolio's environment labels, for the Environment Labels page (portfolio admins and superusers), with
/// the environments that have each.
class EnvironmentLabelsBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;

  final _labelsSource = BehaviorSubject<List<EnvironmentLabel>?>();
  Stream<List<EnvironmentLabel>?> get labelsStream => _labelsSource.stream;

  StreamSubscription<String?>? _portfolioIdSubscription;

  EnvironmentLabelsBloc(this.mrClient) {
    _portfolioIdSubscription = mrClient.streamValley.currentPortfolioIdStream.listen((pid) {
      if (pid != null) {
        refresh();
      }
    });
  }

  EnvironmentLabelServiceApi get _api => mrClient.environmentLabelServiceApi;

  Future<void> refresh() async {
    final pid = mrClient.currentPid;
    if (pid == null) return;

    try {
      final list = await _api.listEnvironmentLabels(pid, includeEnvironments: true);
      // the portfolio may have changed while this was read
      if (mrClient.currentPid == pid) {
        _labelsSource.add(list.labels);
      }
    } catch (e, s) {
      mrClient.dialogError(e, s);
    }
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
    _portfolioIdSubscription?.cancel();
    _labelsSource.close();
  }
}
