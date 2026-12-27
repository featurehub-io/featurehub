import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// An environment that has no policy, and the application it is in.
class EnvironmentWithoutPolicy {
  final Environment environment;
  final String applicationName;

  const EnvironmentWithoutPolicy(this.environment, this.applicationName);
}

/// The current portfolio's environment policies with the environments that have each, for the Environment policies page
/// and the Environments page (portfolio admins and superusers).
class EnvironmentPoliciesBloc implements Bloc {
  final ManagementRepositoryClientBloc mrClient;

  /// whether the environments that have no policy are read as well
  final bool readEnvironmentsWithoutPolicy;

  /// null while the current portfolio's policies are being read, an error if they couldn't be
  final _policiesSource = BehaviorSubject<List<EnvironmentPolicy>?>();
  Stream<List<EnvironmentPolicy>?> get policiesStream => _policiesSource.stream;

  /// the policies last read, if they have been
  List<EnvironmentPolicy>? get policies => _policiesSource.valueOrNull;

  /// the environments that had no policy when the policies were last read, in the order of their applications' names
  List<EnvironmentWithoutPolicy> withoutPolicy = [];

  StreamSubscription<String?>? _portfolioIdSubscription;

  /// counts the reads, so only the latest one is shown
  int _reads = 0;
  bool _disposed = false;
  String? _portfolioId;

  EnvironmentPoliciesBloc(this.mrClient, {this.readEnvironmentsWithoutPolicy = false}) {
    _portfolioIdSubscription = mrClient.streamValley.currentPortfolioIdStream.listen((pid) {
      // another portfolio's policies are never shown, not even while this one's are read
      if (pid != _portfolioId) {
        _portfolioId = pid;
        withoutPolicy = [];
        _policiesSource.add(null);
      }
      if (pid != null) {
        refresh();
      }
    });
  }

  EnvironmentPolicyServiceApi get _api => mrClient.environmentPolicyServiceApi;

  /// Reads the current portfolio's policies again. Returns whether this read's policies were published: false when it
  /// failed, or a later read, the portfolio changing or the page going overtook it, so [policies] may be older.
  Future<bool> refresh() async {
    final pid = mrClient.currentPid;
    if (pid == null || _disposed) return false;
    final read = ++_reads;
    // read again after failing: shown as being read
    if (_policiesSource.hasError) _policiesSource.add(null);

    // a read the page no longer wants (it has gone, the portfolio changed, or a later read was started)
    bool stale() => _disposed || read != _reads || mrClient.currentPid != pid;

    try {
      final (list, applications) = await (
        _api.listEnvironmentPolicies(pid, includeEnvironments: true),
        readEnvironmentsWithoutPolicy
            ? mrClient.applicationServiceApi.findApplications(pid, includeEnvironments: true, order: SortOrder.ASC)
            : Future.value(<Application>[]),
      ).wait;
      if (!stale()) {
        withoutPolicy = [
          for (final app in applications)
            for (final env in app.environments)
              if (env.policy == null) EnvironmentWithoutPolicy(env, app.name),
        ];
        _policiesSource.add(list.policies);
        return true;
      }
    } catch (e, s) {
      if (!stale()) {
        final (Object error, StackTrace stack) = switch (e) {
          ParallelWaitError(errors: (AsyncError? first, AsyncError? second)) =>
            ((first ?? second)!.error, (first ?? second)!.stackTrace),
          _ => (e, s),
        };
        _policiesSource.addError(error, stack);
        await mrClient.dialogError(error, stack);
      }
    }
    return false;
  }

  /// Creates a policy in the current portfolio. Errors are left to the caller, which shows them.
  Future<EnvironmentPolicy> create(CreateEnvironmentPolicy policy) async {
    final created = await _api.createEnvironmentPolicy(mrClient.currentPid!, policy);
    await refresh();
    return created;
  }

  /// Gives [policy] the name and settings in [changes]; its description isn't changed. Errors are left to the caller.
  Future<EnvironmentPolicy> update(EnvironmentPolicy policy, CreateEnvironmentPolicy changes) async {
    final updated = await _api.updateEnvironmentPolicy(
      mrClient.currentPid!,
      policy.id,
      UpdateEnvironmentPolicy(
        name: changes.name,
        colour: changes.colour,
        lockDefault: changes.lockDefault,
        retireDefault: changes.retireDefault,
        aiChanges: changes.aiChanges,
        deleteWarning: changes.deleteWarning,
        legacyProduction: changes.legacyProduction,
        version: policy.version,
      ),
    );
    await _environmentsChanged();
    return updated;
  }

  /// Deletes [policy]. The environments that have it get the policy [replacementId], or none when it is null.
  Future<void> delete(EnvironmentPolicy policy, {String? replacementId}) async {
    await _api.deleteEnvironmentPolicy(
      mrClient.currentPid!,
      policy.id,
      policy.version,
      replacementId: replacementId,
    );
    await _environmentsChanged();
  }

  /// Gives [environment] the policy [policy]. Errors are left to the caller.
  Future<void> assign(Environment environment, EnvironmentPolicy policy) async {
    await mrClient.environmentServiceApi.updateEnvironmentOnApplication(
      environment.applicationId,
      UpdateEnvironmentV2(id: environment.id, version: environment.version, policyId: policy.id),
    );
    await _environmentsChanged();
  }

  /// Environments are read with their policy, so other pages need them again as well. The Environments page has a list of
  /// its own, which it reads again itself.
  Future<void> _environmentsChanged() async {
    unawaited(mrClient.streamValley.getCurrentApplicationEnvironments());
    await refresh();
  }

  @override
  void dispose() {
    _disposed = true;
    _portfolioIdSubscription?.cancel();
    _policiesSource.close();
  }
}
