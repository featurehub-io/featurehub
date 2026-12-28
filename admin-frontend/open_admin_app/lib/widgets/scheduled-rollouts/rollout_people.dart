import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_boxed_list.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_notice.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/scheduled_rollouts_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Someone who can be made the owner or an editor of a scheduled rollout.
typedef RolloutPerson = ({String id, String name, String email});

RolloutPerson _editor(AnemicPerson p) =>
    (id: p.id, name: p.name, email: p.email ?? '');

/// The reasons [error] was refused, with the names of [people] rather than their ids.
List<String> _reasons(
  AppLocalizations l10n,
  Object error,
  Iterable<RolloutPerson> people,
) {
  final reasons = refusalReasons(error);
  if (reasons.isEmpty) return [l10n.rolloutActionFailed];
  return [
    for (final r in reasons)
      people.fold(r.message, (said, p) => said.replaceAll(p.id, p.name)),
  ];
}

/// what [problem] says someone lacks, as the group permissions screen has it
String _lacks(AppLocalizations l10n, ScheduledRolloutRefusalReason problem) =>
    switch (problem.permission) {
      RoleType.CHANGE_VALUE => l10n.permChangeValue,
      RoleType.UNLOCK => l10n.permUnlock,
      RoleType.LOCK => l10n.permLock,
      RoleType.READ => l10n.permRead,
      _ => problem.message,
    };

class _Lines extends StatelessWidget {
  final List<String> lines;
  final bool bullets;

  const _Lines(this.lines, {this.bullets = false});

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [for (final l in lines) Text(bullets ? '• $l' : l)],
  );
}

class _Heading extends StatelessWidget {
  final String text;

  const _Heading(this.text);

  @override
  Widget build(BuildContext context) => Semantics(
    header: true,
    child: Text(text, style: Theme.of(context).textTheme.titleSmall),
  );
}

class _PersonRow extends StatelessWidget {
  final RolloutPerson person;
  final Widget? trailing;
  final VoidCallback? onTap;
  final bool autofocus;

  _PersonRow(
    this.person, {
    this.trailing,
    this.onTap,
    this.autofocus = false,
  }) : super(key: ValueKey(person.id));

  @override
  Widget build(BuildContext context) => ListTile(
    dense: true,
    autofocus: autofocus,
    contentPadding: const EdgeInsets.symmetric(horizontal: 12.0),
    title: Text(person.name),
    subtitle: Text(person.email),
    trailing: trailing,
    onTap: onTap,
  );
}

/// gives [node] the focus once what it is on has been drawn
void _focusOn(FocusNode? node) =>
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (node?.context != null) node?.requestFocus();
    });

/// Finds someone by name or email. Nothing typed, it shows [suggested].
class _PersonSearch extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final String label;
  final FocusNode focus;
  final List<RolloutPerson> suggested;

  /// the ids of those who can't be chosen
  final Set<String> without;
  final void Function(RolloutPerson person) onChosen;

  /// the server doesn't let them search after all
  final VoidCallback onRefused;

  const _PersonSearch({
    required this.bloc,
    required this.label,
    required this.focus,
    this.suggested = const [],
    required this.without,
    required this.onChosen,
    required this.onRefused,
  });

  @override
  State<_PersonSearch> createState() => _PersonSearchState();
}

class _PersonSearchState extends State<_PersonSearch> {
  static const _settles = Duration(milliseconds: 300);

  final _text = TextEditingController();
  Timer? _typing;
  int _searches = 0;
  bool _searching = false;

  /// null when nothing has been searched for
  ({String text, List<RolloutPerson> people})? _found;
  String? _error;

  @override
  void dispose() {
    _typing?.cancel();
    _text.dispose();
    super.dispose();
  }

  void _typed(String text) {
    _typing?.cancel();
    _typing = Timer(_settles, () => _search(text.trim()));
  }

  Future<void> _search(String text) async {
    // an answer to what was typed before is dropped
    final search = ++_searches;
    List<RolloutPerson>? found;
    String? error;
    if (text.isNotEmpty) {
      setState(() => _searching = true);
      try {
        found = await widget.bloc.findPeople(text);
      } catch (e) {
        if (!mounted) return;
        if (e is ApiException && e.code == 403) return widget.onRefused();
        error = AppLocalizations.of(context)!.rolloutPersonSearchFailed;
      }
    }
    if (!mounted || search != _searches) return;
    setState(() {
      _searching = false;
      _found = found == null ? null : (text: text, people: found);
      _error = error;
    });
  }

