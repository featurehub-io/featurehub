import 'dart:async';

import 'package:collection/collection.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_inline_confirm.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_mark.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/common/fh_undo_message.dart';
import 'package:open_admin_app/widgets/user/common/group_picker.dart';
import 'package:open_admin_app/widgets/user/common/person_status_mark.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';

/// Someone in the list of people: the groups they are in, their registration link while they haven't used it, and what
/// can be done about them. It is made anew for each person.
class PersonDetails extends StatefulWidget {
  final ListUsersBloc bloc;
  final SearchPersonEntry entry;
  final VoidCallback onClose;

  /// how many groups they are in now
  final void Function(int groups) onGroupCount;

  /// they were activated, deactivated, or given a new registration link
  final VoidCallback onChanged;

  PersonDetails(
      {required this.bloc,
      required this.entry,
      required this.onClose,
      required this.onGroupCount,
      required this.onChanged})
      : super(key: ValueKey(entry.person.id));

  @override
  State<PersonDetails> createState() => _PersonDetailsState();
}

class _PersonDetailsState extends State<PersonDetails> {
  List<Group>? _groups;
  Object? _error;
  int _reads = 0;

  /// names of the portfolios, and their groups, once there is something to show them for
  List<Portfolio>? _portfolios;
  bool _adding = false;
  bool _deactivating = false;
  bool _busy = false;

  SearchPerson get _person => widget.entry.person;
  ManagementRepositoryClientBloc get _client => widget.bloc.mrClient;
  bool get _deactivated => _person.status == PersonStatus.deactivated;

  @override
  void initState() {
    super.initState();
    _read();
  }

  @override
  void didUpdateWidget(PersonDetails old) {
    super.didUpdateWidget(old);
    if (old.entry.person.status != _person.status) {
      _adding = _deactivating = false;
      // what is shown is from before: someone who was deactivated has no portfolios read yet
      _groups = null;
      _error = null;
      _read();
    }
  }

  Future<void> _read() async {
    final read = ++_reads;
    // someone who is deactivated is in no groups, and the server gives no more about them
    if (_deactivated) {
      setState(() => _groups = const []);
      return;
    }
    try {
      final (person, portfolios) =
          await (widget.bloc.getPerson(_person.id), widget.bloc.findPortfoliosWithGroups()).wait;
      if (!mounted || read != _reads) return;
      setState(() {
        _groups = person.groups;
        _portfolios = portfolios;
        _error = null;
      });
      widget.onGroupCount(person.groups.length);
    } on ParallelWaitError catch (e) {
      if (!mounted || read != _reads) return;
      final (AsyncError? first, AsyncError? second) = e.errors as (AsyncError?, AsyncError?);
      setState(() => _error = (first ?? second)!.error);
    }
  }

  Future<void> _do(Future<void> Function() action) async {
    if (_busy) return;
    setState(() => _busy = true);
    try {
      await action();
    } finally {
      if (mounted) setState(() => _busy = false);
    }
  }

  void _show(List<Group> groups) {
    if (!mounted) return;
    // the answer to a read that began before this change would undo it
    _reads++;
    setState(() => _groups = groups);
    widget.onGroupCount(groups.length);
  }

  Future<bool> _join(Group group) async {
    if (!await widget.bloc.addToGroup(group, _person.id)) return false;
    _show([...?_groups?.where((g) => g.id != group.id), group]);
    return true;
  }

  Future<bool> _leave(Group group, String stays) async {
    final removal = await widget.bloc.removeFromGroup(group, _person.id);
    if (removal == GroupRemoval.stays) _client.addSnackbar(Text(stays));
    if (removal != GroupRemoval.removed) return false;
    _show([...?_groups?.where((g) => g.id != group.id)]);
    return true;
  }

  Future<void> _add(Group group) => _do(() async {
        final l10n = AppLocalizations.of(context)!;
        final stays = l10n.peopleStaysInGroup(_name, group.name);
        final done = l10n.membersAdded(_name, group.name);
        if (await _join(group)) _client.addSnackbar(FHUndoMessage(done, onUndo: () => _leave(group, stays)));
      });

  Future<void> _remove(Group group) => _do(() async {
        final l10n = AppLocalizations.of(context)!;
        final done = l10n.membersRemoved(_name, group.name);
        if (await _leave(group, l10n.peopleStaysInGroup(_name, group.name))) _client.addSnackbar(FHUndoMessage(done, onUndo: () => _join(group)));
      });

