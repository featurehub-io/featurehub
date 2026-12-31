import { expect } from '@playwright/test';
import { Directory } from '../../src/directory';
import { scenario } from '../../src/scenario';
import { firstPortfolio, people } from '../../src/world';

const application = 'Lounge-Zugang';
const department = 'Reisebüro Team';
const group = 'Travel agents';

scenario({
  id: 'single-sign-on/03-company-accounts-only',
  title: 'Let your company\'s accounts decide who has access',
  signOn: { 'auth.disable-login': 'true' },
  narration: {
    why: 'FeatureHub can do without passwords of its own. One setting turns them off, so that everybody has to use their company account.',
    straight: 'FeatureHub then has no sign-in page. Opening it takes you straight to the company\'s, which is where we are now.',
    back: 'Once you have signed in there, FeatureHub opens.',
    add: 'You can add people before they sign in for the first time, so that they are in the right groups from the start. Enter their email address, and choose their groups.',
    ready: 'There is no registration link to send them. They can sign in straight away.',
    scim: 'But you don\'t have to add everybody by hand. The identity provider, which has the company\'s accounts, can do it for you, using SCIM. '
      + 'The settings are on the user provisioning page.',
    on: 'First, turn SCIM on, and save.',
    token: 'Then create a token, which lets your identity provider talk to FeatureHub. Name it, so you know later what it is for.',
    give: 'Give your identity provider this token, and the address that is on the page. The token is only shown once.',
    push: 'Your identity provider now adds the people you assign to FeatureHub, and their groups. Here is the first group.',
    map: 'By itself, it gives no access. Map it to one of FeatureHub\'s groups.',
    mapped: 'Its members are now in that group, for as long as your identity provider keeps them in theirs.',
    member: 'Somchai is one of them, and signs in for the first time.',
    done: 'Nobody had to add him here, and the features of his team are ready for him. When he leaves the company, his access ends, too.',
  },
  prepare: async (world, ui) => {
    // the first person to sign in is the administrator
    await ui.setUpAtCompany(people.administrator);
    await world.useSessionOf(ui.page);
    const portfolio = await world.portfolio(firstPortfolio);
    const lounges = await world.application(application, 'Zugang zu den Lounges');
    await world.feature(lounges, { key: 'GUEST_ACCESS', name: 'Begleitpersonen', values: { development: true } });
    await world.feature(lounges, { key: 'DAY_PASSES', name: 'Tageskarten', values: { development: true, test: true } });
    await world.groupPermissions(portfolio, await world.group(portfolio, group), lounges, [],
      { development: ['READ'], test: ['READ'], production: ['READ'] });
    await world.settings({ 'site.url': 'https://featurehub.example.com', 'scim.enabled': false });
    // as if in a new browser
    await ui.page.context().clearCookies();
    await ui.page.goto('/?accessibility=on');
    await ui.field('Username or email').waitFor({ timeout: 45_000 });
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('straight', () => ui.signInAtCompany(people.administrator));
    await say('back', () => ui.finishSignInAtCompany());
    await say('add', async () => {
      await ui.click(ui.menu('Users'));
      await ui.click(ui.id('people-create'));
      await ui.type(ui.field('Email addresses'), people.teamLead.email);
      await ui.page.keyboard.press('Enter');
      await ui.pickGroup(firstPortfolio, `${firstPortfolio} Administrators`);
    });
    await say('ready', async () => {
      await ui.scrollTo(ui.id('add-people-submit'));
      await ui.click(ui.id('add-people-submit'));
      await expect(ui.id('add-people-finish')).toBeVisible();
    });
    await shot('sso-user-created', { pageOnly: true, bottom: 360 });

    await say('scim', async () => {
      await ui.click(ui.menu('User provisioning'));
      await ui.settled();
    });
    await say('on', async () => {
      await ui.click(ui.id('scim-enabled'));
      await ui.click(ui.id('scim-settings-save'));
      await expect(ui.page.getByText('User provisioning (SCIM) was successfully updated').first()).toBeVisible();
    });
    await shot('scim-settings', { pageOnly: true });
    let token = '';
    await say('token', async () => {
      await ui.scrollTo(ui.id('scim-token-create'));
      await ui.click(ui.id('scim-token-create'));
      await ui.type(ui.id('scim-token-name'), 'Company accounts', { x: 60, y: 24 });
      await ui.click(ui.id('scim-token-create-confirm'));
      await ui.click(ui.button('Copy access token to clipboard'));
      token = await ui.page.evaluate(() => navigator.clipboard.readText());
      expect(token).toMatch(/^fhs_/);
    });
    await say('give');
    await ui.click(ui.id('scim-token-reveal-close'));

    const directory = await Directory.connect(token);
    const members: string[] = [];
    for (const person of [people.support, people.tester, people.marketing]) members.push(await directory.person(person.name, person.email));
    await directory.group(department, members);
    await directory.dispose();

    const map = ui.id(`scim-directory-group-map-${department}`);
    await say('push', async () => {
      await ui.scrollTo(ui.id('scim-directory-groups-refresh'));
      await ui.click(ui.id('scim-directory-groups-refresh'));
      await ui.scrollTo(map);
    });
    const choice = ui.id(`scim-mapping-${firstPortfolio}-${group}`);
    await say('map', async () => {
      await ui.click(map);
      await ui.type(ui.id('scim-mapping-filter'), 'Travel');
      await ui.click(choice);
      await expect(choice).toBeChecked();
    });
    await shot('scim-map-group', {
      around: [ui.page.getByText(`Map ${department} to FeatureHub groups`), ui.id('scim-mapping-filter'), ui.id('scim-mapping-save')], margin: 26,
    });
    await say('mapped', async () => {
      await ui.click(ui.id('scim-mapping-save'));
      await expect(ui.dialog()).toHaveCount(0);
      await ui.settled();
    });

    // as if in Somchai's own browser
    await ui.page.context().clearCookies();
    await ui.page.goto('/?accessibility=on');
    await say('member', () => ui.signInAtCompany(people.support));
    await ui.finishSignInAtCompany();
    await say('done', () => ui.openFeatures(application));
  },
});
