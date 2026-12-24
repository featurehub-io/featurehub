import 'dart:async';

import 'package:bloc_provider/bloc_provider.dart';
import 'package:material_ui/material_ui.dart';
import 'package:flutter/services.dart';
import 'package:intl/intl.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/access_tokens/access_tokens_table.dart'
    show confirmRevoke;
import 'package:open_admin_app/widgets/common/copy_to_clipboard_html.dart';
import 'package:open_admin_app/widgets/common/decorations/fh_page_divider.dart';
import 'package:open_admin_app/widgets/common/fh_external_link_widget.dart';
import 'package:open_admin_app/widgets/common/fh_header.dart';
import 'package:open_admin_app/widgets/common/fh_loading_error.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scim/directory_group_mapping_dialog.dart';
import 'package:open_admin_app/widgets/scim/scim_bloc.dart';
import 'package:open_admin_app/widgets/scim/scim_token_dialogs.dart';
import 'package:openapi_dart_common/openapi.dart';

final _time = DateFormat('yyyy-MM-dd HH:mm');

String _local(DateTime time) => _time.format(time.toLocal());

/// User provisioning through SCIM, for superusers: turning it on, the address and tokens an identity provider uses,
/// and mapping the groups it pushes to FeatureHub groups.
class ScimRoute extends StatelessWidget {
  const ScimRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<ScimBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    FHAnalytics.sendScreenView('scim');
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 8.0),
        FHHeader(title: l10n.scimTitle),
        const SizedBox(height: 8.0),
        Row(children: [
          Flexible(child: Text(l10n.scimDescription)),
          const SizedBox(width: 16.0),
          FHExternalLinkWidget(
            tooltipMessage: l10n.viewDocumentation,
            link: 'https://docs.featurehub.io/featurehub/latest/scim.html',
            icon: const Icon(Icons.arrow_outward_outlined),
            label: l10n.scimDocumentation,
          ),
        ]),
        const SizedBox(height: 8.0),
        const FHPageDivider(),
        const SizedBox(height: 16.0),
        StreamBuilder<ScimConfig>(
            stream: bloc.config,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                return FHLoadingError(error: snapshot.error, onRetry: bloc.load);
              }
              if (!snapshot.hasData) return const FHLoadingIndicator();
              final config = snapshot.data!;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  ScimSettingsCard(bloc: bloc, config: config),
                  const SizedBox(height: 16.0),
                  _ConnectionCard(config: config),
                  const SizedBox(height: 16.0),
                  _TokensCard(bloc: bloc, config: config),
                  const SizedBox(height: 16.0),
                  _DirectoryGroupsCard(bloc: bloc, config: config),
                ],
              );
            }),
      ],
    );
  }
}

class _Section extends StatelessWidget {
  final String title;
  final String? subtitle;
  final List<Widget> children;
  final Widget? action;

  const _Section(
      {required this.title, this.subtitle, required this.children, this.action});

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);
    return Card(
      child: Padding(
        padding: const EdgeInsets.all(16.0),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(children: [
              Expanded(child: Text(title, style: theme.textTheme.titleLarge)),
              ?action,
            ]),
            if (subtitle != null)
              Padding(
                padding: const EdgeInsets.only(top: 4.0),
                child: Text(subtitle!, style: theme.textTheme.bodySmall),
              ),
            const SizedBox(height: 8.0),
            ...children,
          ],
        ),
      ),
    );
  }
}

/// SCIM's System Config settings, edited here rather than on the System Config page so they sit beside what they
/// change.
class ScimSettingsCard extends StatefulWidget {
  final ScimBloc bloc;
  final ScimConfig config;

  const ScimSettingsCard({super.key, required this.bloc, required this.config});

  @override
  State<ScimSettingsCard> createState() => _ScimSettingsCardState();
}

class _ScimSettingsCardState extends State<ScimSettingsCard> {
  final _formKey = GlobalKey<FormState>();
  final _seatCap = TextEditingController();
  late bool _enabled;
  late bool _allowSuperuser;
  late bool _allowPortfolioAdmin;
  late bool _allowSuperuserEmail;
  bool _saving = false;
  String? _error;

  @override
  void initState() {
    super.initState();
    _reset();
  }

  @override
  void didUpdateWidget(covariant ScimSettingsCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    // the page reloads the config after a token or settings change: what was typed here and not saved yet stays,
    // unless the stored settings themselves changed
    if (_settingsChanged(oldWidget.config, widget.config)) _reset();
  }