  void _choose(RolloutPerson person) {
    _typing?.cancel();
    _searches++;
    _text.clear();
    setState(() {
      _searching = false;
      _found = null;
      _error = null;
    });
    widget.onChosen(person);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final found = _found;
    final shown = [
      for (final p in found?.people ?? widget.suggested)
        if (!widget.without.contains(p.id)) p,
    ];
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.small,
      children: [
        FHTestId(
          'rollout-person-search',
          child: TextField(
            controller: _text,
            focusNode: widget.focus,
            autofocus: true,
            decoration: InputDecoration(
              labelText: widget.label,
              hintText: l10n.rolloutPersonSearch,
              floatingLabelBehavior: FloatingLabelBehavior.always,
              errorText: _error,
              errorMaxLines: 3,
              suffixIcon: _searching ? const _Busy() : null,
            ),
            onChanged: _typed,
          ),
        ),
        if (found != null && shown.isEmpty)
          Semantics(
            liveRegion: true,
            child: Text(l10n.rolloutPersonNone(found.text)),
          ),
        if (found == null && shown.isNotEmpty)
          _Heading(l10n.rolloutCurrentEditors),
        if (shown.isNotEmpty)
          FHBoxedList(
            // what is found afresh starts short again
            key: ValueKey(found?.text),
            rows: [for (final p in shown) _PersonRow(p, onTap: () => _choose(p))],
          ),
      ],
    );
  }
}

/// Something is being waited for. It says nothing to screen readers: in a text field it would change what kind of thing
/// the field is, and Flutter web then puts an empty one in its place, losing what was typed.
class _Busy extends StatelessWidget {
  const _Busy();

  @override
  Widget build(BuildContext context) => const ExcludeSemantics(
    child: SizedBox(
      width: 20.0,
      height: 20.0,
      child: Center(
        child: SizedBox(
          width: 16.0,
          height: 16.0,
          child: CircularProgressIndicator(strokeWidth: 2.0),
        ),
      ),
    ),
  );
}

/// Gives a scheduled rollout to someone else, having said what they lack for it.
class RolloutTransferDialog extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final ScheduledRollout rollout;

  /// called once it has been tried, whether or not it was refused
  final VoidCallback onTried;

  const RolloutTransferDialog({
    super.key,
    required this.bloc,
    required this.rollout,
    required this.onTried,
  });

  @override
  State<RolloutTransferDialog> createState() => _RolloutTransferDialogState();
}

class _RolloutTransferDialogState extends State<RolloutTransferDialog> {
  final _searchFocus = FocusNode();
  final _changeFocus = FocusNode();
  late bool _maySearch = widget.bloc.mrClient.userMaySearchPeople;

  /// null until they have been read
  List<RolloutPerson>? _editors;
  bool _editorsFailed = false;
  RolloutPerson? _chosen;
  ScheduledRolloutOwnerCheck? _check;
  bool _checking = false;
  bool _unchecked = false;
  bool _running = false;

  /// why they can't be made its owner
  List<String> _cannot = const [];

  /// why it wasn't transferred
  List<String> _failed = const [];

  @override
  void initState() {
    super.initState();
    _suggest();
  }

  @override
  void dispose() {
    _searchFocus.dispose();
    _changeFocus.dispose();
    super.dispose();
  }

  /// its editors can see it, and are the likeliest to be given it
  Future<void> _suggest() async {
    try {
      final editors = await widget.bloc.editorsOf(widget.rollout);
      if (mounted) setState(() => _editors = editors.map(_editor).toList());
    } catch (_) {
      if (mounted) setState(() => _editorsFailed = true);
    }
  }

  Future<void> _choose(RolloutPerson person) async {
    setState(() {
      _forget();
      _chosen = person;
      _checking = true;
    });
    _focusOn(_changeFocus);
    ScheduledRolloutOwnerCheck? check;
    var cannot = const <String>[];
    try {
      check = await widget.bloc.checkOwner(widget.rollout, person.id);
    } catch (e) {
      if (!mounted) return;
      if (refusalReasons(e).isNotEmpty) {
        cannot = _reasons(AppLocalizations.of(context)!, e, [person]);
      }
    }
    // someone else has been chosen meanwhile
    if (!mounted || _chosen != person) return;
    setState(() {
      _check = check;
      _checking = false;
      _cannot = cannot;
      _unchecked = check == null && cannot.isEmpty;
    });
  }

  void _forget() {
    _chosen = null;
    _check = null;
    _checking = false;
    _unchecked = false;
    _cannot = const [];
    _failed = const [];
  }

  void _change() {
    setState(_forget);
    _focusOn(_searchFocus);
  }

