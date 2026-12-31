import { expect, Locator, Page } from '@playwright/test';
import { address, mode } from './settings';
import { company, firstPortfolio } from './world';

/**
 * Uses the Admin UI as a person would. It is Flutter, drawn onto a canvas: it is opened with ?accessibility=on so its
 * controls are in the page, found by role and name or by test id. adks/admin-ui-e2e/README.adoc explains this, and which
 * way of finding a control to prefer. In a video, clicks and typing take the time a viewer needs to follow them.
 */
export class Ui {
  private fontsLoading = 0;

  constructor(readonly page: Page) {
    // text in other languages is drawn as empty boxes until its font has arrived
    const font = (url: string) => /fonts\.gstatic\.com|fallback-fonts/.test(url);
    page.on('request', (r) => { if (font(r.url())) this.fontsLoading++; });
    page.on('requestfinished', (r) => { if (font(r.url())) this.fontsLoading--; });
    page.on('requestfailed', (r) => { if (font(r.url())) this.fontsLoading--; });
  }

  button(name: string | RegExp): Locator {
    return this.page.getByRole('button', { name, exact: typeof name === 'string' });
  }

  field(name: string | RegExp): Locator {
    return this.page.getByRole('textbox', { name });
  }

  id(testId: string): Locator {
    return this.page.getByTestId(testId);
  }

  dialog(text?: string): Locator {
    const dialogs = this.page.getByRole('alertdialog').or(this.page.getByRole('dialog'));
    return text ? dialogs.filter({ hasText: text }) : dialogs;
  }

  /** The strategy editor in a dialog, for a picture: from its title to [last], and as wide as its name field. */
  strategyDialog(title: string, last: Locator): Locator[] {
    return [this.page.getByText(title, { exact: true }).last(), this.field('Split strategy name'), last];
  }

  async click(what: Locator, position?: { x: number; y: number }) {
    await this.press(what, position);
    await this.beat();
  }

  private async press(what: Locator, position?: { x: number; y: number }) {
    await this.usingMouse(what);
    await what.click({ position });
  }

  /**
   * Hides the outline that is for people using the keyboard. With accessibility on, Flutter is only told that a control
   * was activated, not that a mouse was used, so it would go on showing it. It is told of a mouse button that goes down
   * on [where], and is then let go of without a click.
   */
  private async usingMouse(where: Locator) {
    if (!this.isAdminUi()) return;
    await where.evaluate((control) => {
      const { x, y, width, height } = control.getBoundingClientRect();
      const view = document.querySelector('flutter-view');
      for (const type of ['pointerdown', 'pointercancel']) {
        view?.dispatchEvent(new PointerEvent(type, {
          pointerId: 1, pointerType: 'mouse', button: 0, buttons: type === 'pointerdown' ? 1 : 0,
          clientX: x + width / 2, clientY: y + height / 2, bubbles: true, cancelable: true, composed: true,
        }));
      }
    });
  }

  /**
   * Replaces what is in a field. Flutter reads what is typed into whatever has the focus, so it is really typed. [at] is
   * where to click it, for a field whose middle is covered by something else.
   */
  async type(field: Locator, text: string, at?: { x: number; y: number }) {
    await this.press(field, at);
    await this.page.waitForTimeout(150);
    await this.page.keyboard.press('ControlOrMeta+A');
    await this.page.keyboard.type(text, { delay: mode === 'video' ? 25 : 0 });
    await this.beat();
  }

  /** Clicks [opener] and picks [option] from the menu it opens, scrolling a long one: only rows that are drawn are there. */
  async pick(opener: Locator, option: string | RegExp) {
    await this.press(opener.first());
    const item = this.page.getByRole('menuitem', { name: option, exact: typeof option === 'string' }).or(this.button(option)).last();
    const menu = this.page.getByRole('menu').or(this.page.getByRole('menuitem').first()).first();
    await menu.waitFor();
    await this.beat();
    if (!(await item.isVisible())) {
      const box = (await menu.boundingBox())!;
      const at = { clientX: box.x + box.width / 2, clientY: box.y + Math.min(box.height / 2, 100) };
      await this.page.mouse.move(at.clientX, at.clientY);
      // from the page, as a recording stops at everything Playwright does with the mouse, which makes a long list endless
      for (let scrolls = 0; scrolls < 80 && !(await item.isVisible()); scrolls++) {
        await this.page.evaluate((at) => document.elementFromPoint(at.clientX, at.clientY)!.dispatchEvent(
          new WheelEvent('wheel', { ...at, deltaY: 300, bubbles: true, cancelable: true, composed: true })), at);
        await this.page.waitForTimeout(80);
      }
    }
    await this.press(item);
    await this.beat();
  }

