import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_controller.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_widget.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_controls.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_duration.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_skills.dart';
import 'package:open_admin_app/widgets/systemconfig/system_config_mixin.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_bloc.dart';

/// a metadata document's URL: its scheme and host, then the rest
final _metadataUrl = RegExp(r'^(https://[^/?#]*)(.*)$', caseSensitive: false);

/// the allowed-clients setting as the server keeps it: one entry per line (a metadata URL may have a comma in it),
/// blank lines left out. A host name is lowercased, as the server only accepts it so and host names don't depend on
/// case; so are a metadata document URL's scheme and host, but not the rest, as its path may
List<String> mcpAllowedClients(String text) => text
    .split('\n')
    .map((e) => e.trim())
    .where((e) => e.isNotEmpty)
    .map((e) {
      final url = _metadataUrl.firstMatch(e);
      return url == null ? e.toLowerCase() : '${url.group(1)!.toLowerCase()}${url.group(2)}';
    })
    .toList();

/// The allowed-clients value to save from [text]: [current] itself when the list is the same, as a setting only
/// counts as changed (and is sent) when its value isn't the one it was
Object? mcpAllowedClientsValue(Object? current, String text) {
  final wanted = mcpAllowedClients(text);
  if (current is List && listEquals(current.map((e) => e.toString()).toList(), wanted)) {
    return current;
  }
  return wanted;
}

/// an app link's scheme, as the server accepts it: lowercase, and never http or https, which aren't app links
final _appScheme = RegExp(r'^[a-z][a-z0-9+.-]{0,63}$');
const _notAppSchemes = {'http', 'https', 'javascript', 'data', 'vbscript', 'file', 'about', 'blob', 'ws', 'wss', 'ftp',
  'mailto', 'chrome', 'chrome-extension', 'view-source'};

/// the trusted app-link schemes in [text] as the server keeps them: one per line (or separated by commas or spaces),
/// lowercased, each once, with a colon or `://` typed after one left out, as the scheme alone is listed
List<String> mcpTrustedAppSchemes(String text) => text
    .split(RegExp(r'[\s,]+'))
    .map((e) => e.trim().toLowerCase().replaceFirst(RegExp(r':(//)?$'), ''))
    .where((e) => e.isNotEmpty)
    .toSet()
    .toList();

/// whether any of the trusted app-link schemes in [text] isn't one the server would accept
bool mcpTrustedAppSchemesProblem(String? text) =>
    mcpTrustedAppSchemes(text ?? '').any((e) => !_appScheme.hasMatch(e) || _notAppSchemes.contains(e));

/// Whether [text] should stop the settings being saved: only when it changes the trusted app links stored in
/// [current] to a list with one that can't be an app's link, so a stored one the server would now refuse doesn't
/// stop other settings being saved
bool mcpTrustedAppSchemesBlocksSave(Object? current, String? text) =>
    !identical(mcpTrustedAppSchemesValue(current, text ?? ''), current) && mcpTrustedAppSchemesProblem(text);

/// The trusted app-link schemes to save from [text]: [current] itself when the list is the same, as a setting only
/// counts as changed (and is sent) when its value isn't the one it was
Object? mcpTrustedAppSchemesValue(Object? current, String text) {
  final wanted = mcpTrustedAppSchemes(text);
  if (current is List && listEquals(current.map((e) => e.toString()).toList(), wanted)) {
    return current;
  }
  return wanted;
}

/// With the allowlist, whether assistants on people's own computers that receive access at localhost or a loopback
/// address may also connect: which program they are can't be confirmed, so they can't be listed one by one. App links
/// are trusted by their scheme instead
class McpAllowLocalAssistants extends StatefulWidget {
  final SystemConfig field;

  /// called after the setting's value has been changed
  final VoidCallback? onChanged;

  const McpAllowLocalAssistants({super.key, required this.field, this.onChanged});

  @override
  State<McpAllowLocalAssistants> createState() => _McpAllowLocalAssistantsState();
}

class _McpAllowLocalAssistantsState extends State<McpAllowLocalAssistants> {
  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FHTestId('mcp-allow-local-assistants',
        child: CheckboxListTile(
          controlAffinity: ListTileControlAffinity.leading,
          contentPadding: EdgeInsets.zero,
          title: Text(l10n.mcpAllowLocalAssistants, style: Theme.of(context).textTheme.bodyMedium),
          subtitle: Text(l10n.mcpAllowLocalAssistantsHelp, style: Theme.of(context).textTheme.bodySmall),
          value: widget.field.value == true,
          onChanged: (val) {
            setState(() => widget.field.value = val == true);
            widget.onChanged?.call();
          },
        ));
  }
}

