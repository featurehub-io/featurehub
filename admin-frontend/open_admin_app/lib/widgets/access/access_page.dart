import 'dart:math';

import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_motion.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/access/access_controller.dart';
import 'package:open_admin_app/widgets/access/access_draft.dart';
import 'package:open_admin_app/widgets/common/fh_choice_group.dart';
import 'package:open_admin_app/widgets/common/fh_dropdown_button.dart';
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_mark.dart';
import 'package:open_admin_app/widgets/common/fh_save_bar.dart';
import 'package:open_admin_app/widgets/common/fh_selectable_text.dart';
import 'package:open_admin_app/widgets/common/fh_shape_avatar.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';

String accessLevelName(AccessLevel level, AppLocalizations l10n) => switch (level) {
      AccessLevel.none => l10n.accessLevelNone,
      AccessLevel.view => l10n.accessLevelView,
      AccessLevel.change => l10n.accessLevelChange,
      AccessLevel.manage => l10n.accessLevelManage,
      AccessLevel.custom => l10n.accessLevelCustom,
    };

String accessLevelHelp(AccessLevel level, AppLocalizations l10n) => switch (level) {
      AccessLevel.none => l10n.accessLevelNoneHelp,
      AccessLevel.view => l10n.accessLevelViewHelp,
      AccessLevel.change => l10n.accessLevelChangeHelp,
      AccessLevel.manage => l10n.accessLevelManageHelp,
      AccessLevel.custom => l10n.accessLevelCustomHelp,
    };

String _permissionName(RoleType role, AppLocalizations l10n) => switch (role) {
      RoleType.READ => l10n.permRead,
      RoleType.LOCK => l10n.permLock,
      RoleType.UNLOCK => l10n.permUnlock,
      RoleType.SET_VALUE => l10n.permSetValue,
      RoleType.RETIRE => l10n.permRetire,
      // never shown on its own: it is the two above together
      RoleType.CHANGE_VALUE => l10n.accessLevelChange,
      RoleType.EXTENDED_DATA => l10n.permReadExtendedData,
    };

/// The words that differ between groups and service accounts, and what starts their test ids.
class AccessWords {
  final String intro;
  final String find;
  final String backToAll;
  final String Function(String name) production;

  /// said once the permissions of just one were saved
  final String Function(String name) saved;
  final String testId;

  /// the test id of the dropdown that switches to another
  final String switchTestId;
  final bool machines;

  const AccessWords(
      {required this.intro,
      required this.find,
      required this.backToAll,
      required this.production,
      required this.saved,
      required this.testId,
      required this.switchTestId,
      required this.machines});
}

/// What everyone may do in each environment of an application, as a table; or, once one is opened, everything it may
/// do. Both change the same drafts, and share a bar that saves them.
class AccessPage extends StatelessWidget {
  final AccessController controller;
  final AccessWords words;

  /// links shown above the table
  final List<Widget> links;

  /// links shown for the one that is opened
  final List<Widget> Function(AccessSubject subject)? subjectLinks;

  /// shown when there are none
  final Widget empty;

  const AccessPage(
      {super.key,
      required this.controller,
      required this.words,
      required this.links,
      this.subjectLinks,
      required this.empty});

