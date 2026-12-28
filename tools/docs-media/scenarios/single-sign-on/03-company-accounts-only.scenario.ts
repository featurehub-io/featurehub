import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

scenario({
  id: 'single-sign-on/03-company-accounts-only',
  title: 'Use only your company\'s accounts',
  signOn: {},
  narration: {
    why: 'FeatureHub can do without passwords of its own. One setting turns them off, so that everybody has to use their company account.',
    straight: 'FeatureHub then has no sign-in page. Opening it takes you straight to the company\'s, which is where we are now.',
    back: 'Once you have signed in there, FeatureHub opens.',
    add: 'You can still add people before they sign in for the first time, so that they are in the right groups from the start. Enter their email address, and choose a portfolio, and a group in it.',
    ready: 'There is no registration link to send them. They can sign in straight away.',
    remembered: 'And whoever has already signed in at the company today just opens FeatureHub, and is in.',
  },
  prepare: async (world, ui, signOn) => {
    // it is set up with a password, as the administrator can't be somebody with only a company account
    const application = await world.application('Lounge-Zugang', 'Zugang zu den Lounges');
    await world.feature(application, { key: 'GUEST_ACCESS', name: 'Begleitpersonen', values: { development: true } });
    await signOn.restart({ 'auth.disable-login': 'true' });
    await ui.page.goto('/?accessibility=on');
    await ui.field('Username or email').waitFor({ timeout: 45_000 });
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('straight', () => ui.signInAtCompany(people.administrator));
    await say('back', () => ui.finishSignInAtCompany());
    await say('add', async () => {
      await ui.click(ui.menu('Users'));
      await ui.click(ui.button('Create new user'));
      await ui.type(ui.field('Email address'), people.teamLead.email);
      await ui.pick(ui.button('Select portfolio'), firstPortfolio);
      await ui.pick(ui.button('Select group'), `${firstPortfolio} Administrators`);
    });
    await say('ready', async () => {
      await ui.click(ui.button('Create'));
      await expect(ui.page.getByRole('group', { name: /^User created!/ })).toBeVisible();
    });
    await shot('sso-user-created', { pageOnly: true, bottom: 360 });
    await say('remembered', async () => {
      // as if in the morning: the company still knows them, and FeatureHub doesn't
      await ui.page.context().clearCookies({ name: 'bearer-token' });
      await ui.page.goto('/?accessibility=on');
      await ui.signedIn();
    });
  },
});
