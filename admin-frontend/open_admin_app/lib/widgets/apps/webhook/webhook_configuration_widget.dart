import 'dart:async';

import 'package:material_ui/material_ui.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/widgets/access_tokens/labelled_checkbox.dart';
import 'package:open_admin_app/widgets/apps/webhook/webhook_env_bloc.dart';
import 'package:open_admin_app/widgets/common/fh_icon_button.dart';
import 'package:open_admin_app/widgets/common/fh_key_value_table.dart';

mixin WebhookEncryption {
  List<String> _encryptFields = [];

  bool isEncryptEnabled(String key) {
    return _encryptFields.contains(key);
  }

  void toggleEncrypt(String key) {
    if (_encryptFields.contains(key)) {
      _encryptFields.removeWhere((item) => item == key);
    } else {
      _encryptFields.add(key);
    }
  }

  void removeEncrypt(String key) {
    _encryptFields.removeWhere((item) => item == key);
  }
}

class WebhookHeader {
  String key;
  String value;

  /// kept here rather than by its name, which passes through other headers' names as it is typed
  bool encrypted;

  final String _shownKey;
  final String _storedKey;

  /// [storedKey] is the name it is stored by, if that is encoded and so isn't the one shown
  WebhookHeader(this.key, this.value, {this.encrypted = false, String? storedKey})
      : _shownKey = key,
        _storedKey = storedKey ?? key;

  /// The name to save it by. A secret is only kept under the name it was stored by, so that stays until it is renamed.
  /// Without spaces after it: the server drops those from the list of what to encrypt, so it wouldn't be.
  String get savedKey =>
      key == _shownKey ? _storedKey.trimRight() : key.trim();

  @override
  String toString() {
    return 'WebhookHeader{key: $key, encrypted: $encrypted}';
  }
}

const _encryptedText = 'ENCRYPTED-TEXT';

/// The HTTP headers a webhook is sent with, as they are edited.
class _WebhookHeaders extends ChangeNotifier {
  final String prefix;
  final List<WebhookHeader> headers = [];

  // as they are stored
  final Set<String> _originalKeys = {};

  /// [encrypted] has the names of those that are
  _WebhookHeaders(this.prefix, Map<String, String?> stored,
      Set<String> encrypted) {
    for (final item in stored.entries) {
      _originalKeys.add(item.key);
      final storedName = item.key.substring(prefix.length);
      final name = _decoded(storedName);
      headers.add(WebhookHeader(name, _decoded(item.value ?? ""),
          storedKey: storedName,
          encrypted:
              encrypted.contains(storedName) || encrypted.contains(name)));
    }
  }

  // one with a % of its own isn't encoded
  static String _decoded(String text) {
    try {
      return Uri.decodeComponent(text);
    } catch (_) {
      return text;
    }
  }

  bool get hasSecrets => headers.any((h) => h.value == _encryptedText);

  Iterable<String> get encryptedNames =>
      headers.where((h) => h.encrypted).map((h) => h.savedKey);

  /// What to save: the server adds these to what it has, so those that are gone, renamed ones among them, are marked
  /// as deleted.
  Map<String, String> toSave() {
    final kept = {
      for (final header in headers) "$prefix${header.savedKey}": header.value
    };
    return {
      ...kept,
      for (final key in _originalKeys)
        if (!kept.containsKey(key)) "$key.deleted": '',
    };
  }

  void rename(WebhookHeader header, String key) {
    header.key = key;
    notifyListeners();
  }

  void setValue(WebhookHeader header, String value) {
    header.value = value;
    notifyListeners();
  }

  void toggleEncrypted(WebhookHeader header) {
    header.encrypted = !header.encrypted;
    notifyListeners();
  }

  void add() {
    var name = 'X-NewHeader';
    for (var i = 2; headers.any((h) => h.key == name); i++) {
      name = 'X-NewHeader-$i';
    }
    headers.add(WebhookHeader(name, 'value'));
    notifyListeners();
  }

  void delete(WebhookHeader header) {
    headers.remove(header);
    notifyListeners();
  }

  /// forgets the value, which is the only way to change an encrypted one
  void clear(WebhookHeader header) {
    header.value = 'value';
    header.encrypted = false;
    notifyListeners();
  }
}

class WebhookConfiguration extends StatefulWidget {
  final Environment environment;
  final WebhookTypeDetail type;
  final WebhookEnvironmentBloc bloc;


  const WebhookConfiguration(this.environment, this.type, this.bloc, {super.key});

  bool get encryptionEnabled => bloc.mrBloc.identityProviders.capabilityWebhookEncryption;
  bool get decryptionEnabled => bloc.mrBloc.identityProviders.capabilityWebhookDecryption;

  @override
  State<WebhookConfiguration> createState() => _WebhookConfigurationState();
}