  Future<void> _save(AppLocalizations l10n) async {
    final (:saved, :locked) = await controller.save();
    if (locked.isNotEmpty) {
      controller.mrClient.customError(
          messageTitle: l10n.accessNotSavedFor(locked.join(', ')), messageBody: l10n.accessMemberManagersHelp);
    }
    if (saved.isEmpty) return;
    controller.mrClient
        .addSnackbar(Text(saved.length == 1 ? words.saved(saved.single) : l10n.accessSavedSeveral(saved.join(', '))));
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return ListenableBuilder(
        listenable: controller,
        builder: (context, _) {
          final subjects = controller.subjects;
          if (controller.failed) {
            return Center(
              child: Column(mainAxisSize: MainAxisSize.min, spacing: FHSpace.medium, children: [
                Text(l10n.accessLoadFailed),
                OutlinedButton(onPressed: controller.refresh, child: Text(l10n.tryAgain)),
              ]),
            );
          }
          if (subjects == null) return const FHLoadingIndicator();
          if (subjects.isEmpty) return SingleChildScrollView(child: empty);
          if (controller.environments.isEmpty) {
            return Align(
              alignment: Alignment.topLeft,
              child: Padding(
                  padding: const EdgeInsets.all(20.0), child: FHSelectableText(l10n.needToCreateEnvironmentsFirst)),
            );
          }
          final opened = controller.opened;
          final motion = FHMotion.effects(context);
          return FHSaveBar(
            changes: controller.changes == 0 ? null : l10n.accessChanges(controller.changes),
            saving: controller.saving,
            onDiscard: controller.discard,
            onSave: () => _save(l10n),
            discardTestId: '${words.testId}-permissions-cancel',
            saveTestId: '${words.testId}-permissions-update',
            child: AnimatedSwitcher(
              duration: motion.duration,
              // each fills the page from its top, rather than being centred in it
              layoutBuilder: (current, previous) =>
                  Stack(fit: StackFit.expand, children: [...previous, ?current]),
              child: opened == null
                  ? _Everyone(key: const ValueKey('everyone'), controller: controller, words: words, links: links)
                  : _One(
                      key: ValueKey(opened.id),
                      controller: controller,
                      words: words,
                      subject: opened,
                      links: subjectLinks?.call(opened) ?? const []),
            ),
          );
        });
  }
}

class _Everyone extends StatefulWidget {
  final AccessController controller;
  final AccessWords words;
  final List<Widget> links;

  const _Everyone({super.key, required this.controller, required this.words, required this.links});

  @override
  State<_Everyone> createState() => _EveryoneState();
}

class _EveryoneState extends State<_Everyone> {
  /// how many there are before a field to find one is worth its space
  static const _manySubjects = 8;

  final _find = TextEditingController();
  final _across = ScrollController();

