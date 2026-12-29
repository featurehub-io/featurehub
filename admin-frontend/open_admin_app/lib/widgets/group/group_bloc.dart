import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:rxdart/rxdart.dart';

/// What came of removing someone from a group: one who a directory group also puts in it [stays], as the server puts them
/// back. Adding them again, to undo it, would then keep them in it after the identity provider has taken them out.
enum Removal { removed, stays, refused }

class GroupBloc implements Bloc {
  String? groupId;
  Group? group;
  String? search;
  final ManagementRepositoryClientBloc mrClient;
  StreamSubscription<List<Group>>? _groupListener;

  Stream<Group?> get groupLoaded => _groupSource.stream;
  final _groupSource = BehaviorSubject<Group?>();

  GroupServiceApi get _groupServiceApi => mrClient.groupServiceApi;

  GroupBloc(this.groupId, this.mrClient) {
    _groupListener =
        mrClient.streamValley.currentPortfolioGroupsStream.listen((groups) {
      // the list has them all as they are now
      _counts.clear();
      final ourGroup = groups.firstWhereOrNull((g) => g.id == groupId);
      if (ourGroup == null) {
        if (groups.isNotEmpty) {
          group = groups.first;
          groupId = group!.id;
          _groupSource.add(group);
          getGroup(groupId);
        } else {
          groupId = null;
          group = null;
          _groupSource.add(null);
        }
      } else {
        // in case something changed
        group = ourGroup;
        _groupSource.add(group);
        getGroup(groupId);
      }
    });
  }

  Future<void> getGroups({required Group focusGroup}) async {
    // refresh the groups
    final refreshedGroups =
        await mrClient.streamValley.getCurrentPortfolioGroups(force: true);
    if (!_groupSource.isClosed) {
      _groupSource
          .add(refreshedGroups.firstWhereOrNull((g) => g.id == focusGroup.id));
    }
  }

  Group? _read;

  /// Whether the members of [group] have been read. The portfolio's list of groups comes without them.
  bool hasMembers(Group group) => identical(group, _read);

  /// how many are in each group that has been read or changed since the list of them was
  final _counts = <String, int>{};

  /// How many members [group] has, or null if that isn't known.
  int? memberCount(Group group) => _counts[group.id] ?? group.memberCount;

  /// [read], which came with its members, is how that group is now
  void _publish(Group read) {
    // another group may have been picked while this one was read or changed
    if (_groupSource.isClosed || read.id != groupId) return;
    group = _read = read;
    _counts[read.id] = read.simpleMembers.length;
    _groupSource.add(read);
  }

  /// Shows [picked], from the portfolio's list, at once: its members follow when they have been read.
  Future<void> selectGroup(Group picked) {
    groupId = picked.id;
    group = picked;
    _groupSource.add(picked);
    return getGroup(picked.id);
  }

  Future<void> getGroup(String? groupId) async {
    if (groupId != null && groupId.length > 1) {
      try {
        _publish(await _groupServiceApi.getGroup(groupId, includeMembersV2: true));
      } catch (e, s) {
        mrClient.dialogError(e, s);
      }
    }
  }

  Future<void> deleteGroup(String groupId, bool includeMembers) async {
    try {
      await _groupServiceApi.deleteGroup(groupId,
          includeMembersV2: includeMembers);
      group = null;
      this.groupId = null;
      _groupSource.add(null);
      await mrClient.streamValley.getCurrentPortfolioGroups(force: true);
    } catch (e, s) {
      mrClient.dialogError(e, s);
    }
  }

  /// If it is refused, whoever is removing them has been told why.
  Future<Removal> removeFromGroup(Group group, String personId) async {
    try {
      final now = await _groupServiceApi.deletePersonFromGroup(group.id, personId, includeMembersV2: true);
      _publish(now);
      return now.simpleMembers.any((m) => m.id == personId) ? Removal.stays : Removal.removed;
    } catch (e, s) {
      await mrClient.dialogError(e, s);
      return Removal.refused;
    }
  }

  /// Whether they were added. If not, they have been told why.
  Future<bool> addToGroup(Group group, String personId) async {
    try {
      _publish(await _groupServiceApi.addPersonsToGroup(group.id, personId: [personId], includeMembersV2: true));
      return true;
    } catch (e, s) {
      await mrClient.dialogError(e, s,
          messageTitle: 'Failed to add users to group',
          messageBody: 'Failed to update group because of a duplicate or other conflict.');
      return false;
    }
  }

  /// People whose name or email has [text] in it, and whether there are more of them. Errors are left to the caller.
  Future<({List<Person> people, bool more})> findPeople(String text) async {
    final found = await mrClient.personServiceApi.findPeople(filter: text, order: SortOrder.ASC);
    return (people: found.people, more: found.max > found.people.length);
  }

  /// Whether it was saved. If not, they have been told why.
  Future<bool> updateGroupName(Group groupToUpdate, String name,
      {Set<PortfolioGroupRoleType>? portfolioRoles}) async {
    try {
      final newGroup = await _groupServiceApi.updateGroupOnPortfolioV2(
          mrClient.currentPortfolio!.id,
          UpdateGroup(
              id: groupToUpdate.id,
              version: groupToUpdate.version,
              name: name,
              portfolioRoles: portfolioRoles ?? {}),
          includeMembersV2: true);

      // tell the portfolio groups to update as the name has changed.
      await getGroups(focusGroup: groupToUpdate);

      groupId = groupToUpdate.id;
      _publish(newGroup);
      return true;
    } catch (e, s) {
      await mrClient.dialogError(e, s,
          messageTitle: 'Failed to update group',
          messageBody:
              'Failed to update group because of a duplicate or other update conflict.');
      return false;
    }
  }

  Future<void> createGroup(String name,
      {Set<PortfolioGroupRoleType>? portfolioRoles}) async {
    final createdGroup = await _groupServiceApi.createGroup(mrClient.currentPid!,
        CreateGroup(name: name, portfolioRoles: portfolioRoles ?? {}));
    await getGroups(focusGroup: createdGroup);
    // the page may have been left while it was made
    if (_groupSource.isClosed) return;
    // read as well, as neither the answer to creating it nor the list of groups says who is in it
    unawaited(selectGroup(createdGroup));
  }

  @override
  void dispose() {
    _groupListener?.cancel();
    _groupSource.close();
  }
}
