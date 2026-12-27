import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { company, firstPortfolio, people } from '../../src/world';

const { name, email, password } = people.administrator;

scenario({
  id: 'getting-started/01-first-run',
  title: 'Set up FeatureHub for the first time',
  fromEmpty: true,
  narration: {
    welcome: 'This is a brand new FeatureHub. The first person to open it sets it up.',
    you: 'Enter your name, and the email address you want to sign in with.',
    password: 'Choose a strong password, and type it again, to make sure there are no mistakes in it.',
    administrator: 'You will be the first administrator, and can invite everybody else later.',
    organization: 'Next, enter the name of your organization, and a name for your first portfolio.',
    portfolio: 'A portfolio is a group of applications that belong together, such as those of one department.',
    ready: 'That is all it takes. FeatureHub is ready to use.',
    next: 'It opens a checklist, to guide you from here to your first feature.',
  },
  prepare: async (_, ui) => {
    await ui.page.goto('/?accessibility=on');
    await ui.field('Name').waitFor({ timeout: 45_000 });
  },
  play: async ({ ui, say }) => {
    await say('welcome');
    await say('you', async () => {
      await ui.type(ui.field('Name'), name);
      await ui.type(ui.field('Email'), email);
    });
    await say('password', async () => {
      await ui.type(ui.field(/^Password/), password);
      await ui.type(ui.field('Confirm password'), password);
    });
    await say('administrator');
    await ui.click(ui.button('Next'));
    await say('organization', async () => {
      await ui.type(ui.field('Organization Name'), company);
      await ui.type(ui.field('Portfolio'), firstPortfolio);
    });
    await say('portfolio');
    await say('ready', async () => {
      await ui.click(ui.button('Submit'));
      await expect(ui.dialog().getByRole('button', { name: 'Next' })).toBeVisible();
    });
    await say('next', async () => {
      await ui.click(ui.button('Next'));
      await expect(ui.id('setup-step-application')).toBeVisible();
      await ui.settled();
    });
  },
});
