import 'dart:async';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/environment-policies/environment_policy_widgets.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/api/router.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/config/route_names.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/fh_navigator.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/utils/browser/browser.dart' as browser;
import 'package:open_admin_app/widgets/common/fh_loading_indicator.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/features/cell-view/strategy_summary.dart';
import 'package:open_admin_app/widgets/features/edit-feature-value/edit_feature_value_widget.dart';
import 'package:open_admin_app/widgets/features/editing_feature_value_block.dart';
import 'package:open_admin_app/widgets/features/feature-value-page/feature_value_page_bloc.dart';
import 'package:open_admin_app/widgets/features/feature_value_link.dart';
import 'package:open_admin_app/widgets/features/feature_value_pill.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_banner.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/feature_rollout_bloc.dart';

/// The page that edits the value of a feature in one environment, opened by its address: see [openFeatureValue].
class FeatureValueRoute extends StatefulWidget {
  final FeatureValuePageBloc bloc;

  /// null when the address names none, which shows the first one they have access to
  final String? environmentId;

  const FeatureValueRoute({super.key, required this.bloc, this.environmentId});

  @override
  State<FeatureValueRoute> createState() => _FeatureValueRouteState();
}

class _FeatureValueRouteState extends State<FeatureValueRoute> {
  late final FHRouter _router;
  late final StreamSubscription<FeatureValuePage?> _pages;

  bool _loaded = false;
  FeatureValuePage? _page;
  EnvironmentFeatureValues? _environment;
  EditingFeatureValueBloc? _editor;
  int _editorCreated = 0;

  // the scheduled rollout that changes the value being edited, if one does
  FeatureRolloutBloc? _rollout;
  // it has changed the value, and the page still shows the old one as they have changes that aren't saved
  bool _changedByRollout = false;
  int _reads = 0;

  bool _asking = false;
  bool _leaving = false;

  // whether it was saved, while that isn't known yet
  Future<bool>? _saving;
  // how many times they asked to leave while it was being saved: only the last place they asked for is gone to
  int _leavesAsked = 0;

  @override
  void initState() {
    super.initState();
    FHAnalytics.sendScreenView('feature-value');
    _router = ManagementRepositoryClientBloc.router;
    _router.leaveCheck = _mayLeave;
    _pages = widget.bloc.page.listen((page) => setState(() {
          _loaded = true;
          _page = page;
          _edit();
        }));
  }

