import 'package:flutter_test/flutter_test.dart';
import 'package:open_admin_app/common/fh_shared_prefs.dart';
import 'package:shared_preferences/shared_preferences.dart';

void main() {
  test('what is stored can be read straight after start up, before the preferences have finished loading', () async {
    SharedPreferences.setMockInitialValues(
        {'currentPid': 'ormkorn', 'currentAid': 'lingling'});

    final prefs = FHSharedPrefs();

    expect(await prefs.currentPortfolioId(), 'ormkorn');
    expect(await prefs.currentApplicationId(), 'lingling');
  });
}