  static bool _settingsChanged(ScimConfig a, ScimConfig b) =>
      a.enabled != b.enabled ||
      a.seatCap != b.seatCap ||
      a.allowSuperuserMapping != b.allowSuperuserMapping ||
      a.allowPortfolioAdminMapping != b.allowPortfolioAdminMapping ||
      a.allowSuperuserEmailChange != b.allowSuperuserEmailChange;

  void _reset() {
    final config = widget.config;
    _enabled = config.enabled;
    _allowSuperuser = config.allowSuperuserMapping;
    _allowPortfolioAdmin = config.allowPortfolioAdminMapping;
    _allowSuperuserEmail = config.allowSuperuserEmailChange;
    _seatCap.text = config.seatCap?.toString() ?? '';
  }

  @override
  void dispose() {
    _seatCap.dispose();
    super.dispose();
  }

  Future<void> _save() async {
    if (_saving || !_formKey.currentState!.validate()) return;
    final l10n = AppLocalizations.of(context)!;
    final client = widget.bloc.mrClient;
    final turningOff =
        (widget.config.allowSuperuserMapping && !_allowSuperuser) ||
            (widget.config.allowPortfolioAdminMapping && !_allowPortfolioAdmin);
    setState(() {
      _saving = true;
      _error = null;
    });
    try {
      final saved = await widget.bloc.saveSettings(ScimSettingsChange(
          enabled: _enabled,
          seatCap: int.tryParse(_seatCap.text.trim()),
          allowSuperuserMapping: _allowSuperuser,
          allowPortfolioAdminMapping: _allowPortfolioAdmin,
          allowSuperuserEmailChange: _allowSuperuserEmail), widget.config);
      client.addSnackbar(Text(saved
          ? l10n.systemConfigUpdated(l10n.scimTitle)
          : l10n.systemConfigNoUpdates(l10n.scimTitle)));
      if (mounted) setState(() => _saving = false);
    } catch (e) {
      if (!mounted) return;
      // the server says why it refused: a switch turned off while a mapping still needs it, or a setting someone else
      // changed since the page loaded
      final reason = e is ApiException && e.code == 400 ? (e.message ?? '') : '';
      setState(() {
        _saving = false;
        // changed elsewhere first: that refusal names the setting's key, which for a mapping switch has 'mapping' in it
        _error = reason.contains('changed elsewhere')
            ? l10n.scimSettingsChangedElsewhere
            : turningOff && reason.contains('mapping')
                ? l10n.scimSwitchStillNeeded
                : l10n.unableToSaveUpdates;
      });
    }
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return _Section(
      title: l10n.scimSettings,
      children: [
        Form(
          key: _formKey,
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              FHTestId('scim-enabled',
                  value: '$_enabled',
                  child: SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.scimEnabled),
                    subtitle: Text(l10n.scimEnabledHelp),
                    value: _enabled,
                    onChanged: (v) => setState(() => _enabled = v),
                  )),
              const SizedBox(height: 8.0),
              SizedBox(
                width: 320,
                child: FHTestId('scim-seat-cap',
                    child: TextFormField(
                      controller: _seatCap,
                      keyboardType: TextInputType.number,
                      inputFormatters: [FilteringTextInputFormatter.digitsOnly],
                      decoration: InputDecoration(
                          border: const OutlineInputBorder(),
                          labelText: l10n.scimSeatCap,
                          helperText: l10n.scimSeatCapHelp,
                          // the field is narrow, so its description and refusal wrap rather than being cut off, with room for
                          // translations and enlarged text
                          helperMaxLines: 12,
                          errorMaxLines: 12),
                      validator: (v) {
                        final text = (v ?? '').trim();
                        if (text.isEmpty) return null;
                        final cap = int.tryParse(text);
                        // the server keeps it as a 32 bit number
                        return cap == null || cap < 1 || cap > 2147483647
                            ? l10n.scimSeatCapInvalid
                            : null;
                      },
                    )),
              ),
              const SizedBox(height: 8.0),
              FHTestId('scim-allow-superuser',
                  value: '$_allowSuperuser',
                  child: SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.scimAllowSuperuser),
                    subtitle: Text(l10n.scimAllowSuperuserHelp),
                    value: _allowSuperuser,
                    onChanged: (v) => setState(() => _allowSuperuser = v),
                  )),
              FHTestId('scim-allow-portfolio-admin',
                  value: '$_allowPortfolioAdmin',
                  child: SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.scimAllowPortfolioAdmin),
                    subtitle: Text(l10n.scimAllowPortfolioAdminHelp),
                    value: _allowPortfolioAdmin,
                    onChanged: (v) => setState(() => _allowPortfolioAdmin = v),
                  )),
              FHTestId('scim-allow-superuser-email',
                  value: '$_allowSuperuserEmail',
                  child: SwitchListTile(
                    contentPadding: EdgeInsets.zero,
                    title: Text(l10n.scimAllowSuperuserEmail),
                    subtitle: Text(l10n.scimAllowSuperuserEmailHelp),
                    value: _allowSuperuserEmail,
                    onChanged: (v) => setState(() => _allowSuperuserEmail = v),
                  )),
              if (_error != null)
                Padding(
                  padding: const EdgeInsets.only(top: 8.0),
                  child: Semantics(
                      liveRegion: true,
                      child: Text(_error!,
                          style: TextStyle(color: theme.colorScheme.error))),
                ),
              const SizedBox(height: 8.0),
              FHTestId('scim-settings-save',
                  child: FilledButton(
                      onPressed: _saving ? null : _save,
                      child: Text(l10n.save))),
            ],
          ),
        ),
      ],
    );
  }
}