  @override
  void didUpdateWidget(FeatureValueRoute oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.environmentId != widget.environmentId) _edit();
  }

  @override
  void dispose() {
    if (_router.leaveCheck == _mayLeave) _router.leaveCheck = null;
    _pages.cancel();
    _rollout?.dispose();
    _editor?.dispose();
    super.dispose();
  }

  /// starts editing the environment in the address from what is saved
  void _edit() {
    final page = _page;
    final id = widget.environmentId;
    final environment = page == null
        ? null
        : id == null
            ? page.environments.where((e) => page.value(e) != null).firstOrNull
            : page.environment(id);
    final value = environment == null ? null : page!.value(environment);

    final previous = _editor;
    _environment = environment;
    _editor =
        value == null ? null : widget.bloc.editor(page!, environment!, value);
    _editorCreated++;
    _changedByRollout = false;
    _followRollout(value == null ? null : environment!.environmentId);
    // what is on the page still listens to it until it has been built again
    if (previous != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) => previous.dispose());
    }
  }

  void _followRollout(String? environmentId) {
    if (_rollout?.environmentId == environmentId) return;
    final previous = _rollout;
    _rollout = environmentId == null ||
            !widget.bloc.mrClient.identityProviders.scheduledRolloutsSupported
        ? null
        : FeatureRolloutBloc(widget.bloc.mrClient,
            environmentId: environmentId,
            featureKey: widget.bloc.featureKey,
            onChanged: _rolloutChangedIt);
    if (previous != null) {
      WidgetsBinding.instance.addPostFrameCallback((_) => previous.dispose());
    }
  }

  /// Shows the value as the scheduled rollout left it, unless that would lose what they have changed: then the banner
  /// says so, and offers to reload it.
  Future<void> _rolloutChangedIt() async {
    final read = ++_reads;
    final editor = _editor;
    FeatureValuePage? page;
    try {
      page = await widget.bloc.read();
    } catch (_) {
      // the banner says what is on the page is old
    }
    // once it is saved they leave, but if it is refused they are still here
    while (_saving != null) {
      if (await _saving!) return;
    }
    // it is another value being edited by now, or this one has been saved or read again
    if (!mounted ||
        _leaving ||
        read != _reads ||
        editor != _editor ||
        editor == null) {
      return;
    }
    final environment = page?.environment(editor.environmentId);
    final same = environment != null &&
        page!.value(environment) == editor.featureValue;
    // a dialog edits what is on the page, so that has to stay while one is open
    final editing = editor.hasUnsavedChanges ||
        editor.isTyping ||
        ModalRoute.of(context)?.isCurrent == false;
    setState(() {
      if (page != null) _page = page;
      if (same) {
        _changedByRollout = false;
      } else if (page == null || editing) {
        _changedByRollout = true;
      } else {
        _edit();
      }
    });
  }

  /// what is saved can have been changed by a scheduled rollout since it was read
  void _discard() {
    if (_changedByRollout) {
      final old = _editor;
      setState(() {
        _loaded = false;
        _editor = null;
      });
      WidgetsBinding.instance.addPostFrameCallback((_) => old?.dispose());
      unawaited(widget.bloc.load());
    } else {
      setState(_edit);
    }
  }

  Future<bool> _mayLeave() async {
    final editor = _editor;
    if (_leaving || editor == null || !editor.hasUnsavedChanges) return true;
    if (_asking || !mounted) return false;

    // it can't be left unsaved any more, so there is nothing to ask. If it is refused they stay, with what they changed
    final saving = _saving;
    if (saving != null) {
      final asked = ++_leavesAsked;
      return await saving && asked == _leavesAsked;
    }

    _asking = true;
    try {
      final l10n = AppLocalizations.of(context)!;
      return await showDialog<bool>(
              context: context,
              builder: (context) => AlertDialog(
                    title: Text(l10n.leaveUnsavedTitle),
                    content: Text(l10n.leaveUnsavedMessage(editor.feature.name,
                        editor.environmentFeatureValue.environmentName)),
                    actions: [
                      TextButton(
                          onPressed: () => Navigator.pop(context, false),
                          child: Text(l10n.stayOnPage)),
                      FHTestId('feature-value-leave',
                          child: FilledButton(
                              onPressed: () => Navigator.pop(context, true),
                              child: Text(l10n.leavePage))),
                    ],
                  )) ??
          false;
    } finally {
      _asking = false;
    }
  }

  void _savingStarted(Future<bool> saved) {
    _leavesAsked = 0;
    _saving = saved;
    saved.whenComplete(() => _saving = null);
  }

  void _saved() {
    if (_leavesAsked > 0) {
      // they are on their way somewhere else. That can be another environment on this page, whose values are then read
      // again, as those it has are from before this was saved
      final saved = _editor;
      setState(() {
        _loaded = false;
        _editor = null;
      });
      WidgetsBinding.instance.addPostFrameCallback((_) => saved?.dispose());
      unawaited(widget.bloc.load());
      return;
    }
    _leaving = true;
    widget.bloc.backToFeatures();
  }

  @override
  Widget build(BuildContext context) {
    if (!_loaded) {
      return const Padding(
          padding: EdgeInsets.all(48), child: FHLoadingIndicator());
    }

    final editor = _editor;
    if (editor == null) {
      final environment = _environment;
      return _NotFound(
          bloc: widget.bloc,
          noValue: environment != null && _page!.hasAccess(environment));
    }

    // the page scrolls inside this height rather than with the frame around it, so the bar with Save stays in sight
    return SizedBox(
        height: MediaQuery.sizeOf(context).height - kToolbarHeight,
        // a container, not an FHTestId: that would merge the whole editor into one element
        child: Semantics(
            identifier: 'feature-value-editor',
            container: true,
            explicitChildNodes: true,
            child: EditFeatureValueWidget(
              key: ValueKey(_editorCreated),
              bloc: editor,
              header: _FeatureValueHeader(
                  bloc: widget.bloc,
                  page: _page!,
                  selected: _environment!,
                  rollout: _rollout,
                  valueId: _page!.value(_environment!)?.id,
                  changedByRollout: _changedByRollout,
                  onReload: _discard),
              onDiscard: _discard,
              onSaving: _savingStarted,
              onSaved: _saved,
            )));
  }
}

