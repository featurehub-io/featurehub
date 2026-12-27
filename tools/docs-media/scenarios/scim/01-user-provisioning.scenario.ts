import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { Directory } from '../../src/directory';
import { firstPortfolio, people } from '../../src/world';

const department = 'Reisebüro Team';
const group = 'Travel agents';

scenario({
  id: 'scim/01-user-provisioning',
  title: 'Let your identity provider manage who may sign in',
  narration: {
    why: 'When somebody joins or leaves, your identity provider can tell FeatureHub, using SCIM. '
      + 'The settings are on the user provisioning page.',
    on: 'First, turn SCIM on, and save.',
    token: 'Then create a token, which lets your identity provider talk to FeatureHub. Name it, so you know later what it is for.',
    give: 'Give your identity provider this token, and the address below it. The token is only shown once.',
    push: 'Your identity provider now adds the people you assign to FeatureHub, and their groups. Here is the first one.',
    map: 'By itself, it gives no access. Map it to one of FeatureHub\'s groups.',
    done: 'Its members are now in that group, for as long as your identity provider keeps them in theirs.',
  },
  prepare: async (world, ui) => {
    await world.settings({ 'site.url': 'https://featurehub.example.com', 'scim.enabled': false });
    await world.group(await world.portfolio(firstPortfolio), group);
    await ui.signIn(people.administrator);
    await ui.click(ui.menu('User provisioning'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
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
      await ui.type(ui.id('scim-token-name'), 'Entra ID', { x: 60, y: 24 });
      await ui.click(ui.id('scim-token-create-confirm'));
      await ui.click(ui.button('Copy access token to clipboard'));
      token = await ui.page.evaluate(() => navigator.clipboard.readText());
      expect(token).toMatch(/^fhs_/);
    });
    await say('give');
    await ui.click(ui.id('scim-token-reveal-close'));

    const directory = await Directory.connect(token);
    const members = [
      await directory.person('Nguyễn Minh Anh', 'minh.anh.nguyen@example.com'),
      await directory.person('Lars Johansen', 'lars.johansen@example.com'),
      await directory.person('李雨桐', 'yutong.li@example.com'),
    ];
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
    await say('done', async () => {
      await ui.click(ui.id('scim-mapping-save'));
      await expect(ui.dialog()).toHaveCount(0);
      await ui.settled();
    });
  },
});
