import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'SEAT_MAP';
const original = 'Mapa de asientos en pruebas';
const copy = 'Mapa de asientos en producción';

scenario({
  id: 'scheduled-rollouts/04-pull-changes',
  title: 'Pull changes from the rollout a copy was made from',
  narration: {
    why: 'Production has a copy of the rollout in test. The team has since changed the one in test, and production is told so.',
    open: 'Open the copy, to see what is different. Nothing changes here, unless you pull it.',
    review: 'Review the changes. The old values are crossed out beside the new ones, and the copy keeps its own times.',
    pull: 'We want the same here, so pull them.',
    done: 'The copy now does what the original does, at the times production chose.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Selección de asientos', 'Elegir asiento al reservar y al facturar');
    const strategies = [{ name: 'Gradual rollout', value: true, percentage: 5 }];
    await world.feature(application, { key, name: 'Mapa de asientos', values: { development: true, test: false, production: false },
      strategies: { test: strategies, production: strategies } });
    const { test, production } = application.environments;
    const value = await world.call('GET', `/features/${test}/feature/${key}`);
    const next = new Date().getUTCFullYear() + 1;
    const covering = (steps: [day: number, percentage: number][]) => [{ featureValueId: value.id, targets: [{
      type: 'FV_INLINE', strategyRef: value.rolloutStrategies[0].id,
      steps: steps.map(([day, p]) => ({ at: new Date(Date.UTC(next, 1, day, 9)).toISOString(), percentage: { set: p * 10_000 } })),
    }] }];
    const { id } = await world.call('POST', `/environment/${test}/scheduled-rollouts`,
      { name: original, featureValues: covering([[1, 25], [3, 100]]) });
    const preview = await world.call('POST', `/scheduled-rollout/${id}/copy/preview`, { environmentId: production });
    const [asked] = preview.featureValues[0].targets;
    const copied = await world.call('POST', `/scheduled-rollout/${id}/copy`, {
      environmentId: production, revision: preview.revision, name: copy, firstPointAt: new Date(Date.UTC(next, 2, 1, 9)).toISOString(),
      matches: [{ targetId: asked.targetId, strategyRef: asked.candidates[0].strategyRef }],
    });
    await world.call('POST', `/scheduled-rollout/${copied.id}/enable`, { version: copied.version });
    const now = await world.call('GET', `/scheduled-rollout/${id}`);
    await world.call('PUT', `/scheduled-rollout/${id}`,
      { name: now.name, timeZone: now.timeZone, version: now.version, featureValues: covering([[1, 10], [2, 50], [3, 100]]) });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
    await ui.click(ui.menu('Scheduled Rollouts'));
    await ui.settled(); // it starts with the environments of the application shown before
    await ui.choose(ui.id('environment-selector'), 'production');
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why', () => expect(ui.id(`rollout-status-${copy}`)).toBeVisible());
    await say('open', async () => {
      await ui.click(ui.button(`View ${copy}`));
      await expect(ui.id('rollout-pull-review')).toBeVisible();
    });
    await say('review', async () => {
      await ui.click(ui.id('rollout-pull-review'));
      await expect(ui.id('rollout-pull-ok')).toBeAttached();
      await ui.settled();
    });
    await shot('fh_rollout_pull', { pageOnly: true, bottom: 640 });
    await say('pull', async () => {
      const pull = ui.id('rollout-pull-ok');
      await ui.scrollTo(pull);
      await ui.click(pull);
      await expect(ui.id('rollout-view-status')).toBeVisible();
    });
    await say('done');
  },
});
