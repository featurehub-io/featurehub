import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.loyalty;
const { name, email, password } = people.newcomer;
const group = 'Équipe marketing';

scenario({
  id: 'people/01-invite-a-colleague',
  title: 'Invite a colleague',
  narration: {
    why: 'Chloé is joining the team, and needs to see our features. We will invite her.',
    create: 'As an administrator of the organization, open the users page, and add people.',
    email: 'All we need is her email address. You can also paste a whole list of them.',
    group: 'We also put her in a group, which decides what she may see and do. You can do that later, too.',
    link: 'FeatureHub gives you a registration link. It doesn\'t send emails, so copy the link, and send it to her yourself.',
    register: 'This is what Chloé sees when she opens the link in her browser. Her email address is already filled in.',
    details: 'She fills in her name, and chooses a password, which she types twice. FeatureHub tells her how strong it is.',
    done: 'She registers, and she is in, with just the access her group gives her.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio(portfolio, description);
    const application = await world.application('Offres saisonnières', 'Promotions et campagnes', { portfolio });
    await world.feature(application, { key: 'SUMMER_SALE', name: 'Soldes d’été', values: { development: true } });
    const members = await world.group({ id }, group);
    await world.groupPermissions({ id }, members, application, [], { development: ['READ'], test: ['READ'], production: ['READ'] });
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolio);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('create', async () => {
      await ui.click(ui.menu('Users'));
      await ui.click(ui.id('people-create'));
    });
    await say('email', async () => {
      await ui.type(ui.field('Email addresses'), email);
      await ui.page.keyboard.press('Enter');
    });
    await say('group', () => ui.pickGroup(portfolio, group));
    await shot('fh-add-user', { pageOnly: true });
    let link = '';
    await say('link', async () => {
      await ui.scrollTo(ui.id('add-people-submit'));
      await ui.click(ui.id('add-people-submit'));
      await ui.click(ui.id(`add-people-copy-${email}`));
      link = await ui.page.evaluate(() => navigator.clipboard.readText());
      expect(link).toContain('register-url');
    });
    await shot('fh-add-user-link', { pageOnly: true, bottom: 360 });
    await say('register', async () => {
      await ui.signOut();
      await ui.page.goto(`${link}&accessibility=on`);
      await expect(ui.field('Name')).toBeVisible({ timeout: 45_000 });
    });
    await say('details', async () => {
      await ui.type(ui.field('Name'), name);
      await ui.type(ui.field(/^Password/), password);
      await ui.type(ui.field('Confirm Password'), password);
    });
    await shot('fh-register', { around: [ui.page.getByText('Welcome to FeatureHub'), ui.field('Confirm Password'), ui.button('Register')], margin: 60 });
    await say('done', async () => {
      await ui.click(ui.button('Register'));
      await expect(ui.id('profile-menu')).toBeVisible();
      await ui.settled();
    });
  },
});