  Future<void> _transfer(RolloutPerson to) async {
    if (_running) return;
    setState(() {
      _running = true;
      _failed = const [];
    });
    final client = widget.bloc.mrClient;
    final l10n = AppLocalizations.of(context)!;
    try {
      await widget.bloc.transfer(widget.rollout, to.id);
      client.addSnackbar(
        Text(l10n.rolloutTransferred(to.name, widget.rollout.name)),
      );
      // closed meanwhile, it isn't the one that is showing
      if (mounted) client.removeOverlay();
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _running = false;
        _failed = _reasons(l10n, e, [to]);
      });
    } finally {
      widget.onTried();
    }
  }

  /// whether they are about to lose the right to edit it
  bool get _losesEdit {
    final bloc = widget.bloc;
    return bloc.owns(widget.rollout) &&
        !bloc.mrClient.userIsCurrentPortfolioAdmin &&
        !(_editors ?? const []).any(
          (e) => e.id == bloc.mrClient.person.id?.id,
        );
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final chosen = _chosen;
    final enabler = widget.rollout.enabler?.name;
    final enabled = const {
      ScheduledRolloutStatus.SCHEDULED,
      ScheduledRolloutStatus.RUNNING,
    }.contains(widget.rollout.status);
    final ready =
        chosen != null && !_checking && _cannot.isEmpty && !_running;
    return FHAlertDialog(
      title: Text('${l10n.rolloutTransfer}: ${widget.rollout.name}'),
      content: SizedBox(
        width: 480,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 12.0,
          children: [
            Text(
              [
                l10n.rolloutTransferHelp,
                if (enabled && enabler != null)
                  l10n.rolloutTransferStaysEnabled(enabler),
              ].join(' '),
            ),
            if (_losesEdit) Text(l10n.rolloutTransferLosesEdit),
            if (chosen != null)
              ..._given(l10n, chosen)
            else if (_maySearch)
              _PersonSearch(
                bloc: widget.bloc,
                label: l10n.rolloutNewOwner,
                focus: _searchFocus,
                suggested: _editors ?? const [],
                without: {?widget.rollout.owner?.id},
                onChosen: _choose,
                onRefused: () => setState(() => _maySearch = false),
              )
            else
              ..._editorsOnly(l10n),
          ],
        ),
      ),
      actions: [
        FHFlatButtonTransparent(
          title: l10n.cancel,
          keepCase: true,
          onPressed: widget.bloc.mrClient.removeOverlay,
        ),
        FHTestId(
          'rollout-transfer-ok',
          child: FilledButton(
            onPressed: ready ? () => _transfer(chosen) : null,
            child: Text(
              _running ? l10n.rolloutTransferring : l10n.rolloutTransfer,
            ),
          ),
        ),
      ],
    );
  }

  /// who someone that can't search can give it to
  List<Widget> _editorsOnly(AppLocalizations l10n) {
    if (_editorsFailed) {
      return [
        FHNotice(kind: FHNoticeKind.error, title: l10n.rolloutEditorsFailed),
      ];
    }
    final editors = _editors;
    if (editors == null) return const [_Busy()];
    final others = [
      for (final e in editors)
        if (e.id != widget.rollout.owner?.id) e,
    ];
    if (others.isEmpty) {
      return [
        FHNotice(
          kind: FHNoticeKind.info,
          title: l10n.rolloutTransferNobodyTitle,
          child: Text(l10n.rolloutTransferNobody),
        ),
      ];
    }
    return [
      _Heading(l10n.rolloutChooseEditor),
      FHBoxedList(
        rows: [
          for (final (i, e) in others.indexed)
            _PersonRow(e, autofocus: i == 0, onTap: () => _choose(e)),
        ],
      ),
      Text(l10n.rolloutTransferAskAdmin),
    ];
  }

  /// who it is to be given to, and what to know before it is
  List<Widget> _given(AppLocalizations l10n, RolloutPerson person) => [
    _Heading(l10n.rolloutNewOwner),
    FHBoxedList(
      rows: [
        _PersonRow(
          person,
          trailing: TextButton(
            focusNode: _changeFocus,
            onPressed: _running ? null : _change,
            child: Text(
              l10n.rolloutChangePerson,
              semanticsLabel: l10n.rolloutChooseAnother,
            ),
          ),
        ),
      ],
    ),
    ..._checked(l10n, person),
    if (_failed.isNotEmpty)
      FHNotice(
        kind: FHNoticeKind.error,
        title: l10n.rolloutTransferFailed,
        child: _Lines(_failed),
      ),
  ];

  List<Widget> _checked(AppLocalizations l10n, RolloutPerson person) {
    if (_checking) {
      return [
        Semantics(
          liveRegion: true,
          child: Row(
            spacing: FHSpace.small,
            children: [
              const _Busy(),
              Expanded(child: Text(l10n.rolloutTransferChecking(person.name))),
            ],
          ),
        ),
      ];
    }
    if (_cannot.isNotEmpty) {
      return [
        FHNotice(
          kind: FHNoticeKind.error,
          title: l10n.rolloutTransferCannot(person.name),
          child: _Lines(_cannot),
        ),
      ];
    }
    if (_unchecked) {
      return [
        FHNotice(
          title: l10n.rolloutTransferUnchecked(person.name),
          child: Builder(
            builder: (context) => Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(l10n.rolloutTransferUncheckedHelp(person.name)),
                TextButton(
                  style: TextButton.styleFrom(
                    padding: EdgeInsets.zero,
                    foregroundColor: DefaultTextStyle.of(context).style.color,
                    textStyle: const TextStyle(
                      decoration: TextDecoration.underline,
                    ),
                  ),
                  onPressed: _running ? null : () => _choose(person),
                  child: Text(l10n.rolloutTryAgain),
                ),
              ],
            ),
          ),
        ),
      ];
    }
    final check = _check;
    if (check == null) return const [];
    final environment = widget.bloc.environmentOf(widget.rollout);
    final lacks = {for (final p in check.ownerProblems) _lacks(l10n, p)};
    return [
      if (lacks.isEmpty)
        FHNotice(
          kind: FHNoticeKind.success,
          title: l10n.rolloutTransferReady(person.name, environment),
        )
      else
        FHNotice(
          title: l10n.rolloutTransferLacks(
            lacks.length,
            person.name,
            environment,
          ),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: FHSpace.extraSmall,
            children: [
              _Lines([...lacks], bullets: true),
              Text(l10n.rolloutTransferLacksHelp(lacks.length, person.name)),
            ],
          ),
        ),
      if (check.willPause)
        FHNotice(
          title: l10n.rolloutTransferWillPause,
          child: _whyItPauses(l10n, check.enablerProblems, environment),
        ),
    ];
  }

  Widget _whyItPauses(
    AppLocalizations l10n,
    List<ScheduledRolloutRefusalReason> problems,
    String environment,
  ) {
    final enabler = widget.rollout.enabler?.name;
    if (enabler == null) return _Lines([for (final p in problems) p.message]);
    if (problems.any(
      (p) => p.code == ScheduledRolloutRefusalCode.ENABLER_ARCHIVED,
    )) {
      return Text(l10n.rolloutTransferEnablerGone(enabler));
    }
    final lacks = {for (final p in problems) _lacks(l10n, p)};
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      spacing: FHSpace.extraSmall,
      children: [
        Text(
          l10n.rolloutTransferEnablerLacks(lacks.length, enabler, environment),
        ),
        _Lines([...lacks], bullets: true),
      ],
    );
  }
}

