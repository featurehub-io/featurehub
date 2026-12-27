import 'package:flutter/foundation.dart';
import 'package:mrapi/api.dart';

/// a group someone could choose, with the portfolio it belongs to
class McpGroupChoice {
  final String groupId;
  final String groupName;
  final String? portfolioName;

  McpGroupChoice(this.groupId, this.groupName, this.portfolioName);

  String get label =>
      portfolioName == null ? groupName : '$portfolioName: $groupName';
}

/// The groups whose members may connect AI assistants, as edited before they are saved.
class McpAccessGroupsController extends ChangeNotifier {
  final McpSessionServiceApi mcpApi;
  final PortfolioServiceApi portfolioApi;

  /// the groups as they are being edited, by group id
  final Map<String, McpAccessGroup> chosen = {};

  /// every group that could be chosen, sorted by its label
  List<McpGroupChoice> groups = [];
  bool loaded = false;

  /// the groups the server has, by group id, to compare the edited ones with and to go back to
  final Map<String, McpAccessGroup> _saved = {};

  /// whether the groups differ from those the server has
  bool get changed =>
      chosen.length != _saved.length ||
      chosen.values.any((g) => _saved[g.groupId]?.maxScope != g.maxScope);
  Object? error;

  /// the organisation's superusers group, which belongs to no portfolio, so isn't found through the portfolios
  final Group? superusers;

  McpAccessGroupsController(this.mcpApi, this.portfolioApi, {this.superusers});

  bool _disposed = false;

  @override
  void dispose() {
    _disposed = true;
    super.dispose();
  }

  /// a load or save can finish after the page has gone, and its controller with it
  @override
  void notifyListeners() {
    if (!_disposed) super.notifyListeners();
  }

  Future<void> load() async {
    try {
      final saved = mcpApi.getMcpAccessGroups();
      final portfolios = portfolioApi.findPortfolios(includeGroups: true);
      await Future.wait([saved, portfolios]);
      final choices = <String, McpGroupChoice>{};
      for (final portfolio in await portfolios) {
        for (final group in portfolio.groups) {
          choices[group.id] =
              McpGroupChoice(group.id, group.name, portfolio.name);
        }
      }
      final superusersGroup = superusers;
      if (superusersGroup != null) {
        choices[superusersGroup.id] =
            McpGroupChoice(superusersGroup.id, superusersGroup.name, null);
      }
      chosen.clear();
      for (final group in await saved) {
        chosen[group.groupId] = group;
        // groups outside any portfolio can't be found through the portfolios, but can stay chosen
        choices.putIfAbsent(group.groupId,
            () => McpGroupChoice(group.groupId, group.groupName, group.portfolioName));
      }
      groups = choices.values.toList()
        ..sort((a, b) => a.label.toLowerCase().compareTo(b.label.toLowerCase()));
      _keep();
      loaded = true;
      error = null;
    } catch (e) {
      error = e;
    }
    notifyListeners();
  }

  /// the groups that could still be added
  List<McpGroupChoice> get unchosen =>
      groups.where((g) => !chosen.containsKey(g.groupId)).toList();

  McpGroupChoice? choice(String groupId) =>
      groups.where((g) => g.groupId == groupId).firstOrNull;

  void add(McpGroupChoice group, McpScope scope) {
    chosen[group.groupId] = McpAccessGroup(
        groupId: group.groupId,
        groupName: group.groupName,
        portfolioName: group.portfolioName,
        maxScope: scope);
    notifyListeners();
  }

  void setScope(String groupId, McpScope scope) {
    final group = chosen[groupId];
    if (group == null || group.maxScope == scope) return;
    group.maxScope = scope;
    notifyListeners();
  }

  void remove(String groupId) {
    if (chosen.remove(groupId) != null) notifyListeners();
  }

  McpAccessGroup _copy(McpAccessGroup group) => McpAccessGroup(
      groupId: group.groupId,
      groupName: group.groupName,
      portfolioId: group.portfolioId,
      portfolioName: group.portfolioName,
      maxScope: group.maxScope);

  /// remembers the groups as they are now as the ones the server has
  void _keep() {
    _saved
      ..clear()
      ..addEntries(chosen.values.map((g) => MapEntry(g.groupId, _copy(g))));
  }

  /// goes back to the groups the server has
  void discard() {
    chosen
      ..clear()
      ..addEntries(_saved.values.map((g) => MapEntry(g.groupId, _copy(g))));
    notifyListeners();
  }

  /// replaces the saved groups with these, and shows what the server kept
  Future<void> save() async {
    final saved = await mcpApi.replaceMcpAccessGroups([
      for (final group in chosen.values)
        McpAccessGroupUpdate(groupId: group.groupId, maxScope: group.maxScope)
    ]);
    chosen
      ..clear()
      ..addEntries(saved.map((g) => MapEntry(g.groupId, g)));
    _keep();
    notifyListeners();
  }
}
