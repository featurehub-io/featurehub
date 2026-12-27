import { expect, Locator } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.finance;

scenario({
  id: 'getting-started/06-environment-policies',
  title: 'Decide how environments behave, with policies',
  narration: {
    why: 'A policy is a set of rules that environments share, so you don\'t have to remember them for each one.',
    start: 'Every portfolio starts with three: dev, test, and production. Each shows what it does, and where it is used.',
    create: 'Let\'s make one for the environments our auditors use. Give it a name, and a colour that stands out.',
    locked: 'New features here start locked, so that nobody changes them by accident.',
    assistants: 'And AI assistants can look, but not change anything.',
    save: 'Create the policy.',
    without: 'Environments that have no policy yet are listed as well. Choose one for them right here.',
    done: 'The audit environment now follows the new rules. A change to the policy applies to every environment that has it.',
  },
  prepare: async (world, ui) => {
    await world.portfolio(portfolio, description);
    await world.application('Payment Gateway', 'Cards, wallets and bank transfers',
      { portfolio, policies: { development: 'dev', test: 'test' } });
    await world.application('Facturation', 'Factures et remboursements', { portfolio, environments: ['audit', 'production'] });
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolio);
    await ui.click(ui.menu('Environment policies'));
    await ui.id('environment-policy-edit-production').waitFor();
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    const press = async (what: Locator) => {
      await ui.scrollTo(what);
      await ui.click(what);
    };
    await say('why');
    await say('start');
    await say('create', async () => {
      await ui.click(ui.id('environment-policy-create'));
      await ui.type(ui.field('Policy name'), 'audit');
      await press(ui.id('environment-policy-colour-VIOLET'));
    });
    await say('locked', () => press(ui.id('environment-policy-locked-true')));
    await say('assistants', () => press(ui.id('environment-policy-ai-false')));
    await say('save', async () => {
      await press(ui.id('environment-policy-save'));
      await expect(ui.id('environment-policy-edit-audit')).toBeVisible();
    });
    const without = ui.id('environment-policy-assign-Facturation-audit');
    await say('without', async () => {
      await ui.scrollTo(without);
      await ui.pick(without, 'audit');
      await expect(without).toHaveCount(0);
    });
    await say('done', () => ui.scrollTo(ui.id('environment-policy-edit-audit')));
    await shot('fh_environment_policies', { pageOnly: true, bottom: 730 });
  },
});
