import 'dart:async';

import 'package:collection/collection.dart';
import 'package:flutter/foundation.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/widgets/access/access_draft.dart';
import 'package:open_admin_app/widgets/apps/manage_app_bloc.dart';
import 'package:open_admin_app/widgets/environments/env_list_widget.dart';

/// Why a group's permissions can't be set.
enum AccessLock {
  /// a portfolio's administrators may do everything, whatever the group's permissions say
  administrators,

  /// the server gives no permissions to a group that manages group members
  memberManagers
}

/// A group or a service account.
class AccessSubject {
  final String id;
  final String name;
  final String? description;
  final AccessLock? lock;

  /// what it may do in each environment, by the environment's id
  final Map<String, Set<RoleType>> roles;

  const AccessSubject({required this.id, required this.name, this.description, this.lock, required this.roles});
}

/// What each group, or each service account, of a portfolio may do in the current application, and the changes being
/// made to it. Changes to several of them are kept until they are saved, whatever is shown in between.
abstract class AccessController extends ChangeNotifier {
  final ManageAppBloc bloc;
  late final StreamSubscription<List<Environment>> _environmentsSubscription;

  /// in the order features are promoted through them
  List<Environment> environments = [];

  /// null until they have been read
  List<AccessSubject>? subjects;

  /// whether they couldn't be read, and there is nothing to show instead
  bool failed = false;
  bool saving = false;

  final _drafts = <String, AccessDraft>{};
  String? _applicationId;
  String? _openId;
  ({String subjectId, String environmentId})? _cell;
  int _reads = 0;
  bool _disposed = false;

  AccessController(this.bloc) {
    _environmentsSubscription = bloc.environmentsStream.listen((found) {
      // those of an application that was left while they were being read
      if (found.any((e) => e.applicationId != bloc.applicationId)) return;
      environments = inPromotionOrder(found);
      refresh();
    });
  }

  ManagementRepositoryClientBloc get mrClient => bloc.mrClient;

  /// Whether what [readAll] needs is known yet.
  @protected
  bool get canRead => true;

  /// Everyone who has permissions in [applicationId]. Errors are left to the caller.
  @protected
  Future<List<AccessSubject>> readAll(String applicationId);

  /// What [subjectId] may do, as it is now. Errors are left to the caller.
  @protected
  Future<AccessDraft> readOne(String subjectId, String applicationId);

  /// Saves the changes in [draft]. Errors are left to the caller.
  @protected
  Future<void> write(String subjectId, String applicationId, AccessDraft draft);

  /// Tells the rest of the app that permissions have changed.
  @protected
  Future<void> written();

  @override
  void dispose() {
    _disposed = true;
    _environmentsSubscription.cancel();
    super.dispose();
  }

  void _changed() {
    if (!_disposed) notifyListeners();
  }

  Future<void> refresh() async {
    final applicationId = bloc.applicationId;
    if (applicationId == null || !canRead) return;
    if (applicationId != _applicationId) {
      _applicationId = applicationId;
      subjects = null;
      _cell = null;
      _drafts.clear();
    }
    final read = ++_reads;
    failed = false;
    _changed();
    List<AccessSubject>? found;
    try {
      found = await readAll(applicationId);
    } catch (_) {
      // what was read before is still shown
    }
    // something has changed since, so it is being read again
    if (_disposed || read != _reads) return;
    if (found == null) {
      failed = subjects == null;
    } else {
      subjects = found;
      bool gone(String? id) => id != null && !found!.any((s) => s.id == id);
      if (gone(_openId)) _openId = null;
      if (gone(_cell?.subjectId) || !environments.any((e) => e.id == _cell?.environmentId)) _cell = null;
      _drafts.removeWhere((id, _) => gone(id));
      final openId = _openId;
      if (openId != null && !_drafts.containsKey(openId)) unawaited(_edit(openId));
    }
    _changed();
  }

  AccessSubject? subject(String? id) => subjects?.firstWhereOrNull((s) => s.id == id);

  /// the one whose permissions are all shown, null when the table of everyone is
  AccessSubject? get opened => subject(_openId);
  String? get openedId => _openId;

  /// the cell of the table that is being changed
  ({String subjectId, String environmentId})? get cell => _cell;

