import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:shared_preferences/shared_preferences.dart';

typedef LocaleWidgetBuilder = Widget Function(BuildContext context, Locale locale);

/// Draws the app in the language chosen in this browser, if there is one, else in the first of the browser's own
/// languages that we have, else in [defaultLocale].
class DynamicLocale extends StatefulWidget {
  const DynamicLocale({
    super.key,
    required this.defaultLocale,
    required this.localeWidgetBuilder,
  });

  final Locale defaultLocale;
  final LocaleWidgetBuilder localeWidgetBuilder;

  static DynamicLocaleState of(BuildContext context) {
    return context.findAncestorStateOfType()!;
  }

  @override
  DynamicLocaleState createState() => DynamicLocaleState();
}

class DynamicLocaleState extends State<DynamicLocale>
    with WidgetsBindingObserver {
  /// What someone chose in this browser. Only this is stored: the browser's own language can change.
  Locale? _chosen;
  late Locale _browserLocale;

  /// The language the app is shown in.
  Locale get locale => _chosen ?? _browserLocale;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    _browserLocale =
        _firstSupported(WidgetsBinding.instance.platformDispatcher.locales);
    SharedPreferences.getInstance().then((prefs) {
      final saved = _supported(prefs.getString(keyLocale));
      if (saved != null && mounted) {
        setState(() => _chosen ??= saved);
      }
    });
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  @override
  void didChangeLocales(List<Locale>? locales) {
    setState(() => _browserLocale = _firstSupported(locales ?? const []));
  }

  Locale _firstSupported(List<Locale> preferred) =>
      preferred
          .map((locale) => _supported(locale.languageCode))
          .nonNulls
          .firstOrNull ??
      widget.defaultLocale;

  /// Our locale for a language, whatever its region or script: zh-CN, zh-TW and zh-Hans are all the zh we have.
  Locale? _supported(String? languageCode) => AppLocalizations.supportedLocales
      .where((locale) => locale.languageCode == languageCode)
      .firstOrNull;

  Future<void> setLocale(Locale locale) async {
    setState(() => _chosen = locale);
    final prefs = await SharedPreferences.getInstance();
    await prefs.setString(keyLocale, locale.languageCode);
  }

  @override
  Widget build(BuildContext context) {
    return widget.localeWidgetBuilder(context, locale);
  }
}
