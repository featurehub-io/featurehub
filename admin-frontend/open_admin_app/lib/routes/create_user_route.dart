import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_card.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/user/common/group_picker.dart';
import 'package:open_admin_app/widgets/user/create/email_addresses_field.dart';
import 'package:open_admin_app/widgets/user/list/list_users_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

class CreateUserRoute extends StatelessWidget {
  const CreateUserRoute({super.key});

  @override
  Widget build(BuildContext context) => const FHCardWidget(width: 800, child: AddPeopleWidget());
}

/// What came of adding someone: [link] is where they register, where people do. If [failed], they weren't added, and
/// [reason] is why, when the server said. If it is [unsure], the server may have added them all the same. If they are
/// a user but aren't in [someGroups] of those chosen, they aren't said to be added, as someone else may have done that.
typedef _Added = ({String? link, bool failed, bool already, bool unsure, bool someGroups, String? reason});

/// Adds one person or several, all to the same groups, and then has the registration link of each.
class AddPeopleWidget extends StatefulWidget {
  const AddPeopleWidget({super.key});

  @override
  State<AddPeopleWidget> createState() => _AddPeopleState();
}

class _AddPeopleState extends State<AddPeopleWidget> {
  late final ListUsersBloc _bloc = BlocProvider.of<ListUsersBloc>(context);
  final _emails = EmailAddressesController();
  List<Portfolio>? _portfolios;
  Object? _error;
  final _groups = <String>{};
  bool _superAdmin = false;
  bool _busy = false;

  /// by email address, once they have been sent
  final _added = <String, _Added>{};
  final _copied = <String>{};

  ManagementRepositoryClientBloc get _client => _bloc.mrClient;

  @override
  void initState() {
    super.initState();
    _readGroups();
  }

  @override
  void dispose() {
    _emails.dispose();
    super.dispose();
  }

  Future<void> _readGroups() async {
    if (_error != null) setState(() => _error = null);
    try {
      final found = await _bloc.findPortfoliosForNewPeople();
      if (mounted) setState(() => _portfolios = found);
    } catch (e) {
      if (mounted) setState(() => _error = e);
    }
  }

  Future<void> _submit() async {
    if (_emails.finish()) await _add(_emails.addresses);
  }

  /// One after the other: each is a person of its own to the server, so some can be added when others can't.
  Future<void> _add(List<String> addresses) async {
    if (_busy || addresses.isEmpty) return;
    setState(() => _busy = true);
    final superAdmins = _superAdmin ? _client.personState.personInSuperuserGroup()?.id : null;
    final groups = [..._groups, ?superAdmins];
    for (final address in addresses) {
      final result = await _addOne(address, groups, again: _added[address]?.unsure ?? false);
      if (!mounted) return;
      setState(() => _added[address] = result);
    }
    setState(() => _busy = false);
  }

  static const _Added _unsure =
      (link: null, failed: true, already: false, unsure: true, someGroups: false, reason: null);

  _Added _done(String token, {bool someGroups = false}) => (
        link: _client.identityProviders.hasLocal ? _client.registrationUrl(token) : null,
        failed: false,
        already: false,
        unsure: false,
        someGroups: someGroups,
        reason: null
      );

  /// If it is done [again], the try before may have added them though it failed: they are then a user already.
  Future<_Added> _addOne(String address, List<String> groups, {required bool again}) async {
    try {
      return _done(await _bloc.addPerson(address, groups));
    } on ApiException catch (e) {
      if (e.code < 400 || e.code >= 500) return _unsure;
      final already = e.code == 409;
      if (already && again) {
        try {
          final before = await _addedBefore(address, groups);
          if (before != null) return before;
        } catch (_) {
          return _unsure;
        }
      }
      return (
        link: null,
        failed: true,
        already: already,
        // refused for another reason: whether the try before added them is still not known
        unsure: again && !already,
        someGroups: false,
        reason: e.message?.trim()
      );
    } catch (_) {
      return _unsure;
    }
  }

