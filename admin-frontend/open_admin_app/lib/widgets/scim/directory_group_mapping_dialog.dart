import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_alert_dialog.dart';
import 'package:open_admin_app/widgets/common/fh_flat_button_transparent.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scim/scim_bloc.dart';
import 'package:openapi_dart_common/openapi.dart';

/// Whether a directory group may be newly mapped to [choice]: an admin group needs its System Config switch. A mapping
/// that is already there can always be taken away.
bool scimMappingAllowed(ScimConfig config, ScimGroupChoice choice) =>
    switch (choice.kind) {
      ScimGroupKind.ordinary => true,
      ScimGroupKind.superuser => config.allowSuperuserMapping,
      ScimGroupKind.portfolioAdmin ||
      ScimGroupKind.memberManager =>
        config.allowPortfolioAdminMapping,
    };

/// Chooses the FeatureHub groups a directory group is mapped to. Its members join the ones ticked and leave the ones
/// unticked, unless an admin added them or another directory group puts them there.
class DirectoryGroupMappingDialog extends StatefulWidget {
  final ScimBloc bloc;
  final ScimConfig config;
  final DirectoryGroup group;

  const DirectoryGroupMappingDialog(
      {super.key,
      required this.bloc,
      required this.config,
      required this.group});

  @override
  State<DirectoryGroupMappingDialog> createState() =>
      _DirectoryGroupMappingDialogState();
}

class _DirectoryGroupMappingDialogState
    extends State<DirectoryGroupMappingDialog> {
  late final Future<List<ScimGroupChoice>> _choices =
      widget.bloc.groupChoices();
  late final Set<String> _mapped =
      widget.group.mappedGroups.map((m) => m.groupId).toSet();
  late final Set<String> _selected = {..._mapped};
  // the groups that can be mapped: a mapping to one archived since isn't among them, can't be seen or unticked, and
  // gives nothing, so it isn't sent
  Set<String> _offered = {};
  // until the groups have loaded, nothing that is ticked can be sent, and saving would remove every mapping
  bool _loaded = false;
  String _filter = '';
  bool _saving = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _choices.then((choices) {
      if (mounted) {
        setState(() {
          _offered = choices.map((c) => c.id).toSet();
          _loaded = true;
        });
      }
    }, onError: (_) {});
  }

  Future<void> _save() async {
    if (_saving || !_loaded) return;
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      await widget.bloc.setMappings(
          widget.group, _selected.where(_offered.contains).toList());
      client.addSnackbar(Text(l10n.scimMappingsSaved(widget.group.displayName)));
      // cancelled while it saved: the overlay now is another dialog (or a token being shown once), not this one
      if (mounted) client.removeOverlay();
    } catch (e) {
      if (!mounted) return;
      // someone else changed the mappings since this opened (409); or a switch was turned off meanwhile (403), or a
      // group was deleted (400), when the server says which
      final changedElsewhere = e is ApiException && e.code == 409;
      final reason = e is ApiException && e.code >= 400 && e.code < 500
          ? e.message?.trim() ?? ''
          : '';
      setState(() {
        _saving = false;
        _error = changedElsewhere
            ? l10n.scimMappingsChangedElsewhere
            : reason.isEmpty ? l10n.unableToSaveUpdates : reason;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return FHAlertDialog(
      title: Text(l10n.scimMapTitle(widget.group.displayName)),
      content: SizedBox(
        width: 560,
        height: 480,
        child: FutureBuilder<List<ScimGroupChoice>>(
            future: _choices,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                return Text(l10n.unableToLoadGroups,
                    style: TextStyle(color: theme.colorScheme.error));
              }
              if (!snapshot.hasData) return const FHLoadingIndicator();
              final filter = _filter.toLowerCase();
              final shown = snapshot.data!
                  .where((c) =>
                      filter.isEmpty ||
                      c.name.toLowerCase().contains(filter) ||
                      (c.portfolioName?.toLowerCase().contains(filter) ??
                          false))
                  .toList();
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(l10n.scimMapHelp),
                  const SizedBox(height: 8.0),
                  FHTestId('scim-mapping-filter',
                      child: TextField(
                        autofocus: true,
                        // it only narrows the list, so Enter doesn't save the mappings
                        onEditingComplete: () {},
                        decoration: InputDecoration(
                            prefixIcon: const Icon(Icons.search),
                            labelText: l10n.scimMapFilter),
                        onChanged: (v) => setState(() => _filter = v),
                      )),
                  const SizedBox(height: 8.0),
                  Expanded(
                    child: ListView(children: [
                      for (final choice in shown) _choiceTile(l10n, choice),
                    ]),
                  ),
                  if (_error != null)
                    Padding(
                      padding: const EdgeInsets.only(top: 8.0),
                      child: Semantics(
                          liveRegion: true,
                          child: Text(_error!,
                              style:
                                  TextStyle(color: theme.colorScheme.error))),
                    ),
                ],
              );
            }),
      ),
      actions: [
        FHFlatButtonTransparent(
            title: l10n.cancel,
            keepCase: true,
            onPressed: widget.bloc.mrClient.removeOverlay),
        FHTestId('scim-mapping-save',
            child: FilledButton(
                onPressed: _saving || !_loaded ? null : _save, child: Text(l10n.save))),
      ],
    );
  }

  Widget _choiceTile(AppLocalizations l10n, ScimGroupChoice choice) {
    final ticked = _selected.contains(choice.id);
    // a mapping already there can be taken away even once its switch is off
    final canChange =
        _mapped.contains(choice.id) || scimMappingAllowed(widget.config, choice);
    final subtitle = switch (choice.kind) {
      ScimGroupKind.superuser => canChange
          ? l10n.scimSuperuserGroupWarning
          : l10n.scimNeedsSwitch('scim.mapping.allow-superuser'),
      ScimGroupKind.portfolioAdmin => canChange
          ? l10n.scimPortfolioAdminGroupWarning
          : l10n.scimNeedsSwitch('scim.mapping.allow-portfolio-admin'),
      ScimGroupKind.memberManager => canChange
          ? l10n.scimMemberManagerGroupWarning
          : l10n.scimNeedsSwitch('scim.mapping.allow-portfolio-admin'),
      ScimGroupKind.ordinary => null,
    };
    return FHTestId('scim-mapping-${choice.portfolioName ?? 'superusers'}-${choice.name}',
        value: '$ticked',
        child: CheckboxListTile(
          dense: true,
          contentPadding: EdgeInsets.zero,
          controlAffinity: ListTileControlAffinity.leading,
          title: Text(choice.portfolioName == null
              ? choice.name
              : '${choice.portfolioName}: ${choice.name}'),
          subtitle: subtitle == null ? null : Text(subtitle),
          secondary: choice.kind == ScimGroupKind.ordinary
              ? null
              : const Icon(Icons.admin_panel_settings_outlined),
          value: ticked,
          onChanged: canChange
              ? (v) => setState(() =>
                  v == true ? _selected.add(choice.id) : _selected.remove(choice.id))
              : null,
        ));
  }
}
