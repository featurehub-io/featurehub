import { expect, Locator } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio } = portfolios.operations;
const application = 'Gestión de traslados';

scenario({
  id: 'getting-started/05-environments',
  title: 'Put your environments in order, and add more',
  narration: {
    why: 'Environments are the places your application runs, such as development, test and production. '
      + 'Every feature has its own value in each one.',
    order: 'Keep the list in the order your releases move through. We want staging before production, so drag it up.',
    ordered: 'The features page shows its columns in the same order.',
    edit: 'Choose an environment to change its name or its policy.',
    remove: 'Or delete it. For this one you see a strong warning, as applications using it would stop getting features.',
    keep: 'We still need production, so we keep it.',
    create: 'To add an environment, choose new environment, and give it a name.',
    policy: 'Then pick a policy. It says how new features start here. This one starts them locked.',
    save: 'Create the environment, and it is added to the end of the list.',
  },
  prepare: async (world, ui) => {
    await world.portfolio(portfolio, portfolios.operations.description);
    await world.application(application, 'Conductores, rutas y horarios',
      { portfolio, environments: ['development', 'test', 'production', 'staging'], policies: { development: 'dev', test: 'test', staging: 'test' } });
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolio);
    await ui.click(ui.menu('Environments'));
    await ui.choose(ui.id('application-selector'), application);
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    const row = (name: string) => ui.id(`environment-open-${name}`);
    const press = async (what: Locator) => {
      await ui.scrollTo(what);
      await ui.click(what);
    };
    await say('why');
    await say('order', async () => {
      await ui.drag(row('staging'), row('production'));
      await expect.poll(async () => (await row('staging').boundingBox())!.y < (await row('production').boundingBox())!.y).toBe(true);
    });
    await say('ordered', () => ui.settled());
    await shot('fh_env_order', { pageOnly: true, bottom: 760 });
    await say('edit', () => ui.click(row('production')));
    await say('remove', () => press(ui.id('environment-delete')));
    await say('keep', () => press(ui.button('Keep it')));
    await say('create', async () => {
      await ui.click(ui.id('environment-create'));
      await ui.type(ui.field('Environment name'), 'customer demo');
    });
    await say('policy', () => press(ui.id('environment-policy-choice-test')));
    await say('save', async () => {
      await press(ui.id('environment-save'));
      await expect(row('customer demo')).toBeVisible();
    });
  },
});
