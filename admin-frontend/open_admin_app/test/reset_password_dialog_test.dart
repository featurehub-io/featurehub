import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/routes/edit_user_route.dart';
import 'package:open_admin_app/theme/theme_data.dart';
import 'package:open_admin_app/widgets/user/edit/edit_user_bloc.dart';

class _User implements EditUserBloc {
  @override
  dynamic noSuchMethod(Invocation invocation) => null;
}

void main() {
  testWidgets('the instructions are clear of the label of the first field, which has the focus', (tester) async {
    await tester.pumpWidget(MaterialApp(
        theme: myTheme,
        localizationsDelegates: AppLocalizations.localizationsDelegates,
        supportedLocales: AppLocalizations.supportedLocales,
        home: Scaffold(body: UserPasswordUpdateDialogWidget(bloc: _User()))));
    await tester.pumpAndSettle();
    final instructions = tester.getRect(find.textContaining('make sure you email the new password'));
    final label = tester.getRect(find.text('New password'));
    expect(label.top, greaterThanOrEqualTo(instructions.bottom));
  });
}
