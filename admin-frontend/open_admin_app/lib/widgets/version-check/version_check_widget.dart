import 'package:material_ui/material_ui.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/version.dart';
import 'package:open_admin_app/widgets/common/fh_attention_widget.dart';
import 'package:open_admin_app/widgets/version-check/version_compare.dart';
import 'package:openapi_dart_common/openapi.dart';
import 'package:releases/api.dart';

class VersionCheckWidget extends StatefulWidget {
  /// where to ask for the releases, and the version running: the published ones unless a test gives others
  final ReleaseServiceApi? releaseServiceApi;
  final String? runningVersion;

  const VersionCheckWidget(
      {super.key, this.releaseServiceApi, this.runningVersion});

  @override
  State<StatefulWidget> createState() {
    return VersionCheckState();
  }
}

class VersionCheckState extends State<VersionCheckWidget> {
  late final Future<Releases> _releases = (widget.releaseServiceApi ??
          ReleaseServiceApi(
              ApiClient(basePath: "https://api.dev.featurehub.io")))
      .getReleases();

  @override
  Widget build(BuildContext context) {
    return FutureBuilder(
        future: _releases,
        builder: (ctx, snap) {
          if (snap.hasData) {
            // only a newer release: a release candidate ahead of the latest release has nothing to upgrade to
            if (isNewerVersion(
                snap.data!.latest, widget.runningVersion ?? appVersion)) {
              return FhAttentionWidget(
                text: AppLocalizations.of(context)!
                    .newVersionAvailable(snap.data!.latest),
              );
            }
          }
          return const SizedBox.shrink();
        });
  }

  @override
  void initState() {
    super.initState();
  }
}
