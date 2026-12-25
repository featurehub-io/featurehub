import 'package:bloc_provider/bloc_provider.dart';
import 'package:collection/collection.dart';
import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/fhos_logger.dart';
import 'package:open_admin_app/generated/l10n/app_localizations.dart';
import 'package:open_admin_app/widgets/common/fh_key_value_table.dart';
import 'package:open_admin_app/widgets/systemconfig/systemconfig_bloc.dart';

typedef SystemUpdateConfigCallback = void Function(SystemConfig);

//the parent widget needs to pass this in as a controller style so
//when it is due to submit/validate, the state of the map can be fixed up.

class SystemConfigEncryptionController {
  Function? submitCallback;
  SystemUpdateConfigCallback? updateConfigCallback;

  void updateField(SystemConfig config) {
    updateConfigCallback?.call(config);
  }

  void submit() {
    submitCallback?.call();
  }
}

class SystemConfigEncryptableMapWidget extends StatefulWidget {
  final SystemConfig field;
  final String keyHeaderName;
  final String valueHeaderName;
  final String defaultNewKeyName;
  final String defaultNewValueName;
  final SystemConfigEncryptionController controller;

  const SystemConfigEncryptableMapWidget({
    super.key,
    required this.field,
    required this.keyHeaderName,
    required this.valueHeaderName,
    required this.defaultNewKeyName,
    required this.defaultNewValueName,
    required this.controller,
  });

  @override
  State<StatefulWidget> createState() {
    return SystemConfigEncryptableMapWidgetState();
  }
}

const _encryptedText = 'ENCRYPTED-TEXT';

/// A name and its value, as shown and edited.
class SystemConfigMapRow {
  String key;
  String value;

  SystemConfigMapRow(this.key, this.value);
}

@visibleForTesting
class SystemConfigDataSource extends ChangeNotifier {
  final bool decryptable;
  final String systemConfigKey;

  /// what is saved: kept the same as the rows, each time they change
  late Map<String, String> sourceData;
  // the names there were to begin with. Those no longer there are passed back so the backend knows to remove them
  final Set<String> _originalKeys = {};
  List<SystemConfigMapRow> rows = [];
  List<String> encryptedRows = [];
  final SystemConfigBloc configBloc;

  SystemConfigDataSource(
    this.systemConfigKey,
    this.decryptable,
    dynamic fieldValue,
    this.configBloc,
  ) {
    _reset(fieldValue);
  }

  // which of the names refer to encrypted values, and which were deleted
  String get _encryptedKey => '$systemConfigKey.encrypt';
  String get _deletedKey => '$systemConfigKey.deleted';

  void _reset(dynamic fieldValue) {
    sourceData = Map<String, String>.from(
      (fieldValue ?? {}).map(
        (key, value) => MapEntry(key.toString(), value?.toString() ?? ''),
      ),
    );

    rows = sourceData.keys
        .sorted()
        .where((e) => !e.endsWith('.encrypt') && !e.endsWith(".deleted"))
        .map((e) => SystemConfigMapRow(e, sourceData[e]!))
        .toList();
    _originalKeys
      ..clear()
      ..addAll(rows.map((r) => r.key));

    encryptedRows =
        sourceData[_encryptedKey]
            ?.split(',')
            .map((k) => k.trim())
            .whereNot((k) => k.isEmpty)
            .toSet()
            .toList() ??
        [];
  }

  /// Puts the rows into [sourceData], which is the value of the field being edited.
  void submit() {
    sourceData.clear();
    for (final row in rows) {
      if (row.key.isNotEmpty) sourceData[row.key] = row.value;
    }
    final deleted = _originalKeys.whereNot(sourceData.containsKey);
    if (deleted.isNotEmpty) {
      sourceData[_deletedKey] = deleted.join(',');
    }
    sourceData[_encryptedKey] = encryptedRows
        .where((k) => k.isNotEmpty)
        .join(",");
  }

  void _changed() {
    submit();
    notifyListeners();
  }

  bool isEncrypted(SystemConfigMapRow row) => encryptedRows.contains(row.key);

  void rename(SystemConfigMapRow row, String key) {
    row.key = key;
    _changed();
  }

  void setValue(SystemConfigMapRow row, String value) {
    row.value = value;
    _changed();
  }

  void reveal(SystemConfigMapRow row) {
    encryptedRows.remove(row.key);
    _changed();
  }

  void encrypt(SystemConfigMapRow row) {
    if (row.key.isNotEmpty) encryptedRows.add(row.key);
    _changed();
  }

