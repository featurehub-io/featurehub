import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/widgets.dart';
import 'package:open_admin_app/api/client_api.dart';
import 'package:open_admin_app/common/ga_id.dart';
import 'package:open_admin_app/widgets/common/fh_scaffold.dart';
import 'package:open_admin_app/widgets/setup/setup_bloc.dart';
import 'package:open_admin_app/widgets/setup/setup_widget.dart';
import 'package:open_admin_app/theme/fh_sizes.dart';

class SetupWrapperWidget extends StatelessWidget {
  const SetupWrapperWidget({super.key});

  @override
  Widget build(BuildContext context) {
    final client = BlocProvider.of<ManagementRepositoryClientBloc>(context);
    FHAnalytics.sendScreenView("fhos-setup");
    return FHScaffoldWidget(
      bodyMainAxisAlignment: MainAxisAlignment.center,
      body: Center(
          // only the width changes with the window's: wrapping the page in something else would start it again, losing
          // what has been typed
          child: SizedBox(
              width: MediaQuery.of(context).size.width >= FHWindow.medium ? 500 : null,
              child: BlocProvider<SetupBloc>(
                  creator: (context, bag) => SetupBloc(client),
                  child: const SetupPageWidget()))),
    );
  }
}