  void open(String? subjectId) {
    if (_openId == subjectId) return;
    _openId = subjectId;
    _cell = null;
    if (subject(subjectId) != null) unawaited(_edit(subjectId!));
    _changed();
  }

  void openCell(String subjectId, String environmentId) {
    _cell = (subjectId: subjectId, environmentId: environmentId);
    unawaited(_edit(subjectId));
    _changed();
  }

  void closeCell() {
    _cell = null;
    _changed();
  }

  /// The changes being made to [subjectId]: null until what it may do now has been read.
  AccessDraft? draft(String subjectId) => _drafts[subjectId];

  Set<RoleType> roles(AccessSubject subject, String environmentId) =>
      _drafts[subject.id]?.roles(environmentId) ?? subject.roles[environmentId] ?? const {};

  bool isChanged(String subjectId, String environmentId) => _drafts[subjectId]?.isChanged(environmentId) ?? false;

  int get changes => _drafts.values.map((d) => d.changes).sum;

  /// Reads what [subjectId] may do now, unless it is being changed already.
  Future<void> _edit(String subjectId) async {
    final applicationId = _applicationId;
    if (applicationId == null || subject(subjectId)?.lock != null || (_drafts[subjectId]?.changes ?? 0) > 0) return;
    try {
      final read = await readOne(subjectId, applicationId);
      // it may have been changed while it was read again
      if (_disposed || applicationId != _applicationId || (_drafts[subjectId]?.changes ?? 0) > 0) return;
      _drafts[subjectId] = read;
      _changed();
    } catch (e, s) {
      if (!_disposed) unawaited(mrClient.dialogError(e, s));
    }
  }

  /// Makes [change] to the draft for [subjectId], once it has been read and while nothing is being saved.
  void edit(String subjectId, void Function(AccessDraft draft) change) {
    final draft = _drafts[subjectId];
    if (draft == null || saving) return;
    change(draft);
    _changed();
  }

  void discard() {
    for (final draft in _drafts.values) {
      draft.discard();
    }
    _changed();
  }

  /// Saves every change and returns the names of those it saved. It stops at the first that is refused, saying why:
  /// that one, and any after it, are left as changes.
  Future<List<String>> save() async {
    final applicationId = _applicationId;
    if (saving || applicationId == null) return const [];
    saving = true;
    _changed();
    final saved = <String>[];
    try {
      for (final MapEntry(key: id, value: draft) in [..._drafts.entries.where((d) => d.value.changes > 0)]) {
        final name = subject(id)?.name ?? '';
        // made to what it may do now, so what someone else has changed since is kept
        await write(id, applicationId, draft.madeTo(await readOne(id, applicationId)));
        if (applicationId == _applicationId) _drafts.remove(id);
        saved.add(name);
      }
    } catch (e, s) {
      if (!_disposed) unawaited(mrClient.dialogError(e, s));
    }
    if (saved.isNotEmpty) {
      unawaited(written());
      await refresh();
      // still shown, so it can be changed again
      for (final id in {_openId, _cell?.subjectId}.nonNulls) {
        if (!_drafts.containsKey(id)) await _edit(id);
      }
    }
    saving = false;
    _changed();
    return saved;
  }
}

class GroupAccessController extends AccessController {
  late final StreamSubscription<List<Group>> _groupsSubscription;

  /// null until the portfolio's groups have been read
  List<Group>? _groups;

  GroupAccessController(super.bloc) {
    _groupsSubscription = bloc.groupsStream.listen((groups) {
      _groups = groups;
      refresh();
    });
  }

  @override
  void dispose() {
    _groupsSubscription.cancel();
    super.dispose();
  }

  @override
  bool get canRead => _groups != null;