/// Who may edit a scheduled rollout besides its owner and portfolio admins. Everyone who can see it can look, and its
/// owner can change them.
class RolloutEditorsDialog extends StatefulWidget {
  final ScheduledRolloutsBloc bloc;
  final ScheduledRollout rollout;
  final bool canChange;

  const RolloutEditorsDialog({
    super.key,
    required this.bloc,
    required this.rollout,
    required this.canChange,
  });

  @override
  State<RolloutEditorsDialog> createState() => _RolloutEditorsDialogState();
}

class _RolloutEditorsDialogState extends State<RolloutEditorsDialog> {
  final _searchFocus = FocusNode();

  /// the button that takes each of them away, by their id
  final _removeFocus = <String, FocusNode>{};
  late bool _maySearch = widget.bloc.mrClient.userMaySearchPeople;

  /// null until they have been read
  List<RolloutPerson>? _editors;

  /// the ids of those it has now
  Set<String> _saved = const {};
  bool _readFailed = false;
  bool _running = false;
  List<String> _failed = const [];

  @override
  void initState() {
    super.initState();
    _read();
  }

  @override
  void dispose() {
    _searchFocus.dispose();
    for (final f in _removeFocus.values) {
      f.dispose();
    }
    super.dispose();
  }

  Future<void> _read() async {
    try {
      final editors = await widget.bloc.editorsOf(widget.rollout);
      if (!mounted) return;
      setState(() {
        _editors = editors.map(_editor).toList();
        _saved = {for (final e in editors) e.id};
      });
    } catch (_) {
      if (mounted) setState(() => _readFailed = true);
    }
  }

