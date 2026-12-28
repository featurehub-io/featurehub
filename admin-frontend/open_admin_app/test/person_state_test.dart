import 'package:flutter_test/flutter_test.dart';
import 'package:mrapi/api.dart';
import 'package:open_admin_app/common/person_state.dart';

// Portfolio-level roles must only count in the portfolio their group belongs to: a role held in one portfolio's group
// gives nothing in another portfolio.
void main() {
  const sandbox = 'portfolio-sandbox';
  const production = 'portfolio-production';

  Group group(String id, String portfolioId,
      {Set<PortfolioGroupRoleType>? portfolioRoles,
      List<ApplicationRoleType> appRoles = const []}) {
    return Group(
        id: id,
        version: 1,
        name: 'group $id',
        portfolioId: portfolioId,
        admin: false,
        portfolioRoles: portfolioRoles,
        applicationRoles: appRoles.isEmpty
            ? []
            : [
                ApplicationGroupRole(
                    applicationId: 'app-$portfolioId',
                    groupId: id,
                    roles: appRoles)
              ]);
  }

  PersonState personIn(List<Group> groups) {
    final state = PersonState();
    state.updatePerson(
        Person(
            id: PersonId(id: 'kwong'),
            name: 'Lingling Kwong',
            email: 'ling@example.com',
            groups: groups),
        'org');
    return state;
  }

  test('a feature creator in one portfolio is not a feature creator in another', () {
    final state = personIn([
      group('g1', sandbox, appRoles: [ApplicationRoleType.FEATURE_CREATE])
    ]);

    expect(state.isPersonPortfolioFeatureCreator(sandbox), isTrue);
    expect(state.isPersonPortfolioFeatureCreator(production), isFalse);
  });

  test('a group member manager in one portfolio is not one in another', () {
    final state = personIn([
      group('g1', sandbox,
          portfolioRoles: {PortfolioGroupRoleType.GROUP_MEMBER_MANAGER})
    ]);

    expect(state.isPersonGroupManagerRole(sandbox), isTrue);
    expect(state.isPersonGroupManagerRole(production), isFalse);
  });

  test('people are searched for by administrators and group member managers of any portfolio', () {
    expect(personIn([group('g1', sandbox)]).userMaySearchPeople, isFalse);
    expect(PersonState().userMaySearchPeople, isFalse);
    expect(
        personIn([
          group('g1', production,
              portfolioRoles: {PortfolioGroupRoleType.GROUP_MEMBER_MANAGER})
        ]).userMaySearchPeople,
        isTrue);
    expect(personIn([group('g1', production)..admin = true]).userMaySearchPeople, isTrue);
  });

  test('portfolio strategy roles only count in their own portfolio', () {
    final state = personIn([
      group('g1', sandbox,
          portfolioRoles: {PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT}),
      group('g2', production, portfolioRoles: {
        PortfolioGroupRoleType.PORTFOLIO_STRATEGY_EDIT_AND_DELETE
      })
    ]);

    expect(state.isPortfolioStrategyEditor(sandbox), isTrue);
    expect(state.isPortfolioStrategyEditDelete(sandbox), isFalse);
    expect(state.isPortfolioStrategyEditor(production), isTrue);
    expect(state.isPortfolioStrategyEditDelete(production), isTrue);
    expect(state.isPortfolioStrategyEditor('portfolio-other'), isFalse);
  });

  test('a group with no portfolio roles grants none', () {
    final state = personIn([group('g1', sandbox)]);

    expect(state.isPersonGroupManagerRole(sandbox), isFalse);
    expect(state.isPortfolioStrategyEditor(sandbox), isFalse);
    expect(state.isPersonPortfolioFeatureCreator(sandbox), isFalse);
  });

  test('no portfolio, or nobody logged in, means no portfolio roles', () {
    final loggedOut = PersonState();
    expect(loggedOut.isPersonGroupManagerRole(sandbox), isFalse);

    final state = personIn([
      group('g1', sandbox,
          portfolioRoles: {PortfolioGroupRoleType.GROUP_MEMBER_MANAGER})
    ]);
    expect(state.isPersonGroupManagerRole(null), isFalse);
  });

  test('APP_STRATEGY_EDIT lets a person create application strategies', () {
    for (final role in [
      ApplicationRoleType.APP_STRATEGY_EDIT,
      ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE,
      ApplicationRoleType.APP_STRATEGY_CREATE
    ]) {
      final state = personIn([group('g1', sandbox, appRoles: [role])]);
      expect(state.personCanCreateStrategiesForApplication('app-$sandbox'),
          isTrue,
          reason: '$role');
    }

    final reader = personIn(
        [group('g1', sandbox, appRoles: [ApplicationRoleType.FEATURE_EDIT])]);
    expect(reader.personCanCreateStrategiesForApplication('app-$sandbox'),
        isFalse);
  });

  test('only APP_STRATEGY_EDIT_AND_DELETE lets a person delete application strategies', () {
    for (final role in [
      ApplicationRoleType.APP_STRATEGY_EDIT,
      ApplicationRoleType.APP_STRATEGY_CREATE
    ]) {
      final state = personIn([group('g1', sandbox, appRoles: [role])]);
      expect(state.personCanEditStrategiesForApplication('app-$sandbox'),
          role == ApplicationRoleType.APP_STRATEGY_EDIT,
          reason: '$role');
      expect(state.personCanDeleteStrategiesForApplication('app-$sandbox'),
          isFalse,
          reason: '$role');
    }

    final deleter = personIn([
      group('g1', sandbox,
          appRoles: [ApplicationRoleType.APP_STRATEGY_EDIT_AND_DELETE])
    ]);
    expect(deleter.personCanDeleteStrategiesForApplication('app-$sandbox'),
        isTrue);
    expect(deleter.personCanDeleteStrategiesForApplication('app-$production'),
        isFalse,
        reason: 'only in the application the role is for');
  });
}