  @override
  void dispose() {
    _find.dispose();
    _across.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final controller = widget.controller;
    final query = _find.text.trim().toLowerCase();
    final all = controller.subjects!;
    final shown = all.where((s) => s.name.toLowerCase().contains(query)).toList();
    return LayoutBuilder(builder: (context, box) {
      final roomForPanel = box.maxWidth >= FHWindow.expanded;
      final cell = controller.cell;
      final subject = controller.subject(cell?.subjectId);
      final environment = controller.environments.firstWhereOrNull((e) => e.id == cell?.environmentId);
      final panelOpen = roomForPanel && subject != null && environment != null;
      return Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: SingleChildScrollView(
              padding: const EdgeInsets.only(top: FHSpace.medium, bottom: FHSaveBar.clearance),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(widget.words.intro,
                      style: theme.textTheme.bodyMedium?.copyWith(color: theme.colorScheme.onSurfaceVariant)),
                  Wrap(crossAxisAlignment: WrapCrossAlignment.center, children: [
                    // a link's words are on one line, however narrow the window
                    for (final link in widget.links) FittedBox(fit: BoxFit.scaleDown, child: link)
                  ]),
                  if (all.length > _manySubjects)
                    Padding(
                      padding: const EdgeInsets.only(top: FHSpace.small),
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 320.0),
                        child: FHTestId('${widget.words.testId}-access-find',
                            child: TextField(
                              controller: _find,
                              onChanged: (_) => setState(() {}),
                              decoration:
                                  InputDecoration(labelText: widget.words.find, prefixIcon: const Icon(Icons.search)),
                            )),
                      ),
                    ),
                  const SizedBox(height: FHSpace.medium),
                  if (shown.isEmpty) Text(l10n.accessNoMatches(_find.text.trim())) else _table(shown, roomForPanel),
                ],
              ),
            ),
          ),
          _SlidingPanel(
            child: panelOpen
                ? _CellPanel(controller: controller, words: widget.words, subject: subject, environment: environment)
                : null,
          ),
        ],
      );
    });
  }

  /// The names stay where they are while the environments scroll beside them, so whose permissions they are can always
  /// be seen. Every row is as tall as the next, so the two line up.
  Widget _table(List<AccessSubject> subjects, bool roomForPanel) {
    final scaler = MediaQuery.textScalerOf(context);
    final rowHeight = max(64.0, scaler.scale(56.0));
    final headHeight = max(40.0, scaler.scale(32.0));
    final environments = widget.controller.environments;
    return LayoutBuilder(builder: (context, box) {
      final nameWidth = box.maxWidth >= FHWindow.medium ? 260.0 : 150.0;
      final cellWidth =
          max(scaler.scale(124.0), min(scaler.scale(220.0), (box.maxWidth - nameWidth) / environments.length));
      return Row(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          SizedBox(
            width: nameWidth,
            child: Column(children: [
              SizedBox(height: headHeight),
              for (final subject in subjects) SizedBox(height: rowHeight, child: _name(subject)),
            ]),
          ),
          Expanded(
            child: Scrollbar(
              controller: _across,
              child: SingleChildScrollView(
                controller: _across,
                scrollDirection: Axis.horizontal,
                child: Column(children: [
                  Row(children: [
                    for (final env in environments)
                      Container(
                        width: cellWidth,
                        height: headHeight,
                        alignment: Alignment.centerLeft,
                        padding: const EdgeInsets.symmetric(horizontal: 6.0),
                        child: Tooltip(
                          message: env.name,
                          child: EnvironmentName(
                              name: env.name, policy: env.policy, style: Theme.of(context).textTheme.titleSmall),
                        ),
                      ),
                  ]),
                  for (final subject in subjects)
                    Row(children: [
                      for (final env in environments)
                        SizedBox(
                          width: cellWidth,
                          height: rowHeight,
                          child: Padding(
                            padding: const EdgeInsets.all(3.0),
                            child: _Cell(
                              controller: widget.controller,
                              words: widget.words,
                              subject: subject,
                              environment: env,
                              // without room for the panel, everything it may do is opened instead
                              onPressed: () => roomForPanel
                                  ? widget.controller.openCell(subject.id, env.id)
                                  : widget.controller.open(subject.id),
                            ),
                          ),
                        ),
                    ]),
                ]),
              ),
            ),
          ),
        ],
      );
    });
  }

  Widget _name(AccessSubject subject) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final about = switch (subject.lock) {
      AccessLock.administrators => l10n.accessAdministrators,
      AccessLock.memberManagers => l10n.accessMemberManagers,
      null => subject.description ?? '',
    };
    return Tooltip(
      message: about.isEmpty ? subject.name : '${subject.name}\n$about',
      excludeFromSemantics: true,
      child: FHTestId('${widget.words.testId}-access-open-${subject.name}',
          child: InkWell(
            borderRadius: FHRadius.medium,
            onTap: () => widget.controller.open(subject.id),
            child: Padding(
              padding: const EdgeInsets.symmetric(horizontal: FHSpace.small),
              child: Row(spacing: 12.0, children: [
                FHShapeAvatar(subject.name, machine: widget.words.machines),
                Expanded(
                  child: Column(
                    mainAxisAlignment: MainAxisAlignment.center,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(subject.name, style: text.titleSmall, maxLines: 1, overflow: TextOverflow.ellipsis),
                      if (about.isNotEmpty)
                        Text(about, style: text.bodySmall, maxLines: 1, overflow: TextOverflow.ellipsis),
                    ],
                  ),
                ),
              ]),
            ),
          )),
    );
  }
}

/// How much one group or service account may do in one environment: the more it is, the stronger the colour and the
/// more bars are filled, so it can be read without either the words or the colour.
class _Cell extends StatelessWidget {
  final AccessController controller;
  final AccessWords words;
  final AccessSubject subject;
  final Environment environment;
  final VoidCallback onPressed;

