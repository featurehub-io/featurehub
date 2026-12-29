import {Before, Given, Then, When} from '@cucumber/cucumber';
import DataTable from '@cucumber/cucumber/lib/models/data_table';
import {expect} from 'chai';
import {randomUUID} from 'crypto';
import waitForExpect from 'wait-for-expect';
import {FeatureMessagingUpdate, FeatureMessagingUpdateTypeTransformer} from '../apis/messaging';
import {
  CreateApplicationRolloutStrategy,
  CreateFeature,
  CreateScheduledRollout,
  FeatureValue,
  FeatureValueType,
  ResumeScheduledRollout,
  RolloutStrategy,
  RolloutStrategyInstance,
  ScheduledRollout,
  ScheduledRolloutFeatureValueConfig,
  ScheduledRolloutPercentageChange,
  ScheduledRolloutStep,
  ScheduledRolloutStepBack,
  ScheduledRolloutTargetConfig,
  ScheduledRolloutTargetType,
  ScheduledRolloutValueChange,
  ScheduledRolloutVersion,
  UpdateScheduledRollout
} from '../apis/mr-service';
import {featurehubCloudEventBodyParser} from '../support/ce_utils';
import {mrHost} from '../support/discovery';
import {cloudEvents} from '../support/make_me_a_webserver';
import {SdkWorld} from '../support/world';
import {actualPercentage} from './strategies';

/** a feature with one strategy, by the names the scenario uses */
interface RampedFeature {
  key: string;
  strategyName: string;
  strategyId: string;
  shared: boolean;
}

export interface RolloutState {
  features: Record<string, RampedFeature>;
  rollout?: ScheduledRollout;
  points: Array<Date>;
  etag?: string;
}

export function state(world: SdkWorld): RolloutState {
  const w = world as any;
  w.scheduledRolloutState = w.scheduledRolloutState ?? {features: {}, points: []};
  return w.scheduledRolloutState;
}

function tickNow(world: SdkWorld, id: string) {
  return world.axiosInstance.post(`${mrHost()}/mr-api/test/scheduled-rollout/${id}/tick-now`, undefined, {
    headers: {Authorization: `Bearer ${world.superuser.bearerToken}`}, validateStatus: () => true
  });
}

// the points are hours away: a server has to be told (mr.scheduled-rollout.test-tick-now=true) to let tests run them now
Before({tags: '@needs-tick-now'}, async function () {
  const response = await (this as SdkWorld).axiosInstance.post(`${mrHost()}/mr-api/test/scheduled-rollout/${randomUUID()}/tick-now`,
    undefined, {validateStatus: () => true});
  return response.status === 404 ? 'skipped' : undefined;
});

export async function currentValue(world: SdkWorld, name: string): Promise<FeatureValue> {
  return (await world.featureValueApi.getFeatureForEnvironment(world.environment.id, state(world).features[name].key)).data;
}

async function createFeature(world: SdkWorld, name: string, value: string): Promise<FeatureValue> {
  const key = `${name}_${randomUUID().substring(0, 8)}`;
  state(world).features[name] = {key, strategyName: '', strategyId: '', shared: false};
  await world.featureApi.createFeaturesForApplication(world.application.id, new CreateFeature({
    valueType: FeatureValueType.String, name, key, description: name
  }));
  const fv = await currentValue(world, name);
  fv.value = value;
  fv.locked = false;
  return fv;
}

export async function save(world: SdkWorld, fv: FeatureValue): Promise<FeatureValue> {
  const saved = await world.featureValueApi.updateFeatureForEnvironment(world.environment.id, fv.key, fv);
  expect(saved.status).to.eq(200);
  return saved.data;
}

Given('there is a feature {string} with the value {string} and a strategy {string} serving {string} at {int} percent',
  async function (name: string, value: string, strategyName: string, served: string, percentage: number) {
    const world = this as SdkWorld;
    const fv = await createFeature(world, name, value);
    fv.rolloutStrategies = [new RolloutStrategy({name: strategyName, value: served, percentage: actualPercentage(percentage), attributes: []})];
    const saved = await save(world, fv);
    Object.assign(state(world).features[name], {strategyName, strategyId: saved.rolloutStrategies[0].id});
  });