  @override
  Future<List<AccessSubject>> readAll(String applicationId) async {
    final groups = _groups!;
    final read = await mrClient.environmentServiceApi.findEnvironments(applicationId, includeAcls: true);
    AccessSubject subject(Group group) => AccessSubject(
          id: group.id,
          name: group.name,
          lock: group.admin == true
              ? AccessLock.administrators
              : group.portfolioRoles?.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) == true
                  ? AccessLock.memberManagers
                  : null,
          roles: {
            for (final env in read)
              env.id: AccessDraft.withRead(
                  (env.groupRoles ?? const <EnvironmentGroupRole>[]).where((r) => r.groupId == group.id).expand((r) => r.roles).toList())
          },
        );
    return [
      ...groups.where((g) => g.admin != true).map(subject),
      ...groups.where((g) => g.admin == true).map(subject),
    ];
  }

  Future<Group> _read(String id, String applicationId) =>
      mrClient.groupServiceApi.getGroup(id, includeGroupRoles: true, byApplicationId: applicationId);

  AccessDraft _draftOf(Group group, String applicationId) => AccessDraft({
        for (final env in environments)
          env.id: group.environmentRoles.where((r) => r.environmentId == env.id).expand((r) => r.roles).toList()
      }, group.applicationRoles.where((r) => r.applicationId == applicationId).expand((r) => r.roles));

  @override
  Future<AccessDraft> readOne(String subjectId, String applicationId) async =>
      _draftOf(await _read(subjectId, applicationId), applicationId);

  @override
  Future<void> write(String subjectId, String applicationId, AccessDraft draft) async {
    // saving needs the version it is now
    final group = await _read(subjectId, applicationId);
    await mrClient.groupServiceApi.updateGroupOnPortfolioV2(
        bloc.portfolio!.id,
        UpdateGroup(
          id: subjectId,
          version: group.version,
          // an environment that isn't sent stays as it is
          environmentRoles: [
            for (final MapEntry(key: id, value: roles) in draft.changedEnvironments.entries)
              EnvironmentGroupRole(environmentId: id, groupId: subjectId, roles: roles.toList())
          ],
          applicationRoles: [
            if (draft.applicationRoles.isNotEmpty)
              ApplicationGroupRole(applicationId: applicationId, groupId: subjectId, roles: draft.applicationRoles)
          ],
        ),
        applicationId: applicationId,
        updateEnvironmentGroupRoles: true,
        updateApplicationGroupRoles: draft.applicationChanged);
  }

  @override
  Future<void> written() async {
    // the setup progress panel shows whether any group has access to the application's environments
    if (mrClient.rocketOpened) await mrClient.streamValley.getCurrentApplicationEnvironments();
    mrClient.streamValley.triggerRocket();
  }
}

class ServiceAccountAccessController extends AccessController {
  ServiceAccountAccessController(super.bloc);

  @override
  Future<List<AccessSubject>> readAll(String applicationId) async {
    final accounts = await mrClient.serviceAccountServiceApi.searchServiceAccountsInPortfolio(bloc.portfolio!.id,
        includePermissions: true, applicationId: applicationId);
    return [
      for (final account in accounts)
        AccessSubject(
          id: account.id,
          name: account.name,
          description: account.description,
          roles: {for (final p in account.permissions) p.environmentId: AccessDraft.withRead(p.permissions)},
        )
    ];
  }

  Future<ServiceAccount> _read(String id, String applicationId) => mrClient.serviceAccountServiceApi
      .getServiceAccount(id, includePermissions: true, byApplicationId: applicationId);

  @override
  Future<AccessDraft> readOne(String subjectId, String applicationId) async {
    final account = await _read(subjectId, applicationId);
    return AccessDraft({
      for (final env in environments)
        env.id: account.permissions.where((p) => p.environmentId == env.id).expand((p) => p.permissions).toList()
    });
  }

  @override
  Future<void> write(String subjectId, String applicationId, AccessDraft draft) async {
    final account = await _read(subjectId, applicationId);
    // an environment of this application that isn't sent has its permissions taken away, so all of them are
    account.permissions = [
      ...account.permissions.where((p) => !draft.environments.containsKey(p.environmentId)),
      for (final MapEntry(key: id, value: roles) in draft.environments.entries)
        ServiceAccountPermission(environmentId: id, permissions: roles.toList())
    ];
    await mrClient.serviceAccountServiceApi.updateServiceAccountOnPortfolio(bloc.portfolio!.id, account,
        includePermissions: true, appId: applicationId);
  }

  @override
  Future<void> written() async {
    unawaited(mrClient.streamValley.getEnvironmentServiceAccountPermissions());
    // the setup progress stepper reads the application summary: refresh it
    mrClient.streamValley.triggerRocket();
  }
}
