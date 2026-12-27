import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';

/// One MCP skill: something AI assistants can do that an organisation can switch off
class McpSkillInfo {
  /// its System Config key, as the server names it
  final String key;
  final String Function(AppLocalizations l10n) title;
  final String Function(AppLocalizations l10n) help;

  const McpSkillInfo(this.key, this.title, this.help);
}

/// Skills that reach equally far, listed under one heading
class McpSkillGroup {
  final String Function(AppLocalizations l10n) heading;
  final List<McpSkillInfo> skills;

  const McpSkillGroup(this.heading, this.skills);
}

/// The skills that only read, listed under "Look things up". What every assistant can read is in no skill, so there are
/// none yet: a new one goes here, and has a checkbox of its own
final List<McpSkillInfo> mcpReadSkills = [];

/// The skills that change something, in the order they are listed
final List<McpSkillGroup> mcpWriteSkills = [
  McpSkillGroup((l) => l.mcpSkillsInEnvironment, [
    McpSkillInfo('mcp.skills.feature-values', (l) => l.mcpSkillFeatureValues, (l) => l.mcpSkillFeatureValuesHelp),
    McpSkillInfo('mcp.skills.strategy-values', (l) => l.mcpSkillStrategyValues, (l) => l.mcpSkillStrategyValuesHelp),
    McpSkillInfo('mcp.skills.retire-features', (l) => l.mcpSkillRetireFeatures, (l) => l.mcpSkillRetireFeaturesHelp),
  ]),
  McpSkillGroup((l) => l.mcpSkillsInApplication, [
    McpSkillInfo('mcp.skills.create-features', (l) => l.mcpSkillCreateFeatures, (l) => l.mcpSkillCreateFeaturesHelp),
    McpSkillInfo('mcp.skills.feature-details', (l) => l.mcpSkillFeatureDetails, (l) => l.mcpSkillFeatureDetailsHelp),
  ]),
];

/// whether a skill is on: unless it is stored as false, as the server reads it
bool mcpSkillOn(SystemConfig field) => field.value != false;

/// What AI assistants may do: looking things up, which every one of them can, and each kind of change, which an
/// organisation can switch off by itself or all together
class McpSkillsEditor extends StatelessWidget {
  final Map<String, SystemConfig> settings;

  /// called after a skill's value has been changed
  final VoidCallback onChanged;
  final List<McpSkillInfo> readSkills;
  final List<McpSkillGroup> writeSkills;

  McpSkillsEditor(
      {super.key,
      required this.settings,
      required this.onChanged,
      List<McpSkillInfo>? readSkills,
      List<McpSkillGroup>? writeSkills})
      : readSkills = readSkills ?? mcpReadSkills,
        writeSkills = writeSkills ?? mcpWriteSkills;

  /// those the server has a setting for
  List<McpSkillInfo> _known(List<McpSkillInfo> skills) => skills.where((s) => settings[s.key] != null).toList();

  Widget _box(BuildContext context, List<Widget> children) => Material(
        type: MaterialType.transparency,
        clipBehavior: Clip.antiAlias,
        shape: RoundedRectangleBorder(
            side: BorderSide(color: Theme.of(context).colorScheme.outline), borderRadius: BorderRadius.circular(8.0)),
        child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: children),
      );

  Widget _skill(BuildContext context, McpSkillInfo skill, AppLocalizations l10n, {double indent = 16.0}) {
    final field = settings[skill.key]!;
    return FHTestId(skill.key.replaceAll('.', '-'),
        child: CheckboxListTile(
          controlAffinity: ListTileControlAffinity.leading,
          contentPadding: EdgeInsets.only(left: indent, right: 16.0),
          title: Text(skill.title(l10n), style: Theme.of(context).textTheme.bodyMedium),
          subtitle: Text(skill.help(l10n), style: Theme.of(context).textTheme.bodySmall),
          value: mcpSkillOn(field),
          onChanged: (on) {
            field.value = on == true;
            onChanged();
          },
        ));
  }

  Widget _reading(BuildContext context, AppLocalizations l10n) {
    final text = Theme.of(context).textTheme;
    final success = FHColors.of(context).success;
    return _box(context, [
      Padding(
        padding: const EdgeInsets.fromLTRB(24.0, 12.0, 24.0, 12.0),
        child: Row(children: [
          Icon(Icons.check, color: success),
          const SizedBox(width: 20.0),
          Expanded(
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
            Text(l10n.mcpLookThingsUp, style: text.titleSmall),
            Text(l10n.mcpLookThingsUpHelp, style: text.bodySmall),
          ])),
          const SizedBox(width: 8.0),
          Text(l10n.mcpAlwaysOn, style: text.labelMedium?.copyWith(color: success)),
        ]),
      ),
      const Divider(height: 1.0),
      ExpansionTile(
        shape: const Border(),
        collapsedShape: const Border(),
        title: Text(l10n.mcpLookThingsUpIncludes, style: text.bodyMedium),
        expandedCrossAxisAlignment: CrossAxisAlignment.start,
        childrenPadding: const EdgeInsets.fromLTRB(16.0, 0.0, 16.0, 12.0),
        children: [
          for (final line in [
            l10n.mcpReadsStructure,
            l10n.mcpReadsValues,
            l10n.mcpReadsHistory,
            l10n.mcpReadsPermissions
          ])
            Padding(padding: const EdgeInsets.only(bottom: 4.0), child: Text('• $line')),
        ],
      ),
      for (final skill in _known(readSkills)) ...[const Divider(height: 1.0), _skill(context, skill, l10n)],
    ]);
  }

  Widget _changing(BuildContext context, AppLocalizations l10n) {
    final text = Theme.of(context).textTheme;
    final colors = FHColors.of(context);
    final fields = [
      for (final group in writeSkills)
        for (final skill in _known(group.skills)) settings[skill.key]!
    ];
    final on = fields.where(mcpSkillOn).length;
    final all = on == fields.length;
    return _box(context, [
      FHTestId('mcp-skills-all-changes',
          child: CheckboxListTile(
            controlAffinity: ListTileControlAffinity.leading,
            tristate: true,
            value: all ? true : (on == 0 ? false : null),
            title: Text(l10n.mcpMakeChanges, style: text.titleSmall),
            subtitle: Text(l10n.mcpMakeChangesHelp, style: text.bodySmall),
            secondary: Text(all ? l10n.mcpAllOn : (on == 0 ? l10n.mcpAllOff : l10n.mcpSomeOn(on, fields.length)),
                style: text.labelMedium),
            // some or none on: all go on; all on: all go off
            onChanged: (_) {
              for (final field in fields) {
                field.value = !all;
              }
              onChanged();
            },
          )),
      for (final group in writeSkills)
        if (_known(group.skills).isNotEmpty) ...[
          const Divider(height: 1.0),
          Padding(
              padding: const EdgeInsets.fromLTRB(56.0, 12.0, 16.0, 0.0),
              child: Text(group.heading(l10n), style: text.labelMedium)),
          for (final skill in _known(group.skills)) _skill(context, skill, l10n, indent: 44.0),
        ],
      if (on == 0)
        Container(
          color: colors.warningContainer,
          padding: const EdgeInsets.all(16.0),
          child: Text(l10n.mcpNoChanges, style: text.bodyMedium?.copyWith(color: colors.onWarningContainer)),
        ),
    ]);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
      _reading(context, l10n),
      if (writeSkills.any((g) => _known(g.skills).isNotEmpty)) ...[
        const SizedBox(height: 16.0),
        _changing(context, l10n),
      ],
    ]);
  }
}
