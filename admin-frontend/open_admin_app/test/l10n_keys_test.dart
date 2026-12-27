import 'dart:convert';
import 'dart:io';

import 'package:flutter_test/flutter_test.dart';

// A JSON decoder keeps only the last of two entries with the same key, so a message added under a key that is already
// used silently replaces the first one's text everywhere it shows. This reads the keys of the top-level object itself,
// every one, in order.
List<String> topLevelKeys(String arb) {
  final keys = <String>[];
  var depth = 0;
  var i = 0;
  while (i < arb.length) {
    final c = arb[i];
    if (c == '"') {
      final start = ++i;
      while (arb[i] != '"') {
        i += arb[i] == '\\' ? 2 : 1;
      }
      final text = arb.substring(start, i++);
      var j = i;
      while (j < arb.length && arb[j].trim().isEmpty) {
        j++;
      }
      if (depth == 1 && j < arb.length && arb[j] == ':') keys.add(text);
      continue;
    }
    if (c == '{' || c == '[') depth++;
    if (c == '}' || c == ']') depth--;
    i++;
  }
  return keys;
}

List<String> duplicateKeys(String arb) {
  final seen = <String>{};
  return topLevelKeys(arb).where((k) => !seen.add(k)).toSet().toList()..sort();
}

void main() {
  final files = Directory('lib/l10n').listSync().whereType<File>().where((f) => f.path.endsWith('.arb')).toList();

  test('there are language files to check', () {
    expect(files, isNotEmpty);
  });

  for (final file in files) {
    test('${file.uri.pathSegments.last} uses each key once', () {
      final arb = file.readAsStringSync();
      expect(duplicateKeys(arb), isEmpty);
      expect(topLevelKeys(arb).length, (jsonDecode(arb) as Map).length);
    });
  }

  test('the check finds a key used twice, and only keys of the file itself', () {
    const arb = '{"orm": "Orm \\"Kornaphat\\"", "@orm": {"description": "a", "placeholders": {"ling": {}}},\n'
        '    "ling": "Ling", "@ling": {"ling": 1}, "orm": "Kornaphat"}';
    expect(topLevelKeys(arb), ['orm', '@orm', 'ling', '@ling', 'orm']);
    expect(duplicateKeys(arb), ['orm']);
  });
}
