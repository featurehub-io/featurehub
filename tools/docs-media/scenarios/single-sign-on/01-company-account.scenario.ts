import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const application = 'Meine Reisen';

scenario({
  id: 'single-sign-on/01-company-account',
  title: 'Sign in with your company\'s account',
  signOn: {},
  narration: {
    why: 'Most companies already have accounts for everybody who works there. FeatureHub can use them, so nobody needs yet another password.',
    button: 'The sign-in page then has a button for them. This company uses Keycloak. It could also be Google, GitHub, Microsoft, or another provider.',
    company: 'The button takes Katharina to the company\'s own sign-in page. FeatureHub never sees the password that is typed here.',
    back: 'She is back in FeatureHub, and signed in.',
    same: 'She used to sign in here with a password. FeatureHub knows her by her email address, so she still has everything she had.',
    again: 'The company remembers her, too. When she signs in again, one click is enough.',
  },
  prepare: async (world, ui) => {
    const portfolio = await world.portfolio(firstPortfolio);
    const trips = await world.application(application, 'Alle Reisen an einem Ort');
    await world.feature(trips, { key: 'OFFLINE_TICKETS', name: 'Tickets ohne Internet', values: { development: true, test: true } });
    await world.feature(trips, { key: 'TRIP_SHARING', name: 'Reisen teilen', values: { development: true } });
    const developers = await world.group(portfolio, 'Developers');
    await world.groupPermissions(portfolio, developers, trips, ['FEATURE_EDIT'], { development: ['CHANGE_VALUE'], test: ['CHANGE_VALUE'], production: ['READ'] });
    await world.person(people.developer, [developers]);
    await ui.page.goto('/?accessibility=on');
    await ui.button('Sign in with Keycloak').waitFor({ timeout: 45_000 });
  },
  play: async ({ ui, say, shot }) => {
    const keycloak = ui.button('Sign in with Keycloak');
    await say('why');
    await say('button');
    await shot('sso-sign-in', { around: [keycloak, ui.button('Sign in')], margin: 150, bottom: 550 });
    await say('company', async () => {
      await ui.click(keycloak);
      await ui.signInAtCompany(people.developer);
    });
    await say('back', () => ui.finishSignInAtCompany());
    await say('same', () => ui.openFeatures(application));
    await say('again', async () => {
      await ui.signOut();
      await ui.click(keycloak);
      await ui.signedIn();
    });
  },
});