  /// What came of the try before, null if they were a user before that: they have registered, their link has expired, or
  /// they are in a group that wasn't chosen. The server makes someone and then puts them in the groups, leaving out any
  /// that whoever is adding them can't add people to. So they may be missing from some, but are never in others.
  Future<_Added?> _addedBefore(String address, List<String> groups) async {
    final found = await _bloc.findByEmail(address);
    if (found == null || found.person.status != PersonStatus.invited) return null;
    final registration = found.registration;
    if (_client.identityProviders.hasLocal && (registration.token.isEmpty || registration.expired)) return null;
    final now = (await _bloc.getPerson(found.person.id)).groups;
    // the server puts a super admin in the administrators of every portfolio as well
    final superAdmin = now.any((g) => g.admin == true && g.portfolioId == null);
    if (now.any((g) => !groups.contains(g.id) && !(superAdmin && g.admin == true && g.portfolioId != null))) return null;
    return _done(registration.token, someGroups: !groups.every((id) => now.any((g) => g.id == id)));
  }

  void _again() => setState(() {
        _added.clear();
        _copied.clear();
        _emails.clear();
        // more people are likely to go in the same groups, but never by accident to be super admins
        _superAdmin = false;
      });

  void _leave() => ManagementRepositoryClientBloc.router.navigateTo('/users');

  @override
  Widget build(BuildContext context) => _added.isEmpty ? _form(context) : _results(context);

