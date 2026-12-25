import 'package:flutter/foundation.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_controller.dart';
import 'package:open_admin_app/widgets/systemconfig/mcp/mcp_access_groups_widget.dart';
import 'package:open_admin_app/widgets/systemconfig/system_config_mixin.dart';
import 'package:open_admin_app/widgets/systemconfig/system_config_text_field.dart';

/// an ISO-8601 duration of days, hours, minutes and seconds, as the server reads them (Java's Duration.parse: P1D,
/// PT8H, PT30M, P1DT12H, PT300S, PT1.5S); the server checks how long it may be
final _duration = RegExp(r'^P(\d+D)?(T(\d+H)?(\d+M)?(\d+([.,]\d{1,9})?S)?)?$');

/// whether [value] is a duration the MCP settings accept
bool mcpDurationValid(String? value) {
  final v = value?.trim().toUpperCase() ?? '';
  return v.length > 1 && v != 'PT' && _duration.hasMatch(v) && !v.endsWith('T');
}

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

  const McpAllowLocalAssistants({super.key, required this.field});

  @override
  State<McpAllowLocalAssistants> createState() => _McpAllowLocalAssistantsState();
}

class _McpAllowLocalAssistantsState extends State<McpAllowLocalAssistants> {
  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FHTestId('mcp-allow-local-assistants',
        child: SwitchListTile(
          contentPadding: EdgeInsets.zero,
          title: Text(l10n.mcpAllowLocalAssistants),
          subtitle: Text(l10n.mcpAllowLocalAssistantsHelp),
          value: widget.field.value == true,
          onChanged: (val) => setState(() => widget.field.value = val),
        ));
  }
}

/// the System Config key of each MCP skill, in the order they are listed, as the server names them
const mcpSkillKeys = ['mcp.skills.strategy-values'];

/// One MCP skill: a group of tools an organisation can switch off. On unless it is stored as false, as the server
/// reads it
class McpSkillSwitch extends StatefulWidget {
  final SystemConfig field;

  const McpSkillSwitch({super.key, required this.field});

  @override
  State<McpSkillSwitch> createState() => _McpSkillSwitchState();
}

class _McpSkillSwitchState extends State<McpSkillSwitch> {
  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final (title, help) = switch (widget.field.key) {
      'mcp.skills.strategy-values' => (l10n.mcpSkillStrategyValues, l10n.mcpSkillStrategyValuesHelp),
      _ => (widget.field.key, ''),
    };
    return FHTestId(widget.field.key.replaceAll('.', '-'),
        child: SwitchListTile(
          contentPadding: EdgeInsets.zero,
          title: Text(title),
          subtitle: help.isEmpty ? null : Text(help),
          value: widget.field.value != false,
          onChanged: (val) => setState(() => widget.field.value = val),
        ));
  }
}

/// Who may connect AI assistants through MCP, for how long, which ones, and what they may change in production.
class McpSystemConfigWidget extends StatefulWidget {
  /// for tests: makes the access groups' controller
  final McpAccessGroupsController Function()? groupsController;

  const McpSystemConfigWidget({super.key, this.groupsController});

  @override
  State<StatefulWidget> createState() => McpSystemConfigState();
}

