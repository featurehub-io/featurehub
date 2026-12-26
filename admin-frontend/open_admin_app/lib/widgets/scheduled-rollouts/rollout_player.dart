import 'dart:async';
import 'dart:math';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_test_id.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_draft.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_timeline.dart';
import 'package:open_admin_app/widgets/scheduled-rollouts/rollout_words.dart';

/// Shows what each feature serves at each point of a scheduled rollout. A slider moves through the points, and play
/// moves it by itself. Points are spaced evenly, however far apart they are in time. Nothing in between is made up: a
/// percentage changes at a point, not on the way to it, and only its bar is animated.
class RolloutPlayer extends StatefulWidget {
  static const pace = Duration(milliseconds: 1200);

  final List<RolloutFrame> frames;

  /// what to call each feature, by feature value id, in the order to show them
  final Map<String, String> features;

  /// The one to start at, for a scheduled rollout that has started. When it moves on, so does the slider, unless the
  /// person has put it somewhere else.
  final int current;

  const RolloutPlayer({
    super.key,
    required this.frames,
    required this.features,
    this.current = 0,
  });

  @override
  State<RolloutPlayer> createState() => _RolloutPlayerState();
}

class _RolloutPlayerState extends State<RolloutPlayer> {
  late int _index = widget.current;
  Timer? _playing;

  int get _last => widget.frames.length - 1;

  @override
  void didUpdateWidget(RolloutPlayer old) {
    super.didUpdateWidget(old);
    final at = old.frames[_index].at;
    if (_index == old.current && _playing == null) {
      _index = widget.current;
    } else {
      // an edit can take away the point being looked at
      final same = at == null
          ? -1
          : widget.frames.indexWhere((f) => f.at == at);
      _index = same < 0 ? min(_index, _last) : same;
    }
    if (_index == _last) _stop();
  }

  @override
  void dispose() {
    _playing?.cancel();
    super.dispose();
  }

  void _stop() {
    _playing?.cancel();
    _playing = null;
  }

  void _playOrPause() => setState(() {
    if (_playing != null) return _stop();
    if (_index == _last) _index = 0;
    _playing = Timer.periodic(RolloutPlayer.pace, (_) {
      setState(() {
        if (_index < _last) _index++;
        if (_index == _last) _stop();
      });
    });
  });

  void _show(int index) => setState(() {
    _stop();
    _index = index;
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final frame = widget.frames[_index];
    final points = widget.frames.where((f) => f.at != null).length;
    String title(int i) {
      final f = widget.frames[i];
      if (f.at == null) return l10n.rolloutNow;
      // how things are now isn't at a point until one has been applied, and then it is first
      final number = i + 1 - (widget.frames.length - points);
      final point = l10n.rolloutPointOf(number, points, pointText(f.at!));
      return f.isNow ? l10n.rolloutPointIsNow(point) : point;
    }

    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Row(
          children: [
            FHTestId(
              'rollout-play',
              child: IconButton(
                icon: Icon(_playing == null ? Icons.play_arrow : Icons.pause),
                tooltip: _playing == null
                    ? l10n.rolloutPlay
                    : l10n.rolloutPausePlaying,
                onPressed: _last == 0 ? null : _playOrPause,
              ),
            ),
            IconButton(
              icon: const Icon(Icons.skip_previous),
              tooltip: l10n.rolloutPreviousPoint,
              onPressed: _index == 0 ? null : () => _show(_index - 1),
            ),
            Expanded(
              child: // a Slider puts an empty layer over the whole of its overlay for its label, shown or not. With
                  // accessibility on, that layer would be over every control on the page, so it gets an overlay of its own
                  SizedBox(
                    height: 48.0,
                    child: Overlay.wrap(
                      child: FHTestId(
                        'rollout-scrubber',
                        child: Slider(
                          value: _index.toDouble(),
                          max: max(_last, 1).toDouble(),
                          divisions: max(_last, 1),
                          inactiveColor: theme.colorScheme.outlineVariant,
                          // the title below says where it is
                          showValueIndicator: ShowValueIndicator.never,
                          // it also asks about the next position, which isn't there with nothing to scrub
                          semanticFormatterCallback: (v) =>
                              title(min(v.round(), _last)),
                          onChanged: _last == 0
                              ? null
                              : (v) => _show(v.round()),
                        ),
                      ),
                    ),
                  ),
            ),
            IconButton(
              icon: const Icon(Icons.skip_next),
              tooltip: l10n.rolloutNextPoint,
              onPressed: _index == _last ? null : () => _show(_index + 1),
            ),
          ],
        ),
        Wrap(
          spacing: 16.0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(title(_index), style: theme.textTheme.titleMedium),
            if (widget.current > 0 && _index != widget.current)
              FHTestId(
                'rollout-go-to-now',
                child: TextButton(
                  onPressed: () => _show(widget.current),
                  child: Text(l10n.rolloutGoToNow),
                ),
              ),
          ],
        ),
        if (_index < widget.current)
          Text(l10n.rolloutPastHelp, style: theme.textTheme.bodySmall),
        for (final problem in frame.problems)
          Padding(
            padding: const EdgeInsets.only(top: 4.0),
            child: Text(
              problem,
              style: theme.textTheme.bodyMedium?.copyWith(
                color: theme.colorScheme.error,
              ),
            ),
          ),
        const SizedBox(height: 8.0),
        Wrap(
          spacing: 16.0,
          runSpacing: 16.0,
          children: [
            for (final feature in widget.features.entries)
              if (frame.states[feature.key] != null)
                _FeatureCard(
                  key: ValueKey(feature.key),
                  id: feature.key,
                  name: feature.value,
                  frame: frame,
                ),
          ],
        ),
      ],
    );
  }
}

