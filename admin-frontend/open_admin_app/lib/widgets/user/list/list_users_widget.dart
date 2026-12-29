import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:intl/intl.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_choice_group.dart';
import 'package:open_admin_app/widgets/common/fh_remote_table.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/user/common/person_status_mark.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:open_admin_app/widgets/user/list/person_details.dart';

/// Everyone in the organisation, a page at a time, to search and to filter by status. Picking someone shows their
/// details beside the list, or in its place where there isn't room for both.
class PersonListWidget extends StatefulWidget {
  /// how long after the last key people are searched for
  static const searchDelay = Duration(milliseconds: 300);

  const PersonListWidget({super.key});

  @override
  PersonListWidgetState createState() => PersonListWidgetState();
}

class PersonListWidgetState extends State<PersonListWidget> {
  static const _detailsWidth = 380.0;

  late final PersonTableSource _source;
  late final ListUsersBloc _bloc;
  final _find = TextEditingController();
  Timer? _searchSoon;

  /// so the list stays on its page when it moves to make room for the details
  final _tableKey = GlobalKey();

  SearchPersonEntry? _open;

  /// whether [_open] was changed, so what the server next says about them is what they are
  bool _stale = false;

  @override
  void initState() {
    super.initState();
    _bloc = BlocProvider.of<ListUsersBloc>(context);
    _source = PersonTableSource(_bloc, _pick)..addListener(_loaded);
  }

  @override
  void dispose() {
    _searchSoon?.cancel();
    _find.dispose();
    _source.dispose();
    super.dispose();
  }

  void _pick(SearchPersonEntry entry) {
    setState(() => _open = _open?.person.id == entry.person.id ? null : entry);
    _stale = false;
    _source.openId = _open?.person.id;
  }

  void _close() {
    setState(() => _open = null);
    _source.openId = null;
  }

  void _loaded() {
    final open = _open;
    if (open == null || _source.loading || _source.error != null) return;
    final now = _source.rows.firstWhereOrNull((e) => e.person.id == open.person.id);
    if (now != null) {
      _stale = false;
      if (!identical(now, open)) setState(() => _open = now);
    } else if (_stale) {
      // such as someone who was just deactivated, in a list of who is active
      _stale = false;
      _close();
    }
  }

  void _search(String text) {
    _searchSoon?.cancel();
    _searchSoon = Timer(PersonListWidget.searchDelay, () => _source.search(text));
    setState(() {});
  }

  void _clear() {
    _searchSoon?.cancel();
    _find.clear();
    setState(_source.showEveryone);
  }

  @override
  Widget build(BuildContext context) {
    return LayoutBuilder(builder: (context, constraints) {
      final open = _open;
      final beside = constraints.maxWidth >= FHWindow.expanded;
      final list = KeyedSubtree(
          key: _tableKey,
          child: _list(open == null || !beside
              ? constraints.maxWidth
              : constraints.maxWidth - _detailsWidth - FHSpace.medium));
      if (open == null) return list;
      final details = _Arrive(
        key: ValueKey(open.person.id),
        child: PersonDetails(
          bloc: _bloc,
          entry: open,
          onClose: _close,
          onGroupCount: (count) => _source.setGroupCount(open.person.id, count),
          onChanged: () {
            _stale = true;
            _source.showPageFrom(_source.firstRowIndex);
          },
        ),
      );
      if (beside) {
        return Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
          Expanded(child: list),
          const SizedBox(width: FHSpace.medium),
          SizedBox(width: _detailsWidth, child: details),
        ]);
      }
      return Column(children: [details, Offstage(child: list)]);
    });
  }

  Widget _list(double width) {
    final l10n = AppLocalizations.of(context)!;
    final roomy = width >= FHWindow.medium;
    final hasLocal = _bloc.mrClient.identityProviders.hasLocal;
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Wrap(
        spacing: FHSpace.medium,
        runSpacing: FHSpace.medium,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 360.0),
            child: FHTestId('people-search',
                child: TextField(
                  controller: _find,
                  onChanged: _search,
                  decoration: InputDecoration(
                    labelText: l10n.peopleSearch,
                    prefixIcon: const Icon(Icons.search),
                    suffixIcon: _find.text.isEmpty
                        ? null
                        : IconButton(
                            tooltip: l10n.clearSearch,
                            icon: const Icon(Icons.close),
                            onPressed: () {
                              _find.clear();
                              _search('');
                            }),
                  ),
                )),
          ),
          FHChoiceGroup<PersonStatus?>(
            label: l10n.peopleShow,
            value: _source.status,
            onChanged: (status) => setState(() => _source.filterBy(status)),
            choices: [
              FHChoice(null, l10n.peopleEveryone, testId: 'people-show-everyone'),
              FHChoice(PersonStatus.active, l10n.peopleActive, testId: 'people-show-active'),
              FHChoice(PersonStatus.invited, hasLocal ? l10n.peopleWaiting : l10n.peopleNotSignedIn,
                  testId: 'people-show-invited'),
              FHChoice(PersonStatus.deactivated, l10n.peopleDeactivated, testId: 'people-show-deactivated'),
            ],
          ),
        ],
      ),
      const SizedBox(height: FHSpace.medium),
      SelectionArea(
        child: FHRemoteTable(
          availableRowsPerPage: const [10, 20, 50, 100],
          rowHeight: 64.0,
          columns: [
            DataColumn(label: Text(l10n.columnName), onSort: _source.sort),
            DataColumn(label: Text(l10n.columnStatus), onSort: _source.sort),
            if (roomy) ...[
              DataColumn(label: Text(l10n.groups)),
              DataColumn(label: Text(l10n.peopleLastSignIn)),
            ],
          ],
          // the cells are drawn by the source, which has to draw as many as there are columns
          source: _source
            ..roomy = roomy
            // what is left beside the status, so a long email address doesn't make a phone's list scroll sideways
            ..nameWidth = roomy ? width * 0.45 : (width - 210.0).clamp(120.0, double.infinity),
          whenEmpty: Padding(
            padding: const EdgeInsets.all(FHSpace.large),
            child: Column(spacing: FHSpace.small, children: [
              Text(l10n.peopleNoneMatch),
              FHTestId('people-clear', child: TextButton(onPressed: _clear, child: Text(l10n.peopleClear))),
            ]),
          ),
        ),
      ),
    ]);
  }
}