class _WebhookConfigurationState extends State<WebhookConfiguration>
    with WebhookEncryption {
  final GlobalKey<FormState> _formKey = GlobalKey<FormState>();
  final TextEditingController _url = TextEditingController();
  late _WebhookHeaders _headers;
  bool enabled = false;

  // List<String> encrypt = [];

  // _WebhookConfigurationState();

  @override
  void initState() {
    super.initState();

    _setup();
  }

  // each time we swap the entry in the textbox (update the environment), this gets called because
  // the base WebhookConfiguration widget has changed but this UI hasn't.
  @override
  void didUpdateWidget(WebhookConfiguration oldWidget) {
    super.didUpdateWidget(oldWidget);

    _setup();
  }

  String get _headerPrefix => '${widget.type.envPrefix}.headers.';

  void _setup() {
    final envInfo = widget.environment.webhookEnvironmentInfo ?? {};
    enabled = envInfo['${widget.type.envPrefix}.enabled'] == 'true';

    final url = envInfo['${widget.type.envPrefix}.endpoint'];

    if (url != null) {
      _url.text = url;
    } else {
      _url.text = '';
    }

    // Extract items with key starting with '${widget.type.envPrefix}.headers'
    final headers = Map.of(envInfo)
      ..removeWhere(
          (key, v) => !key.startsWith(_headerPrefix) || key.endsWith('.deleted'));

    // Collect all webhook keys that are enabled to encryption. The list may have spaces after its commas
    // ("a, b"), so trim each key before taking the prefix off, or the key saved back won't match its field.
    final prefix = '${widget.type.envPrefix}.';
    _encryptFields = envInfo['${widget.type.envPrefix}.encrypt']
            ?.split(",")
            .map((e) => e.trim())
            .map((e) => e.startsWith(prefix) ? e.substring(prefix.length) : e)
            .where((e) => e.isNotEmpty)
            .toSet()
            .toList() ??
        [];

    // each header has whether it is encrypted itself
    const header = 'headers.';
    final encryptedHeaders = _encryptFields
        .where((e) => e.startsWith(header))
        .map((e) => e.substring(header.length))
        .toSet();
    _encryptFields.removeWhere((e) => e.startsWith(header));

    _headers = _WebhookHeaders(_headerPrefix, headers, encryptedHeaders);
  }

  @override
  Widget build(BuildContext context) {
    return Card(
      margin: const EdgeInsets.all(8.0),
      child: Padding(
        padding: const EdgeInsets.all(8.0),
        child: Column(
          children: [
            const Row(
              mainAxisAlignment: MainAxisAlignment.start,
              children: [
                Text('Webhook Configuration',
                    style: TextStyle(fontWeight: FontWeight.bold)),
              ],
            ),
            Row(
              mainAxisAlignment: MainAxisAlignment.end,
              children: [
                TextButton(
                  onPressed: () => _revert(),
                  child: const Text("Cancel"),
                ),
                FilledButton(
                    onPressed: () => _save(), child: const Text('Save')),
                if (enabled && _url.text.isNotEmpty)
                  FHIconButton(
                      icon: const Icon(Icons.send),
                      onPressed: () => _testWebhook(),
                      tooltip: 'Test Webhook'),
              ],
            ),
            Form(
                key: _formKey,
                child:
                    Column(mainAxisSize: MainAxisSize.min, children: <Widget>[
                  Row(
                    children: [
                      LabelledCheckbox(
                          testId: 'webhook-enabled',
                          label: 'Enabled',
                          value: enabled,
                          onChanged: (value) {
                            setState(() {
                              enabled = value;
                            });
                          }),
                      if (widget.encryptionEnabled && widget.decryptionEnabled)
                        ListenableBuilder(
                            listenable: _headers,
                            builder: (context, _) =>
                                _url.text == _encryptedText ||
                                        _headers.hasSecrets
                                    ? TextButton.icon(
                                        icon: const Icon(Icons.lock_open),
                                        label:
                                            const Text("Show encrypted values"),
                                        onPressed: () => fetchEncryptedText())
                                    : const SizedBox.shrink())
                    ],
                  ),
                  Row(children: [
                    Expanded(
                        child: TextFormField(
                            controller: _url,
                            autofocus: true,
                            textInputAction: TextInputAction.next,
                            readOnly: _url.text == _encryptedText &&
                                widget.decryptionEnabled,
                            decoration:
                                const InputDecoration(labelText: 'Webhook URL'),
                            validator: ((v) {
                              if (v == null || v.isEmpty) {
                                return 'Please enter a valid webhook URL';
                              }
                              if (!v.startsWith("http://") &&
                                  !v.startsWith("https://")) {
                                return 'Please enter a valid URL';
                              }
                              return null;
                            }))),
                    ...buildUrlEncryptionOptions()
                  ]),
                  const SizedBox(
                    height: 24.0,
                  ),
                  Row(
                    children: [
                      TextButton.icon(
                          icon: const Icon(Icons.add),
                          label: const Text("Add HTTP Header"),
                          onPressed: _headers.add),
                    ],
                  ),
                  ListenableBuilder(
                    listenable: _headers,
                    builder: (context, _) => FHKeyValueTable(
                      nameHeader: 'HTTP Header',
                      valueHeader: 'Value',
                      trailingHeader:
                          widget.encryptionEnabled ? 'Encrypt' : null,
                      rows: [
                        for (final header in _headers.headers) _headerRow(header)
                      ],
                    ),
                  ),
                ])),
          ],
        ),
      ),
    );
  }

  List<Widget> buildUrlEncryptionOptions() {
    if (!widget.encryptionEnabled) {
      return [];
    }

    if (_url.text != _encryptedText) {
      return [
        LabelledCheckbox(
            testId: 'webhook-encrypt-url',
            label: 'Encrypt URL',
            value: isEncryptEnabled("endpoint"),
            onChanged: (_) {
              setState(() {
                toggleEncrypt("endpoint");
              });
            }),
      ];
    }

    // it is encrypted
    return [
      TextButton(
          onPressed: () {
            setState(() {
              _url.text = '';
              removeEncrypt("endpoint");
            });
          },
          child: const Text('Reset URL'))
    ];
  }

  FHKeyValueRow _headerRow(WebhookHeader header) {
    // its value isn't known here, so it can't be given to another header, nor saved unencrypted
    final secret = header.value == _encryptedText;
    return FHKeyValueRow(
      id: header,
      name: header.key,
      savedName: header.savedKey,
      value: header.value,
      onNameChanged: secret ? null : (key) => _headers.rename(header, key),
      onValueChanged:
          secret ? null : (value) => _headers.setValue(header, value),
      trailing: Row(mainAxisSize: MainAxisSize.min, children: [
        if (widget.encryptionEnabled)
          Checkbox(
              semanticLabel: 'Encrypt ${header.key}',
              value: header.encrypted,
              onChanged:
                  secret ? null : (_) => _headers.toggleEncrypted(header)),
        FHIconButton(
            tooltip: "Clear HTTP header",
            icon: const Icon(Icons.reset_tv),
            onPressed: () => _headers.clear(header)),
        FHIconButton(
            tooltip: "Remove HTTP header",
            icon: const Icon(Icons.delete),
            onPressed: () => _headers.delete(header)),
      ]),
    );
  }

  void _revert() {
    setState(() => _setup());
  }

  Map<String, String> _collectPayload() {
    final envInfo = <String, String>{}
      ..addAll(widget.environment.webhookEnvironmentInfo ?? {});
    envInfo['${widget.type.envPrefix}.enabled'] = enabled.toString();
    envInfo['${widget.type.envPrefix}.endpoint'] = _url.text;

    // remove all the existing header entries for this prefix from the webhookEnvInfo
    envInfo.removeWhere(
        (key, v) => key.startsWith('${widget.type.envPrefix}.headers'));

    envInfo.addAll(_headers.toSave());

    envInfo['${widget.type.envPrefix}.encrypt'] = [
      ..._encryptFields,
      ..._headers.encryptedNames.map((name) => 'headers.$name')
    ]
        .map((item) => '${widget.type.envPrefix}.$item')
        .join(",");

    return envInfo;
  }

  Future<void> _save() async {
    if (_formKey.currentState!.validate()) {
      // make sure the map is modifiable

      widget.environment.webhookEnvironmentInfo = _collectPayload();
      widget.bloc.updateEnvironment(widget.environment).then((_) {
        widget.bloc.mrBloc.addSnackbar(Text(
            "Environment '${widget.environment.name}' updated with webhook details!"));
      }).catchError((e, s) async {
        await widget.bloc.mrBloc.dialogError(e, s);
      });
    }
  }

  Future<void> _testWebhook() async {
    if (_formKey.currentState!.validate()) {
      await widget.bloc
          .sendWebhookCheck(WebhookCheck(
              messageType: widget.type.messageType,
              envId: widget.environment.id,
              config: {
            '${widget.type.envPrefix}.enabled': 'true',
            '${widget.type.envPrefix}.url': _url.text
          }))
          .then((_) {
        widget.bloc.mrBloc.addSnackbar(const Text('Webhook sent.'));
      }).catchError((e, s) async {
        await widget.bloc.mrBloc.dialogError(e, s);
      });
    }
  }

  Future<void> fetchEncryptedText() async {
    await widget.bloc.decryptEncryptedFields(widget.environment);
  }
}
