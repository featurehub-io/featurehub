import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_draft.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_widgets.dart';
import 'package:open_admin_app/widgets/copy-strategies/copy_words.dart';

const _mostHeight = 480.0;
const _leastHeight = 240.0;

/// Finds features by their own names and those of their strategies and groups. What it finds drops down under it, each
/// with a button that adds it, and stays open so several can be added.
class CopySearch extends StatefulWidget {
  final CopyDraft draft;
  final void Function(Iterable<Feature> features, bool choose) onChoose;

  const CopySearch({super.key, required this.draft, required this.onChoose});

  @override
  State<CopySearch> createState() => _CopySearchState();
}

class _CopySearchState extends State<CopySearch> {
  final _text = TextEditingController();
  final _field = GlobalKey();
  final _found = OverlayPortalController();
  final _link = LayerLink();
  final _scroll = ScrollController();
  final _filters = <String>{};

  CopyDraft get draft => widget.draft;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    // a new size of window moves the search, which is where it says only once it has been laid out
    MediaQuery.sizeOf(context);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted && _found.isShowing) _makeRoom();
    });
  }

  @override
  void dispose() {
    _text.dispose();
    _scroll.dispose();
    super.dispose();
  }

  void _open() {
    if (_found.isShowing) return;
    setState(_found.show);
    _makeRoom();
  }

  /// how much of the window is over the search, and how much under it
  (double, double) _room() {
    final field = _field.currentContext!.findRenderObject()! as RenderBox;
    final top = field.localToGlobal(Offset.zero).dy;
    return (
      top - FHSpace.medium,
      MediaQuery.sizeOf(context).height -
          top -
          field.size.height -
          FHSpace.medium,
    );
  }

  /// scrolls the page so what is found has as much of the window as it can
  Future<void> _makeRoom() async {
    final (over, under) = _room();
    if (under < _mostHeight || over < 0) {
      await Scrollable.ensureVisible(
        _field.currentContext!,
        duration: const Duration(milliseconds: 150),
      );
    }
    if (mounted) setState(() {});
  }

  void _close() {
    if (_found.isShowing) setState(_found.hide);
  }

  void _search() {
    _open();
    setState(() {});
    if (_scroll.hasClients) _scroll.jumpTo(0);
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    // what drops down is part of this for the focus, the keyboard and taps, though it is drawn over the page
    return CallbackShortcuts(
      bindings: {const SingleActivator(LogicalKeyboardKey.escape): _close},
      child: Focus(
        canRequestFocus: false,
        skipTraversal: true,
        onFocusChange: (inside) {
          if (!inside) _close();
        },
        child: TextFieldTapRegion(
          onTapOutside: (_) => _close(),
          child: OverlayPortal(
            controller: _found,
            overlayChildBuilder: _dropDown,
            child: CompositedTransformTarget(
              key: _field,
              link: _link,
              child: FHTestId(
                'copy-search',
                child: TextField(
                  controller: _text,
                  decoration: InputDecoration(
                    labelText: l10n.copyFind(draft.source?.name ?? ''),
                    helperText: l10n.copyFindHelp,
                    prefixIcon: const Icon(Icons.search),
                  ),
                  onTap: _open,
                  onChanged: (_) => _search(),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  Widget _dropDown(BuildContext context) {
    final field = _field.currentContext!.findRenderObject()! as RenderBox;
    final (over, under) = _room();
    // a page too short to scroll can leave the search at the bottom of the window
    final up = under < _leastHeight && over > under;
    return Positioned(
      width: field.size.width,
      child: CompositedTransformFollower(
        link: _link,
        showWhenUnlinked: false,
        targetAnchor: up ? Alignment.topLeft : Alignment.bottomLeft,
        followerAnchor: up ? Alignment.bottomLeft : Alignment.topLeft,
        child: TextFieldTapRegion(
          child: Material(
            elevation: 8.0,
            borderRadius: FHRadius.small,
            clipBehavior: Clip.antiAlias,
            child: ConstrainedBox(
              constraints: BoxConstraints(
                maxHeight: (up ? over : under).clamp(_leastHeight, _mostHeight),
              ),
              child: _results(context),
            ),
          ),
        ),
      ),
    );
  }

  Widget _results(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final source = draft.source!.name;
    final (matching, groups) = draft.find(_text.text, _filters);
    final features = matching.where(draft.canChoose).toList();
    final others = matching.length - features.length;
    final addable = features.where((f) => !draft.isChosen(f)).toList();
    return Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.fromLTRB(FHSpace.medium, 4.0, 4.0, 0.0),
          child: Row(
            children: [
              Expanded(
                child: Wrap(
                  spacing: FHSpace.medium,
                  crossAxisAlignment: WrapCrossAlignment.center,
                  children: [
                    Text(
                      features.isEmpty
                          ? l10n.copyNoFeatures
                          : l10n.copyFeaturesFound(features.length),
                      style: theme.textTheme.titleSmall,
                    ),
                    if (addable.length > 1)
                      FHTestId(
                        'copy-add-all',
                        child: TextButton(
                          onPressed: () => widget.onChoose(addable, true),
                          child: Text(l10n.copyAddAll(addable.length)),
                        ),
                      ),
                  ],
                ),
              ),
              FHTestId(
                'copy-search-close',
                child: IconButton(
                  icon: const Icon(Icons.close, size: 18.0),
                  tooltip: l10n.copyCloseFound,
                  onPressed: _close,
                ),
              ),
            ],
          ),
        ),
        if (draft.data.filters.isNotEmpty)
          SingleChildScrollView(
            scrollDirection: Axis.horizontal,
            padding: const EdgeInsets.symmetric(
              horizontal: FHSpace.medium,
              vertical: FHSpace.extraSmall,
            ),
            child: Row(
              spacing: FHSpace.small,
              children: [
                Text(l10n.featureFilters, style: theme.textTheme.labelLarge),
                for (final (name, _) in draft.data.filters)
                  FilterChip(
                    label: Text(name),
                    selected: _filters.contains(name),
                    onSelected: (on) {
                      on ? _filters.add(name) : _filters.remove(name);
                      _search();
                    },
                  ),
              ],
            ),
          ),
        const Divider(height: 1.0),
        Flexible(
          // only those in sight are built, however many there are
          child: ListView.separated(
            key: const ValueKey('copy-found'),
            controller: _scroll,
            shrinkWrap: true,
            padding: const EdgeInsets.symmetric(vertical: FHSpace.extraSmall),
            itemCount: groups.length + features.length + (others > 0 ? 1 : 0),
            separatorBuilder: (_, _) => const Divider(height: 1.0),
            itemBuilder: (context, i) => Padding(
              padding: const EdgeInsets.symmetric(
                horizontal: FHSpace.medium,
                vertical: FHSpace.extraSmall,
              ),
              child: i < groups.length
                  ? _group(context, groups[i])
                  : i < groups.length + features.length
                  ? _feature(context, features[i - groups.length])
                  : Text(
                      l10n.copyNothingFrom(others, source),
                      style: theme.textTheme.bodySmall,
                    ),
            ),
          ),
        ),
      ],
    );
  }

  Widget _result(List<Widget> about, Widget button) => Row(
    spacing: FHSpace.small,
    children: [
      Expanded(
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: about,
        ),
      ),
      button,
    ],
  );

  /// One button, which stays where it is, so it keeps the focus when it is pressed with the keyboard.
  Widget _button({
    required String id,
    required bool added,
    required String label,
    required String semantics,
    required VoidCallback onPressed,
  }) => FHTestId(
    id,
    child: TextButton.icon(
      icon: Icon(added ? Icons.check : Icons.add, size: 18.0),
      label: Text(label, semanticsLabel: semantics),
      onPressed: onPressed,
    ),
  );

  Widget _feature(BuildContext context, Feature feature) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final added = draft.isChosen(feature);
    return _result(
      [
        Text(feature.name, style: theme.textTheme.bodyLarge),
        if (feature.name != feature.key)
          Text(feature.key, style: theme.textTheme.bodySmall),
        for (final s in draft.toCopy(feature))
          StrategyLine(
            key: ValueKey('${feature.id}/${s.id}'),
            strategy: s,
            feature: feature,
            inShort: strategyInShort(l10n, s, feature.valueType),
            more: (_) => [
              Text(
                l10n.copyEveryoneElse(
                  draft.source!.name,
                  valueWords(
                    l10n,
                    feature.valueType,
                    draft.defaultIn(feature, draft.source!),
                  ),
                ),
              ),
            ],
          ),
      ],
      _button(
        id: 'copy-feature-${feature.key}',
        added: added,
        label: added ? l10n.copyAdded : l10n.copyAdd,
        semantics: added
            ? l10n.copyAddedFeature(feature.name)
            : l10n.copyAddFeature(feature.name),
        onPressed: () => widget.onChoose([feature], !added),
      ),
    );
  }

  Widget _group(BuildContext context, FeatureGroup group) {
    final l10n = AppLocalizations.of(context)!;
    final members = draft.membersOf(group);
    final missing = draft.missingFrom(group);
    final added = missing.isEmpty;
    final label = added
        ? l10n.copyAdded
        : missing.length == members.length
        ? l10n.copyGroupAddAll(missing.length)
        : l10n.copyGroupAddRest(missing.length);
    return _result(
      [
        StrategyLine(
          key: ValueKey(group.id),
          strategy: draft.data.groupStrategy(group, ''),
          feature: null,
          inShort: strategyInShort(
            l10n,
            draft.data.groupStrategy(group, ''),
            null,
          ),
          more: (context) => [
            for (final f in members)
              Text(
                l10n.copyGivesFeature(
                  f.name,
                  valueWords(
                    l10n,
                    f.valueType,
                    draft.data.groupStrategy(group, f.id!).value,
                  ),
                ),
              ),
          ],
        ),
        Text(
          listed(l10n, members.map((f) => f.name).toList()),
          maxLines: 2,
          overflow: TextOverflow.ellipsis,
          style: Theme.of(context).textTheme.bodySmall,
        ),
      ],
      _button(
        id: 'copy-group-found-${group.name}',
        added: added,
        label: label,
        semantics: added
            ? l10n.copyAddedFeature(group.name)
            : '${group.name}: $label',
        onPressed: () => widget.onChoose(added ? members : missing, !added),
      ),
    );
  }
}