/// the lengths the server accepts
const _shortest = Duration(minutes: 5);
const _longestSession = Duration(days: 30);
const _longestToken = Duration(hours: 24);

/// Who may connect AI assistants through MCP, what the assistants may do, which ones, and for how long. While nobody
/// may, only that choice is shown. Everything on it, the chosen groups included, is saved together.
class McpSystemConfigWidget extends StatefulWidget {
  /// for tests: makes the access groups' controller
  final McpAccessGroupsController Function()? groupsController;

  const McpSystemConfigWidget({super.key, this.groupsController});

  @override
  State<StatefulWidget> createState() => McpSystemConfigState();
}

class McpSystemConfigState extends State<McpSystemConfigWidget>
    with SystemConfigMixin {
  static const _sessionKey = 'mcp.session.max-ttl';
  static const _tokenKey = 'mcp.access-token.ttl';
  static const _allowedKey = 'mcp.allowed-clients';
  static const _schemesKey = 'mcp.trusted-app-schemes';

  final _allowed = TextEditingController();
  final _schemes = TextEditingController();

  /// what is typed for each length of time, by its key
  final _amounts = {_sessionKey: TextEditingController(), _tokenKey: TextEditingController()};
  final _units = {_sessionKey: McpDurationUnit.days, _tokenKey: McpDurationUnit.minutes};

  /// only made (and its groups loaded) once GROUPS is first chosen, then kept, so groups added but not saved survive
  /// switching away and back
  McpAccessGroupsController? _groups;

  /// while the settings are being saved: Save can't be pressed again
  bool _saving = false;

  /// whether the groups couldn't be saved the last time
  bool _groupsFailed = false;

  @override
  void dispose() {
    _allowed.dispose();
    _schemes.dispose();
    for (final amount in _amounts.values) {
      amount.dispose();
    }
    _groups?.removeListener(_update);
    _groups?.dispose();
    super.dispose();
  }

  void _update() => setState(() {});

  @override
  List<String> get filters => ['mcp.'];

  @override
  String get namedSection => 'MCP';

  @override
  void stateReset() {
    final clients = settings[_allowedKey]?.value;
    _allowed.text =
        clients is List ? clients.map((e) => e.toString()).join('\n') : '';
    final schemes = settings[_schemesKey]?.value;
    _schemes.text =
        schemes is List ? schemes.map((e) => e.toString()).join('\n') : '';
    for (final key in _amounts.keys) {
      final shown = McpDurationInput.of(settings[key]?.value);
      _amounts[key]!.text = shown.amount;
      _units[key] = shown.unit;
    }
  }

  McpAccessGroupsController _groupsController() {
    final made = _groups;
    if (made != null) return made;
    final client = widget.groupsController == null ? BlocProvider.of<SystemConfigBloc>(context).mrClient : null;
    final controller = widget.groupsController?.call() ??
        McpAccessGroupsController(McpSessionServiceApi(client!.apiClient), PortfolioServiceApi(client.apiClient),
            superusers: client.personState.personInSuperuserGroup());
    _groups = controller..addListener(_update);
    controller.load();
    return controller;
  }

  /// the value the server has
  Object? _stored(String key) => unchangedSettings.where((e) => e.key == key).firstOrNull?.value;

  McpDurationInput _length(String key) => McpDurationInput(_amounts[key]!.text, _units[key]!);

  /// the value to save for a setting: the stored one itself when it hasn't changed
  Object? _wanted(String key) => switch (key) {
        _allowedKey => mcpAllowedClientsValue(_stored(key), _allowed.text),
        _schemesKey => mcpTrustedAppSchemesValue(_stored(key), _schemes.text),
        _sessionKey || _tokenKey => _length(key).value(_stored(key)),
        _ => settings[key]?.value,
      };

  bool _changed(String key) => _wanted(key) != _stored(key);

  /// whether anyone may connect. A server without the setting is taken to let them
  bool get _canConnect => settings['mcp.access']?.value != 'NONE';

  bool get _listed => settings['mcp.client-policy']?.value == 'ALLOWLIST';

  Duration _longest(String key) => key == _sessionKey ? _longestSession : _longestToken;

  /// whether what has been typed for a setting can't be saved
  bool _problem(String key) => switch (key) {
        _sessionKey || _tokenKey => _changed(key) && !_length(key).within(_shortest, _longest(key)),
        _schemesKey => mcpTrustedAppSchemesBlocksSave(_stored(key), _schemes.text),
        _ => false,
      };

  bool _shown(String key) => _canConnect && (key != _schemesKey || _listed);

  /// The settings to save. Something typed that can't be saved, in a field that isn't shown any more, is left out: nobody
  /// could see why saving is refused
  List<String> get _toSave => settings.keys.where((k) => _changed(k) && (_shown(k) || !_problem(k))).toList();

  bool get _dirty => _toSave.isNotEmpty || (_groups?.changed ?? false);

  bool get _blocked => _toSave.any(_problem);

  Future<void> _save(AppLocalizations l10n) async {
    final client = configBloc.mrClient;
    final groups = _groups;
    setState(() {
      _saving = true;
      _groupsFailed = false;
    });
    try {
      // the groups first: if they can't be saved nothing is, and access is never opened to groups that weren't kept
      if (groups != null && groups.changed) {
        try {
          await groups.save();
          client.addSnackbar(Text(l10n.mcpAccessGroupsSaved));
        } catch (e, s) {
          if (mounted) setState(() => _groupsFailed = true);
          client.dialogError(e, s);
          return;
        }
      }
      if (!mounted) return;
      final wanted = {for (final key in _toSave) key: _wanted(key)};
      if (wanted.isEmpty) return;
      for (final key in settings.keys) {
        settings[key]!.value = wanted.containsKey(key) ? wanted[key] : _stored(key);
      }
      await save();
    } finally {
      if (mounted) setState(() => _saving = false);
    }
  }

  void _discard() => setState(() {
        for (final field in settings.values) {
          field.value = _stored(field.key);
        }
        stateReset();
        _groups?.discard();
        _groupsFailed = false;
      });

  /// one part of the page: what it is about on the left, and its settings beside it, or below where it is narrow
  Widget _section(String title, String help, List<Widget> children) {
    final text = Theme.of(context).textTheme;
    final about = Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Text(title, style: mcpBold(text.titleMedium)),
      const SizedBox(height: 4.0),
      Text(help, style: text.bodySmall),
    ]);
    final controls = Column(crossAxisAlignment: CrossAxisAlignment.start, children: children);
    return Card(
        // else all of its text is read out as one name for the card, rather than each piece where it is
        semanticContainer: false,
        child: Padding(
      padding: const EdgeInsets.all(16.0),
      child: LayoutBuilder(
          builder: (context, box) => box.maxWidth >= 720.0
              ? Row(crossAxisAlignment: CrossAxisAlignment.start, children: [
                  SizedBox(width: 240.0, child: about),
                  const SizedBox(width: 32.0),
                  Expanded(child: controls),
                ])
              : Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [about, const SizedBox(height: 12.0), controls])),
    ));
  }

  Widget _radios(String testId, SystemConfig field, String label, Map<String, String> options) => Semantics(
        label: label,
        container: true,
        explicitChildNodes: true,
        child: RadioGroup<String>(
          groupValue: field.value?.toString(),
          onChanged: (val) => setState(() => field.value = val),
          child: Wrap(spacing: 16.0, children: [
            for (final e in options.entries)
              FHTestId('$testId-${e.key}',
                  child: InkWell(
                    // the radio button itself takes the focus
                    canRequestFocus: false,
                    borderRadius: BorderRadius.circular(8.0),
                    onTap: () => setState(() => field.value = e.key),
                    child: Row(mainAxisSize: MainAxisSize.min, children: [
                      Radio<String>(value: e.key),
                      Flexible(child: Text(e.value)),
                      const SizedBox(width: 8.0),
                    ]),
                  )),
          ]),
        ),
      );

  Widget _production(SystemConfig field, AppLocalizations l10n) {
    final options = {
      'DENY': l10n.mcpProductionDeny,
      'CONFIRM': l10n.mcpProductionConfirm,
      'ALLOW': l10n.mcpProductionAllow,
    };
    final current = field.value?.toString();
    return Padding(
      padding: const EdgeInsets.only(top: 24.0),
      child: FHTestId('mcp-production-writes',
          child: DropdownButtonFormField<String>(
            // a new field when its value is put back, as the initial value is only read once
            key: ValueKey(current),
            initialValue: options.containsKey(current) ? current : null,
            // takes the field's width, so a long choice at a large text size is shortened rather than overflowing
            isExpanded: true,
            decoration: InputDecoration(
                border: const OutlineInputBorder(),
                labelText: l10n.mcpProductionWrites,
                helperText: l10n.mcpProductionWritesHelp,
                // wraps at large text sizes rather than being cut off
                helperMaxLines: 6),
            items: [
              for (final e in options.entries)
                DropdownMenuItem(value: e.key, child: Text(e.value, overflow: TextOverflow.ellipsis))
            ],
            onChanged: (val) => setState(() => field.value = val),
          )),
    );
  }

  Widget _duration(String key, String label, String invalid, List<McpDurationUnit> units, AppLocalizations l10n) {
    if (settings[key] == null) return const SizedBox.shrink();
    final theme = Theme.of(context);
    final id = key.replaceAll('.', '-');
    return Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
      Wrap(spacing: 12.0, runSpacing: 8.0, crossAxisAlignment: WrapCrossAlignment.center, children: [
        Text(label),
        // the number and its unit stay together where it is narrow
        Row(mainAxisSize: MainAxisSize.min, children: [
          SizedBox(
              width: 80.0,
              child: FHTestId(id,
                  child: Semantics(
                      label: label,
                      child: TextField(
                        controller: _amounts[key],
                        keyboardType: TextInputType.number,
                        decoration: const InputDecoration(
                            border: OutlineInputBorder(),
                            isDense: true,
                            // as tall as the dropdown beside it
                            contentPadding: EdgeInsets.symmetric(horizontal: 12.0, vertical: 16.0)),
                        onChanged: (_) => _update(),
                      )))),
          const SizedBox(width: 8.0),
          FHTestId('$id-unit',
              child: McpOutlinedDropdown(
                  child: DropdownButton<McpDurationUnit>(
                value: _units[key],
                items: [
                  for (final unit in units)
                    DropdownMenuItem(
                        value: unit,
                        child: Text(switch (unit) {
                          McpDurationUnit.minutes => l10n.mcpMinutes,
                          McpDurationUnit.hours => l10n.mcpHours,
                          McpDurationUnit.days => l10n.mcpDays,
                        }))
                ],
                onChanged: (unit) => setState(() => _units[key] = unit ?? _units[key]!),
              ))),
        ]),
      ]),
      if (_problem(key))
        Padding(
            padding: const EdgeInsets.only(top: 4.0),
            child: Text(invalid, style: theme.textTheme.bodySmall?.copyWith(color: theme.colorScheme.error))),
    ]);
  }

  Widget _lines(String testId, TextEditingController controller, String label, String help, String hint,
          {String? error}) =>
      Padding(
        padding: const EdgeInsets.only(top: 16.0),
        child: FHTestId(testId,
            child: TextField(
              controller: controller,
              minLines: 2,
              maxLines: 6,
              decoration: InputDecoration(
                  border: const OutlineInputBorder(),
                  labelText: label,
                  helperText: help,
                  // wraps at large text sizes rather than being cut off
                  helperMaxLines: 6,
                  errorText: error,
                  errorMaxLines: 3,
                  hintText: hint),
              onChanged: (_) => _update(),
            )),
      );

  Widget _whoMayConnect(SystemConfig access, AppLocalizations l10n) =>
      _section(l10n.mcpWhoMayConnectTitle, l10n.mcpWhoMayConnectHelp, [
        _radios('mcp-access', access, l10n.mcpWhoMayConnect, {
          'NONE': l10n.mcpAccessNone,
          'EVERYONE': l10n.mcpAccessEveryone,
          'GROUPS': l10n.mcpAccessGroups,
        }),
        if (access.value == 'NONE')
          Padding(padding: const EdgeInsets.only(top: 8.0), child: Text(l10n.mcpAccessNoneHelp)),
        if (access.value == 'EVERYONE')
          Padding(padding: const EdgeInsets.only(top: 8.0), child: Text(l10n.mcpAccessEveryoneHelp)),
        if (access.value == 'GROUPS')
          Padding(
              padding: const EdgeInsets.only(top: 8.0),
              child: McpAccessGroupsWidget(controller: _groupsController())),
      ]);

  Widget _whichAssistants(SystemConfig policy, AppLocalizations l10n) =>
      _section(l10n.mcpWhichAssistantsTitle, l10n.mcpWhichAssistantsHelp, [
        _radios('mcp-client-policy', policy, l10n.mcpWhichAssistants, {
          'ANY': l10n.mcpClientsAny,
          'ALLOWLIST': l10n.mcpClientsAllowlist,
        }),
        if (_listed) ...[
          if (settings[_allowedKey] != null)
            _lines('mcp-allowed-clients', _allowed, l10n.mcpAllowedClients, l10n.mcpAllowedClientsHelp,
                'claude.ai\nchatgpt.com'),
          if (settings['mcp.allow-local-assistants'] != null)
            Padding(
              padding: const EdgeInsets.only(top: 8.0),
              child: McpAllowLocalAssistants(field: settings['mcp.allow-local-assistants']!, onChanged: _update),
            ),
          if (settings[_schemesKey] != null)
            _lines('mcp-trusted-app-schemes', _schemes, l10n.mcpTrustedAppSchemes, l10n.mcpTrustedAppSchemesHelp,
                'cursor', error: _problem(_schemesKey) ? l10n.mcpTrustedAppSchemesInvalid : null),
        ],
      ]);

  Widget _signingIn(AppLocalizations l10n) => _section(l10n.mcpSigningIn, l10n.mcpSigningInHelp, [
        _duration(_sessionKey, l10n.mcpSessionLength, l10n.mcpSessionLengthInvalid, McpDurationUnit.values, l10n),
        const SizedBox(height: 8.0),
        if (settings[_tokenKey] != null)
          McpDisclosure(
            title: l10n.mcpAdvanced,
            // open when what is wrong is inside it
            initiallyExpanded: _problem(_tokenKey),
            children: [
              _duration(_tokenKey, l10n.mcpAccessTokenLength, l10n.mcpAccessTokenLengthInvalid,
                  McpDurationUnit.values, l10n),
              const SizedBox(height: 4.0),
              Text(l10n.mcpAccessTokenHelp, style: Theme.of(context).textTheme.bodySmall),
            ],
          ),
      ]);

  Widget _saveBar(AppLocalizations l10n) {
    final dirty = _dirty;
    final theme = Theme.of(context);
    return Padding(
      padding: const EdgeInsets.all(8.0),
      child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
        if (_groupsFailed)
          FHTestId('mcp-groups-save-failed',
              child: Padding(
                padding: const EdgeInsets.only(bottom: 8.0),
                child: Text(l10n.mcpAccessGroupsSaveFailed, style: TextStyle(color: theme.colorScheme.error)),
              )),
        Wrap(spacing: 12.0, runSpacing: 8.0, crossAxisAlignment: WrapCrossAlignment.center, children: [
          FHTestId('mcp-settings-save',
              child: FilledButton(
                  onPressed: dirty && !_blocked && !_saving ? () => _save(l10n) : null, child: Text(l10n.save))),
          FHTestId('mcp-settings-discard',
              child: TextButton(onPressed: dirty && !_saving ? _discard : null, child: Text(l10n.mcpDiscard))),
          Text(dirty ? l10n.mcpUnsavedChanges : l10n.mcpNoUnsavedChanges, style: theme.textTheme.bodySmall),
        ]),
      ]),
    );
  }

  @override
  Widget build(BuildContext context) {
    // while it is loading again after a save, what was saved stays on the page
    if (settings.isEmpty) {
      return const FHLoadingIndicator();
    }
    final l10n = AppLocalizations.of(context)!;

    try {
      final access = settings['mcp.access'];
      final clientPolicy = settings['mcp.client-policy'];
      final production = settings['mcp.production-writes'];

      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (access != null) _whoMayConnect(access, l10n),
          if (_canConnect) ...[
            _section(l10n.mcpWhatTheyCanDo, l10n.mcpWhatTheyCanDoHelp, [
              McpSkillsEditor(settings: settings, onChanged: _update),
              if (production != null) _production(production, l10n),
            ]),
            if (clientPolicy != null) _whichAssistants(clientPolicy, l10n),
            if (settings[_sessionKey] != null || settings[_tokenKey] != null) _signingIn(l10n),
          ],
          _saveBar(l10n),
        ],
      );
    } catch (e, s) {
      fhosLogger.severe("failed $e: $s");
      return const SizedBox.shrink();
    }
  }
}
