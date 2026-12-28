import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/widgets/common/fh_card.dart';

/// What to do about a forgotten password: FeatureHub sends no email, so only an administrator can give someone a new one
class ForgotPasswordRoute extends StatelessWidget {
  const ForgotPasswordRoute({super.key});

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;

    return Scaffold(
      body: Center(
        child: SingleChildScrollView(
          child: FHCardWidget(
            width: 500,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Image.asset('assets/logo/FeatureHub-icon.png',
                    width: 40, height: 40),
                const SizedBox(height: FHSpace.large),
                Text(
                  l10n.forgotPasswordTitle,
                  textAlign: TextAlign.center,
                  style: Theme.of(context).textTheme.headlineSmall,
                ),
                const SizedBox(height: FHSpace.medium),
                Text(l10n.forgotPasswordHelp, textAlign: TextAlign.center),
                const SizedBox(height: FHSpace.large),
                FilledButton(
                  onPressed: () =>
                      ManagementRepositoryClientBloc.router.navigateTo('/login'),
                  child: Text(l10n.backToSignIn),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
