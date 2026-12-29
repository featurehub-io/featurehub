import { expect, Locator, Page, test } from '@playwright/test';
import { MrApi, Seeded, uniqueSuffix } from './support/mr';
import { idle, menuOption, pickFromMenu, selectPortfolio, signIn, typeInto } from './support/admin';

/**
 * The strategy editor, as a screen reader and these tests use it: each control's element is where the control is
 * drawn, and what is typed can be read. Seeded through the MR API; shown in the portfolio strategy editor, which is the
 * same editor as a feature value's.
 */

let mr: MrApi;
let seeded: Seeded;

test.beforeAll(async ({ baseURL }) => {
  mr = await MrApi.connect(baseURL!);
  seeded = await mr.seedApplicationWithServiceAccount();
});

test.afterAll(async () => {
  await mr?.dispose();
});

test.beforeEach(async ({ page }) => {
  await signIn(page);
  await selectPortfolio(page, seeded.portfolio.name);
  await menuOption(page, 'portfolioStrategies').click();
  await page.getByRole('button', { name: 'Create new strategy' }).click();
  await typeInto(page, page.getByRole('textbox', { name: 'Split strategy name' }), `Kwong pastry ${uniqueSuffix()}`);
  await idle(page);
});

test('activating the middle of the percentage field edits it, and the button beside it removes it', async ({ page }) => {
  await page.getByRole('button', { name: '+ Percentage' }).click();
  const percentage = page.getByRole('textbox', { name: 'Percentage value' });
  const remove = page.getByRole('button', { name: 'Remove percentage' });
  await expect(remove).toBeVisible();

  const field = (await percentage.boundingBox())!;
  const button = (await remove.boundingBox())!;
  // the browser gives an input a few pixels of border and padding more than the field is drawn with
  expect(field.x + field.width, 'the field ends before the button that removes it')
    .toBeLessThan(button.x + button.width / 2);

  await typeInto(page, percentage, '20');
  await expect(percentage).toBeVisible();
  await expect(percentage).toHaveValue('20');

  await remove.click();
  await expect(percentage).toHaveCount(0);
});

test('activating the middle of a custom rule\'s key edits it, and it has room for an ordinary key', async ({ page }) => {
  await page.getByRole('button', { name: '+ CUSTOM' }).click();
  const key = page.getByRole('textbox', { name: 'Custom key' });
  const type = page.getByRole('button', { name: 'Select value type' }).first();
  await expect(type).toBeVisible();

  const field = (await key.boundingBox())!;
  expect(field.width).toBeGreaterThanOrEqual(200);
  const next = (await type.boundingBox())!;
  expect(field.x + field.width, 'the field ends before the type of the value')
    .toBeLessThan(next.x + next.width / 2);

  await typeInto(page, key, 'membership-level');
  await expect(key).toHaveValue('membership-level');
});