  const _Cell(
      {required this.controller,
      required this.words,
      required this.subject,
      required this.environment,
      required this.onPressed});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final roles = controller.roles(subject, environment.id);
    final level = switch (subject.lock) {
      AccessLock.administrators => AccessLevel.manage,
      AccessLock.memberManagers => AccessLevel.none,
      null => AccessLevel.of(roles),
    };
    final (background, foreground, bars) = switch (level) {
      AccessLevel.none => (scheme.surfaceContainer, scheme.onSurfaceVariant, 0),
      AccessLevel.view => (scheme.primaryContainer, scheme.onPrimaryContainer, 1),
      AccessLevel.change => (
          // part of the way from view to manage
          Color.lerp(scheme.primaryContainer, scheme.primary, 0.3)!,
          scheme.onPrimaryContainer,
          2
        ),
      AccessLevel.manage => (scheme.primary, scheme.onPrimary, 3),
      AccessLevel.custom => (
          Color.lerp(scheme.tertiaryContainer, scheme.surface, 0.5)!,
          scheme.onTertiaryContainer,
          2
        ),
    };
    final locked = subject.lock != null;
    final picked = controller.cell == (subjectId: subject.id, environmentId: environment.id);
    final changed = controller.isChanged(subject.id, environment.id);
    final motion = FHMotion.fast(context);
    final radius = picked ? FHRadius.extraLarge : FHRadius.small;
    final name = accessLevelName(level, l10n);
    return FHTestId(
      '${words.testId}-access-${subject.name}-${environment.name}',
      child: Semantics(
        button: true,
        enabled: !locked,
        selected: picked,
        label: '${l10n.accessCell(subject.name, environment.name, name)}${changed ? '. ${l10n.accessNotSaved}' : ''}',
        excludeSemantics: true,
        onTap: locked ? null : onPressed,
        child: AnimatedContainer(
          duration: motion.duration,
          curve: motion.curve,
          decoration: BoxDecoration(
            color: background,
            borderRadius: radius,
            border: picked
                ? Border.all(color: scheme.outline, width: 2.0, strokeAlign: BorderSide.strokeAlignOutside)
                : null,
          ),
          child: Material(
            type: MaterialType.transparency,
            child: InkWell(
              borderRadius: radius,
              onTap: locked ? null : onPressed,
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 14.0),
                child: Column(
                  mainAxisAlignment: MainAxisAlignment.center,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  spacing: 6.0,
                  children: [
                    Row(spacing: 6.0, children: [
                      Flexible(
                        child: Text(name,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: theme.textTheme.labelLarge?.copyWith(color: foreground)),
                      ),
                      if (changed) Icon(Icons.edit, size: 14.0, color: foreground),
                    ]),
                    Row(spacing: 3.0, children: [
                      for (var bar = 1; bar <= 3; bar++)
                        AnimatedContainer(
                          duration: FHMotion.effects(context).duration,
                          width: 18.0,
                          height: 5.0,
                          decoration: BoxDecoration(
                              color: foreground.withValues(alpha: bar <= bars ? 1.0 : 0.22), borderRadius: FHRadius.full),
                        ),
                    ]),
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

/// Makes room for [child] at the side when there is one, and gives it back when there isn't.
class _SlidingPanel extends StatelessWidget {
  static const _width = 340.0;

  final Widget? child;

  const _SlidingPanel({required this.child});

  @override
  Widget build(BuildContext context) => AnimatedSize(
        duration: FHMotion.effects(context).duration,
        curve: Curves.easeOut,
        alignment: Alignment.topLeft,
        child: child == null
            ? const SizedBox.shrink()
            : SizedBox(
                width: _width,
                child: SingleChildScrollView(
                  padding:
                      const EdgeInsets.fromLTRB(FHSpace.medium, FHSpace.medium, FHSpace.extraSmall, FHSaveBar.clearance),
                  child: child,
                ),
              ),
      );
}

/// Changes what one group or service account may do in one environment.
class _CellPanel extends StatelessWidget {
  final AccessController controller;
  final AccessWords words;
  final AccessSubject subject;
  final Environment environment;

  const _CellPanel(
      {required this.controller, required this.words, required this.subject, required this.environment});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final roles = controller.roles(subject, environment.id);
    final level = AccessLevel.of(roles);
    final ready = controller.draft(subject.id) != null && !controller.saving;
    return Semantics(
      container: true,
      explicitChildNodes: true,
      label: l10n.accessTo(environment.name),
      child: Card(
        margin: EdgeInsets.zero,
        shape: const RoundedRectangleBorder(borderRadius: FHRadius.extraLarge),
        child: Padding(
          padding: const EdgeInsets.all(20.0),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            spacing: FHSpace.medium,
            children: [
              Row(spacing: 12.0, children: [
                PolicyMark(environment.policy, size: 16.0),
                Expanded(
                  child: Column(crossAxisAlignment: CrossAxisAlignment.start, children: [
                    Text(subject.name, style: text.titleMedium, maxLines: 2, overflow: TextOverflow.ellipsis),
                    Text(l10n.accessInEnvironment(environment.name), style: text.bodySmall),
                  ]),
                ),
                FHTestId('${words.testId}-access-close',
                    child: IconButton(
                        tooltip: l10n.close, icon: const Icon(Icons.close), onPressed: controller.closeCell)),
              ]),
              FHChoiceGroup<AccessLevel>(
                label: l10n.accessTo(environment.name),
                vertical: true,
                value: level,
                onChanged: ready ? (to) => controller.edit(subject.id, (d) => d.setLevel(environment.id, to)) : null,
                choices: [
                  for (final choice in AccessLevel.choices)
                    FHChoice(choice, accessLevelName(choice, l10n),
                        help: accessLevelHelp(choice, l10n), testId: '${words.testId}-access-level-${choice.name}')
                ],
              ),
              if (level == AccessLevel.custom)
                Text(roles.map((r) => _permissionName(r, l10n)).join(', '), style: text.bodySmall),
              _ProductionWarning(controller: controller, words: words, subject: subject, environment: environment),
              Align(
                alignment: Alignment.centerLeft,
                child: FHTestId('${words.testId}-access-everything',
                    child: TextButton(
                        onPressed: () => controller.open(subject.id), child: Text(l10n.accessEverything(subject.name)))),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

/// Says so when a change lets more people, or programs, change values in production.
class _ProductionWarning extends StatelessWidget {
  final AccessController controller;
  final AccessWords words;
  final AccessSubject subject;
  final Environment environment;

  const _ProductionWarning(
      {required this.controller, required this.words, required this.subject, required this.environment});

  @override
  Widget build(BuildContext context) {
    final colours = FHColors.of(context);
    final wanted = environment.policy?.legacyProduction == true &&
        (controller.draft(subject.id)?.allowsMore(environment.id) ?? false);
    return AnimatedSize(
      duration: FHMotion.effects(context).duration,
      alignment: Alignment.topLeft,
      child: !wanted
          ? const SizedBox(width: double.infinity)
          : Semantics(
              liveRegion: true,
              child: Container(
                margin: const EdgeInsets.only(top: 12.0),
                padding: const EdgeInsets.all(12.0),
                decoration: BoxDecoration(color: colours.warningContainer, borderRadius: FHRadius.medium),
                child: Row(crossAxisAlignment: CrossAxisAlignment.start, spacing: FHSpace.small, children: [
                  Icon(Icons.warning_amber_rounded, size: 20.0, color: colours.onWarningContainer),
                  Expanded(
                    child: Text(words.production(subject.name),
                        style: Theme.of(context).textTheme.bodyMedium?.copyWith(color: colours.onWarningContainer)),
                  ),
                ]),
              ),
            ),
    );
  }
}

/// Everything one group or service account may do in the application.
class _One extends StatelessWidget {
  final AccessController controller;
  final AccessWords words;
  final AccessSubject subject;
  final List<Widget> links;

  const _One(
      {super.key, required this.controller, required this.words, required this.subject, required this.links});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final text = Theme.of(context).textTheme;
    final draft = controller.draft(subject.id);
    final description = subject.description ?? '';
    return SingleChildScrollView(
      padding: const EdgeInsets.only(top: FHSpace.small, bottom: FHSaveBar.clearance),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        spacing: FHSpace.extraSmall,
        children: [
          Wrap(spacing: FHSpace.small, crossAxisAlignment: WrapCrossAlignment.center, children: [
            FHTestId('${words.testId}-access-back',
                child: TextButton.icon(
                    onPressed: () => controller.open(null),
                    icon: const Icon(Icons.arrow_back),
                    label: Text(words.backToAll))),
            for (final link in links) FittedBox(fit: BoxFit.scaleDown, child: link),
          ]),
          Row(spacing: FHSpace.medium, children: [
            FHShapeAvatar(subject.name, machine: words.machines, size: 56.0),
            Flexible(
              child: Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: FHSpace.extraSmall, children: [
                ConstrainedBox(
                  constraints: const BoxConstraints(maxWidth: 360.0),
                  child: FHTestId(words.switchTestId,
                      child: FHDropdownButton<String>(
                        isExpanded: true,
                        value: subject.id,
                        items: [
                          for (final other in controller.subjects!)
                            DropdownMenuItem(
                                value: other.id,
                                child: Text(other.name, style: text.titleMedium, overflow: TextOverflow.ellipsis)),
                        ],
                        onChanged: (id) => controller.open(id),
                      )),
                ),
                if (description.isNotEmpty) Text(description, style: text.bodySmall),
              ]),
            ),
          ]),
          const SizedBox(height: FHSpace.small),
          if (subject.lock != null)
            Card(
              child: Padding(
                padding: const EdgeInsets.all(FHSpace.medium),
                child: Row(spacing: FHSpace.medium, children: [
                  const Icon(Icons.verified_user_outlined),
                  Expanded(
                    child: Text(subject.lock == AccessLock.administrators
                        ? l10n.accessAdministratorsHelp
                        : l10n.accessMemberManagersHelp),
                  ),
                ]),
              ),
            )
          else if (draft == null)
            const FHLoadingIndicator()
          else ...[
            for (final env in controller.environments)
              _EnvironmentAccess(
                  key: ValueKey(env.id),
                  controller: controller,
                  words: words,
                  subject: subject,
                  environment: env,
                  draft: draft),
            // only groups have permissions across an application
            if (!words.machines) ...[
              Padding(
                padding: const EdgeInsets.only(top: FHSpace.large, bottom: FHSpace.small),
                child: Text(l10n.accessWholeApplication, style: text.titleMedium),
              ),
              Wrap(spacing: 12.0, runSpacing: 12.0, children: [
                _application(l10n, text, draft, ApplicationThing.features, l10n.accessFeatures, 'feature-role'),
                _application(l10n, text, draft, ApplicationThing.strategies, l10n.accessStrategies, 'strategy-role'),
              ]),
            ],
          ],
        ],
      ),
    );
  }

  Widget _application(AppLocalizations l10n, TextTheme text, AccessDraft draft, ApplicationThing thing, String name,
          String testId) =>
      Card(
        margin: EdgeInsets.zero,
        child: Padding(
          padding: const EdgeInsets.all(FHSpace.medium),
          child: Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: 12.0, children: [
            Wrap(spacing: 12.0, crossAxisAlignment: WrapCrossAlignment.center, children: [
              Text(name, style: text.titleSmall),
              if (draft.isApplicationChanged(thing)) const _NotSaved(),
            ]),
            FHChoiceGroup<ApplicationAccess>(
              label: name,
              value: draft.application(thing),
              onChanged:
                  controller.saving ? null : (to) => controller.edit(subject.id, (d) => d.setApplication(thing, to)),
              choices: [
                for (final (access, label) in [
                  (ApplicationAccess.none, l10n.accessApplicationNone),
                  (ApplicationAccess.create, l10n.accessApplicationCreate),
                  (ApplicationAccess.all, l10n.accessApplicationAll),
                ])
                  FHChoice(access, label, testId: '${words.testId}-permissions-$testId-${access.name}')
              ],
            ),
          ]),
        ),
      );
}

class _NotSaved extends StatelessWidget {
  const _NotSaved();

  @override
  Widget build(BuildContext context) => FHMark(AppLocalizations.of(context)!.accessNotSaved, warning: true);
}

/// What the group or service account may do in one environment: a level, and under it the single permissions.
class _EnvironmentAccess extends StatefulWidget {
  final AccessController controller;
  final AccessWords words;
  final AccessSubject subject;
  final Environment environment;
  final AccessDraft draft;

  const _EnvironmentAccess(
      {super.key,
      required this.controller,
      required this.words,
      required this.subject,
      required this.environment,
      required this.draft});

  @override
  State<_EnvironmentAccess> createState() => _EnvironmentAccessState();
}

class _EnvironmentAccessState extends State<_EnvironmentAccess> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final scheme = theme.colorScheme;
    final env = widget.environment;
    final level = widget.draft.level(env.id);
    final changed = widget.draft.isChanged(env.id);
    final help = accessLevelHelp(level, l10n);
    final fast = FHMotion.fast(context);
    final effects = FHMotion.effects(context);

    final name = Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: 2.0, children: [
      EnvironmentName(name: env.name, policy: env.policy, style: theme.textTheme.titleMedium),
      Text(
          widget.draft.roles(env.id).contains(RoleType.EXTENDED_DATA) ? l10n.accessWithExtendedData(help) : help,
          style: theme.textTheme.bodySmall),
    ]);
    final levels = FHChoiceGroup<AccessLevel>(
      label: l10n.accessTo(env.name),
      value: level,
      onChanged: widget.controller.saving
          ? null
          : (to) => to == AccessLevel.custom
              ? setState(() => _open = true)
              : widget.controller.edit(widget.subject.id, (d) => d.setLevel(env.id, to)),
      choices: [
        for (final choice in [...AccessLevel.choices, if (level == AccessLevel.custom) AccessLevel.custom])
          FHChoice(choice, accessLevelName(choice, l10n),
              testId: '${widget.words.testId}-level-${env.name}-${choice.name}')
      ],
    );
    final more = FHTestId('${widget.words.testId}-permissions-more-${env.name}',
        child: Semantics(
          expanded: _open,
          child: IconButton(
            tooltip: l10n.accessSinglePermissions(env.name),
            onPressed: () => setState(() => _open = !_open),
            icon: AnimatedRotation(
                turns: _open ? 0.5 : 0.0,
                duration: fast.duration,
                curve: fast.curve,
                child: const Icon(Icons.expand_more)),
          ),
        ));

    return AnimatedContainer(
      duration: fast.duration,
      curve: fast.curve,
      width: double.infinity,
      decoration: BoxDecoration(
        color: changed ? scheme.surfaceContainerHigh : scheme.surfaceContainerLow,
        borderRadius: _open ? FHRadius.extraLarge : FHRadius.medium,
      ),
      padding: const EdgeInsets.symmetric(horizontal: 20.0, vertical: FHSpace.medium),
      child: Column(crossAxisAlignment: CrossAxisAlignment.stretch, children: [
        LayoutBuilder(
          builder: (context, box) => box.maxWidth >= FHWindow.expanded
              ? Row(spacing: FHSpace.medium, children: [
                  SizedBox(width: 230.0, child: name),
                  Expanded(
                    child: Wrap(
                      spacing: FHSpace.medium,
                      runSpacing: FHSpace.small,
                      crossAxisAlignment: WrapCrossAlignment.center,
                      children: [levels, if (changed) const _NotSaved()],
                    ),
                  ),
                  more,
                ])
              : Column(crossAxisAlignment: CrossAxisAlignment.start, spacing: 12.0, children: [
                  Row(children: [Expanded(child: name), if (changed) const _NotSaved(), more]),
                  levels,
                ]),
        ),
        _ProductionWarning(
            controller: widget.controller, words: widget.words, subject: widget.subject, environment: env),
        AnimatedSize(
          duration: effects.duration,
          curve: effects.curve,
          alignment: Alignment.topLeft,
          child: !_open ? const SizedBox(width: double.infinity) : _singlePermissions(l10n, theme),
        ),
      ]),
    );
  }

  Widget _singlePermissions(AppLocalizations l10n, ThemeData theme) {
    final env = widget.environment;
    final extended = widget.controller.mrClient.identityProviders.featurePropertyExtendedDataEnabled;
    return Padding(
      padding: const EdgeInsets.only(top: FHSpace.medium),
      child: Wrap(
        spacing: FHSpace.small,
        runSpacing: FHSpace.small,
        crossAxisAlignment: WrapCrossAlignment.center,
        children: [
          for (final role in AccessDraft.singlePermissions.where((r) => r != RoleType.EXTENDED_DATA || extended))
            FHTestId('${widget.words.testId}-permission-${env.name}-${role.name}',
                child: FilterChip(
                  label: Text(_permissionName(role, l10n)),
                  selected: widget.draft.allows(env.id, role),
                  onSelected: widget.controller.saving || !widget.draft.canToggle(env.id, role)
                      ? null
                      : (_) => widget.controller.edit(widget.subject.id, (d) => d.toggle(env.id, role)),
                )),
          Text(l10n.accessReadComesWith, style: theme.textTheme.bodySmall),
        ],
      ),
    );
  }
}
