import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'MAP_VIEW';
const name = 'マップ表示の段階的公開';

scenario({
  id: 'scheduled-rollouts/02-step-back',
  title: 'Follow a rollout, and step back if you need to',
  narration: {
    why: 'This rollout is running. So far, half of our travellers have the new map.',
    open: 'Open it, to see how far it is, and what production serves at each point.',
    problem: 'But support hears that the map is slow. We want to go back to how it was one point earlier.',
    drag: 'Move back to that point, and choose to pause and step back.',
    changes: 'It is paused, so nothing more changes while you look. And before anything is undone, you see exactly what would change.',
    confirm: 'That is right. Step back.',
    done: 'Production serves the earlier percentage again, and the rollout waits until you resume it.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('ホテル検索', '世界中のホテルを地図から探す');
    await world.feature(application, { key, name: 'マップ表示', values: { development: true, test: true, production: false },
      strategies: { production: [{ name: 'Gradual rollout', value: true, percentage: 5 }] } });
    const rollout = await world.rollout(application, 'production', key, name, [25, 50, 75, 100],
      new Date(Date.UTC(new Date().getUTCFullYear() + 1, 2, 1, 9)));
    for (let i = 0; i < 2; i++) await world.nextPoint(rollout);
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
    await ui.click(ui.menu('Scheduled Rollouts'));
    await ui.settled(); // it starts with the environments of the application shown before
    await ui.choose(ui.id('environment-selector'), 'production');
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    const slider = ui.page.getByRole('slider');
    await say('why', () => expect(ui.id(`rollout-status-${name}`)).toContainText('Running'));
    await say('open', async () => {
      await ui.click(ui.button(`View ${name}`));
      await expect(slider).toHaveAttribute('aria-valuetext', /^Point 2 of 4/);
    });
    await shot('fh_rollout_view', { pageOnly: true });
    await say('problem');
    await say('drag', async () => {
      // the handle is in the middle, at the second of four points and a start, and goes to the nearest one
      const box = (await slider.boundingBox())!;
      const [x, y] = [box.x + box.width / 2, box.y + box.height / 2];
      await ui.page.mouse.move(x, y);
      await ui.page.mouse.down();
      for (const part of [0.5, 1]) await ui.page.mouse.move(x - part * box.width * 0.22, y, { steps: 10 });
      await ui.page.mouse.up();
      await expect(slider).toHaveAttribute('aria-valuetext', /^Point 1 of 4/);
      await ui.click(ui.id('rollout-view-step-back'));
      await ui.click(ui.id('rollout-action-ok'));
      await ui.settled();
    });
    await say('changes');
    await shot('fh_rollout_step_back', { pageOnly: true });
    await say('confirm', async () => {
      await ui.scrollTo(ui.id('rollout-step-back-ok'));
      await ui.click(ui.id('rollout-step-back-ok'));
      await expect(ui.id('rollout-view-status')).toContainText('Paused');
    });
    await say('done');
  },
});