  Future<void> _setActive(bool active) => _do(() async {
        final l10n = AppLocalizations.of(context)!;
        try {
          if (active) {
            await widget.bloc.activatePerson(_person);
            _client.addSnackbar(Text(l10n.userActivated(_name)));
          } else {
            await widget.bloc.deletePerson(_person.id, true);
            _client.addSnackbar(Text(l10n.userDeactivated(_name)));
          }
          if (mounted) widget.onChanged();
        } catch (e, s) {
          await _client.dialogError(e, s);
        }
      });

  Future<void> _copyLink() => _do(() async {
        final l10n = AppLocalizations.of(context)!;
        final registration = widget.entry.registration;
        try {
          final link = registration.expired
              ? await widget.bloc.renewRegistration(_person.email)
              : _client.registrationUrl(registration.token);
          await Clipboard.setData(ClipboardData(text: link));
          _client.addSnackbar(Text(registration.expired ? l10n.peopleLinkRenewed : l10n.peopleLinkCopied));
          if (registration.expired && mounted) widget.onChanged();
        } catch (e, s) {
          await _client.dialogError(e, s);
        }
      });

  String get _name => widget.entry.hasName ? _person.name : _person.email;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return Semantics(
      container: true,
      explicitChildNodes: true,
      label: l10n.peopleDetailsOf(_name),
      child: Card(
        margin: EdgeInsets.zero,
        child: Padding(
          padding: const EdgeInsets.all(FHSpace.medium),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
              FHShapeAvatar(_name, size: 56.0),
              const SizedBox(width: FHSpace.medium),
              Expanded(
                child: SelectionArea(
                  child: Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: FHSpace.extraSmall, children: [
                    Text(_name, style: widget.entry.hasName ? theme.textTheme.titleLarge : theme.textTheme.titleMedium),
                    if (widget.entry.hasName) Text(_person.email, style: theme.textTheme.bodyMedium),
                    PersonStatusMark(_person.status, linkExpired: widget.entry.registration.expired),
                  ]),
                ),
              ),
              FHTestId('person-close',
                  child:
                      IconButton(tooltip: l10n.close, icon: const Icon(Icons.close), onPressed: widget.onClose)),
            ]),
            if (widget.entry.registration.token.isNotEmpty && _person.status == PersonStatus.invited) _link(l10n),
            if (!_deactivated) ..._groupsOf(l10n, theme),
            const SizedBox(height: FHSpace.medium),
            const Divider(),
            const SizedBox(height: FHSpace.small),
            _actions(l10n),
          ]),
        ),
      ),
    );
  }

  Widget _link(AppLocalizations l10n) {
    final expired = widget.entry.registration.expired;
    return Padding(
      padding: const EdgeInsets.only(top: FHSpace.medium),
      child: FHNotice(
        kind: expired ? FHNoticeKind.warning : FHNoticeKind.info,
        title: expired ? l10n.peopleLinkHasExpired : l10n.peopleNotRegistered,
        child: Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: FHSpace.small, children: [
          Text(expired ? l10n.peopleRenewLinkHelp : l10n.peopleCopyLinkHelp),
          FHTestId('person-copy-link',
              child: FilledButton.icon(
                icon: const Icon(Icons.content_copy),
                label: Text(expired ? l10n.peopleRenewLink : l10n.peopleCopyLink),
                onPressed: _busy ? null : _copyLink,
              )),
        ]),
      ),
    );
  }

  List<Widget> _groupsOf(AppLocalizations l10n, ThemeData theme) {
    final groups = _groups;
    final names = {for (final p in _portfolios ?? const <Portfolio>[]) p.id: p.name};
    final superuser = groups?.any((g) => g.admin == true && g.portfolioId == null) ?? false;
    final sorted = [...?groups]..sort((a, b) => compareAsciiLowerCase(a.name, b.name));
    final motion = FHMotion.effects(context);
    return [
      const SizedBox(height: FHSpace.large),
      Text(l10n.groups, style: theme.textTheme.titleMedium),
      const SizedBox(height: FHSpace.small),
      if (groups == null)
        _error == null ? const FHLoadingIndicator() : FHLoadingError(error: _error, onRetry: _read)
      else ...[
        AnimatedSize(
          duration: motion.duration,
          curve: motion.curve,
          alignment: Alignment.topCenter,
          child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, spacing: FHSpace.extraSmall, children: [
            if (sorted.isEmpty) Text(l10n.peopleInNoGroups),
            for (final group in sorted) _group(l10n, theme, group, names[group.portfolioId], superuser),
          ]),
        ),
        if (_portfolios!.isNotEmpty) ...[
          const SizedBox(height: FHSpace.small),
          FHTestId('person-add-group',
              child: TextButton.icon(
                icon: Icon(_adding ? Icons.expand_less : Icons.add),
                label: Text(l10n.peopleAddToGroup),
                onPressed: () => setState(() => _adding = !_adding),
              )),
          AnimatedSize(
            duration: motion.duration,
            curve: motion.curve,
            alignment: Alignment.topCenter,
            child: _adding ? _picker(groups) : const SizedBox(width: double.infinity),
          ),
        ],
      ],
    ];
  }

  Widget _picker(List<Group> groups) {
    final already = {for (final g in groups) g.id};
    return SizedBox(
      width: double.infinity,
      child: GroupPicker(
        portfolios: [
          for (final p in _portfolios!)
            Portfolio(
                id: p.id,
                name: p.name,
                version: p.version,
                description: p.description,
                groups: p.groups.where((g) => !already.contains(g.id)).toList())
        ],
        onPicked: _busy ? null : (group, _) => _add(group),
      ),
    );
  }

  Widget _group(AppLocalizations l10n, ThemeData theme, Group group, String? portfolio, bool superuser) {
    final Widget? action;
    if (group.portfolioId == null || !_client.canManageGroupMembers(group.portfolioId)) {
      action = null;
    } else if (superuser && group.admin == true) {
      // a superuser is always in every administrators group: the server puts them back
      action = FHMark(l10n.membersSuperuser);
    } else {
      action = FHTestId('person-remove-group-${group.name}',
          child: IconButton(
              tooltip: l10n.peopleRemoveFrom(group.name),
              icon: const Icon(Icons.close),
              onPressed: _busy ? null : () => _remove(group)));
    }
    return Container(
      constraints: const BoxConstraints(minHeight: 52.0),
      padding: const EdgeInsets.fromLTRB(FHSpace.medium, 4.0, 6.0, 4.0),
      decoration: BoxDecoration(color: theme.colorScheme.surface, borderRadius: FHRadius.medium),
      child: Row(children: [
        Expanded(
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(group.portfolioId == null ? l10n.peopleSuperAdmin : group.name, style: theme.textTheme.titleSmall),
            if (portfolio != null) Text(portfolio, style: theme.textTheme.bodySmall),
          ]),
        ),
        ?action,
      ]),
    );
  }

  Widget _actions(AppLocalizations l10n) {
    if (_deactivated) {
      return FHTestId('person-activate',
          child: FilledButton.tonalIcon(
            icon: const Icon(Icons.restart_alt),
            label: Text(l10n.activate),
            onPressed: _busy ? null : () => _setActive(true),
          ));
    }
    final self = _client.person.id?.id == _person.id;
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Wrap(spacing: FHSpace.small, runSpacing: FHSpace.small, children: [
        FHTestId('person-edit',
            child: FilledButton.tonalIcon(
              icon: const Icon(Icons.edit),
              label: Text(l10n.edit),
              onPressed: () => ManagementRepositoryClientBloc.router.navigateTo('/manage-user', params: {
                'id': [_person.id]
              }),
            )),
        // only a superuser may, and nobody themselves
        if (_client.userIsSuperAdmin && !self)
          FHTestId('person-deactivate',
              child: TextButton(
                style: TextButton.styleFrom(foregroundColor: Theme.of(context).colorScheme.error),
                onPressed: _busy ? null : () => setState(() => _deactivating = !_deactivating),
                child: Text(l10n.peopleDeactivate),
              )),
      ]),
      FHInlineConfirm(
        open: _deactivating,
        title: l10n.peopleDeactivateQuestion(_name),
        detail: l10n.peopleDeactivateDetail,
        busy: _busy,
        actions: [
          FHConfirmAction(
              testId: 'person-confirm-deactivate', label: l10n.peopleDeactivate, onPressed: () => _setActive(false)),
        ],
        keep: l10n.peopleKeepActive,
        onKeep: () => setState(() => _deactivating = false),
      ),
    ]);
  }
}
