import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const blocked = 'Livraison des bagages partout';

scenario({
  id: 'notifications/01-read-notifications',
  title: 'See what needs your attention',
  narration: {
    why: 'FeatureHub tells you when something of yours needs attention, such as a scheduled rollout, or an access token that is about to expire. The bell shows how many notifications are new.',
    open: 'Click it to read them.',
    list: 'One of our rollouts has started. Another couldn\'t make its change, because somebody has locked the feature.',
    view: 'View takes you to what it is about.',
    there: 'Here, you can find out more, and put it right.',
    dismiss: 'Once you have dealt with a notification, dismiss it. Other people who got it still see it.',
    done: 'One about a problem goes away by itself, when the problem is solved.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Bagages', 'Suivi et livraison des bagages');
    const first = new Date(Date.UTC(new Date().getUTCFullYear() + 1, 2, 1, 9));
    const ramp = { production: [{ name: 'Gradual rollout', value: true, percentage: 5 }] };
    const values = { development: true, test: true, production: false };
    await world.feature(application, { key: 'BAG_TRACKING', name: 'Suivi des bagages', values, strategies: ramp });
    await world.feature(application, { key: 'BAG_DELIVERY', name: 'Livraison à domicile', values, strategies: ramp });
    // they are the product owner's, so the notifications are, too
    const portfolio = await world.portfolio(firstPortfolio);
    const owners = await world.group(portfolio, 'Product owners');
    await world.groupPermissions(portfolio, owners, application, ['FEATURE_EDIT'],
      { development: ['CHANGE_VALUE'], test: ['CHANGE_VALUE'], production: ['CHANGE_VALUE'] });
    await world.person(people.product, [owners]);
    const owner = world.as(people.product);
    const started = await owner.rollout(application, 'production', 'BAG_TRACKING', 'Suivi des bagages pour tous', [25, 50, 100], first);
    const stopped = await owner.rollout(application, 'production', 'BAG_DELIVERY', blocked, [25, 50, 100], first);
    await world.nextPoint(started);
    await world.nextPoint(stopped);
    await world.lock(application, 'BAG_DELIVERY', 'production');
    await world.nextPoint(stopped);
    await expect.poll(async () => (await owner.call('GET', '/notifications')).length).toBe(3);
    await owner.dispose();
    await ui.signIn(people.product);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    const bell = ui.id('notifications-bell');
    const list = ui.dialog('Notifications');
    await say('why');
    await say('open', async () => {
      await ui.click(bell);
      await expect(list.getByText(blocked).first()).toBeVisible();
    });
    await shot('notifications', { around: [list.getByText('Notifications', { exact: true }), list.getByRole('button', { name: 'Close' })], margin: 26 });
    await say('list');
    const about = ui.page.locator('[flt-semantics-identifier^="notification-"]').filter({ hasText: blocked }).first();
    const id = (await about.getAttribute('flt-semantics-identifier'))!.replace('notification-', '');
    await say('view', () => ui.click(ui.id(`notification-view-${id}`)));
    await ui.settled();
    await say('there');
    await say('dismiss', async () => {
      await ui.click(bell);
      await ui.click(ui.id(`notification-dismiss-${id}`));
      await expect(ui.id(`notification-dismiss-${id}`)).toHaveCount(0);
    });
    await say('done');
  },
});