class _ConnectionCard extends StatelessWidget {
  final ScimConfig config;

  const _ConnectionCard({required this.config});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return _Section(
      title: l10n.scimConnection,
      subtitle: l10n.scimConnectionHelp,
      children: [
        Text(l10n.scimBaseUrl, style: theme.textTheme.titleSmall),
        Row(children: [
          Flexible(
              child: FHTestId('scim-base-url',
                  child: SelectableText(config.baseUrl))),
          FHCopyToClipboard(
              tooltipMessage: l10n.copyUrlToClipboard,
              copyString: config.baseUrl),
        ]),
        if (config.baseUrlWarning != null)
          Row(children: [
            Icon(Icons.warning_amber_outlined,
                size: 18.0, color: theme.colorScheme.error),
            const SizedBox(width: 4.0),
            Flexible(
                child: Text(config.baseUrlWarning!,
                    style: TextStyle(color: theme.colorScheme.error))),
          ]),
        const SizedBox(height: 8.0),
        FHTestId('scim-seats',
            child: Text(config.seatCap == null
                ? l10n.scimSeatsNoCap(config.activeSeats)
                : l10n.scimSeats(config.activeSeats, config.seatCap!))),
      ],
    );
  }
}

class _TokensCard extends StatelessWidget {
  final ScimBloc bloc;
  final ScimConfig config;

  const _TokensCard({required this.bloc, required this.config});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final client = bloc.mrClient;
    return _Section(
      title: l10n.scimTokens,
      subtitle: l10n.scimTokensHelp,
      action: FHTestId('scim-token-create',
          child: FilledButton.icon(
              icon: const Icon(Icons.add),
              label: Text(l10n.scimCreateToken),
              onPressed: () => client.addOverlay(
                  (_) => CreateScimTokenDialog(bloc: bloc)))),
      children: [
        if (config.tokens.isEmpty)
          Text(l10n.scimNoTokens)
        else
          // scrolls sideways when the page is too narrow for it, as on a small window or with the text enlarged
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            child: DataTable(
              columns: [
                DataColumn(label: Text(l10n.tokenNameLabel)),
                DataColumn(label: Text(l10n.scimTokenHint)),
                DataColumn(label: Text(l10n.scimTokenCreated)),
                DataColumn(label: Text(l10n.tokenExpires)),
                DataColumn(label: Text(l10n.scimTokenLastUsed)),
                const DataColumn(label: SizedBox.shrink()),
              ],
              rows: [
                for (final token in config.tokens)
                  DataRow(cells: [
                    DataCell(Text(token.name)),
                    DataCell(Text(token.hint)),
                    DataCell(Text(_local(token.whenCreated))),
                    DataCell(Text(_local(token.whenExpires))),
                    DataCell(Text(token.whenLastUsed == null
                        ? l10n.scimTokenNeverUsed
                        : _local(token.whenLastUsed!))),
                    DataCell(FHTestId('scim-token-revoke-${token.name}',
                        child: IconButton(
                            icon: const Icon(Icons.delete_outline),
                            tooltip: l10n.revokeNamed(token.name),
                            onPressed: () => confirmRevoke(client,
                                title: (l10n) => l10n.revokeNamed(token.name),
                                revoke: () => bloc.revokeToken(token))))),
                  ]),
              ],
            ),
          ),
      ],
    );
  }
}

class _DirectoryGroupsCard extends StatefulWidget {
  final ScimBloc bloc;
  final ScimConfig config;

  const _DirectoryGroupsCard({required this.bloc, required this.config});

  @override
  State<_DirectoryGroupsCard> createState() => _DirectoryGroupsCardState();
}

class _DirectoryGroupsCardState extends State<_DirectoryGroupsCard> {
  /// how long typing has to pause before the search is made
  static const searchDelay = Duration(milliseconds: 300);