  Widget _form(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final portfolios = _portfolios;
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      Align(alignment: Alignment.centerLeft, child: FHHeader(title: l10n.addPeople)),
      const SizedBox(height: FHSpace.medium),
      Text(l10n.addPeopleWho, style: text.titleMedium),
      Text(l10n.addPeopleWhoHelp, style: text.bodyMedium),
      const SizedBox(height: FHSpace.medium),
      EmailAddressesField(controller: _emails, enabled: !_busy),
      const SizedBox(height: FHSpace.large),
      Text(l10n.addPeopleGroups, style: text.titleMedium),
      Text(l10n.addPeopleGroupsHelp, style: text.bodyMedium),
      const SizedBox(height: FHSpace.small),
      if (portfolios == null)
        _error == null ? const FHLoadingIndicator() : FHLoadingError(error: _error, onRetry: _readGroups)
      else
        GroupPicker(
          portfolios: portfolios,
          picked: _groups,
          onPicked: _busy
              ? null
              : (group, picked) => setState(() => picked ? _groups.add(group.id) : _groups.remove(group.id)),
        ),
      const SizedBox(height: FHSpace.large),
      if (_client.userIsSuperAdmin) _superAdminSwitch(l10n),
      const SizedBox(height: FHSpace.large),
      ListenableBuilder(
        listenable: _emails,
        builder: (context, _) => Wrap(
          alignment: WrapAlignment.end,
          spacing: FHSpace.small,
          runSpacing: FHSpace.small,
          children: [
            TextButton(onPressed: _leave, child: Text(l10n.cancel)),
            FHTestId('add-people-submit',
                child: FilledButton.icon(
                  icon: _busy ? const FHBusyIcon() : const Icon(Icons.add),
                  label: Text(_emails.addresses.isEmpty
                      ? l10n.addPeople
                      : l10n.addPeopleCount(_emails.addresses.length)),
                  onPressed: _busy || _emails.isEmpty ? null : _submit,
                )),
          ],
        ),
      ),
    ]);
  }

  Widget _superAdminSwitch(AppLocalizations l10n) {
    final theme = Theme.of(context);
    final colours = FHColors.ofTheme(theme);
    final motion = FHMotion.effects(context);
    final onColour = _superAdmin ? colours.onWarningContainer : theme.colorScheme.onSurface;
    return AnimatedContainer(
      duration: motion.duration,
      curve: motion.curve,
      decoration: BoxDecoration(
          color: _superAdmin ? colours.warningContainer : theme.colorScheme.surfaceContainerHigh,
          borderRadius: _superAdmin ? FHRadius.extraLarge : FHRadius.large),
      child: Material(
        type: MaterialType.transparency,
        child: FHTestId('add-people-super-admin',
            child: SwitchListTile(
              value: _superAdmin,
              onChanged: _busy ? null : (on) => setState(() => _superAdmin = on),
              secondary: Icon(Icons.shield_outlined, color: onColour),
              title: Text(l10n.peopleSuperAdmin, style: TextStyle(color: onColour)),
              subtitle: Text(_superAdmin ? l10n.addPeopleSuperAdminOn : l10n.addPeopleSuperAdminOff,
                  style: TextStyle(color: onColour)),
            )),
      ),
    );
  }

  Widget _results(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final hasLocal = _client.identityProviders.hasLocal;
    final done = _added.values.where((a) => !a.failed && !a.someGroups).length;
    final links = _added.values.any((a) => a.link != null);
    final again = [
      for (final MapEntry(key: address, value: result) in _added.entries)
        if (result.failed && !result.already) address
    ];
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      Semantics(
        liveRegion: true,
        child: Align(
          alignment: Alignment.centerLeft,
          child: FHHeader(
              title: _busy ? l10n.addPeopleProgress('$done', '${_emails.addresses.length}') : l10n.addPeopleDone(done)),
        ),
      ),
      if (hasLocal ? links : done > 0)
        Text(hasLocal ? l10n.addPeopleSendLinks : l10n.addPeopleCanSignIn, style: text.bodyMedium),
      const SizedBox(height: FHSpace.medium),
      for (final MapEntry(key: address, value: result) in _added.entries)
        Padding(padding: const EdgeInsets.only(bottom: FHSpace.small), child: _result(l10n, address, result)),
      const SizedBox(height: FHSpace.medium),
      Wrap(alignment: WrapAlignment.end, spacing: FHSpace.small, runSpacing: FHSpace.small, children: [
        if (again.isNotEmpty)
          FHTestId('add-people-retry',
              child: FilledButton.tonal(
                  onPressed: _busy ? null : () => _add(again), child: Text(l10n.addPeopleRetry(again.length)))),
        FHTestId('add-people-more',
            child: TextButton(onPressed: _busy ? null : _again, child: Text(l10n.addPeopleMore))),
        FHTestId('add-people-finish',
            child: FilledButton(onPressed: _busy ? null : _leave, child: Text(l10n.addPeopleFinish))),
      ]),
    ]);
  }

  Widget _result(AppLocalizations l10n, String address, _Added result) {
    final theme = Theme.of(context);
    final link = result.link;
    final copied = _copied.contains(address);
    final reason = result.already
        ? l10n.addPeopleAlready
        : (result.reason?.isNotEmpty ?? false)
            ? l10n.addPeopleNotAddedWhy(result.reason!)
            : l10n.addPeopleNotAdded;
    return Container(
      padding: const EdgeInsets.all(12.0),
      decoration: BoxDecoration(
          color: result.failed ? theme.colorScheme.errorContainer : theme.colorScheme.surfaceContainerHigh,
          borderRadius: FHRadius.large),
      child: Row(spacing: 12.0, children: [
        result.failed
            ? Icon(Icons.warning_amber_rounded, size: 40.0, color: theme.colorScheme.onErrorContainer)
            : FHShapeAvatar(address),
        Expanded(
          child: SelectionArea(
            child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
              Text(address,
                  style: theme.textTheme.titleSmall
                      ?.copyWith(color: result.failed ? theme.colorScheme.onErrorContainer : null)),
              if (result.failed)
                Text(reason,
                    style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.onErrorContainer))
              else if (link != null)
                Text(link, style: theme.textTheme.bodySmall, maxLines: 1, overflow: TextOverflow.ellipsis),
              if (result.someGroups) Text(l10n.addPeopleSomeGroups, style: theme.textTheme.bodySmall),
            ]),
          ),
        ),
        if (link != null)
          FHTestId('add-people-copy-$address',
              child: FilledButton.tonalIcon(
                icon: Icon(copied ? Icons.check : Icons.content_copy),
                label: Text(copied ? l10n.addPeopleCopied : l10n.peopleCopyLink),
                onPressed: () async {
                  await Clipboard.setData(ClipboardData(text: link));
                  if (mounted) setState(() => _copied.add(address));
                },
              )),
      ]),
    );
  }
}
