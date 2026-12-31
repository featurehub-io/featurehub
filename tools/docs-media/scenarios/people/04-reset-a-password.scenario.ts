import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const { email } = people.returning;
const temporary = 'Welcome-Back-2027';
const chosen = 'Fjordkryssning-2027';

scenario({
  id: 'people/04-reset-a-password',
  title: 'Help somebody who forgot their password',
  narration: {
    why: 'Henrik is back from a long holiday, and has forgotten his password.',
    link: 'The link on the sign-in page tells him what to do: ask an administrator.',
    find: 'So Amelia, who is one, signs in. She finds him on the users page, and edits him.',
    reset: 'She chooses to reset his password, types a temporary one, and types it again, to be sure it is right.',
    save: 'She saves it, and tells Henrik the temporary password herself, as FeatureHub sends no emails.',
    signIn: 'Henrik signs in with it.',
    change: 'Straight away, FeatureHub asks him for a new password. He chooses one of his own, and types it twice. From now on, only he knows it.',
    done: 'And he is back at work. Resetting a password also ends the access tokens he had made.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio('Customer Experience');
    await world.person(people.returning, [await world.group({ id }, 'Designers')]);
    await ui.page.goto('/?accessibility=on');
    await ui.button('Forgot password?').waitFor({ timeout: 45_000 });
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('link', async () => {
      await ui.click(ui.button('Forgot password?'));
      await expect(ui.button('Back to sign in')).toBeVisible();
    });
    await shot('fh-forgot-password', { around: [ui.page.getByRole('img', { name: /^Forgot your password/ }), ui.button('Back to sign in')], margin: 60 });
    await say('find', async () => {
      await ui.click(ui.button('Back to sign in'));
      await ui.signInHere(people.administrator);
      await ui.click(ui.menu('Users'));
      await ui.type(ui.field('Search by name or email'), 'Henrik');
      await expect(ui.page.getByText('1–1 of 1')).toBeVisible();
      // the row, as what is in it is sometimes missing from the accessibility tree after a search
      await ui.click(ui.page.getByRole('row').last());
      await ui.click(ui.id('person-edit'));
    });
    await say('reset', async () => {
      await ui.click(ui.button('Reset password'));
      await ui.type(ui.field(/^New password/), temporary);
      await ui.type(ui.field('Confirm new password'), temporary);
    });
    await shot('fh-reset-password', {
      around: [ui.dialog().getByText('Reset password', { exact: true }), ui.field('Confirm new password'), ui.button('Save')], margin: 26,
    });
    await say('save', async () => {
      await ui.click(ui.button('Save'));
      await expect(ui.field('Confirm new password')).toHaveCount(0);
      await ui.signOut();
    });
    await say('signIn', async () => {
      await ui.type(ui.field('Email address'), email);
      await ui.type(ui.field('Password'), temporary);
      await ui.click(ui.button('Sign in'));
    });
    await say('change', async () => {
      const confirm = ui.field(/^Confirm/i);
      await expect(confirm).toBeVisible();
      await ui.type(ui.field(/^(New )?Password/i), chosen);
      await ui.type(confirm, chosen);
      await ui.click(ui.button('Save'));
      await expect(ui.id('profile-menu')).toBeVisible();
    });
    await say('done');
  },
});