Given('there is a feature {string} with the value {string} and the application strategy {string} serving {string} at {int} percent',
  async function (name: string, value: string, strategyName: string, served: string, percentage: number) {
    const world = this as SdkWorld;
    const fv = await createFeature(world, name, value);
    const created = await world.applicationStrategyApi.createApplicationStrategy(world.application.id, new CreateApplicationRolloutStrategy({
      name: strategyName, percentage: actualPercentage(percentage), disabled: false, attributes: []
    }));
    expect(created.status).to.eq(201);
    const strategyId = (await world.applicationStrategyApi.listApplicationStrategies(world.application.id)).data.items
      .find(s => s.strategy.name === strategyName).strategy.id;
    fv.rolloutStrategyInstances = [new RolloutStrategyInstance({strategyId, value: served})];
    await save(world, fv);
    Object.assign(state(world).features[name], {strategyName, strategyId, shared: true});
  });

When('I change the value of {string} to {string}', async function (name: string, value: string) {
  const world = this as SdkWorld;
  const fv = await currentValue(world, name);
  fv.value = value;
  await save(world, fv);
});

When('I change the percentage of {string} to {int}', async function (name: string, percentage: number) {
  const world = this as SdkWorld;
  const feature = state(world).features[name];
  const fv = await currentValue(world, name);
  if (feature.shared) {
    fv.rolloutStrategyInstances.find(s => s.strategyId === feature.strategyId).percentageOverride = actualPercentage(percentage);
  } else {
    fv.rolloutStrategies.find(s => s.id === feature.strategyId).percentage = actualPercentage(percentage);
  }
  await save(world, fv);
});

When('I schedule and enable a rollout {string} of', async function (name: string, table: DataTable) {
  const world = this as SdkWorld;
  const s = state(world);
  const start = new Date();
  start.setUTCMinutes(0, 0, 0);
  s.points = [2, 3, 4].map(hours => new Date(start.getTime() + hours * 3600000));

  const featureValues: Array<ScheduledRolloutFeatureValueConfig> = [];
  for (const row of table.hashes()) {
    const feature = s.features[row['feature']];
    const targets = [new ScheduledRolloutTargetConfig({
      type: feature.shared ? ScheduledRolloutTargetType.FvAppLink : ScheduledRolloutTargetType.FvInline,
      strategyRef: feature.strategyId,
      steps: s.points.map((at, i) => new ScheduledRolloutStep({
        at, percentage: new ScheduledRolloutPercentageChange({set: actualPercentage(parseInt(row[`${i + 1}`]))})
      }))
    })];
    if (row['value at 3']) {
      targets.push(new ScheduledRolloutTargetConfig({
        type: ScheduledRolloutTargetType.FvDefault,
        steps: [new ScheduledRolloutStep({at: s.points[2], value: new ScheduledRolloutValueChange({set: row['value at 3']})})]
      }));
    }
    const fv = await currentValue(world, row['feature']);
    featureValues.push(new ScheduledRolloutFeatureValueConfig({featureValueId: fv.id, unlock: false, targets}));
  }

  const draft = await world.currentUser.scheduledRolloutApi.createScheduledRollout(world.environment.id,
    new CreateScheduledRollout({name, timeZone: 'Asia/Bangkok', featureValues}));
  expect(draft.data.status).to.eq('DRAFT');
  s.rollout = (await world.currentUser.scheduledRolloutApi.enableScheduledRollout(draft.data.id,
    new ScheduledRolloutVersion({version: draft.data.version}))).data;
  expect(s.rollout.status).to.eq('SCHEDULED');
});

export async function refresh(world: SdkWorld): Promise<ScheduledRollout> {
  const s = state(world);
  s.rollout = (await world.currentUser.scheduledRolloutApi.getScheduledRollout(s.rollout.id)).data;
  return s.rollout;
}

When('the next point of the rollout is reached', async function () {
  const world = this as SdkWorld;
  expect((await tickNow(world, state(world).rollout.id)).status).to.eq(204);
  await refresh(world);
});

Then('the rollout is {string}', async function (status: string) {
  expect((await refresh(this as SdkWorld)).status).to.eq(status);
});

When('I pause the rollout', async function () {
  const world = this as SdkWorld;
  const paused = await world.currentUser.scheduledRolloutApi.pauseScheduledRollout(state(world).rollout.id);
  expect(paused.status).to.eq(200);
  expect(paused.data.status).to.eq('PAUSED');
});

When('I step the rollout back to point {int}', async function (point: number) {
  const world = this as SdkWorld;
  const s = state(world);
  const toAt = s.points[point - 1];
  const preview = await world.currentUser.scheduledRolloutApi.previewScheduledRolloutStepBack(s.rollout.id, {toAt} as any);
  expect(preview.status).to.eq(200);
  const steppedBack = await world.currentUser.scheduledRolloutApi.stepBackScheduledRollout(s.rollout.id,
    new ScheduledRolloutStepBack({version: preview.data.version, toAt}));
  expect(steppedBack.status).to.eq(200);
  expect(steppedBack.data.status).to.eq('PAUSED');
  expect(new Date(steppedBack.data.positionAt).getTime()).to.eq(toAt.getTime());
});

