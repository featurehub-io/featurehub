import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/widgets/accessibility/focus_ring.dart';
import 'package:shared_preferences/shared_preferences.dart';

typedef ThemedWidgetBuilder = Widget Function(
    BuildContext context, ThemeData data);

typedef ThemeDataWithBrightnessBuilder = ThemeData Function(
    Brightness brightness);

/// Gives the app its light or dark theme: the one chosen in this browser, or else the system's, which is followed as it
/// changes. What has the keyboard's focus has a [FocusRing] in that theme's colours.
class DynamicTheme extends StatefulWidget {
  const DynamicTheme(
      {super.key,
      required this.data,
      required this.themedWidgetBuilder,
      this.defaultBrightness});

  final ThemedWidgetBuilder themedWidgetBuilder;
  final ThemeDataWithBrightnessBuilder data;

  /// Used instead of the system's, for an app that doesn't follow the system: until light or dark is chosen, and again
  /// once [ThemeMode.system] is.
  final Brightness? defaultBrightness;

  @override
  DynamicThemeState createState() => DynamicThemeState();

  static DynamicThemeState of(BuildContext context) {
    return context.findAncestorStateOfType()!;
  }
}

class DynamicThemeState extends State<DynamicTheme>
    with WidgetsBindingObserver {
  ThemeData? _data;

  Brightness? _brightness;

  /// Whether [_brightness] was chosen, rather than being the default.
  bool _chosen = false;

  /// Whether [setMode] has been used, so what was stored before it no longer matters.
  bool _set = false;

  ThemeData? get data => _data;

  Brightness? get brightness => _brightness;

  /// What was chosen: [ThemeMode.system] if nothing was, or if that was.
  ThemeMode get mode => !_chosen
      ? ThemeMode.system
      : _brightness == Brightness.dark
          ? ThemeMode.dark
          : ThemeMode.light;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _brightness = _default;
    _data = widget.data(_brightness!);

    _loadChosen().then((chosen) {
      // someone may have chosen while it was being read
      if (chosen != null && !_set && mounted) {
        setState(() => _use(chosen, chosen: true));
      }
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  Brightness get _default =>
      widget.defaultBrightness ??
      WidgetsBinding.instance.platformDispatcher.platformBrightness;

  void _use(Brightness brightness, {required bool chosen}) {
    _chosen = chosen;
    _brightness = brightness;
    _data = widget.data(brightness);
  }

  @override
  void didChangePlatformBrightness() {
    if (!_chosen) setState(() => _use(_default, chosen: false));
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _data = widget.data(_brightness!);
  }

  @override
  void didUpdateWidget(DynamicTheme oldWidget) {
    super.didUpdateWidget(oldWidget);
    _data = widget.data(_brightness!);
  }

  /// Chooses light or dark for this browser, or to follow the system again, which forgets that choice.
  Future<void> setMode(ThemeMode mode) async {
    _set = true;
    final brightness = switch (mode) {
      ThemeMode.system => null,
      ThemeMode.light => Brightness.light,
      ThemeMode.dark => Brightness.dark,
    };
    setState(() => _use(brightness ?? _default, chosen: brightness != null));
    final prefs = await SharedPreferences.getInstance();
    if (brightness == null) {
      await prefs.remove(keyIsDark);
    } else {
      await prefs.setBool(keyIsDark, brightness == Brightness.dark);
    }
  }

  void setThemeData(ThemeData data) {
    setState(() {
      _data = data;
    });
  }

  /// What was chosen in this browser, or null if nothing has been.
  Future<Brightness?> _loadChosen() async {
    final prefs = await SharedPreferences.getInstance();
    return switch (prefs.getBool(keyIsDark)) {
      true => Brightness.dark,
      false => Brightness.light,
      null => null,
    };
  }

  @override
  Widget build(BuildContext context) {
    return FocusRing(
        colours: _data!.colorScheme,
        child: widget.themedWidgetBuilder(context, _data!));
  }
}