class _NotFound extends StatelessWidget {
  final FeatureValuePageBloc bloc;

  /// the feature and environment are there, but it has no value in it
  final bool noValue;

  const _NotFound({required this.bloc, required this.noValue});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return Padding(
      padding: const EdgeInsets.all(48),
      child: Column(children: [
        const Icon(Icons.search_off, size: 40),
        const SizedBox(height: 16),
        ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 520),
            child: Text(
                noValue ? l10n.featureValueNotSet : l10n.featureValueNotFound,
                textAlign: TextAlign.center,
                style: Theme.of(context).textTheme.bodyLarge)),
        const SizedBox(height: 16),
        FilledButton(
            onPressed: bloc.backToFeatures, child: Text(l10n.backToFeatures)),
      ]),
    );
  }
}

class _FeatureValueHeader extends StatelessWidget {
  final FeatureValuePageBloc bloc;
  final FeatureValuePage page;
  final EnvironmentFeatureValues selected;
  final FeatureRolloutBloc? rollout;
  final String? valueId;
  final bool changedByRollout;
  final VoidCallback onReload;

  const _FeatureValueHeader(
      {required this.bloc,
      required this.page,
      required this.selected,
      required this.rollout,
      required this.valueId,
      required this.changedByRollout,
      required this.onReload});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    final text = Theme.of(context).textTheme;
    final feature = page.feature;

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        const SizedBox(height: 8),
        Row(children: [
          Expanded(
            child: Align(
              alignment: Alignment.centerLeft,
              child: TextButton.icon(
                  onPressed: bloc.backToFeatures,
                  icon: const Icon(Icons.arrow_back, size: 18),
                  label: Text(
                      '${l10n.backToFeatures} / ${page.application.name}',
                      overflow: TextOverflow.ellipsis)),
            ),
          ),
          _CopyLinkButton(
              applicationId: page.application.id,
              featureKey: feature.key,
              environmentId: selected.environmentId),
          IconButton(
              tooltip: l10n.close,
              icon: const Icon(Icons.close, size: 20),
              onPressed: bloc.backToFeatures),
        ]),
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 4, 12, 0),
          child: Wrap(
            spacing: 12,
            runSpacing: 4,
            crossAxisAlignment: WrapCrossAlignment.center,
            children: [
              SelectableText(feature.name, style: text.headlineSmall),
              Text(feature.valueType.name!,
                  style: TextStyle(
                      fontFamily: 'SourceCodePro',
                      fontSize: 12,
                      letterSpacing: 0.5,
                      color: palette.muted)),
              SelectableText(feature.key,
                  style: TextStyle(
                      fontFamily: 'SourceCodePro',
                      fontSize: 13,
                      color: palette.muted)),
            ],
          ),
        ),
        const SizedBox(height: 16),
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 0, 12, 8),
          child: Text(l10n.defaultValuePerEnvironment,
              style: TextStyle(fontSize: 13, color: palette.muted)),
        ),
        Semantics(
          container: true,
          explicitChildNodes: true,
          label: l10n.chooseEnvironment,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 4),
            child: Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                for (final environment in page.environments)
                  _EnvironmentTab(
                    page: page,
                    environment: environment,
                    selected:
                        environment.environmentId == selected.environmentId,
                  )
              ],
            ),
          ),
        ),
        const SizedBox(height: 12),
        if (rollout != null && valueId != null)
          FeatureRolloutBanner(
              key: ObjectKey(rollout),
              bloc: rollout!,
              featureValueId: valueId!,
              changedSince: changedByRollout,
              onReload: onReload),
      ],
    );
  }
}