class McpSystemConfigState extends State<McpSystemConfigWidget>
    with SystemConfigMixin {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final _allowed = TextEditingController();
  final _schemes = TextEditingController();

  /// whether the groups editor has been shown: it is only built (and its groups loaded) once GROUPS is first chosen,
  /// then kept, so groups added but not saved survive switching away and back
  bool _groupsShown = false;

  @override
  void dispose() {
    _allowed.dispose();
    _schemes.dispose();
    super.dispose();
  }

  @override
  List<String> get filters => ['mcp.'];

  @override
  String get namedSection => 'MCP';

  @override
  void stateReset() {
    final clients = settings['mcp.allowed-clients']?.value;
    _allowed.text =
        clients is List ? clients.map((e) => e.toString()).join('\n') : '';
    final schemes = settings['mcp.trusted-app-schemes']?.value;
    _schemes.text =
        schemes is List ? schemes.map((e) => e.toString()).join('\n') : '';
  }

  Widget _choice(String testId, SystemConfig? field, String label,
      Map<String, String> options, {String? help}) {
    if (field == null) return const SizedBox.shrink();
    final current = field.value?.toString();
    return Padding(
      padding: const EdgeInsets.only(top: 16.0),
      child: FHTestId(testId,
          child: DropdownButtonFormField<String>(
            initialValue: options.containsKey(current) ? current : null,
            // takes the field's width, so a long choice at a large text size is shortened rather than overflowing
            isExpanded: true,
            decoration: InputDecoration(
                border: const OutlineInputBorder(),
                labelText: label,
                helperText: help,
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

  Widget _duration(String key, String label, String hint, AppLocalizations l10n) {
    final field = settings[key];
    if (field == null) return const SizedBox.shrink();
    return Padding(
      padding: const EdgeInsets.only(top: 16.0),
      child: SystemConfigTextField(
        field: field,
        decoration: InputDecoration(
            border: const OutlineInputBorder(), labelText: label, hintText: hint),
        validator: (val) => mcpDurationValid(val) ? null : l10n.mcpDurationInvalid,
      ),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (settings.isEmpty || loading) {
      return const FHLoadingIndicator();
    }
    final l10n = AppLocalizations.of(context)!;

    try {
      final access = settings['mcp.access'];
      final clientPolicy = settings['mcp.client-policy'];
      final allowed = settings['mcp.allowed-clients'];
      final allowLocal = settings['mcp.allow-local-assistants'];
      final trustedSchemes = settings['mcp.trusted-app-schemes'];

      return Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Form(
            key: _formKey,
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: 8.0),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  _choice('mcp-access', access, l10n.mcpWhoMayConnect, {
                    'NONE': l10n.mcpAccessNone,
                    'EVERYONE': l10n.mcpAccessEveryone,
                    'GROUPS': l10n.mcpAccessGroups,
                  }),
                  _duration('mcp.session.max-ttl', l10n.mcpSessionLength, 'P1D', l10n),
                  _duration('mcp.access-token.ttl', l10n.mcpAccessTokenLength, 'PT30M', l10n),
                  _choice('mcp-client-policy', clientPolicy, l10n.mcpWhichAssistants, {
                    'ANY': l10n.mcpClientsAny,
                    'ALLOWLIST': l10n.mcpClientsAllowlist,
                  }),
                  if (allowed != null && clientPolicy?.value == 'ALLOWLIST')
                    Padding(
                      padding: const EdgeInsets.only(top: 16.0),
                      child: FHTestId('mcp-allowed-clients',
                          child: TextFormField(
                            controller: _allowed,
                            minLines: 2,
                            maxLines: 6,
                            decoration: InputDecoration(
                                border: const OutlineInputBorder(),
                                labelText: l10n.mcpAllowedClients,
                                helperText: l10n.mcpAllowedClientsHelp,
                                hintText: 'claude.ai\nchatgpt.com'),
                            onSaved: (val) => allowed.value =
                                mcpAllowedClientsValue(allowed.value, val ?? ''),
                          )),
                    ),
                  if (allowLocal != null && clientPolicy?.value == 'ALLOWLIST')
                    Padding(
                      padding: const EdgeInsets.only(top: 8.0),
                      child: McpAllowLocalAssistants(field: allowLocal),
                    ),
                  if (trustedSchemes != null && clientPolicy?.value == 'ALLOWLIST')
                    Padding(
                      padding: const EdgeInsets.only(top: 8.0),
                      child: FHTestId('mcp-trusted-app-schemes',
                          child: TextFormField(
                            controller: _schemes,
                            minLines: 2,
                            maxLines: 6,
                            decoration: InputDecoration(
                                border: const OutlineInputBorder(),
                                labelText: l10n.mcpTrustedAppSchemes,
                                helperText: l10n.mcpTrustedAppSchemesHelp,
                                // wraps at large text sizes rather than being cut off
                                helperMaxLines: 6,
                                hintText: 'cursor'),
                            validator: (val) => mcpTrustedAppSchemesBlocksSave(trustedSchemes.value, val)
                                ? l10n.mcpTrustedAppSchemesInvalid
                                : null,
                            onSaved: (val) => trustedSchemes.value =
                                mcpTrustedAppSchemesValue(trustedSchemes.value, val ?? ''),
                          )),
                    ),
                  _choice('mcp-production-writes', settings['mcp.production-writes'],
                      l10n.mcpProductionWrites, {
                    'DENY': l10n.mcpProductionDeny,
                    'CONFIRM': l10n.mcpProductionConfirm,
                    'ALLOW': l10n.mcpProductionAllow,
                  }, help: l10n.mcpProductionWritesHelp),
                  if (mcpSkillKeys.any((k) => settings[k] != null)) ...[
                    Padding(
                      padding: const EdgeInsets.only(top: 24.0),
                      child: Text(l10n.mcpSkills, style: Theme.of(context).textTheme.titleMedium),
                    ),
                    Padding(
                      padding: const EdgeInsets.only(top: 4.0),
                      child: Text(l10n.mcpSkillsHelp),
                    ),
                    for (final key in mcpSkillKeys)
                      if (settings[key] != null) McpSkillSwitch(field: settings[key]!),
                  ],
                ],
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.all(8.0),
            child: FHTestId('mcp-settings-save',
                child: FilledButton(
                    onPressed: () async {
                      if (_formKey.currentState!.validate()) {
                        _formKey.currentState!.save();
                        await save();
                      }
                    },
                    child: Text(l10n.save))),
          ),
          // kept while access is switched away from GROUPS and back, so groups added but not yet saved aren't lost
          if (_groupsShown |= access?.value == 'GROUPS')
            Visibility(
              visible: access?.value == 'GROUPS',
              maintainState: true,
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                Padding(
                  padding: const EdgeInsets.symmetric(horizontal: 8.0),
                  child: Text(l10n.mcpGroupsSavedApart),
                ),
                McpAccessGroupsWidget(create: widget.groupsController),
              ]),
            ),
        ],
      );
    } catch (e, s) {
      fhosLogger.severe("failed $e: $s");
      return const SizedBox.shrink();
    }
  }
}
