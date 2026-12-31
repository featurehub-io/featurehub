import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { country, people } from '../../src/world';

const key = 'ONLINE_CHECK_IN';
const name = 'Déploiement progressif';

scenario({
  id: 'scheduled-rollouts/03-copy-to-production',
  title: 'Use a rollout again in another environment',
  narration: {
    why: 'This rollout has worked well in test. Now we want the same steps in production, without setting them up again.',
    copy: 'Copy it, and choose production.',
    match: 'The strategies of a feature are separate in each environment, so you say which is which.',
    same: 'Those with the same name and the same rules can be chosen together. The rules of this one are different in production, so look at it, and choose it yourself.',
    review: 'Then you see everything the copy will do, and give it a new start.',
    done: 'The copy is a draft. Nothing happens in production, until somebody enables it.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Enregistrement en ligne', 'Le parcours des voyageurs avant leur vol');
    await world.feature(application, { key, name: 'Nouvel enregistrement', values: { development: true, test: false, production: false },
      strategies: {
        test: [{ name: 'France', value: true, percentage: 5, rules: [country('france')] }, { name: 'Gradual rollout', value: true, percentage: 5 }],
        production: [{ name: 'France', value: true, percentage: 5, rules: [country('france', 'belgium')] },
          { name: 'Gradual rollout', value: true, percentage: 5 }],
      } });
    const environment = application.environments.test;
    const value = await world.call('GET', `/features/${environment}/feature/${key}`);
    const steps = (percentages: number[]) => percentages.map((p, i) => ({
      at: new Date(Date.UTC(new Date().getUTCFullYear() + 1, 1, 1 + i, 9)).toISOString(), percentage: { set: p * 10_000 },
    }));
    const target = (strategy: string, percentages: number[]) =>
      ({ type: 'FV_INLINE', strategyRef: value.rolloutStrategies.find((s: any) => s.name === strategy).id, steps: steps(percentages) });
    await world.call('POST', `/environment/${environment}/scheduled-rollouts`, { name, featureValues: [{
      featureValueId: value.id, targets: [target('France', [50, 100]), target('Gradual rollout', [10, 25, 50, 100])],
    }] });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
    await ui.click(ui.menu('Scheduled Rollouts'));
    await ui.settled(); // it starts with the environments of the application shown before
    await ui.choose(ui.id('environment-selector'), 'test');
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why', () => expect(ui.id(`rollout-status-${name}`)).toBeVisible());
    await say('copy', async () => {
      await ui.click(ui.button(`Copy ${name}`));
      await ui.click(ui.id('rollout-copy-to-production'));
      await expect(ui.id('rollout-copy-next')).toBeVisible();
    });
    await say('match');
    await say('same', async () => {
      await ui.click(ui.id('rollout-copy-use-same'));
      await ui.settled();
    });
    await shot('fh_rollout_copy', { pageOnly: true });
    await say('review', async () => {
      const france = ui.id(`rollout-match-${key}-France-France`);
      await ui.scrollTo(france);
      await ui.click(france);
      const next = ui.id('rollout-copy-next');
      await ui.scrollTo(next);
      await ui.click(next);
      await ui.type(ui.id('rollout-copy-first'), `${new Date().getUTCFullYear() + 1}-03-01 09:00`);
      await ui.settled();
    });
    await say('done', async () => {
      const create = ui.id('rollout-copy-create');
      await ui.scrollTo(create);
      await ui.click(create);
      await expect(ui.id('rollout-view-status')).toContainText('Draft');
    });
  },
});
