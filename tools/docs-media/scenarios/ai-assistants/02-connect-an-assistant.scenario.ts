import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { Assistant } from '../../src/assistant';
import { Application, firstPortfolio, people } from '../../src/world';

const assistant = new Assistant('Travel Desk Assistant');
let application: Application;
let signIn = '';

scenario({
  id: 'ai-assistants/02-connect-an-assistant',
  title: 'Connect an AI assistant and let it change a feature',
  narration: {
    address: 'Mateo wants to ask his AI assistant about our features. He gives it this address, which is on the AI assistants page.',
    signIn: 'His assistant then opens his browser. He signs in to FeatureHub.',
    allow: 'FeatureHub says which assistant is asking. He lets it read, and make changes, and allows it.',
    connected: 'That is all. His assistant is connected.',
    ask: 'He asks it to turn on the free seat selection, in test. In FeatureHub, it is on.',
    history: 'The history shows that it was changed, under his name.',
    end: 'When he no longer needs the assistant, he disconnects it here. It is refused from then on.',
  },
  prepare: async (world, ui) => {
    await world.settings({ 'mcp.access': 'EVERYONE' });
    const portfolio = await world.portfolio(firstPortfolio);
    application = await world.application('Reservas de vuelos', 'Asientos, equipaje y tarjetas de embarque');
    await world.feature(application, { key: 'FREE_SEAT_SELECTION', name: 'Selección de asiento gratuita', values: { development: true, test: false } });
    const group = await world.group(portfolio, 'Flight product owners');
    await world.groupPermissions(portfolio, group, application, ['FEATURE_EDIT'],
      { development: ['READ', 'CHANGE_VALUE'], test: ['READ', 'CHANGE_VALUE'], production: ['READ'] });
    await world.person(people.product, [group]);
    signIn = await assistant.start();
    await ui.signIn(people.product);
    await ui.profile('AI assistants');
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    const { page } = ui;
    await say('address', () => ui.settled());
    await say('signIn', async () => {
      await page.goto(signIn);
      await ui.type(page.getByLabel('Email'), people.product.email);
      await ui.type(page.getByLabel('Password'), people.product.password);
      await ui.click(ui.button('Sign in'));
    });
    await say('allow', async () => {
      await ui.click(page.getByLabel('Read and change'));
      await shot('mcp-allow', { around: [page.locator('main')], margin: 26 });
      await ui.click(ui.button('Allow'));
    });
    await say('connected', async () => {
      await expect(page.getByRole('heading', { name: `${assistant.name} is connected` })).toBeVisible();
      await assistant.connect();
    });
    const environmentId = application.environments.test;
    const { value } = await assistant.use('get_feature_value', { environmentId, key: 'FREE_SEAT_SELECTION' });
    await assistant.use('set_feature_value', { environmentId, key: 'FREE_SEAT_SELECTION', version: value?.version ?? 0, value: true });
    await say('ask', async () => {
      await ui.open();
      await ui.openFeatures(application.name);
      await expect(ui.value('FREE_SEAT_SELECTION', 'test')).toHaveAccessibleName(/ON/);
    });
    await say('history', async () => {
      await ui.openValue('FREE_SEAT_SELECTION', 'test');
      await ui.click(ui.button('Show history'));
      await ui.scrollTo(page.getByText(new RegExp(people.product.name)).last());
    });
    await say('end', async () => {
      await ui.profile('AI assistants');
      await ui.click(ui.button(`Disconnect ${assistant.name}?`).first());
      await ui.click(ui.id('mcp-disconnect-confirm'));
      await expect(page.getByText(/Ended .*: disconnected/).first()).toBeVisible();
    });
    await assistant.stop();
  },
});
