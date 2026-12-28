// Browser smoke test against a running skilltree. Uses BASE_URL, E2E_USERNAME and E2E_PASSWORD (an admin).
// Creates trees and users with unique names, so run it against a disposable database.
const { chromium } = require('playwright');

const base = process.env.BASE_URL || 'http://localhost:8080';
const admin = process.env.E2E_USERNAME || 'admin';
const password = process.env.E2E_PASSWORD;
const run = Date.now().toString(36);

(async () => {
  if (!password) throw new Error('Set E2E_PASSWORD');
  const browser = await chromium.launch();
  const page = await browser.newPage({ viewport: { width: 1280, height: 800 }, acceptDownloads: true });
  const pageErrors = [];
  page.on('pageerror', (e) => pageErrors.push(e.message));
  page.on('dialog', (d) => d.accept());
  let failed = 0;
  const step = async (name, fn) => {
    try {
      await fn();
      console.log('PASS', name);
    } catch (e) {
      failed++;
      console.log('FAIL', name, e.message.split('\n')[0]);
    }
  };
  const until = async (check) => {
    for (let i = 0; i < 50; i++) {
      if (await check()) return;
      await page.waitForTimeout(100);
    }
    throw new Error('condition not met');
  };
  const row = (name) => page.locator('#tree .tree-row', { has: page.locator('.label', { hasText: new RegExp(`^${name}$`) }) });
  const dialog = () => page.locator('dialog[open]');
  const type = async (text) => {
    await page.locator('.CodeMirror').click();
    await page.keyboard.press('Control+End');
    await page.keyboard.type(text);
  };
  const saved = () => until(async () => (await page.textContent('#editor-status')).startsWith('Saved'));
  const login = async (user, pass) => {
    await page.goto(`${base}/login`);
    await page.fill('[name=username]', user);
    await page.fill('[name=password]', pass);
    await page.click('button[type=submit]');
    await page.waitForSelector('.tree-cards');
  };
  const logout = async () => {
    await page.click('form[action="/logout"] button');
    await page.waitForURL(/login/);
  };
  const create = async (button, name) => {
    await page.click(button);
    await dialog().locator('input').fill(name);
    await dialog().locator('button[type=submit]').click();
    await row(name).waitFor();
  };
  let treeUrl;
  let zip;
  const friend = `friend-${run}`;

  await step('sign in', () => login(admin, password));
  await step('create tree', async () => {
    await page.fill('.row-form [name=name]', `E2E ${run}`);
    await page.click('.row-form button');
    await page.waitForSelector('#tree');
    treeUrl = page.url().split('#')[0];
  });
  await step('create folder and skill', async () => {
    await create('#new-folder', 'docs');
    await create('#new-skill', 'hello');
  });
  await step('edit and save', async () => {
    await type('\nToken: ${{ secrets.API_KEY }}\n<img src="/favicon.svg" onerror="window.pwned=1" onload="window.pwned=1">');
    await page.keyboard.press('Control+s');
    await saved();
  });
  await step('missing secret warning', () => page.locator('#secret-warning').waitFor({ state: 'visible' }));
  await step('preview strips scripts', async () => {
    const preview = page.locator('.editor-toolbar button[title*="review"]').first();
    await preview.click();
    await page.waitForTimeout(400);
    if (await page.evaluate(() => window.pwned)) throw new Error('script ran');
    await preview.click();
  });
  await step('diff and restore a revision', async () => {
    await page.click('#btn-history');
    await page.locator('.revision-diff').first().click();
    await dialog().locator('.diff-add').first().waitFor();
    await dialog().locator('button', { hasText: 'Restore' }).click();
    await until(async () => !(await page.textContent('.CodeMirror-code')).includes('API_KEY'));
  });
  await step('add secret and see it audited', async () => {
    await page.click('#tab-secrets');
    await page.fill('#secret-name', 'API_KEY');
    await page.fill('#secret-value', 'hunter2-value');
    await page.click('#secret-form button[type=submit]');
    await until(async () => (await page.textContent('#secrets-table tbody')).includes('API_KEY'));
    await page.click('#tab-secrets');
    await until(async () => (await page.textContent('#audit-rows')).includes('SET'));
    if ((await page.content()).includes('hunter2-value')) throw new Error('secret value in the page');
  });
  await step('rename, drag to root and filter', async () => {
    await page.click('#tab-editor');
    await row('hello').click();
    await page.keyboard.press('F2');
    await page.locator('.rename-input').fill('greet');
    await page.keyboard.press('Enter');
    await row('greet').waitFor();
    const box = await page.locator('#tree').boundingBox();
    await row('greet').dragTo(page.locator('#tree'), { targetPosition: { x: 100, y: box.height - 10 } });
    await until(async () => (await page.locator('#tree li[aria-level="1"]').count()) === 2);
    await page.fill('#tree-filter', 'gre');
    await until(async () => (await page.locator('#tree li').count()) === 1);
    await page.fill('#tree-filter', '');
  });
  await step('export, delete and import', async () => {
    await page.click('#tab-manage');
    const download = page.waitForEvent('download');
    await page.click('#export-link');
    zip = await (await download).path();
    await row('greet').click();
    await page.locator('#tree').press('Delete');
    await dialog().locator('button', { hasText: 'Delete' }).click();
    await until(async () => (await row('greet').count()) === 0);
    await page.click('#tab-manage');
    await page.setInputFiles('#import-file', zip);
    await page.click('#import-form button[type=submit]');
    await row('greet').waitFor();
  });
  await step('add built-in skills', async () => {
    await page.click('#import-built-ins');
    await row('devops').waitFor();
  });
  await step('share read only', async () => {
    await page.goto(`${base}/admin/users`);
    await page.fill('form.row-form [name=username]', friend);
    await page.fill('form.row-form:has([name=username]) [name=password]', 'friend-password-123');
    await page.click('form:has([name=username]) button[type=submit]');
    await page.goto(treeUrl);
    await page.click('#tab-manage');
    await page.fill('#share-form [name=username]', friend);
    await page.click('#share-form button[type=submit]');
    await until(async () => (await page.textContent('#shares')).includes(friend));
    await logout();
    await login(friend, 'friend-password-123');
    await page.goto(treeUrl);
    await row('greet').click();
    await page.locator('.CodeMirror').waitFor();
    if (await page.locator('#new-skill').isVisible()) throw new Error('can create');
    if (await page.locator('#tab-secrets').count()) throw new Error('sees secrets tab');
    if (await page.locator('#btn-save').isVisible()) throw new Error('can save');
    await logout();
  });
  await step('token with scope and expiry', async () => {
    await login(admin, password);
    await page.goto(`${base}/settings`);
    await page.fill('form[action="/settings/tokens"] [name=name]', `e2e-${run}`);
    await page.selectOption('[name=scope]', 'AGENT_WRITE');
    await page.fill('[name=expiresInDays]', '7');
    await page.click('form[action="/settings/tokens"] button');
    const token = await page.inputValue('#new-token');
    const res = await page.request.post(`${base}/mcp`, {
      headers: { Authorization: `Bearer ${token}` },
      data: { jsonrpc: '2.0', id: 1, method: 'tools/list' },
    });
    if (!(await res.text()).includes('create_skill')) throw new Error('write tools missing');
  });
  await step('reset password and delete user', async () => {
    await page.goto(`${base}/admin/users`);
    const userRow = page.locator('tr', { hasText: friend });
    await userRow.locator('input[type=password]').fill('friend-password-456');
    await userRow.locator('button', { hasText: 'Reset password' }).click();
    await page.locator('.flash.notice').waitFor();
    await page.locator('tr', { hasText: friend }).locator('button', { hasText: 'Delete' }).click();
    await until(async () => (await page.locator('tr', { hasText: friend }).count()) === 0);
  });
  await step('no horizontal overflow on a phone', async () => {
    await page.setViewportSize({ width: 390, height: 800 });
    await page.goto(treeUrl);
    await page.waitForSelector('#tree li');
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - innerWidth);
    if (overflow > 0) throw new Error(`overflow ${overflow}px`);
    await page.setViewportSize({ width: 1280, height: 800 });
  });
  await step('sign out', logout);
  await step('no script errors', async () => {
    if (pageErrors.length) throw new Error(pageErrors.join('; '));
  });
  await browser.close();
  process.exit(failed ? 1 : 0);
})();
