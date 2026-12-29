import 'package:flutter_test/flutter_test.dart';

/// It is told apart from what is around it: named, and no bigger than the box and its label.
void expectLabelledCheckbox(WidgetTester tester, String label) {
  final checkbox = tester.getSemantics(find.bySemanticsLabel(label));
  expect(checkbox, isSemantics(label: label, hasCheckedState: true, hasTapAction: true));
  expect(checkbox.rect.width, lessThan(400));
  expect(checkbox.rect.height, lessThan(60));
}
