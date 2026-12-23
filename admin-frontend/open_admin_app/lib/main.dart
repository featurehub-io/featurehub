import 'package:bloc_provider/bloc_provider.dart';
import 'package:cupertino_ui/cupertino_ui.dart';
// Material's and Cupertino's localizations now come from material_ui and cupertino_ui: only the widgets' are still here
import 'package:flutter_localizations/flutter_localizations.dart' show GlobalWidgetsLocalizations;
import 'package:material_ui/material_ui.dart';
import 'package:syncfusion_localizations/syncfusion_localizations.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:logging/logging.dart';
import 'package:open_admin_app/routes/fh_navigator.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/utils/custom_scroll_behavior.dart';
import 'package:open_admin_app/widgets/admin-ui-reload/admin_ui_reload_widget.dart';
import 'package:open_admin_app/widgets/dynamic-locale/fh_dynamic_locale.dart';
import 'package:open_admin_app/widgets/dynamic-theme/fh_dynamic_theme.dart';

import 'api/client_api.dart';
import 'configure_nonweb.dart' if (dart.library.js_interop) 'configure_web.dart';

final _log = Logger('mr_app');

void main() async {
  Logger.root.level = Level.ALL; // defaults to Level.INFO
  Logger.root.onRecord.listen((record) {
    // ignore: avoid_print
    print('${record.level.name}: ${record.time}: ${record.message}');
    if (record.object != null) {
      // ignore: avoid_print
      print('exception:${record.object}');
    }
    if (record.stackTrace != null) {
      // ignore: avoid_print
      print('stackTrace:${record.stackTrace}');
    }
  });
  try {
    await mainApp();
  } catch (e, s) {
    _log.severe('Failed', e, s);
  }
}

Future<void> mainApp() async {
  configureApp();
  runApp(BlocProvider(
    creator: (context, bag) {
      return ManagementRepositoryClientBloc();
    },
    child: BlocProvider(
        creator: (c, b) => NavigationProviderBloc(
            BlocProvider.of<ManagementRepositoryClientBloc>(c)),
        child: const FeatureHubApp()),
  ));
}

class FeatureHubApp extends StatelessWidget {
  const FeatureHubApp({super.key});

  // This widget is the root of the application.
  @override
  Widget build(BuildContext context) {
    final navBloc = BlocProvider.of<NavigationProviderBloc>(context);

    return DynamicLocale(
        defaultLocale: const Locale('en'),
        localeWidgetBuilder: (context, locale) {
          return DynamicTheme(
              defaultBrightness: Brightness.light,
              data: (brightness) =>
                  brightness == Brightness.light ? myTheme : darkTheme,
              themedWidgetBuilder: (context, theme) {
                return MaterialApp.router(
                    debugShowCheckedModeBanner: false,
                    title: 'FeatureHub',
                    theme: theme,
                    locale: locale,
                    scrollBehavior: CustomScrollBehavior(),
                    builder: adminUiReloadBuilder,
                    localizationsDelegates: const [
                      AppLocalizations.delegate,
                      SfGlobalLocalizations.delegate,
                      GlobalMaterialLocalizations.delegate,
                      GlobalWidgetsLocalizations.delegate,
                      GlobalCupertinoLocalizations.delegate,
                    ],
                    supportedLocales: const [
                      Locale('en'),
                      Locale('zh'),
                    ],
                    routeInformationParser: navBloc.routeInfoParser,
                    routerDelegate: navBloc.routeDelegate);
              });
        });
  }
}
