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

/// Permissions that can't be saved any more, as [lock] has come about since they were read. The server would answer that
/// it had saved them, and leave them out.
class AccessLocked implements Exception {
  final AccessLock lock;

  const AccessLocked(this.lock);
}

/// The names of those whose changes were [saved], and of those whose changes were dropped as they are [locked] now.
typedef AccessSaved = ({List<String> saved, List<String> locked});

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

  /// how many times each one has been read to be changed: only the answer to the last is used
  final _draftReads = <String, int>{};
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

  /// Saves the changes in [draft], made to what [subjectId] may do now so that what someone else has changed since is
  /// kept. That is read once, and what is sent is made from it and has its version: a change that someone else makes in
  /// between is then refused by the server, not undone. Errors are left to the caller, with [AccessLocked] among them.
  /// What it is in is given, as another application may be chosen meanwhile.
  @protected
  Future<void> write(String subjectId, AccessDraft draft,
      {required String portfolioId, required String applicationId, required List<Environment> environments});

  /// Reads again what says whether each of them is locked.
  @protected
  Future<void> readLocks() async {}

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
    if (applicationId == null) return;
    if (applicationId != _applicationId) {
      _applicationId = applicationId;
      subjects = null;
      _cell = null;
      _drafts.clear();
      _reads++;
      _changed();
    }
    if (!canRead) return;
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
      if (gone(_cell?.subjectId) ||
          subject(_cell?.subjectId)?.lock != null ||
          !environments.any((e) => e.id == _cell?.environmentId)) _cell = null;
      // one with no changes would hide what has just been read
      _drafts.removeWhere((id, draft) =>
          gone(id) || subject(id)?.lock != null || (draft.changes == 0 && id != _openId && id != _cell?.subjectId));
      for (final id in _shown) {
        unawaited(_edit(id));
      }
    }
    _changed();
  }

  /// those whose permissions can be changed on the page as it is
  Set<String> get _shown => {_openId, _cell?.subjectId}.nonNulls.toSet();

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

  int _nextDraftRead(String subjectId) => _draftReads[subjectId] = (_draftReads[subjectId] ?? 0) + 1;

  /// Reads what [subjectId] may do now, unless it is being changed already.
  Future<void> _edit(String subjectId) async {
    final applicationId = _applicationId;
    if (applicationId == null || subject(subjectId)?.lock != null || (_drafts[subjectId]?.changes ?? 0) > 0) return;
    final read = _nextDraftRead(subjectId);
    // it may have been saved, or read again, since
    bool late() => _disposed || applicationId != _applicationId || read != _draftReads[subjectId];
    try {
      final found = await readOne(subjectId, applicationId);
      // it may have been changed while it was read again
      if (late() || (_drafts[subjectId]?.changes ?? 0) > 0) return;
      _drafts[subjectId] = found;
      _changed();
    } catch (e, s) {
      if (!late()) unawaited(mrClient.dialogError(e, s));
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

  /// Saves every change. It stops at the first that is refused, saying why: that one, and any after it, are left as
  /// changes. Changes to one that is locked now are dropped, as they can't be made, and the caller has to say so.
  Future<AccessSaved> save() async {
    final applicationId = _applicationId;
    final environments = this.environments;
    if (saving || applicationId == null) return const (saved: <String>[], locked: <String>[]);
    final portfolioId = bloc.portfolio!.id;
    saving = true;
    _changed();
    final saved = <String>[];
    final locked = <String>[];
    try {
      // the names too, as another application's may be shown by the time the first is saved
      final changed = [
        for (final MapEntry(key: id, value: draft) in _drafts.entries)
          if (draft.changes > 0) (id: id, name: subject(id)?.name ?? '', draft: draft)
      ];
      for (final (:id, :name, :draft) in changed) {
        try {
          await write(id, draft, portfolioId: portfolioId, applicationId: applicationId, environments: environments);
          saved.add(name);
        } on AccessLocked {
          locked.add(name);
        }
        // what was being read before this has the permissions from before it
        _nextDraftRead(id);
        if (applicationId == _applicationId) _drafts.remove(id);
      }
    } catch (e, s) {
      if (!_disposed) unawaited(mrClient.dialogError(e, s));
    }
    if (saved.isNotEmpty) unawaited(written());
    if (locked.isNotEmpty) await readLocks();
    if (saved.isNotEmpty || locked.isNotEmpty) {
      await refresh();
      // still shown, so it can be changed again
      for (final id in _shown) {
        if (!_drafts.containsKey(id)) await _edit(id);
      }
    }
    saving = false;
    _changed();
    return (saved: saved, locked: locked);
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

  /// Every portfolio has its administrators' group: with none, they haven't been read yet.
  @override
  bool get canRead => _groups?.isNotEmpty == true;

  @override
  Future<void> readLocks() => mrClient.streamValley.getCurrentPortfolioGroups(force: true);

  static AccessLock? _lockOf(Group group) => group.admin == true
      ? AccessLock.administrators
      : group.portfolioRoles?.contains(PortfolioGroupRoleType.GROUP_MEMBER_MANAGER) == true
          ? AccessLock.memberManagers
          : null;

  @override
  Future<List<AccessSubject>> readAll(String applicationId) async {
    final groups = _groups!;
    final read = await mrClient.environmentServiceApi.findEnvironments(applicationId, includeAcls: true);
    AccessSubject subject(Group group) => AccessSubject(
          id: group.id,
          name: group.name,
          lock: _lockOf(group),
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

  AccessDraft _draftOf(Group group, String applicationId, List<Environment> environments) => AccessDraft({
        for (final env in environments)
          env.id: group.environmentRoles.where((r) => r.environmentId == env.id).expand((r) => r.roles).toList()
      }, group.applicationRoles.where((r) => r.applicationId == applicationId).expand((r) => r.roles));

  @override
  Future<AccessDraft> readOne(String subjectId, String applicationId) async =>
      _draftOf(await _read(subjectId, applicationId), applicationId, environments);

  @override
  Future<void> write(String subjectId, AccessDraft draft,
      {required String portfolioId, required String applicationId, required List<Environment> environments}) async {
    final group = await _read(subjectId, applicationId);
    final lock = _lockOf(group);
    if (lock != null) throw AccessLocked(lock);
    final now = draft.madeTo(_draftOf(group, applicationId, environments));
    await mrClient.groupServiceApi.updateGroupOnPortfolioV2(
        portfolioId,
        UpdateGroup(
          id: subjectId,
          version: group.version,
          // an environment that isn't sent stays as it is
          environmentRoles: [
            for (final MapEntry(key: id, value: roles) in now.changedEnvironments.entries)
              EnvironmentGroupRole(environmentId: id, groupId: subjectId, roles: roles.toList())
          ],
          applicationRoles: [
            if (now.applicationRoles.isNotEmpty)
              ApplicationGroupRole(applicationId: applicationId, groupId: subjectId, roles: now.applicationRoles)
          ],
        ),
        applicationId: applicationId,
        updateEnvironmentGroupRoles: true,
        updateApplicationGroupRoles: now.applicationChanged);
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

  AccessDraft _draftOf(ServiceAccount account, List<Environment> environments) => AccessDraft({
        for (final env in environments)
          env.id: account.permissions.where((p) => p.environmentId == env.id).expand((p) => p.permissions).toList()
      });

  @override
  Future<AccessDraft> readOne(String subjectId, String applicationId) async =>
      _draftOf(await _read(subjectId, applicationId), environments);

  @override
  Future<void> write(String subjectId, AccessDraft draft,
      {required String portfolioId, required String applicationId, required List<Environment> environments}) async {
    final account = await _read(subjectId, applicationId);
    final now = draft.madeTo(_draftOf(account, environments));
    // an environment of this application that isn't sent has its permissions taken away, so all of them are
    account.permissions = [
      ...account.permissions.where((p) => !now.environments.containsKey(p.environmentId)),
      for (final MapEntry(key: id, value: roles) in now.environments.entries)
        ServiceAccountPermission(environmentId: id, permissions: roles.toList())
    ];
    await mrClient.serviceAccountServiceApi.updateServiceAccountOnPortfolio(portfolioId, account,
        includePermissions: true, appId: applicationId);
  }

  @override
  Future<void> written() async {
    unawaited(mrClient.streamValley.getEnvironmentServiceAccountPermissions());
    // the setup progress stepper reads the application summary: refresh it
    mrClient.streamValley.triggerRocket();
  }
}