/// how long a change takes to show, unless the person has asked their system for no animation
Duration _change(BuildContext context) =>
    MediaQuery.disableAnimationsOf(context)
    ? Duration.zero
    : const Duration(milliseconds: 400);

class _FeatureCard extends StatelessWidget {
  final String id;
  final String name;
  final RolloutFrame frame;

  const _FeatureCard({
    super.key,
    required this.id,
    required this.name,
    required this.frame,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final state = frame.states[id]!;
    return Container(
      width: 360,
      padding: const EdgeInsets.all(16.0),
      decoration: BoxDecoration(
        border: Border.all(color: theme.colorScheme.outlineVariant),
        borderRadius: BorderRadius.circular(8.0),
      ),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(name, style: theme.textTheme.titleSmall),
          const SizedBox(height: 8.0),
          for (final s in state.strategies)
            _Served(
              name: s.name ?? '',
              value: s.value,
              percentage: s.percentage,
              percentageKnown: s.percentageKnown,
              ownPercentage:
                  s.percentage == null &&
                  (s.type == ScheduledRolloutTargetType.FV_APP_LINK ||
                      s.type == ScheduledRolloutTargetType.FV_PORTFOLIO_LINK),
              changed: frame.strategyChanged(id, s),
            ),
          _Served(
            name: l10n.rolloutDefaultValue,
            value: state.value,
            changed: frame.valueChanged(id),
          ),
        ],
      ),
    );
  }
}

class _Served extends StatelessWidget {
  final String name;
  final Object? value;
  final int? percentage;
  final bool ownPercentage;
  final bool percentageKnown;
  final bool changed;

  const _Served({
    required this.name,
    required this.value,
    this.percentage,
    this.ownPercentage = false,
    this.percentageKnown = true,
    required this.changed,
  });

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final theme = Theme.of(context);
    final colours = theme.colorScheme;
    final text = valueText(l10n, value);
    final percent = percentage;
    return AnimatedContainer(
      duration: _change(context),
      margin: const EdgeInsets.only(bottom: 4.0),
      padding: const EdgeInsets.all(8.0),
      decoration: BoxDecoration(
        color: changed
            ? colours.primaryContainer
            : colours.primaryContainer.withValues(alpha: 0),
        borderRadius: BorderRadius.circular(4.0),
      ),
      child: DefaultTextStyle.merge(
        style: TextStyle(
          color: changed ? colours.onPrimaryContainer : colours.onSurface,
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                Expanded(child: Text(name, overflow: TextOverflow.ellipsis)),
                const SizedBox(width: 8.0),
                Expanded(
                  child: AnimatedSwitcher(
                    duration: _change(context),
                    layoutBuilder: _atEnd,
                    child: Text(
                      text,
                      key: ValueKey(text),
                      maxLines: 2,
                      textAlign: TextAlign.end,
                      overflow: TextOverflow.ellipsis,
                      style: const TextStyle(fontWeight: FontWeight.bold),
                    ),
                  ),
                ),
                // not by colour alone
                if (changed) ...[
                  const SizedBox(width: 8.0),
                  Icon(
                    Icons.change_circle_outlined,
                    size: 16.0,
                    semanticLabel: l10n.rolloutChangedHere,
                    color: colours.onPrimaryContainer,
                  ),
                ],
              ],
            ),
            if (!percentageKnown)
              Text(
                l10n.rolloutPercentageNotYet,
                style: theme.textTheme.bodySmall,
              )
            else if (percent != null) ...[
              const SizedBox(height: 4.0),
              Row(
                children: [
                  Expanded(
                    child: TweenAnimationBuilder<double>(
                      tween: Tween(end: percent / everyone),
                      duration: _change(context),
                      curve: Curves.easeInOut,
                      builder: (_, share, _) => ExcludeSemantics(
                        child: LinearProgressIndicator(
                          value: share.clamp(0.0, 1.0),
                          minHeight: 8.0,
                        ),
                      ),
                    ),
                  ),
                  const SizedBox(width: 8.0),
                  Text(percentText(percent)),
                ],
              ),
            ] else if (ownPercentage)
              Text(l10n.rolloutOwnPercentage, style: theme.textTheme.bodySmall),
          ],
        ),
      ),
    );
  }
}

/// the value coming in over the one going out, both at the end of the row
Widget _atEnd(Widget? current, List<Widget> previous) =>
    Stack(alignment: Alignment.centerRight, children: [...previous, ?current]);
