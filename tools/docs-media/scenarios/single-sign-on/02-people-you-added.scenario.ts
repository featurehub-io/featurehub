import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const { email } = people.newcomer;
const group = 'Équipe produit';

scenario({
  id: 'single-sign-on/02-people-you-added',
  title: 'Let in only the people you have added',
  signOn: { 'auth.userMustBeCreatedFirst': 'true' },
  narration: {
    why: 'Usually, everybody with a company account can sign in to FeatureHub. Here, a setting allows only people who have been added.',
    refused: 'Chloé has a company account, but nobody has added her yet. This is what happens when she tries to sign in with it.',
    page: 'So she isn\'t let in, and is asked to contact an administrator.',
    administrator: 'So she asks Amelia, who is an administrator. Amelia signs in, opens the users page, and creates a new user.',
    details: 'She enters the email address of Chloé\'s company account, and puts her in a group, which decides what she may see and do.',
    link: 'The registration link is only for people who want a password. Chloé doesn\'t need it.',
    done: 'Now, Chloé can sign in with her company account.',
  },
  prepare: async (world, ui) => {
    const portfolio = await world.portfolio(firstPortfolio);
    const application = await world.application('Voyages en groupe', 'Réservations pour les groupes');
    await world.feature(application, { key: 'GROUP_DISCOUNT', name: 'Remise pour les groupes', values: { development: true } });
    const members = await world.group(portfolio, group);
    await world.groupPermissions(portfolio, members, application, [], { development: ['READ'], test: ['READ'], production: ['READ'] });
    await ui.page.goto('/?accessibility=on');
    await ui.button('Sign in with Keycloak').waitFor({ timeout: 45_000 });
  },
  play: async ({ ui, say, shot }) => {
    const keycloak = ui.button('Sign in with Keycloak');
    const refused = ui.page.getByText(/not authori[sz]ed/i);
    await say('why');
    await say('refused', async () => {
      await ui.click(keycloak);
      await ui.signInAtCompany(people.newcomer);
    });
    await say('page', async () => {
      await ui.click(ui.button('Sign In'));
      await expect(refused.first()).toBeVisible({ timeout: 45_000 });
      await ui.settled();
    });
    await shot('sso-not-added', { around: [refused.first()], margin: 130 });
    await say('administrator', async () => {
      await ui.signIn(people.administrator);
      await ui.click(ui.menu('Users'));
      await ui.click(ui.button('Create new user'));
    });
    await say('details', async () => {
      await ui.type(ui.field('Email address'), email);
      await ui.pick(ui.button('Select portfolio'), firstPortfolio);
      await ui.pick(ui.button('Select group'), group);
    });
    await say('link', async () => {
      await ui.click(ui.button('Create'));
      await expect(ui.page.getByRole('group', { name: /^User created!/ })).toBeVisible();
    });
    await say('done', async () => {
      await ui.signOut();
      await ui.click(keycloak);
      await ui.signedIn();
    });
  },
});
