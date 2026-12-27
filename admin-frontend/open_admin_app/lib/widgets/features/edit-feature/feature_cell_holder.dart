import 'package:open_admin_app/theme/fh_sizes.dart';
import 'package:open_admin_app/utils/browser/browser.dart' as browser;

import 'package:bloc_provider/bloc_provider.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:intl/intl.dart';

import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/features/edit-feature/create_update_feature_dialog_widget.dart';
import 'package:open_admin_app/widgets/features/edit-feature/delete_feature_widget.dart';
import 'package:open_admin_app/widgets/features/edit-feature/set_feature_metadata.dart';
import 'package:open_admin_app/widgets/features/edit-feature/unarchive_feature_widget.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/features/features_palette.dart';
import 'package:open_admin_app/widgets/features/per_application_features_bloc.dart';
import 'package:open_admin_app/theme/fh_colors.dart';

class FeatureCellHolder extends StatelessWidget {
  final Feature feature;

  const FeatureCellHolder({super.key, required this.feature});

  @override
  Widget build(BuildContext context) {
    final bloc = BlocProvider.of<PerApplicationFeaturesBloc>(context);
    final l10n = AppLocalizations.of(context)!;
    final palette = FeaturesPalette.of(context);
    final isArchived = feature.whenArchived != null;
    final isEditor = bloc.mrClient.userHasFeatureEditRoleInCurrentApplication;
    // one group, named by the feature, for screen readers
    return Semantics(
      container: true,
      child: Row(
        mainAxisAlignment: MainAxisAlignment.spaceBetween,
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Expanded(
            child: Padding(
              padding: const EdgeInsets.only(left: 14.0, top: 5.0, bottom: 6.0),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Row(
                    mainAxisAlignment: MainAxisAlignment.spaceBetween,
                    children: [
                      Expanded(
                        child: SelectionArea(
                          child: Align(
                            alignment: Alignment.topLeft,
                            child: Tooltip(
                              message: feature.name,
                              verticalOffset: 8.0,
                              child: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Flexible(
                                    fit: FlexFit.loose,
                                    child: Text(
                                      feature.name,
                                      overflow: TextOverflow.ellipsis,
                                      maxLines: 1,
                                      style: Theme.of(context)
                                          .textTheme
                                          .bodyMedium!
                                          .copyWith(
                                            fontWeight: FontWeight.bold,
                                            fontStyle: isArchived
                                                ? FontStyle.italic
                                                : null,
                                            color: isArchived
                                                ? Theme.of(context)
                                                      .disabledColor
                                                : null,
                                          ),
                                    ),
                                  ),
                                  Row(
                                    children: [
                                      if (feature.link?.isNotEmpty == true)
                                        IconButton(
                                          tooltip: feature.link!,
                                          color: Theme.of(context)
                                              .colorScheme
                                              .primary,
                                          iconSize: 16,
                                          padding: EdgeInsets.zero,
                                          constraints: const BoxConstraints(
                                            minWidth: 28,
                                            minHeight: 28,
                                          ),
                                          style: IconButton.styleFrom(
                                            tapTargetSize: MaterialTapTargetSize
                                                .shrinkWrap,
                                          ),
                                          icon: const Icon(
                                            Icons.arrow_outward_outlined,
                                          ),
                                          onPressed: () {
                                            browser.openWindow(
                                              feature.link!,
                                              'new tab',
                                            );
                                          },
                                        ),
                                    ],
                                  ),
                                ],
                              ),
                            ),
                          ),
                        ),
                      ),
                      if (isArchived &&
                          isEditor) // don't show anything for non-editor
                        TextButton.icon(
                          onPressed: () => bloc.mrClient.addOverlay(
                            (BuildContext context) =>
                                FeatureUnarchiveDialogWidget(
                                  bloc: bloc,
                                  feature: feature,
                                ),
                          ),
                          icon: Icon(
                            Icons.unarchive_outlined,
                            size: 18,
                            color: FHColors.of(context).success,
                          ),
                          label: Text(l10n.restore),
                        ),
                      if (!isArchived)
                        PopupMenuButton(
                          tooltip: l10n.showMore,
                          padding: const EdgeInsets.all(6),
                          iconSize: 20,
                          style: IconButton.styleFrom(
                            minimumSize: const Size(32, 32),
                            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                          ),
                          icon: Icon(
                            Icons.more_vert,
                            color: Theme.of(context).colorScheme.primary,
                          ),
                          onSelected: (value) {
                            if (value == 'edit') {
                              bloc.mrClient.addOverlay(
                                (BuildContext context) =>
                                    createFeatureDialog(bloc, feature),
                              );
                            }
                            if (value == 'delete') {
                              bloc.mrClient.addOverlay(
                                (BuildContext context) =>
                                    FeatureDeleteDialogWidget(
                                      bloc: bloc,
                                      feature: feature,
                                    ),
                              );
                            }
                            if (value == 'metadata') {
                              bloc.getFeatureIncludingMetadata(feature);
                              bloc.mrClient.addOverlay(
                                (BuildContext context) =>
                                    SetFeatureMetadataWidget(bloc: bloc),
                              );
                            }
                          },
                          itemBuilder: (BuildContext context) {
                            return [
                              PopupMenuItem(
                                value: 'edit',
                                child: Text(
                                  isEditor
                                      ? l10n.editDetails
                                      : l10n.viewDetails,
                                  style: Theme.of(context).textTheme.bodyMedium,
                                ),
                              ),
                              PopupMenuItem(
                                value: 'metadata',
                                child: Text(
                                  isEditor
                                      ? l10n.editMetadata
                                      : l10n.viewMetadata,
                                  style: Theme.of(context).textTheme.bodyMedium,
                                ),
                              ),
                              if (isEditor)
                                PopupMenuItem(
                                  value: 'delete',
                                  child: Text(
                                    l10n.delete,
                                    style: Theme.of(context)
                                        .textTheme
                                        .bodyMedium,
                                  ),
                                ),
                            ];
                          },
                        ),
                    ],
                  ),
                  Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      Container(
                        padding: const EdgeInsets.symmetric(
                          horizontal: 6,
                          vertical: 1,
                        ),
                        decoration: BoxDecoration(
                          color: palette.offBack,
                          borderRadius: FHRadius.extraSmall,
                        ),
                        child: Text(
                          feature.valueType.name!,
                          style: TextStyle(
                            fontFamily: 'SourceCodePro',
                            fontSize: 10,
                            letterSpacing: 0.5,
                            color: palette.offText,
                          ),
                        ),
                      ),
                      if (!isArchived) ...[
                        const SizedBox(width: 6),
                        Flexible(
                          child: Tooltip(
                            message: feature.key,
                            excludeFromSemantics: true,
                            child: Text(
                              feature.key,
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: TextStyle(
                                fontFamily: 'SourceCodePro',
                                fontSize: 12,
                                color: palette.muted,
                              ),
                            ),
                          ),
                        ),
                        IconButton(
                          icon: const Icon(Icons.content_copy),
                          iconSize: 14,
                          color: palette.muted,
                          constraints: const BoxConstraints(
                            minWidth: 26,
                            minHeight: 26,
                          ),
                          padding: EdgeInsets.zero,
                          style: IconButton.styleFrom(
                            tapTargetSize: MaterialTapTargetSize.shrinkWrap,
                          ),
                          tooltip: l10n.copyFeatureKeyToClipboard,
                          onPressed: () => Clipboard.setData(
                            ClipboardData(text: feature.key),
                          ),
                        ),
                      ],
                      if (isArchived)
                        Padding(
                          padding: const EdgeInsets.only(left: 8.0),
                          child: Tooltip(
                            message: l10n.archivedFeatureTooltip(
                              DateFormat('yyyy-MM-dd HH:mm:ss')
                                  .format(feature.whenArchived!),
                            ),
                            child: Chip(
                              avatar: Icon(
                                Icons.archive_outlined,
                                size: 14,
                                color: Theme.of(context).colorScheme.error,
                              ),
                              label: Text(l10n.archivedFeatureBadge),
                              labelStyle: Theme.of(context)
                                  .textTheme
                                  .labelSmall,
                              visualDensity: VisualDensity.compact,
                              materialTapTargetSize:
                                  MaterialTapTargetSize.shrinkWrap,
                              padding: EdgeInsets.zero,
                            ),
                          ),
                        ),
                    ],
                  ),
                ],
              ),
            ),
          ),
        ],
      ),
    );
  }
}
