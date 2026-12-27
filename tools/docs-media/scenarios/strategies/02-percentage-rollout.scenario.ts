import { scenario } from '../../src/scenario';
import { people } from '../../src/world';

const key = 'EXPRESS_CHECKOUT';
const strategy = 'First travellers';

scenario({
  id: 'strategies/02-percentage-rollout',
  title: 'Roll a feature out to a percentage of people',
  narration: {
    why: 'A new checkout is a big change. Rather than give it to everyone at once, let\'s start with one in ten.',
    open: 'Open the value in production, and add a rollout strategy.',
    percentage: 'This time there is no rule. We add a percentage, and enter 10.',
    add: 'Add it, and turn the feature on for that 10 percent.',
    same: 'FeatureHub decides by each person\'s user key, so the same people keep the new checkout every time they come back.',
    save: 'Save it, and watch how it goes.',
    edit: 'All is well? Open the value again, and edit the strategy.',
    more: 'Raise it to 50 percent. Those who already had the new checkout keep it, and more people join them.',
    done: 'If something is wrong, turn it off here, and nobody has it. There is nothing to deploy.',
  },
  prepare: async (world, ui) => {
    const application = await world.application('Site de réservation', 'Vols, hôtels et séjours pour nos voyageurs en Europe');
    await world.feature(application, { key, name: 'Paiement express', values: { development: true, test: true, production: false } });
    await world.feature(application, { key: 'APPLE_PAY', name: 'Apple Pay', values: { development: true, test: true, production: true } });
    await ui.signIn(people.administrator);
    await ui.openFeatures(application.name);
  },
  play: async ({ ui, say, shot }) => {
    await say('why');
    await say('open', async () => {
      await ui.openValue(key, 'production');
      await ui.click(ui.button('Add rollout strategy'));
      await ui.type(ui.field('Split strategy name'), strategy);
    });
    await say('percentage', async () => {
      await ui.click(ui.button('+ PERCENTAGE'));
      await ui.typePercentage('10');
    });
    await shot('fh_percentage_rollout', {
      around: ui.strategyDialog('Add rollout strategy targeting rules', ui.button('Add')), margin: 26,
    });
    await say('add', async () => {
      await ui.click(ui.button('Add'));
      await ui.serve(strategy, 'On');
    });
    await say('same');
    await say('save', () => ui.saveValue());
    await say('edit', async () => {
      await ui.openValue(key, 'production');
      await ui.click(ui.button(`Edit ${strategy}`));
    });
    await say('more', async () => {
      await ui.typePercentage('50');
      await ui.click(ui.button('Update'));
      await ui.saveValue();
    });
    await say('done', () => ui.showStrategies());
  },
});
