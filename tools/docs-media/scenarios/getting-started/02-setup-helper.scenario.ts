import { expect } from '@playwright/test';
import { scenario } from '../../src/scenario';
import { people, portfolios } from '../../src/world';

const application = 'モバイルアプリ';

scenario({
  id: 'getting-started/02-setup-helper',
  title: 'Let the setup helper guide you',
  narration: {
    open: 'If you are not sure what to do next, choose the rocket at the top.',
    steps: 'It lists everything an application needs before its code can use features, and ticks off what is done.',
    go: 'Each step has a link to the right page. The first is to create an application.',
    create: 'Choose create new application, and give it a name.',
    describe: 'A short description tells your colleagues what it is for.',
    done: 'The step is ticked, and so is the environment, because every application starts with one called production.',
    rest: 'The other steps give your team and your code access. Choose one to see what it is for.',
    close: 'Close the helper whenever you like. Your progress is kept.',
  },
  prepare: async (world, ui) => {
    await world.portfolio(portfolios.japan.name, portfolios.japan.description);
    await ui.signIn(people.administrator);
    await ui.openPortfolio(portfolios.japan.name);
    await ui.click(ui.menu('Applications'));
    await ui.settled();
  },
  play: async ({ ui, say, shot }) => {
    await say('open', () => ui.click(ui.id('setup-progress-open')));
    await say('steps', () => expect(ui.id('setup-step-application')).toHaveAccessibleName(/indexed$/));
    await say('go', () => ui.click(ui.button('Go to Applications')));
    await say('create', async () => {
      await ui.click(ui.button('Create new application'));
      await ui.type(ui.field('Application name'), application);
    });
    await say('describe', async () => {
      await ui.type(ui.field('Application description'), '旅行の検索と予約');
      await ui.click(ui.button('Create'));
      await expect(ui.dialog()).toHaveCount(0);
    });
    await say('done', async () => {
      await expect(ui.id('setup-step-application')).toHaveAccessibleName(/complete$/);
      await expect(ui.id('setup-step-environment')).toHaveAccessibleName(/complete$/);
    });
    await shot('fh_progress_helper', { around: [ui.id('setup-progress-close'), ui.id('setup-step-application'), ui.id('setup-step-feature')], margin: 24 });
    await say('rest', async () => {
      await ui.click(ui.id('setup-step-group'));
      await ui.click(ui.id('setup-step-service-account'));
    });
    await say('close', async () => {
      await ui.click(ui.id('setup-progress-close'));
      await expect(ui.id('setup-step-application')).toHaveCount(0);
    });
  },
});
