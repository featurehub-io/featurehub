import {Given, Then, When} from '@cucumber/cucumber';
import DataTable from '@cucumber/cucumber/lib/models/data_table';
import {expect} from 'chai';
import {
  CreateApplicationRolloutStrategy,
  CreateFeature,
  CreatePortfolio,
  CreatePortfolioRolloutStrategy,
  CreateScheduledRollout,
  FeatureGroupCreate,
  FeatureGroupUpdateFeature,
  FeatureValueType,
  GroupRolloutStrategy,
  RolloutStrategy,
  RolloutStrategyInstance,
  ScheduledRolloutFeatureValueConfig,
  ScheduledRolloutPercentageChange,
  ScheduledRolloutStep,
  ScheduledRolloutTargetConfig,
  ScheduledRolloutTargetType,
  ScheduledRolloutValueChange,
  ScheduledRolloutVersion
} from '../apis/mr-service';
import {convertValue} from '../support/utils';
import {SdkWorld} from '../support/world';
import {currentValue, refresh, save, state} from './scheduled_rollouts';
import {actualPercentage} from './strategies';

/** What each feature made for the demo is, and where the thing its scheduled rollout changes is found. */
interface DemoFeature {
  valueType: FeatureValueType;
  strategyType?: ScheduledRolloutTargetType;
  locked: boolean;
}

const DAY = 24 * 60 * 60 * 1000;

function demo(world: SdkWorld): Record<string, DemoFeature> {
  const w = world as any;
  w.demoFeatures = w.demoFeatures ?? {};
  return w.demoFeatures;
}

Given('I create a portfolio to look at called {string}', async function (name: string) {
  const world = this as SdkWorld;
  world.reset();
  // it is kept, so each run needs a name of its own. The Admin UI's menu shows about 20 characters of it
  const now = new Date();
  const time = `${now.toLocaleTimeString('en-GB')}, ${now.toLocaleDateString('en-GB')}`;
  // PORTFOLIO_NAME is used as it is, with which of the two this is, unless an earlier run has taken that name
  const chosen = process.env.PORTFOLIO_NAME ? `${process.env.PORTFOLIO_NAME} ${name}` : undefined;
  const create = (called: string) => world.portfolioApi.createPortfolio(
    new CreatePortfolio({name: called, description: name}), undefined, undefined, {validateStatus: () => true});
  let created = await create(chosen ?? `${name} ${time}`);
  if (chosen && created.status === 409) {
    created = await create(`${chosen} ${time}`);
  }
  expect(created.status).to.eq(200);
  world.portfolio = created.data;
});

async function sharedStrategy(world: SdkWorld, from: string, name: string, percentage: number): Promise<string> {
  if (from === 'application') {
    expect((await world.applicationStrategyApi.createApplicationStrategy(world.application.id,
      new CreateApplicationRolloutStrategy({name, percentage, disabled: false, attributes: []}))).status).to.eq(201);
    return (await world.applicationStrategyApi.listApplicationStrategies(world.application.id)).data.items
      .find(s => s.strategy.name === name).strategy.id;
  }
  expect((await world.superuser.portfolioStrategyApi.createPortfolioStrategy(world.portfolio.id,
    new CreatePortfolioRolloutStrategy({name, percentage, attributes: []}))).status).to.eq(201);
  return (await world.superuser.portfolioStrategyApi.listPortfolioStrategies(world.portfolio.id)).data.items
    .find(s => s.strategy.name === name).strategy.id;
}

/** "from" is where the strategy is: the feature itself, or the application, portfolio or feature group it shares it with */
Given('it has these features', async function (table: DataTable) {
  const world = this as SdkWorld;

  for (const row of table.hashes()) {
    const key = row['feature'];
    const valueType = row['type'] as FeatureValueType;
    const percentage = actualPercentage(parseInt(row['percentage'] || '0'));
    const serves = convertValue(row['serves'], valueType);
    const locked = row['locked'] === 'yes';

    await world.featureApi.createFeaturesForApplication(world.application.id, new CreateFeature({
      valueType, key, name: row['name'], description: row['name']
    }));
    state(world).features[key] = {key, strategyName: row['strategy'], strategyId: '', shared: false};
    demo(world)[key] = {valueType, locked};

    const fv = await currentValue(world, key);
    fv.value = convertValue(row['value'], valueType);
    fv.locked = false;

    switch (row['from']) {
      case 'feature':
        fv.rolloutStrategies = [new RolloutStrategy({name: row['strategy'], value: serves, percentage, attributes: []})];
        break;
      case 'application':
        state(world).features[key].strategyId = await sharedStrategy(world, 'application', row['strategy'], percentage);
        fv.rolloutStrategyInstances = [new RolloutStrategyInstance({strategyId: state(world).features[key].strategyId, value: serves})];
        demo(world)[key].strategyType = ScheduledRolloutTargetType.FvAppLink;
        break;
      case 'portfolio':
        state(world).features[key].strategyId = await sharedStrategy(world, 'portfolio', row['strategy'], percentage);
        fv.portfolioStrategyInstances = [new RolloutStrategyInstance({strategyId: state(world).features[key].strategyId, value: serves})];
        demo(world)[key].strategyType = ScheduledRolloutTargetType.FvPortfolioLink;
        break;
    }

    let saved = await save(world, fv);
    if (locked) {
      // a locked value can't be changed, so it is locked once it has them
      saved.locked = true;
      saved = await save(world, saved);
    }
    if (row['from'] === 'feature') {
      state(world).features[key].strategyId = saved.rolloutStrategies[0].id;
      demo(world)[key].strategyType = ScheduledRolloutTargetType.FvInline;
    } else if (row['from'] === 'group') {
      await featureGroup(world, key, row['strategy'], serves, percentage);
    }
  }
});

