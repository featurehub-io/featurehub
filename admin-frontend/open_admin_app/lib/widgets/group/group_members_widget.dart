import 'dart:async';

import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_mark.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/common/fh_undo_message.dart';
import 'package:open_admin_app/widgets/group/group_bloc.dart';

/// Who is in [group], with one field that finds them, and finds people to add. Adding and removing happen at once, and
/// each can be undone.
class GroupMembersWidget extends StatefulWidget {
  final GroupBloc bloc;
  final Group group;

  /// how long after the last key people are searched for
  static const searchDelay = Duration(milliseconds: 300);

  const GroupMembersWidget({super.key, required this.bloc, required this.group});

  @override
  State<GroupMembersWidget> createState() => _GroupMembersState();
}

class _GroupMembersState extends State<GroupMembersWidget> {
  static const _page = 50;

  final _find = TextEditingController();
  final _findFocus = FocusNode();
  Timer? _searchSoon;

  /// what [_people] was found for: null until the first answer
  String? _foundFor;
  List<Person> _people = const [];
  bool _more = false;
  bool _searchFailed = false;

  /// who is being added or removed
  final _busy = <String>{};
  int _limit = _page;

  String get _query => _find.text.trim();

  @override
  void dispose() {
    _searchSoon?.cancel();
    _find.dispose();
    _findFocus.dispose();
    super.dispose();
  }

  void _typed() {
    _searchSoon?.cancel();
    if (_query.isNotEmpty) _searchSoon = Timer(GroupMembersWidget.searchDelay, _search);
    setState(() => _limit = _page);
  }

  Future<void> _search() async {
    final query = _query;
    try {
      final found = await widget.bloc.findPeople(query);
      if (!mounted || query != _query) return;
      setState(() {
        _foundFor = query;
        _people = found.people;
        _more = found.more;
        _searchFailed = false;
      });
    } catch (_) {
      if (!mounted || query != _query) return;
      setState(() {
        _foundFor = query;
        _people = const [];
        _more = false;
        _searchFailed = true;
      });
    }
  }

  /// People found who aren't in the group.
  List<Person> get _toAdd {
    if (_foundFor != _query) return const [];
    final members = {for (final m in widget.group.simpleMembers) m.id};
    return _people.where((p) => p.id != null && !members.contains(p.id!.id)).toList();
  }

  /// Whether it was done.
  Future<bool> _change(String id, Future<bool> Function() change, String done, Future<bool> Function() undo) async {
    if (!_busy.add(id)) return false;
    setState(() {});
    final client = widget.bloc.mrClient;
    final changed = await change();
    if (changed) client.addSnackbar(FHUndoMessage(done, onUndo: undo));
    _busy.remove(id);
    if (mounted) setState(() {});
    return changed;
  }

  Future<bool> _leave(Group group, String id, String name, AppLocalizations l10n) async {
    final client = widget.bloc.mrClient;
    final removal = await widget.bloc.removeFromGroup(group, id);
    if (removal == Removal.stays) client.addSnackbar(Text(l10n.membersStay(name, group.name)));
    return removal == Removal.removed;
  }

  Future<void> _add(Person person) async {
    final l10n = AppLocalizations.of(context)!;
    final group = widget.group;
    final id = person.id!.id;
    final name = person.name ?? person.email ?? '';
    final typed = _find.text;
    final added = await _change(id, () => widget.bloc.addToGroup(group, id), l10n.membersAdded(name, group.name),
        () => _leave(group, id, name, l10n));
    // someone else may have been typed meanwhile, and one who wasn't added is still wanted
    if (!added || !mounted || group.id != widget.group.id || _find.text != typed) return;
    // ready for the next one
    _find.clear();
    _typed();
    _findFocus.requestFocus();
  }

