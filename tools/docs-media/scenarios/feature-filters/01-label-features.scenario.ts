import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const { name: portfolio, description } = portfolios.loyalty;

scenario({
  id: 'feature-filters/01-label-features',
  title: 'Label features to find them again',
  narration: {
    why: 'As the number of features grows, feature filters help you to keep an overview. They work like labels.',
    page: 'You make them for a whole portfolio, on the feature filters page. Create one.',
    name: 'We call it mobile, for everything our mobile app uses.',
    done: 'The table shows which features and service accounts use each filter.',
    edit: 'To label a feature, edit it in the features console, and choose its filters.',
    save: 'Then save it.',
    use: 'Now open the filters menu, and choose mobile. You see only the features that have it.',
  },
  prepare: async (world, ui) => {
    const { id } = await world.portfolio(portfolio, description);
    const web = await world.featureFilter({ id }, 'website', 'Fonctions du site web');
    const application = await world.application('Carte de fidélité', 'La carte de fidélité dans l’application et sur le web', { portfolio });
    const values = { development: true, test: true };
    await world.feature(application, { key: 'DIGITAL_CARD', name: 'Carte numérique', values });
    await world.feature(application, { key: 'POINTS_HISTORY', name: 'Historique des points', values, filters: [web] });
    await world.feature(application, { key: 'REFER_A_FRIEND', name: 'Parrainage', values, filters: [web] });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name, portfolio);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await shot('ff-menu', { around: [ui.menu('Applications'), ui.menu('Environment policies')], margin: 6 });
    await say('page', async () => {
      await ui.click(ui.menu('Feature Filters'));
      await ui.click(ui.button('Create New Feature Filter'));
    });
    await say('name', async () => {
      await ui.type(ui.field('Filter name'), 'mobile');
      await ui.type(ui.field('Filter description'), 'Fonctions de l’application mobile');
      await ui.click(ui.button('Create'));
    });
    await say('done', () => ui.settled());
    await shot('ff-landing', { pageOnly: true, bottom: 460 });
    await say('edit', async () => {
      await ui.click(ui.menu('Features'));
      await ui.settled();
      await ui.featureMenu('Carte numérique', 'Edit details');
      await ui.click(ui.page.getByRole('checkbox', { name: 'mobile' }).or(ui.button('mobile')).first());
    });
    await shot('ff-feature-edit', {
      around: [ui.page.getByText('Edit feature', { exact: true }).last(), ui.field('Feature name'), ui.button('Update')], margin: 26,
    });
    await say('save', () => ui.click(ui.button('Update')));
    await say('use', async () => {
      await ui.settled();
      await ui.click(ui.button(/^Filters( \d+)?$/));
      await ui.click(ui.page.getByRole('checkbox', { name: 'mobile' }));
      await expect(ui.page.getByText('Showing 1–1 of 1 feature')).toBeVisible();
    });
    await shot('ff-dashboard-filter', { pageOnly: true, bottom: 560 });
  },
});