/// Fades and slides [child] in from the side when it is first shown.
class _Arrive extends StatelessWidget {
  final Widget child;

  const _Arrive({super.key, required this.child});

  @override
  Widget build(BuildContext context) {
    final motion = FHMotion.standard(context);
    return TweenAnimationBuilder<double>(
      tween: Tween(begin: 0.0, end: 1.0),
      duration: motion.duration,
      curve: motion.curve,
      child: child,
      builder: (context, t, child) => Opacity(
          opacity: t.clamp(0.0, 1.0),
          child: Transform.translate(offset: Offset((1 - t) * 24.0, 0.0), child: child)),
    );
  }
}

/// The people the list shows.
class PersonTableSource extends RemoteTableSource<SearchPersonEntry> {
  final ListUsersBloc bloc;
  final void Function(SearchPersonEntry entry) onPick;

  String _search = '';
  PersonStatus? _status;
  String? _openId;

  /// those that changed since the page was read, by person
  final _groupCounts = <String, int>{};

  /// whether there is room for the groups and the last sign in
  bool roomy = true;
  double nameWidth = double.infinity;

  PersonTableSource(this.bloc, this.onPick);

  PersonStatus? get status => _status;

  void search(String text) {
    final search = text.toLowerCase().trim();
    if (search == _search) return;
    _search = search;
    reload();
  }

  void filterBy(PersonStatus? status) {
    if (status == _status) return;
    _status = status;
    reload();
  }

  void showEveryone() {
    _search = '';
    _status = null;
    reload();
  }

  /// whose details are shown
  set openId(String? id) {
    _openId = id;
    notifyListeners();
  }

  void setGroupCount(String personId, int count) {
    if (_groupCounts[personId] == count) return;
    _groupCounts[personId] = count;
    notifyListeners();
  }

  @override
  Future<RemoteTablePage<SearchPersonEntry>> fetchPage() async {
    final data = await bloc.findPeople(rowsPerPage, firstRowIndex, _search.isNotEmpty ? _search : null,
        sortAscending ? SortOrder.ASC : SortOrder.DESC, PersonType.person,
        includeDeactivated: true,
        status: _status,
        sortBy: sortColumnIndex == 1 ? SearchPersonSortBy.activationStatus : SearchPersonSortBy.name);
    _groupCounts.clear();
    return RemoteTablePage(data.max, bloc.transformPeople(data));
  }

  @override
  DataRow buildRow(int index, SearchPersonEntry item) {
    final person = item.person;
    return DataRow(
      key: ValueKey(person.id),
      selected: person.id == _openId,
      onSelectChanged: (_) => onPick(item),
      cells: [
        DataCell(ConstrainedBox(
            constraints: BoxConstraints(maxWidth: nameWidth),
            child: _Who(item, open: person.id == _openId, onPick: () => onPick(item)))),
        DataCell(PersonStatusMark(person.status, linkExpired: item.registration.expired)),
        if (roomy) ...[
          DataCell(Text('${_groupCounts[person.id] ?? person.groupCount}')),
          DataCell(_LastSignIn(person.whenLastAuthenticated)),
        ],
      ],
    );
  }
}

/// A button as well as the row being one, as a row can't be reached with the keyboard.
class _Who extends StatelessWidget {
  final SearchPersonEntry entry;
  final bool open;
  final VoidCallback onPick;

  const _Who(this.entry, {required this.open, required this.onPick});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final person = entry.person;
    return FHTestId('person-${person.email}',
        child: Semantics(
          button: true,
          expanded: open,
          child: InkWell(
            borderRadius: FHRadius.small,
            onTap: onPick,
            child: Row(mainAxisSize: MainAxisSize.min, spacing: 12.0, children: [
              FHShapeAvatar(entry.hasName ? person.name : person.email),
              Flexible(
                child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      entry.hasName
                          ? Text(person.name, style: text.titleSmall, overflow: TextOverflow.ellipsis)
                          : Text(l10n.notYetRegistered, style: text.bodyMedium, overflow: TextOverflow.ellipsis),
                      Text(person.email, style: text.bodySmall, overflow: TextOverflow.ellipsis),
                    ]),
              ),
            ]),
          ),
        ));
  }
}

/// The day, said as people say it while it is recent. The time is in the tooltip.
class _LastSignIn extends StatelessWidget {
  final DateTime? when;

  const _LastSignIn(this.when);

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    if (when == null) return Text(l10n.peopleNever);
    final locale = Localizations.localeOf(context).toString();
    final local = when!.toLocal();
    final now = DateTime.now();
    // in UTC, where every day is as long
    final days = DateTime.utc(now.year, now.month, now.day)
        .difference(DateTime.utc(local.year, local.month, local.day))
        .inDays;
    return Tooltip(
      message: DateFormat.yMMMd(locale).add_Hm().format(local),
      child: Text(switch (days) {
        <= 0 => l10n.peopleToday,
        1 => l10n.peopleYesterday,
        < 7 => l10n.peopleDaysAgo('$days'),
        _ => DateFormat.yMMMd(locale).format(local),
      }),
    );
  }
}
