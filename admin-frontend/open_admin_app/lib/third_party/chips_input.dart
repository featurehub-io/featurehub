import 'dart:async';

import 'package:flutter/semantics.dart';
import 'package:material_ui/material_ui.dart';

typedef ChipsInputSuggestions<T> = FutureOr<List<T>> Function(String query);
typedef ChipSelected<T> = void Function(T data, bool selected);
typedef ChipsBuilder<T> = Widget Function(
    BuildContext context, ChipsInputState<T> state, T data);

/// Picks several things (shown as chips) by typing to search for them and choosing from the suggestions that open
/// below the field.
///
/// The search text is typed into a real [TextField], labelled by [decoration], so it gets the keyboard and screen
/// reader support of any text field, including on the web with accessibility turned on. (It used to read the keyboard
/// itself through a text input connection, which never got the focus there, so nothing could be typed.)
class ChipsInput<T> extends StatefulWidget {
  const ChipsInput({
    super.key,
    this.initialValue = const [],
    this.decoration = const InputDecoration(),
    this.enabled = true,
    required this.chipBuilder,
    required this.suggestionBuilder,
    required this.findSuggestions,
    required this.onChanged,
    this.onChipTapped,
    this.maxChips,
    this.textStyle,
    this.suggestionBoxWidth,
    this.showCursor = true,
    this.dropdownAbove = false,
    this.autofocus = false,
    this.onSubmitted,
  }) : assert(maxChips == null || initialValue.length <= maxChips);

  final InputDecoration decoration;
  final TextStyle? textStyle;
  final bool enabled;
  final ChipsInputSuggestions findSuggestions;
  final ValueChanged<List<T>> onChanged;
  final ValueChanged<T>? onChipTapped;
  final ChipsBuilder<T> chipBuilder;
  final ChipsBuilder<T> suggestionBuilder;
  final List<T> initialValue;
  final int? maxChips;
  final double? suggestionBoxWidth;
  final bool showCursor;
  final bool dropdownAbove;
  final bool autofocus;

  /// Enter, once something has been chosen and nothing more is typed. While something is typed, Enter chooses the first
  /// suggestion for it instead.
  final VoidCallback? onSubmitted;

  @override
  ChipsInputState<T> createState() => ChipsInputState<T>();
}

class ChipsInputState<T> extends State<ChipsInput<T>> {
  final Set<T> _chips = <T>{};
  List<T> _suggestions = const [];

  /// what [_suggestions] were found for
  String _suggestionsFor = '';
  int _searchId = 0;
  final TextEditingController _controller = TextEditingController();
  final FocusNode _focusNode = FocusNode();
  final LayerLink _layerLink = LayerLink();
  OverlayEntry? _suggestionsBox;

  /// what has been typed to search with
  String get text => _controller.text;

  bool get _canAddChips =>
      widget.enabled && (widget.maxChips == null || _chips.length < widget.maxChips!);

  @override
  void initState() {
    super.initState();
    _chips.addAll(widget.initialValue);
    _focusNode.addListener(_onFocusChanged);
  }