  void _change(List<RolloutPerson> editors) => setState(() {
    _editors = editors;
    _failed = const [];
  });

  /// The newest is first, or it could be out of sight at the end of a long list.
  void _add(RolloutPerson person) {
    if (_running) return;
    _change([person, ...?_editors]);
    _focusOn(_searchFocus);
  }

  void _remove(List<RolloutPerson> editors, int at) {
    final left = [...editors]..removeAt(at);
    _change(left);
    // on to the next, or the one before if that was the last
    _focusOn(
      left.isEmpty
          ? _searchFocus
          : _removeFocus[left[at < left.length ? at : at - 1].id],
    );
  }

  Future<void> _save(List<RolloutPerson> editors) async {
    if (_running) return;
    setState(() {
      _running = true;
      _failed = const [];
    });
    final client = widget.bloc.mrClient;
    final l10n = AppLocalizations.of(context)!;
    try {
      await widget.bloc.setEditors(widget.rollout, [
        for (final e in editors) e.id,
      ]);
      client.addSnackbar(Text(l10n.rolloutEditorsSaved(widget.rollout.name)));
      if (mounted) client.removeOverlay();
    } catch (e) {
      if (!mounted) return;
      setState(() {
        _running = false;
        _failed = _reasons(l10n, e, editors);
      });
    }
  }

  String _help(AppLocalizations l10n) {
    final owner = widget.rollout.owner?.name;
    if (widget.rollout.archivedAt != null) return l10n.rolloutEditorsArchived;
    return widget.canChange || owner == null
        ? l10n.rolloutEditorsHelp(widget.bloc.environmentOf(widget.rollout))
        : l10n.rolloutEditorsOwnerOnly(owner);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final editors = _editors;
    final canChange = widget.canChange && editors != null && !_running;
    final changed =
        editors != null &&
        (editors.length != _saved.length ||
            editors.any((e) => !_saved.contains(e.id)));
    return FHAlertDialog(
      title: Text('${l10n.rolloutEditors}: ${widget.rollout.name}'),
      content: SizedBox(
        width: 480,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.start,
          spacing: 12.0,
          children: [
            Text(_help(l10n)),
            if (editors == null)
              _readFailed
                  ? FHNotice(
                      kind: FHNoticeKind.error,
                      title: l10n.rolloutEditorsFailed,
                    )
                  : const _Busy()
            else ...[
              if (widget.canChange && _maySearch)
                _PersonSearch(
                  bloc: widget.bloc,
                  label: l10n.rolloutEditorAdd,
                  focus: _searchFocus,
                  without: {
                    ?widget.rollout.owner?.id,
                    for (final e in editors) e.id,
                  },
                  onChosen: _add,
                  onRefused: () => setState(() => _maySearch = false),
                ),
              _Heading(
                editors.isEmpty
                    ? l10n.rolloutEditorsNone
                    : l10n.rolloutEditorsCount(editors.length),
              ),
              if (editors.isNotEmpty)
                FHBoxedList(
                  rows: [
                    for (final (i, e) in editors.indexed)
                      _PersonRow(
                        e,
                        trailing: widget.canChange
                            ? IconButton(
                                focusNode: _removeFocus.putIfAbsent(
                                  e.id,
                                  FocusNode.new,
                                ),
                                icon: const Icon(Icons.close),
                                tooltip: l10n.rolloutEditorRemove(e.name),
                                onPressed: canChange
                                    ? () => _remove(editors, i)
                                    : null,
                              )
                            : null,
                      ),
                  ],
                ),
              if (widget.canChange && !_maySearch)
                FHNotice(
                  kind: FHNoticeKind.info,
                  title: editors.isEmpty
                      ? l10n.rolloutEditorsCannotAddAny
                      : l10n.rolloutEditorsCannotAdd,
                  child: Text(l10n.rolloutPersonSearchRefused),
                ),
            ],
            if (_failed.isNotEmpty)
              FHNotice(
                kind: FHNoticeKind.error,
                title: l10n.rolloutEditorsNotSaved,
                child: _Lines(_failed),
              ),
          ],
        ),
      ),
      actions: [
        FHFlatButtonTransparent(
          title: widget.canChange ? l10n.cancel : l10n.close,
          keepCase: true,
          onPressed: widget.bloc.mrClient.removeOverlay,
        ),
        if (widget.canChange)
          FHTestId(
            'rollout-editors-ok',
            child: FilledButton(
              onPressed: canChange && changed ? () => _save(editors) : null,
              child: Text(l10n.save),
            ),
          ),
      ],
    );
  }
}
