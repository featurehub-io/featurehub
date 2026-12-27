import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'NEW_SEARCH';
const rollout = 'New search for everyone';
/** Always ahead, and the same all year, so the pictures only change when the page does. */
const start = `${new Date().getUTCFullYear() + 1}-03-01 09:00`;

scenario({
  id: 'scheduled-rollouts/01-ramp-up',
  title: 'Schedule a gradual rollout',
  narration: {
    why: 'Our new search is on for 5 percent of travellers. Over a few days, we want to give it to everyone, step by step.',
    page: 'Scheduled rollouts do that for you. Open the page, choose production, and start a new one.',
    name: 'Give it a name that your colleagues will recognise, and add the feature.',
    ramp: 'We could add each point ourselves, but it is quicker to fill in a ramp.',
    fill: 'From 25 to 100 percent, in 4 points, 24 hours apart, starting on the first of March at 9. '
      + 'That leaves a day to notice a problem, before more people get it.',
    grid: 'Each column is a point in time, and each cell is what changes then.',
    preview: 'The preview shows what people will get. Press play, to see it move through every point.',
    enable: 'Save and enable it.',
    done: 'It is scheduled. FeatureHub makes the changes on time, and you can pause it whenever you like.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Flugsuche', 'Die Suche nach Flügen in allen Märkten');
    await world.feature(application, { key, name: 'Neue Suche', values: { development: true, test: true, production: false },
      strategies: { production: [{ name: 'Gradual rollout', value: true, percentage: 5 }] } });
    await world.feature(application, { key: 'PRICE_CALENDAR', name: 'Preiskalender', values: { development: true, test: true, production: true } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('page', async () => {
      await ui.click(ui.menu('Scheduled Rollouts'));
      await ui.settled(); // it starts with the environments of the application shown before
      await ui.choose(ui.id('environment-selector'), 'production');
      await ui.click(ui.id('rollout-new'));
    });
    await say('name', async () => {
      await ui.type(ui.id('rollout-name'), rollout);
      await ui.pick(ui.id('rollout-add-feature'), 'Neue Suche');
    });
    await say('ramp', () => ui.click(ui.id('rollout-fill-ramp')));
    await say('fill', async () => {
      await ui.type(ui.id('rollout-ramp-from'), '25');
      await ui.type(ui.id('rollout-ramp-to'), '100');
      await ui.type(ui.id('rollout-ramp-count'), '4');
      await ui.type(ui.id('rollout-ramp-gap'), '24');
      await ui.type(ui.id('rollout-ramp-start'), start);
    });
    await shot('fh_rollout_ramp', {
      around: [ui.page.getByText('Fill in a ramp').last(), ui.id('rollout-ramp-target'), ui.id('rollout-ramp-ok')], margin: 26,
    });
    await say('grid', async () => {
      await ui.click(ui.id('rollout-ramp-ok'));
      await ui.scrollTo(ui.id('rollout-play'));
    });
    await say('preview', async () => {
      await ui.click(ui.id('rollout-play'));
      await expect(ui.page.getByRole('slider')).toHaveAttribute('aria-valuetext', /^Point 4 of 4/);
      await ui.scrollTo(ui.id('rollout-save-enable'));
    });
    await shot('fh_rollout_edit', { pageOnly: true });
    await say('enable', async () => {
      const save = ui.id('rollout-save-enable');
      await ui.scrollTo(save);
      await ui.click(save);
      await expect(ui.id(`rollout-status-${rollout}`)).toContainText('Scheduled');
    });
    await say('done');
    await shot('fh_rollouts', { pageOnly: true, bottom: 480 });
  },
});