  /// Shows the plain text of the row's encrypted value, if the server can decrypt it.
  Future<void> decrypt(SystemConfigMapRow row) async {
    try {
      final decrypted = await configBloc.systemConfigServiceApi
          .decryptSystemConfig(systemConfigKey, mapKey: row.key);
      // it may have been deleted while waiting
      if (decrypted.result != null && rows.contains(row)) {
        encryptedRows.remove(row.key);
        row.value = decrypted.result!;
        _changed();
      }
    } catch (e, s) {
      // the value is left showing as encrypted
      fhosLogger.fine("unable to decrypt ${row.key}", e, s);
    }
  }

  void clear(SystemConfigMapRow row) {
    encryptedRows.remove(row.key);
    row.value = '';
    _changed();
  }

  void delete(SystemConfigMapRow row) {
    encryptedRows.remove(row.key);
    rows.remove(row);
    _changed();
  }

  void addRow(String key, String value) {
    if (rows.any((r) => r.key == key)) return;
    rows.add(SystemConfigMapRow(key, value));
    _changed();
  }

  void changeConfig(SystemConfig config) {
    _reset(config.value);
    notifyListeners();
  }
}

class SystemConfigEncryptableMapWidgetState
    extends State<SystemConfigEncryptableMapWidget> {
  SystemConfigDataSource? _dataSource;
  SystemConfig? _field;
  late SystemConfigBloc configBloc;

  @override
  void didUpdateWidget(SystemConfigEncryptableMapWidget oldWidget) {
    super.didUpdateWidget(oldWidget);
    _setup();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _setup();
  }

  void _setup() {
    // the page is drawn again when anything on it changes, which must not lose what was done here
    if (_dataSource != null &&
        identical(_field, widget.field) &&
        identical(widget.field.value, _dataSource!.sourceData)) {
      return;
    }

    configBloc = BlocProvider.of(context);

    // this converts it from a Map<dynamic,dynamic> to a Map<String,String>, which is a wee bit annoying but...
    final dataSource = SystemConfigDataSource(
      widget.field.key,
      configBloc.mrClient.identityProviders.capabilityWebhookDecryption,
      widget.field.value,
      configBloc,
    );

    // put it back in, now with the correct types so it will be saved
    widget.field.value = dataSource.sourceData;
    _field = widget.field;
    _dataSource = dataSource;

    widget.controller.submitCallback = dataSource.submit;
    widget.controller.updateConfigCallback = dataSource.changeConfig;
  }

  @override
  Widget build(BuildContext context) {
    final l10n = AppLocalizations.of(context)!;
    final source = _dataSource!;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsets.symmetric(vertical: 8.0),
          child: TextButton.icon(
            icon: const Icon(Icons.add),
            label: Text(l10n.addRowButton(widget.keyHeaderName)),
            onPressed: () => source.addRow(
              widget.defaultNewKeyName,
              widget.defaultNewValueName,
            ),
          ),
        ),
        ListenableBuilder(
          listenable: source,
          builder: (context, _) => FHKeyValueTable(
            nameHeader: widget.keyHeaderName,
            valueHeader: widget.valueHeaderName,
            trailingHeader: l10n.columnActions,
            rows: [for (final row in source.rows) _row(l10n, source, row)],
          ),
        ),
      ],
    );
  }

  FHKeyValueRow _row(
    AppLocalizations l10n,
    SystemConfigDataSource source,
    SystemConfigMapRow row,
  ) {
    // an encrypted one can't be renamed or edited
    final encrypted = source.isEncrypted(row);
    // encrypted when it was saved, rather than just now on this page
    final secret = row.value == _encryptedText;

    TextButton action(String label, VoidCallback onPressed) =>
        TextButton(onPressed: onPressed, child: Text(label));

    return FHKeyValueRow(
      id: row,
      name: row.key,
      value: encrypted ? _encryptedText : row.value,
      onNameChanged: encrypted || secret ? null : (k) => source.rename(row, k),
      onValueChanged: encrypted || secret
          ? null
          : (v) => source.setValue(row, v),
      trailing: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (encrypted && !secret)
            action(l10n.showAction, () => source.reveal(row)),
          if (encrypted && secret && source.decryptable)
            action(l10n.decryptAction, () => source.decrypt(row)),
          if (encrypted || secret)
            action(l10n.clearAction, () => source.clear(row)),
          if (!encrypted && !secret)
            action(l10n.encryptAction, () => source.encrypt(row)),
          action(l10n.delete, () => source.delete(row)),
        ],
      ),
    );
  }
}