  /** Types [option] into a field that searches, and picks it from what it finds. */
  async search(field: Locator, option: string) {
    // it can have picks in it already, so nothing in it is replaced
    await this.press(field);
    await this.page.waitForTimeout(150);
    await this.page.keyboard.type(option, { delay: mode === 'video' ? 25 : 0 });
    await this.click(this.page.getByRole('menuitem', { name: option }).or(this.button(new RegExp(escaped(option)))).last());
  }

  /** Closes an open menu. An Escape pressed the moment it opens, before it has the focus, does nothing. */
  async closeMenu() {
    await expect(async () => {
      await this.page.keyboard.press('Escape');
      await expect(this.page.getByRole('menuitem')).toHaveCount(0, { timeout: 1000 });
    }).toPass({ timeout: 10_000 });
    await this.usingMouse(this.page.locator('flutter-view'));
  }

  /** Closes a panel with choices in it, which closes on Escape. */
  async closePanel() {
    await this.page.keyboard.press('Escape');
    await expect(this.page.getByRole('checkbox')).toHaveCount(0);
    await this.usingMouse(this.page.locator('flutter-view'));
  }

  /** Has [option] chosen in a dropdown, opening it only if something else is. */
  async choose(dropdown: Locator, option: string) {
    if (!((await dropdown.textContent()) ?? '').includes(option)) await this.pick(dropdown, option);
    await expect(dropdown).toContainText(option);
  }

  /**
   * Drags a row of a list to where [onto] is. A handle can't be found by name: [grip] is where to hold the row, from its
   * left edge, and by default that is the handle just left of it.
   */
  async drag(row: Locator, onto: Locator, grip = -14) {
    let before = '';
    await expect.poll(async () => { // the page may still be scrolling
      const now = JSON.stringify(await row.boundingBox());
      const same = now === before;
      before = now;
      return same;
    }, { intervals: [200] }).toBe(true);
    const [from, to] = [(await row.boundingBox())!, (await onto.boundingBox())!];
    const x = from.x + grip;
    const start = from.y + from.height / 2;
    // a little past it, so the list moves it into that place
    const end = start + (to.y < from.y ? to.y - from.y - 6 : to.y + to.height - from.y - from.height + 6);
    // a recording shows every move for a while, so it has a few long ones
    const steps = mode === 'video' ? 4 : 40;
    await this.page.mouse.move(x, start);
    await this.page.mouse.down();
    for (let step = 1; step <= steps; step++) {
      await this.page.mouse.move(x, start + (end - start) * step / steps, { steps: mode === 'video' ? 15 : 1 });
      await this.page.waitForTimeout(20); // the list moves out of the way as it is dragged
    }
    await this.page.waitForTimeout(400);
    await this.page.mouse.up();
    await this.beat();
  }

  /** Scrolls the page until [what] is in the window. */
  async scrollTo(what: Locator) {
    const window = this.page.viewportSize()!;
    await this.page.mouse.move(window.width / 2, window.height / 2);
    let before = NaN;
    let still = 0;
    for (let scrolls = 0; scrolls < 60; scrolls++) {
      const box = await what.first().boundingBox();
      if (box && box.y >= 0 && box.y + box.height <= window.height) return;
      still = box && box.y === before ? still + 1 : 0;
      if (still === 4) break; // the end of the page
      before = box?.y ?? NaN;
      await this.page.mouse.wheel(0, box && box.y < 0 ? -120 : 120);
      await this.page.waitForTimeout(80);
    }
    await expect(what.first()).toBeInViewport();
  }

  /** Whether this is the Admin UI, and not one of the pages an AI agent is connected with, or a company's sign-in page. */
  private isAdminUi(): boolean {
    return this.page.url().startsWith(address) && !/\/mcp\/oauth\/|\/callback\?/.test(this.page.url());
  }

  /** A moment to see what a click did. */
  private async beat() {
    if (mode === 'video') await this.page.waitForTimeout(450);
  }