  @override
  void didUpdateWidget(ChipsInput<T> oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.initialValue != widget.initialValue) {
      _chips
        ..clear()
        ..addAll(widget.initialValue);
    }
  }

  @override
  void dispose() {
    _closeSuggestions();
    _focusNode.removeListener(_onFocusChanged);
    _focusNode.dispose();
    _controller.dispose();
    super.dispose();
  }

  void _onFocusChanged() {
    if (_focusNode.hasFocus) {
      _onSearchChanged(text);
    } else {
      // let a tap on a suggestion land before the suggestions go
      Future.delayed(const Duration(milliseconds: 200), () {
        if (mounted && !_focusNode.hasFocus) {
          _closeSuggestions();
        }
      });
    }
  }

  /// Chooses a suggestion that was tapped, and leaves the field ready for the next search.
  void selectSuggestion(T data) {
    _choose(data);
    if (_canAddChips) {
      if (SemanticsBinding.instance.semanticsEnabled) {
        _takeFocusBack();
      } else {
        _focusNode.requestFocus();
      }
    }
  }

  /// With accessibility on, clicking a suggestion moves the focus to it, and the web engine then takes the browser's
  /// focus off the field's input a moment later, from a timer. Asking for the focus before that leaves Flutter thinking
  /// the field has it while the browser's is elsewhere, and what is typed next goes nowhere. So let go of the focus
  /// (or it comes back to the field by itself as the suggestions close), and ask for it once the timer has run, unless
  /// the person has gone to something else by then.
  void _takeFocusBack() {
    FocusManager.instance.primaryFocus?.unfocus();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      Timer(const Duration(milliseconds: 20), () {
        if (mounted && _canAddChips && !_focusIsElsewhere) _focusNode.requestFocus();
      });
    });
  }

  // when nothing has the focus, what the field is in does
  bool get _focusIsElsewhere {
    final focused = FocusManager.instance.primaryFocus;
    return focused != null && !_focusNode.ancestors.contains(focused);
  }

  void _choose(T data) {
    setState(() {
      _chips.add(data);
      _controller.clear();
      _suggestions = const [];
    });
    _closeSuggestions();
    widget.onChanged(_chips.toList(growable: false));
  }

  void _onEnter() {
    if (text.trim().isEmpty) {
      if (_chips.isNotEmpty) widget.onSubmitted?.call();
    } else if (_suggestions.isNotEmpty && _suggestionsFor == text) {
      // not one found for what was typed before, while the search for this is on its way
      // the keyboard is in the field already
      _choose(_suggestions.first);
      if (_canAddChips) _focusNode.requestFocus();
    }
  }

  void deleteChip(T data) {
    if (widget.enabled) {
      setState(() {
        _chips.remove(data);
      });
      widget.onChanged(_chips.toList(growable: false));
    }
  }

  Future<void> _onSearchChanged(String value) async {
    final localId = ++_searchId;
    final results = await widget.findSuggestions(value);
    if (_searchId != localId || !mounted) {
      return;
    }

    setState(() {
      _suggestionsFor = value;
      _suggestions = results
          .cast<T>()
          .where((suggestion) => !_chips.contains(suggestion))
          .toList(growable: false);
    });

    if (_suggestions.isNotEmpty && _focusNode.hasFocus) {
      _openSuggestions();
    } else {
      _closeSuggestions();
    }
  }

  void _openSuggestions() {
    if (_suggestionsBox != null) {
      _suggestionsBox!.markNeedsBuild();
      return;
    }

    final box = context.findRenderObject() as RenderBox?;
    final width = widget.suggestionBoxWidth ?? box?.size.width ?? 300;
    _suggestionsBox = OverlayEntry(
      builder: (overlayContext) => Positioned(
        width: width,
        child: CompositedTransformFollower(
          link: _layerLink,
          showWhenUnlinked: false,
          targetAnchor: widget.dropdownAbove ? Alignment.topLeft : Alignment.bottomLeft,
          followerAnchor: widget.dropdownAbove ? Alignment.bottomLeft : Alignment.topLeft,
          child: Material(
            elevation: 4.0,
            child: ListView.builder(
              shrinkWrap: true,
              padding: EdgeInsets.zero,
              itemCount: _suggestions.length,
              itemBuilder: (BuildContext context, int index) =>
                  widget.suggestionBuilder(context, this, _suggestions[index]),
            ),
          ),
        ),
      ),
    );
    Overlay.of(context).insert(_suggestionsBox!);
  }

  void _closeSuggestions() {
    _suggestionsBox?.remove();
    _suggestionsBox = null;
  }

  @override
  Widget build(BuildContext context) {
    final theme = Theme.of(context);

    return CompositedTransformTarget(
      link: _layerLink,
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (_chips.isNotEmpty)
            Wrap(
              spacing: 4.0,
              runSpacing: 4.0,
              children: _chips
                  .map<Widget>((data) => widget.chipBuilder(context, this, data))
                  .toList(),
            ),
          TextField(
            controller: _controller,
            focusNode: _focusNode,
            enabled: _canAddChips,
            showCursor: widget.showCursor,
            decoration: widget.decoration,
            style: widget.textStyle ?? theme.textTheme.titleMedium,
            autofocus: widget.autofocus,
            onChanged: _onSearchChanged,
            onEditingComplete: _onEnter,
          ),
        ],
      ),
    );
  }
}