When('I change the percentage of the rollout\'s point {int} to {int} and resume it', async function (point: number, percentage: number) {
  const world = this as SdkWorld;
  const rollout = await refresh(world);
  const at = state(world).points[point - 1].getTime();
  const featureValues = rollout.featureValues.map(fv => new ScheduledRolloutFeatureValueConfig({
    featureValueId: fv.featureValueId, unlock: fv.unlock, relockAtEnd: fv.relockAtEnd,
    targets: fv.targets.map(t => new ScheduledRolloutTargetConfig({
      id: t.id, type: t.type, strategyRef: t.strategyRef,
      steps: t.steps.map(step => new Date(step.at).getTime() === at && step.percentage
        ? new ScheduledRolloutStep({at: new Date(step.at), percentage: new ScheduledRolloutPercentageChange({set: actualPercentage(percentage)})})
        : new ScheduledRolloutStep({at: new Date(step.at), percentage: step.percentage, value: step.value}))
    }))
  }));
  const updated = await world.currentUser.scheduledRolloutApi.updateScheduledRollout(rollout.id,
    new UpdateScheduledRollout({version: rollout.version, name: rollout.name, timeZone: rollout.timeZone, featureValues}));
  await world.currentUser.scheduledRolloutApi.resumeScheduledRollout(rollout.id, new ResumeScheduledRollout({version: updated.data.version}));
  expect((await refresh(world)).status).to.eq('RUNNING');
});

Then('the SDKs see {string} as {string} with {string} at {int} percent',
  async function (name: string, value: string, strategyName: string, percentage: number) {
    const world = this as SdkWorld;
    const s = state(world);
    const feature = s.features[name];
    expect(feature.strategyName).to.eq(strategyName);

    // over SSE
    await waitForExpect(() => {
      const held = (world.repository.feature(feature.key) as any).internalFeatureState;
      expect(held?.value).to.eq(value);
      expect(held?.strategies?.map((strategy: any) => strategy.percentage)).to.deep.eq([actualPercentage(percentage)]);
    }, 15000, 200);

    // over GET, with the etag of the last answer: it must not be told that nothing has changed
    await waitForExpect(async () => {
      const response = await world.axiosInstance.get(`${world.featureUrl}/features?apiKey=${world.serviceAccountPermission.sdkUrlClientEval}`, {
        headers: s.etag ? {'if-none-match': s.etag} : {}, validateStatus: () => true
      });
      if (response.status !== 304) {
        expect(response.status).to.be.oneOf([200, 236]);
        s.etag = response.headers['etag'];
        (s as any).polled = response.data[0].features;
      }
      const polled = (s as any).polled.find((f: any) => f.key === feature.key);
      expect(polled.value).to.eq(value);
      expect(polled.strategies.map((strategy: any) => strategy.percentage)).to.deep.eq([actualPercentage(percentage)]);
    }, 15000, 200);
  });

async function messageAbout(world: SdkWorld, name: string, action: string, step: number, of: number) {
  const s = state(world);
  const feature = s.features[name];
  await waitForExpect(() => {
    const updates: Array<FeatureMessagingUpdate> = cloudEvents
      .filter(ce => ce.type === 'integration/slack-v1' && ce.subject === 'io.featurehub.events.messaging')
      .map(ce => FeatureMessagingUpdateTypeTransformer.fromJson(featurehubCloudEventBodyParser<any>(ce)))
      .filter(update => update.featureKey === feature.key && update.source);
    const update = updates.find(u => u.source.action === action && u.source.step === step);
    expect(update, `no message about ${name}, only ${JSON.stringify(updates.map(u => u.source))}`).to.not.be.undefined;
    expect(update.source.type).to.eq('scheduledRollout');
    expect(update.source.id).to.eq(s.rollout.id);
    expect(update.source.name).to.eq(s.rollout.name);
    expect(update.source.of).to.eq(of);
    expect(new Date(update.source.point).getTime()).to.eq(s.points[step - 1].getTime());
  }, 15000, 500);
}

Then('a message says that step {int} of {int} of the rollout changed {string}', async function (step: number, of: number, name: string) {
  await messageAbout(this as SdkWorld, name, 'step', step, of);
});

Then('a message says that the rollout was stepped back to step {int} of {int}, changing {string}',
  async function (step: number, of: number, name: string) {
    await messageAbout(this as SdkWorld, name, 'step-back', step, of);
  });