  /** Waits until everything asked for has arrived and been drawn. */
  async settled() {
    if (!this.isAdminUi()) return this.page.waitForLoadState();
    await expect(this.page.locator('html')).toHaveAttribute('data-fh-busy', 'false');
    await expect.poll(() => this.fontsLoading, { message: 'fonts are still loading', timeout: 60_000 }).toBeLessThanOrEqual(0);
    if (mode === 'video') return; // comparing pictures takes time a viewer would have to wait
    let before = '';
    await expect.poll(async () => {
      const now = (await this.page.screenshot({ type: 'jpeg', quality: 30, scale: 'css' })).toString('base64');
      const same = now === before;
      before = now;
      return same;
    }, { message: 'the page keeps changing', intervals: [150], timeout: 8_000 }).toBe(true);
  }

  // ---- the pages scenarios start from

  /** Opens the Admin UI, signed in as whoever was before. */
  async open() {
    await this.page.goto('/?accessibility=on');
    await expect(this.id('profile-menu')).toBeVisible({ timeout: 45_000 });
  }

  async signIn(person: { email: string; password: string }) {
    await this.page.goto('/?accessibility=on');
    await this.signInHere(person);
  }

  /** Signs in on the sign-in page, which is open already. */
  async signInHere(person: { email: string; password: string }) {
    await this.field('Email address').waitFor({ timeout: 45_000 });
    await this.type(this.field('Email address'), person.email);
    await this.type(this.field('Password'), person.password);
    await this.click(this.button('Sign in'));
    await expect(this.id('profile-menu')).toBeVisible();
  }

  /** Sets up a FeatureHub that has no passwords of its own: whoever signs in with their company account first is its administrator. */
  async setUpAtCompany(person: { email: string; password: string }) {
    await this.page.goto('/?accessibility=on');
    await this.field('Organization Name').waitFor({ timeout: 45_000 });
    await this.type(this.field('Organization Name'), company);
    await this.type(this.field('Portfolio'), firstPortfolio);
    await this.click(this.button('Submit'));
    await this.signInAtCompany(person);
    await this.finishSignInAtCompany();
  }

  /** Signs in on the company's own sign-in page, which is Keycloak's. */
  async signInAtCompany(person: { email: string; password: string }) {
    await this.type(this.field('Username or email'), person.email);
    await this.type(this.field('Password'), person.password);
  }

  /** Has the company's sign-in page bring them back, signed in to FeatureHub. */
  async finishSignInAtCompany() {
    await this.click(this.button('Sign In'));
    await this.signedIn();
  }

  /** Waits for the Admin UI to open, when a company's sign-in page has just been passed. */
  async signedIn() {
    await expect(this.id('profile-menu')).toBeVisible({ timeout: 45_000 });
    await this.settled();
  }

  async signOut() {
    await this.profile('Sign out');
    await expect(this.field('Email address')).toBeVisible();
  }

  /** Picks [item] from the menu under the picture of who is signed in. */
  async profile(item: string) {
    await this.click(this.id('profile-menu'));
    await this.click(this.page.getByRole('menuitem', { name: item }));
  }

  /** The menu on the left. */
  menu(option: string): Locator {
    return this.id('side-menu').getByRole('button', { name: new RegExp(`^${escaped(option)}( NEW)?$`) });
  }

  /** Makes [portfolio] the current one, with the button in the bar at the top. */
  async openPortfolio(portfolio: string) {
    await this.switchTo('portfolio-selector', 'portfolio-switcher-search', portfolio);
  }

  /** Makes [application], in the current portfolio, the current one, with the button in the bar at the top. */
  async openApplication(application: string) {
    await this.switchTo('current-application-selector', 'application-switcher-search', application);
  }

  /** Picks [name] from the list that a button in the bar at the top opens, unless it is the current one already. */
  private async switchTo(buttonId: string, searchId: string, name: string) {
    const button = this.id(buttonId);
    const current = new RegExp(`(^|\\s)${escaped(name)}$`);
    await button.waitFor();
    if (!current.test((await button.getAttribute('aria-label') ?? await button.textContent() ?? '').trim())) {
      await this.click(button);
      await this.type(this.id(searchId), name);
      await this.click(this.button(name));
    }
    await expect(button).toHaveAccessibleName(current);
  }

  async openFeatures(application: string, portfolio = firstPortfolio) {
    await this.openPortfolio(portfolio);
    await this.click(this.menu('Features'));
    await this.openApplication(application);
    await this.settled();
  }