async function featureGroup(world: SdkWorld, key: string, name: string, value: any, percentage: number) {
  const feature = (await world.featureApi.getAllFeaturesForApplication(world.application.id, false)).data.find(f => f.key === key);
  const created = await world.featureGroupApi.createFeatureGroup(world.application.id, new FeatureGroupCreate({
    name, description: name, environmentId: world.environment.id,
    features: [new FeatureGroupUpdateFeature({id: feature.id, value})],
    strategies: [new GroupRolloutStrategy({name, percentage, attributes: []})]
  }));
  expect(created.status).to.eq(201);
  state(world).features[key].strategyId = created.data.id;
  demo(world)[key].strategyType = ScheduledRolloutTargetType.FgValue;
}

/**
 * The points are a day apart, so that what is made stays as it was made for as long as anyone is looking at it. What is
 * "changed" is the percentage of the feature's strategy, the value it serves, or the feature's default value.
 */
When('I draft the scheduled rollout {string} of', async function (name: string, table: DataTable) {
  const world = this as SdkWorld;
  const s = state(world);
  const start = new Date();
  start.setUTCMinutes(0, 0, 0);
  s.points = [1, 2, 3].map(days => new Date(start.getTime() + days * DAY));

  const covered: Record<string, ScheduledRolloutFeatureValueConfig> = {};
  for (const row of table.hashes()) {
    const key = row['feature'];
    const {valueType, strategyType, locked} = demo(world)[key];
    covered[key] = covered[key] ?? new ScheduledRolloutFeatureValueConfig({
      featureValueId: (await currentValue(world, key)).id, unlock: locked, relockAtEnd: locked, targets: []
    });

    // a strategy's percentage and value are changed by the same steps
    const changesDefault = row['changes'] === 'default value';
    const type = changesDefault ? ScheduledRolloutTargetType.FvDefault : strategyType;
    let target = covered[key].targets.find(t => t.type === type);
    if (!target) {
      target = new ScheduledRolloutTargetConfig({type, strategyRef: changesDefault ? undefined : s.features[key].strategyId, steps: []});
      covered[key].targets.push(target);
    }
    s.points.forEach((at, i) => {
      const to = row[`day ${i + 1}`];
      if (!to) return;
      let step = target.steps.find(st => st.at === at);
      if (!step) {
        step = new ScheduledRolloutStep({at});
        target.steps.push(step);
      }
      if (row['changes'] === 'percentage') {
        step.percentage = new ScheduledRolloutPercentageChange({set: actualPercentage(parseInt(to))});
      } else {
        step.value = new ScheduledRolloutValueChange({set: convertValue(to, valueType)});
      }
    });
  }

  const draft = await world.superuser.scheduledRolloutApi.createScheduledRollout(world.environment.id,
    new CreateScheduledRollout({name, timeZone: 'Asia/Bangkok', featureValues: Object.values(covered)}));
  s.rollout = draft.data;
  expect(s.rollout.status).to.eq('DRAFT');
});

When('I enable the rollout', async function () {
  const world = this as SdkWorld;
  const {id, version} = state(world).rollout;
  const enabled = await world.superuser.scheduledRolloutApi.enableScheduledRollout(id, new ScheduledRolloutVersion({version}));
  expect(enabled.data.status).to.eq('SCHEDULED');
});

When('I cancel the rollout', async function () {
  const world = this as SdkWorld;
  await world.superuser.scheduledRolloutApi.cancelScheduledRollout(state(world).rollout.id);
});

When('I archive the rollout', async function () {
  const world = this as SdkWorld;
  await world.superuser.scheduledRolloutApi.archiveScheduledRollout(state(world).rollout.id);
});

When('someone locks {string}', async function (key: string) {
  const world = this as SdkWorld;
  const fv = await currentValue(world, key);
  fv.locked = true;
  await save(world, fv);
});

When('someone removes the strategy from {string}', async function (key: string) {
  const world = this as SdkWorld;
  const fv = await currentValue(world, key);
  fv.rolloutStrategies = [];
  await save(world, fv);
});

Then('the rollout has the problem {string}', async function (code: string) {
  const rollout = await refresh(this as SdkWorld);
  expect(rollout.problems.map(p => p.code)).to.include(code);
});

/** what the list in the Admin UI is made from */
Then('the environment\'s scheduled rollouts are', async function (table: DataTable) {
  const world = this as SdkWorld;
  const listed = (await world.superuser.scheduledRolloutApi.listScheduledRollouts(world.environment.id, true)).data;
  const found = listed.scheduledRollouts.map(r => `${r.name}: ${r.status}`).sort();
  expect(found).to.deep.eq(table.hashes().map(row => `${row['name']}: ${row['status']}`).sort());
  console.log(`\nScheduled rollouts to look at: portfolio "${world.portfolio.name}", application "${world.application.name}", ` +
    `environment "${world.environment.name}", at ${world.adminUrl}\n`);
});