class _EnvironmentTab extends StatelessWidget {
  final FeatureValuePage page;
  final EnvironmentFeatureValues environment;
  final bool selected;

  const _EnvironmentTab(
      {required this.page, required this.environment, required this.selected});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    final primary = Theme.of(context).colorScheme.primary;
    final value = page.value(environment);

    return FHTestId(
      'feature-value-environment-${environment.environmentName}',
      child: Semantics(
        button: true,
        selected: selected,
        enabled: value != null,
        child: Material(
          color: palette.card,
          shape: RoundedRectangleBorder(
              side: BorderSide(
                  color: selected ? primary : palette.border,
                  width: selected ? 2 : 1),
              borderRadius: FHRadius.small),
          clipBehavior: Clip.antiAlias,
          child: InkWell(
            onTap: value == null || selected
                ? null
                : () => openFeatureValue(
                    applicationId: page.application.id,
                    key: page.feature.key,
                    environmentId: environment.environmentId),
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 300, minHeight: 40),
              child: Padding(
                padding:
                    const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
                child: Row(mainAxisSize: MainAxisSize.min, children: [
                  PolicyMark(page.policies[environment.environmentId]),
                  const SizedBox(width: 8),
                  Flexible(
                      child: Text(environment.environmentName,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(
                              fontWeight: FontWeight.w600,
                              color: value == null ? palette.muted : null))),
                  const SizedBox(width: 8),
                  if (value == null && page.hasAccess(environment)) ...[
                    Flexible(
                        // not by its type, as a flag would show as off
                        child: FeatureValuePill(
                            type: FeatureValueType.STRING, value: null)),
                    const SizedBox(width: 6),
                    const DefaultValueLabel(),
                  ] else if (value == null)
                    Icon(Icons.visibility_off_outlined,
                        size: 16, color: palette.muted)
                  else ...[
                    if (value.locked) ...[
                      Icon(Icons.lock_outline,
                          size: 14,
                          color: palette.lockedText,
                          semanticLabel: l10n.historyColumnLocked),
                      const SizedBox(width: 6),
                    ],
                    Flexible(
                        child: FeatureValuePill(
                            type: page.feature.valueType,
                            value: defaultValueOf(page.feature, value))),
                    const SizedBox(width: 6),
                    const DefaultValueLabel(),
                  ],
                ]),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _CopyLinkButton extends StatefulWidget {
  final String applicationId;
  final String featureKey;
  final String environmentId;

  const _CopyLinkButton(
      {required this.applicationId,
      required this.featureKey,
      required this.environmentId});

  @override
  State<_CopyLinkButton> createState() => _CopyLinkButtonState();
}

class _CopyLinkButtonState extends State<_CopyLinkButton> {
  bool _copied = false;
  Timer? _timer;

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  Future<void> _copy() async {
    final path = FHRoutePath(routeNameFeatureValues, params: {
      'appid': [widget.applicationId],
      'key': [widget.featureKey],
      'envid': [widget.environmentId],
    }).make().uri.toString().substring(1);
    // relative to the base, as FeatureHub can be served from under a path
    final link = Uri.parse(browser.documentBaseUri ?? Uri.base.toString())
        .resolve(path)
        .toString();
    await Clipboard.setData(ClipboardData(text: link));
    if (!mounted) return;
    setState(() => _copied = true);
    _timer?.cancel();
    _timer = Timer(const Duration(seconds: 3),
        () => setState(() => _copied = false));
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    return FHTestId('feature-value-copy-link',
        child: Semantics(
            liveRegion: _copied,
            child: TextButton.icon(
                onPressed: _copy,
                icon: Icon(_copied ? Icons.check : Icons.link, size: 18),
                label: Text(_copied ? l10n.linkCopied : l10n.copyLink))));
  }
}