  final _filter = TextEditingController();
  Timer? _searching;

  @override
  void dispose() {
    _searching?.cancel();
    _filter.dispose();
    super.dispose();
  }

  void _searchSoon(String filter) {
    _searching?.cancel();
    _searching = Timer(searchDelay, () => widget.bloc.search(filter));
  }

  void _searchNow(String filter) {
    _searching?.cancel();
    widget.bloc.search(filter);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final bloc = widget.bloc;
    return _Section(
      title: l10n.scimDirectoryGroups,
      subtitle: l10n.scimDirectoryGroupsHelp,
      // the identity provider changes them at any time
      action: FHTestId('scim-directory-groups-refresh',
          child: IconButton(
              tooltip: l10n.refresh,
              icon: const Icon(Icons.refresh),
              onPressed: bloc.loadDirectoryGroups)),
      children: [
        SizedBox(
          width: 320,
          child: FHTestId('scim-directory-group-filter',
              child: TextField(
                controller: _filter,
                decoration: InputDecoration(
                    border: const OutlineInputBorder(),
                    prefixIcon: const Icon(Icons.search),
                    labelText: l10n.scimDirectoryGroupFilter),
                onChanged: _searchSoon,
                onSubmitted: _searchNow,
              )),
        ),
        const SizedBox(height: 8.0),
        StreamBuilder<DirectoryGroups>(
            stream: bloc.directoryGroups,
            builder: (context, snapshot) {
              if (snapshot.hasError) {
                return FHLoadingError(
                    error: snapshot.error, onRetry: bloc.loadDirectoryGroups);
              }
              if (!snapshot.hasData) return const FHLoadingIndicator();
              final found = snapshot.data!;
              if (found.groups.isEmpty) {
                return Text(l10n.scimNoDirectoryGroups);
              }
              final pages = (found.total + ScimBloc.pageSize - 1) ~/
                  ScimBloc.pageSize;
              return Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  for (final group in found.groups)
                    _DirectoryGroupRow(
                        bloc: bloc, config: widget.config, group: group),
                  if (pages > 1)
                    Row(children: [
                      IconButton(
                          tooltip: l10n.previousPage,
                          icon: const Icon(Icons.chevron_left),
                          onPressed: bloc.page == 0
                              ? null
                              : () => bloc.showPage(bloc.page - 1)),
                      Text(l10n.pageOf(bloc.page + 1, pages)),
                      IconButton(
                          tooltip: l10n.nextPage,
                          icon: const Icon(Icons.chevron_right),
                          onPressed: bloc.page + 1 >= pages
                              ? null
                              : () => bloc.showPage(bloc.page + 1)),
                    ]),
                ],
              );
            }),
      ],
    );
  }
}

class _DirectoryGroupRow extends StatelessWidget {
  final ScimBloc bloc;
  final ScimConfig config;
  final DirectoryGroup group;

  const _DirectoryGroupRow(
      {required this.bloc, required this.config, required this.group});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    return ListTile(
      contentPadding: EdgeInsets.zero,
      title: Text(group.displayName),
      subtitle: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(l10n.scimMemberCount(group.memberCount)),
          const SizedBox(height: 4.0),
          if (group.mappedGroups.isEmpty)
            Text(l10n.scimNotMapped, style: theme.textTheme.bodySmall)
          else
            Wrap(spacing: 8.0, runSpacing: 4.0, children: [
              for (final mapped in group.mappedGroups)
                _MappedGroupLabel(mapped: mapped),
            ]),
        ],
      ),
      trailing: FHTestId('scim-directory-group-map-${group.displayName}',
          child: OutlinedButton.icon(
              icon: const Icon(Icons.link),
              label: Text(l10n.scimEditMappings),
              onPressed: () => bloc.mrClient.addOverlay((_) =>
                  DirectoryGroupMappingDialog(
                      bloc: bloc, config: config, group: group)))),
    );
  }
}

/// A group a directory group is mapped to. A chip is a checkbox to a screen reader, and this can't be ticked, so it
/// reads as its name alone.
class _MappedGroupLabel extends StatelessWidget {
  final MappedGroup mapped;

  const _MappedGroupLabel({required this.mapped});

  @override
  Widget build(BuildContext context) {
    final name = mapped.portfolioName == null
        ? mapped.groupName
        : '${mapped.portfolioName}: ${mapped.groupName}';
    return Semantics(
      container: true,
      label: name,
      child: ExcludeSemantics(
        child: Chip(
            avatar: Icon(
                mapped.portfolioId == null
                    ? Icons.admin_panel_settings_outlined
                    : Icons.people_outline,
                size: 18.0),
            label: Text(name)),
      ),
    );
  }
}