  /** On the page that adds people, picks [group], first looking for it if there are many. */
  async pickGroup(portfolio: string, group: string) {
    const find = this.id('group-picker-find');
    const chip = this.id(`group-picker-${portfolio}-${group}`);
    await expect(find.or(chip).first()).toBeVisible();
    if (await find.isVisible()) await this.type(find, group);
    await this.scrollTo(chip);
    await this.click(chip);
  }

  /** On the page of a group, adds somebody to it, by typing their name. */
  async addMember({ name, email }: { name: string; email: string }) {
    await this.type(this.field('Find or add someone by name or email'), name);
    await this.click(this.id(`group-member-add-${email}`));
    await expect(this.id(`group-member-remove-${email}`)).toBeVisible();
  }

  /** A section of the system configuration, by the line under its title. */
  section(subtitle: string): Locator {
    return this.page.getByRole('group', { name: subtitle });
  }

  /** Opens a section that is closed, or closes one that is open. The text in it can be selected, so it is clicked beside that. */
  async openSection(section: Locator) {
    await this.click(section, { x: 30, y: 32 });
  }

  /** Opens an application's integrations, showing what one of its environments sends to [type]. */
  async openIntegrations(environment: string, type: string) {
    await this.click(this.menu('Integrations'));
    await this.settled();
    const environments = this.button(/^(No policy|Policy: )/).first();
    if (!(await environments.getAttribute('aria-label') ?? await environments.textContent() ?? '').endsWith(` ${environment}`)) {
      await this.pick(environments, new RegExp(` ${escaped(environment)}$`));
    }
    const types = this.button(/^(Webhook|Slack)/);
    if (!((await types.first().textContent()) ?? '').includes(type)) await this.pick(types, type);
    await this.settled();
  }

  /** Opens the feature groups in production. The page can start with another of the application's environments. */
  async openFeatureGroups() {
    await this.click(this.menu('Feature Groups'));
    const [production, development] = [this.button('Policy: production production'), this.button('No policy development')];
    await expect(production.or(development)).toBeVisible();
    await this.settled();
    if (await development.isVisible()) await this.pick(development, 'Policy: production production');
    await expect(production).toBeVisible();
    await this.settled();
  }

  /** A feature's row in the features table, by its name. */
  feature(name: string): Locator {
    return this.page.getByRole('group', { name: new RegExp(`^${escaped(name)} `) });
  }

  /** A feature's value in an environment, in the features table. */
  value(key: string, environment: string): Locator {
    return this.id(`feature-value-${key}-${environment}`);
  }

  async openValue(key: string, environment: string) {
    await this.click(this.value(key, environment));
    await expect(this.id('feature-value-editor')).toBeVisible();
  }

  async saveValue() {
    await this.click(this.id('feature-value-save'));
    await expect(this.id('feature-value-editor')).toHaveCount(0);
    await this.settled();
  }

  /** A strategy's row in the value editor: the one with its button to delete it, or to remove it if it is shared. */
  strategy(name: string): Locator {
    const remove = this.button(`Delete ${name}`).or(this.button(`Remove ${name}`));
    return this.page.getByRole('group').filter({ has: remove }).last();
  }

  /** The percentage of a strategy, in its editor. */
  async typePercentage(percentage: string) {
    await this.type(this.field('Percentage value'), percentage);
  }

  /** In the features table, shows the strategies of the first [values] values that have any. */
  async showStrategies(values = 1) {
    const { width, height } = this.page.viewportSize()!;
    for (let i = 0; i < values; i++) {
      await this.click(this.button(/(^| )\d+ strateg(y|ies)$/).nth(i));
      await this.page.mouse.move(width / 2, height - 20); // its tooltip changes its name, and covers the first strategy
    }
  }

  /** Has the strategy give On or Off. */
  async serve(strategy: string, value: 'On' | 'Off') {
    const row = this.strategy(strategy);
    await this.pick(row.getByRole('button', { name: /^(On|Off)$/ }), value);
    await expect(row.getByRole('button', { name: value, exact: true }).first()).toBeVisible();
  }

  /** Picks [item] from the "Show more" menu of the feature called [name]. */
  async featureMenu(name: string, item: string) {
    await this.click(this.feature(name).getByRole('button', { name: 'Show more' }));
    await this.click(this.page.getByRole('menuitem', { name: item }));
  }
}

export function escaped(text: string): string {
  return text.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}