  void _remove(AnemicPerson member) {
    final group = widget.group;
    final l10n = AppLocalizations.of(context)!;
    _change(
        member.id,
        () => _leave(group, member.id, member.name, l10n),
        l10n.membersRemoved(member.name, group.name),
        () => widget.bloc.addToGroup(group, member.id));
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final canManage = widget.bloc.mrClient.canManageGroupMembers(widget.group.portfolioId);
    final effects = FHMotion.effects(context);
    final query = _query.toLowerCase();
    // until then the field can be typed in, but who is a member already isn't known
    final ready = widget.bloc.hasMembers(widget.group);
    final members = widget.group.simpleMembers
        .where((m) => m.name.toLowerCase().contains(query) || (_emailOf(m)?.toLowerCase().contains(query) ?? false))
        .toList();
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        FHTestId('group-member-find',
            child: TextField(
              controller: _find,
              focusNode: _findFocus,
              onChanged: (_) => _typed(),
              // enter adds the only one it can mean
              onSubmitted: (_) {
                final only = _toAdd.singleOrNull;
                if (canManage && ready && only != null && !_more) _add(only);
                _findFocus.requestFocus();
              },
              decoration: InputDecoration(
                labelText: l10n.membersFindOrAdd,
                prefixIcon: const Icon(Icons.search),
                suffixIcon: _query.isEmpty
                    ? null
                    : IconButton(
                        tooltip: l10n.clearSearch,
                        icon: const Icon(Icons.close),
                        onPressed: () {
                          _find.clear();
                          _typed();
                        }),
              ),
            )),
        AnimatedSize(
          duration: effects.duration,
          curve: effects.curve,
          alignment: Alignment.topLeft,
          child: query.isEmpty || !canManage || !ready ? const SizedBox(width: double.infinity) : _found(l10n, theme),
        ),
        const SizedBox(height: FHSpace.small),
        if (!ready)
          const FHLoadingIndicator()
        else if (members.isEmpty)
          Padding(
            padding: const EdgeInsets.all(FHSpace.medium),
            child: Text(query.isEmpty ? l10n.membersCount(0) : l10n.membersNoneMatch(_query),
                style: theme.textTheme.bodyMedium),
          ),
        // an email address is often wanted elsewhere
        SelectionArea(
          child: _FoldingRows(
            // only a change to the group folds: finding someone shows them at once
            listKey: '${widget.group.id}/$query/$_limit',
            rows: {for (final m in members.take(_limit)) m.id: m},
            build: (m) => _MemberRow(
              name: m.name,
              email: _emailOf(m),
              machine: m.type != PersonType.person,
              action: !canManage
                  ? null
                  : _isFixed(m)
                      ? FHMark(l10n.membersSuperuser)
                      : FHTestId('group-member-remove-${_emailOf(m) ?? m.name}',
                          child: IconButton(
                              tooltip: l10n.membersRemoveNamed(m.name),
                              icon: const Icon(Icons.close),
                              onPressed: _busy.contains(m.id) ? null : () => _remove(m))),
            ),
          ),
        ),
        if (members.length > _limit)
          Align(
            child: TextButton(onPressed: () => setState(() => _limit += _page), child: Text(l10n.membersShowMore)),
          ),
      ],
    );
  }

  /// A superuser is always in every administrators group: the server puts them back.
  bool _isFixed(AnemicPerson member) => widget.group.admin == true && widget.group.superMembers.contains(member.id);

  /// an admin service account has none, or one that was made up for it
  static String? _emailOf(AnemicPerson member) => member.type == PersonType.person ? member.email : null;

  Widget _found(AppLocalizations l10n, ThemeData theme) {
    final people = _toAdd;
    final waiting = _foundFor != _query;
    return Padding(
      padding: const EdgeInsets.only(top: FHSpace.small),
      child: DecoratedBox(
        decoration: BoxDecoration(color: theme.colorScheme.surfaceContainerHigh, borderRadius: FHRadius.large),
        child: Padding(
          padding: const EdgeInsets.all(FHSpace.small),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              if (waiting)
                const FHLoadingIndicator()
              else if (people.isEmpty)
                Padding(
                  padding: const EdgeInsets.all(FHSpace.small),
                  child: Text(_searchFailed ? l10n.membersSearchFailed : l10n.membersNoOneElse(_query)),
                ),
              for (final person in people)
                _MemberRow(
                  name: person.name ?? '',
                  email: person.email,
                  machine: person.personType == PersonType.serviceAccount,
                  action: FHTestId('group-member-add-${person.email}',
                      child: Semantics(
                        label: l10n.membersAddNamed(person.name ?? person.email ?? ''),
                        child: FilledButton.tonalIcon(
                          icon: const Icon(Icons.add),
                          label: ExcludeSemantics(child: Text(l10n.membersAdd)),
                          onPressed: _busy.contains(person.id!.id) ? null : () => _add(person),
                        ),
                      )),
                ),
              if (!waiting && _more)
                Padding(
                    padding: const EdgeInsets.all(FHSpace.small),
                    child: Text(l10n.membersMorePeople, style: theme.textTheme.bodySmall)),
            ],
          ),
        ),
      ),
    );
  }
}

