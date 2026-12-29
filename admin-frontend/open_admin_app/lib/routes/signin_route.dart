import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/widgets.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/widget_creator.dart';
import 'package:open_admin_app/widgets/common/fh_scaffold.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class SigninWrapperWidget extends StatelessWidget {
  const SigninWrapperWidget({super.key});

  @override
  Widget build(BuildContext context) {
    final client = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    FHAnalytics.sendScreenView("signin");
    return FHScaffoldWidget(
      bodyMainAxisAlignment: MainAxisAlignment.center,
      body: Center(
          // only the width changes with the window's: wrapping the page in something else would start it again, losing
          // what has been typed
          child: SizedBox(
              width: MediaQuery.of(context).size.width >= FHWindow.medium ? 500 : null,
              child: widgetCreator.createSigninWidget(client))),
    );
  }
}