test.describe('a custom key', () => {
  const well = { country: 'Country', version: 'Version' };
  const key = (page: Page) => page.getByRole('textbox', { name: 'Custom key' });
  const save = (page: Page) => page.getByRole('button', { name: 'Add', exact: true }).last();

  /** Types [text] as a person does, with the page drawn between the keys. */
  async function typeKey(page: Page, text: string) {
    await page.getByRole('button', { name: '+ CUSTOM' }).click();
    await key(page).click();
    await page.waitForTimeout(100);
    await key(page).pressSequentially(text, { delay: 120 });
  }

  /** Clicks [what] as a person does, who holds the button down for a moment. */
  async function press(page: Page, what: Locator) {
    const box = (await what.boundingBox())!;
    await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
    await page.mouse.down();
    await page.waitForTimeout(90);
    await page.mouse.up();
  }

  async function savedRules(name: string) {
    let found;
    await expect.poll(async () => {
      found = (await mr.portfolioStrategies(seeded.portfolio.id)).find(s => s.strategy.name === name);
      return found !== undefined;
    }, { message: `${name} is saved` }).toBe(true);
    return found!.strategy.attributes;
  }

  test('that starts with a well-known name can be typed', async ({ page }) => {
    await typeKey(page, 'country_code');
    await expect(key(page)).toHaveValue('country_code');

    const name = await page.getByRole('textbox', { name: 'Split strategy name' }).inputValue();
    await pickFromMenu(page, page.getByRole('button', { name: 'Select value type' }), 'string');
    await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'equals');
    await typeInto(page, page.getByRole('textbox', { name: 'Custom value(s)' }), 'tofu');
    await page.getByRole('button', { name: 'Add', exact: true }).first().click();
    await expect(page.getByRole('checkbox', { name: 'tofu' })).toBeVisible();
    await save(page).click();
    expect(await savedRules(name)).toEqual([expect.objectContaining({
      fieldName: 'country_code', type: 'STRING', conditional: 'EQUALS', values: ['tofu'],
    })]);
  });

  test('that is a well-known name is that rule once they leave the field', async ({ page }) => {
    await typeKey(page, 'country');
    await expect(key(page)).toHaveValue('country');
    const name = await page.getByRole('textbox', { name: 'Split strategy name' }).inputValue();
    const type = (await page.getByRole('button', { name: 'Select value type' }).first().boundingBox())!;

    await press(page, page.getByRole('button', { name: 'Select value type' }).first());
    await expect(key(page)).toHaveCount(0);
    await expect(page.getByText(well.country, { exact: true })).toBeVisible();
    await expect(page.getByRole('menuitem')).toHaveCount(0);
    const fixed = (await page.getByRole('button', { name: 'string', exact: true }).first().boundingBox())!;
    expect(fixed, 'the type is where it was').toEqual(type);

    await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'equals');
    await pickFromMenu(page, page.getByRole('button', { name: 'Select Country' }), 'Thailand');
    await press(page, save(page));
    expect(await savedRules(name)).toEqual([expect.objectContaining({
      fieldName: 'country', type: 'STRING', conditional: 'EQUALS', values: ['thailand'],
    })]);
  });

  for (const leave of ['Enter', 'Tab']) {
    test(`that is a well-known name is that rule after ${leave}, which goes to its condition`, async ({ page }) => {
      await typeKey(page, 'version');
      await page.keyboard.press(leave);
      await expect(page.getByText(well.version, { exact: true })).toBeVisible();
      await expect(page.getByRole('menuitem'), 'the key pressed opens no menu').toHaveCount(0);

      await page.keyboard.press('Space');
      await expect(page.getByRole('menuitem', { name: 'less', exact: true })
        .or(page.getByRole('button', { name: 'less', exact: true })).first()).toBeVisible();
    });
  }

  for (const [what, becomes] of [['becomes a well-known name', 'country'], ['stays one', 'market_code']]) {
    test(`that ${what} is saved with a value that was typed but not added`, async ({ page }) => {
      const name = await page.getByRole('textbox', { name: 'Split strategy name' }).inputValue();
      await typeKey(page, 'market');
      await pickFromMenu(page, page.getByRole('button', { name: 'Select value type' }), 'string');
      await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'equals');
      const value = page.getByRole('textbox', { name: 'Custom value(s)' });
      await typeInto(page, value, 'thailand');
      await page.getByRole('button', { name: 'Add', exact: true }).first().click();
      await expect(page.getByRole('checkbox', { name: 'thailand' })).toBeVisible();
      await typeInto(page, value, 'vietnam');
      await expect(value).toHaveValue('vietnam');

      await typeInto(page, key(page), becomes);
      await expect(key(page)).toHaveValue(becomes);
      await press(page, save(page));
      expect(await savedRules(name)).toEqual([expect.objectContaining({
        fieldName: becomes, type: 'STRING', conditional: 'EQUALS', values: ['thailand', 'vietnam'],
      })]);
    });
  }

  test('whose type changes keeps showing its values, and is saved with those shown', async ({ page }) => {
    const name = await page.getByRole('textbox', { name: 'Split strategy name' }).inputValue();
    await typeKey(page, 'spend');
    await pickFromMenu(page, page.getByRole('button', { name: 'Select value type' }), 'number');
    await typeInto(page, page.getByRole('textbox', { name: 'Number(s)' }), '5.5');
    await page.getByRole('button', { name: 'Add', exact: true }).first().click();
    const value = page.getByRole('checkbox', { name: '5.5' });
    await expect(value).toBeVisible();

    await pickFromMenu(page, page.getByRole('button', { name: 'number', exact: true }), 'boolean');
    await expect(value).toBeVisible();
    await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'equals');
    await save(page).click();
    await expect(page.getByText("This rule has a value that isn't in its list").first()).toBeVisible();

    await pickFromMenu(page, page.getByRole('button', { name: 'boolean', exact: true }), 'string');
    await expect(value).toBeVisible();
    await pickFromMenu(page, page.getByRole('button', { name: 'Select condition' }), 'equals');
    await save(page).click();
    expect(await savedRules(name)).toEqual([expect.objectContaining({
      fieldName: 'spend', type: 'STRING', conditional: 'EQUALS', values: ['5.5'],
    })]);
  });

  test('that is a well-known name can be left by clicking any other control', async ({ page }) => {
    await typeKey(page, 'country');
    await press(page, page.getByRole('button', { name: '+ DEVICE' }));
    await expect(page.getByText(well.country, { exact: true })).toBeVisible();
    await expect(page.getByRole('button', { name: 'Delete rule' })).toHaveCount(2);

    await page.getByRole('button', { name: 'Delete rule' }).first().click();
    await expect(page.getByRole('button', { name: 'Delete rule' })).toHaveCount(1);
    await typeKey(page, 'platform');
    await press(page, page.getByRole('button', { name: 'Delete rule' }).last());
    await expect(page.getByRole('button', { name: 'Delete rule' })).toHaveCount(1);

    // nothing but the name and this rule: saving from its key says what the rule still needs
    await typeKey(page, 'version');
    await press(page, save(page));
    await expect(page.getByText('Please select a matching condition for this rule').first()).toBeVisible();
    await expect(page.getByText(well.version, { exact: true })).toBeVisible();

    await typeKey(page, 'userkey');
    await press(page, page.getByRole('button', { name: 'Cancel' }));
    await expect(page.getByRole('button', { name: 'Create new strategy' })).toBeVisible();
  });
});