class _MemberRow extends StatelessWidget {
  final String name;
  final String? email;
  final bool machine;
  final Widget? action;

  const _MemberRow({required this.name, required this.email, required this.machine, required this.action});

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Padding(
      padding: const EdgeInsets.symmetric(horizontal: FHSpace.small, vertical: 6.0),
      child: Row(spacing: 12.0, children: [
        FHShapeAvatar(name, machine: machine),
        Expanded(
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(name, style: text.titleSmall, overflow: TextOverflow.ellipsis),
            if (email != null) Text(email!, style: text.bodySmall, overflow: TextOverflow.ellipsis),
          ]),
        ),
        if (machine) FHMark(AppLocalizations.of(context)!.membersMachine),
        ?action,
      ]),
    );
  }
}

/// Rows that fold away when they are taken out of [rows], and unfold when they are put in. When [listKey] changes it is
/// another list, which is shown as it is.
class _FoldingRows extends StatefulWidget {
  final String listKey;
  final Map<String, AnemicPerson> rows;
  final Widget Function(AnemicPerson row) build;

  const _FoldingRows({required this.listKey, required this.rows, required this.build});

  @override
  State<_FoldingRows> createState() => _FoldingRowsState();
}

class _FoldingRowsState extends State<_FoldingRows> {
  /// in order, with those that are still folding away
  late Map<String, AnemicPerson> _shown = widget.rows;

  /// those that weren't there when the list was first shown
  final _added = <String>{};

  @override
  void didUpdateWidget(_FoldingRows old) {
    super.didUpdateWidget(old);
    if (old.listKey != widget.listKey) {
      _shown = widget.rows;
      _added.clear();
      return;
    }
    _added.addAll(widget.rows.keys.where((id) => !_shown.containsKey(id)));
    final order = widget.rows.keys.toList();
    String? before;
    for (final id in _shown.keys) {
      // one that is going stays after the one it was after
      if (!widget.rows.containsKey(id)) order.insert(before == null ? 0 : order.indexOf(before) + 1, id);
      before = id;
    }
    _shown = {for (final id in order) id: widget.rows[id] ?? _shown[id]!};
  }

  @override
  Widget build(BuildContext context) => Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          for (final MapEntry(key: id, value: row) in _shown.entries)
            _Fold(
              key: ValueKey('${widget.listKey}/$id'),
              open: widget.rows.containsKey(id),
              unfolds: _added.contains(id),
              onFolded: () => setState(() {
                _shown = {..._shown}..remove(id);
                _added.remove(id);
              }),
              child: widget.build(row),
            ),
        ],
      );
}

class _Fold extends StatefulWidget {
  final bool open;

  /// whether it starts folded
  final bool unfolds;
  final VoidCallback onFolded;
  final Widget child;

  const _Fold({super.key, required this.open, required this.unfolds, required this.onFolded, required this.child});

  @override
  State<_Fold> createState() => _FoldState();
}

class _FoldState extends State<_Fold> with SingleTickerProviderStateMixin {
  late final _controller = AnimationController(vsync: this, value: widget.unfolds ? 0.0 : 1.0)
    ..addStatusListener((status) {
      if (status == AnimationStatus.dismissed && !widget.open) widget.onFolded();
    });

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _controller.duration = FHMotion.effects(context).duration;
    if (widget.open) _controller.forward();
  }

  @override
  void didUpdateWidget(_Fold old) {
    super.didUpdateWidget(old);
    if (old.open == widget.open) return;
    if (widget.open) {
      _controller.forward();
    } else {
      // with no animation it is folded at once, and a list can't change while it is being built
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted && !widget.open) _controller.reverse();
      });
    }
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => IgnorePointer(
        ignoring: !widget.open,
        child: ExcludeSemantics(
          excluding: !widget.open,
          child: SizeTransition(
            sizeFactor: _controller,
            alignment: Alignment.topLeft,
            child: FadeTransition(opacity: _controller, child: widget.child),
          ),
        ),
      );
}
