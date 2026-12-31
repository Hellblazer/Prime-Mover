// Run against the output of jekyll build. See docs/CONTRIBUTING.md.
const assert = require('node:assert/strict');
const { test } = require('node:test');
const { resolve } = require('node:path');
const { chromium } = require('playwright-core');

test('retry walkthrough', async t => {
  const browser = await chromium.launch({ executablePath: process.env.CHROMIUM });
  t.after(() => browser.close());
  for (const width of [320, 390, 768, 1280]) {
    const page = await browser.newPage({ viewport: { width, height: 800 }, colorScheme: width === 390 ? 'dark' : 'light' });
    const errors = [];
    page.on('pageerror', error => errors.push(error.message));
    await page.route('**/*', route => {
      const url = new URL(route.request().url());
      if (url.origin !== 'http://site.test' || !url.pathname.startsWith('/Prime-Mover/')) return route.abort();
      const relative = url.pathname.slice('/Prime-Mover/'.length);
      const file = relative + (url.pathname.endsWith('/') ? 'index.html' : '');
      return route.fulfill({ path: resolve(process.argv[2], file) });
    });
    await page.goto('http://site.test/Prime-Mover/');
    const trace = page.locator('.trace');
    const slider = trace.getByRole('slider');
    assert.equal(await slider.count(), 1);
    const times = [0,40,40,140,140,180,180,380,380,420,420,820,820,860,860];
    for (const [index, time] of times.entries()) {
      if (index) await slider.press('ArrowRight');
      assert.equal(await trace.locator('.clock').textContent(), time + ' ms');
      assert.equal(await trace.locator('tr.current th').innerText(), String(Math.floor(index / 4) + 1));
      const selected = await page.locator('.model .line.current').allTextContents();
      assert.ok(selected.map(s => s.trim()).includes(await trace.locator('output code').innerText()));
      assert.ok(await trace.evaluate(e => {
        const g = e.querySelector('.plot').getBoundingClientRect();
        const x = e.querySelector('.cursor').getBoundingClientRect().left;
        return Math.abs(x - g.left - g.width * parseInt(e.querySelector('.clock').textContent) / 860) < 1;
      }));
      assert.equal(await page.evaluate(() => document.documentElement.scrollWidth > innerWidth), false);
    }
    assert.ok(await trace.getByText('Next', {exact:true}).isDisabled());
    await trace.getByText('Reset').click();
    assert.equal(await slider.inputValue(), '1');
    await trace.getByRole('button', {name:/Wait 400/}).click();
    assert.equal(await slider.inputValue(), '11');
    await page.locator('.model .line').filter({hasText:'log("accepted")'}).click();
    assert.equal(await slider.inputValue(), '15');
    await trace.getByText('Play', {exact:true}).click();
    await trace.getByText('Pause', {exact:true}).click();
    assert.equal(await slider.inputValue(), '1');
    await trace.locator('.attempt').nth(1).locator('.reply span').click();
    assert.equal(await slider.inputValue(), '6');
    if (width === 390) {
      await slider.press('End');
      await slider.press('ArrowLeft');
      await trace.locator('.play').click();
      await trace.getByText('Play', {exact:true}).waitFor({timeout: 8000});
      assert.equal(await slider.inputValue(), '15');
    }
    await page.goto('http://site.test/Prime-Mover/architecture/');
    const diagrams = page.locator('.full-flow');
    assert.equal(await diagrams.count(), 4);
    if (width <= 700) {
      for (const link of await page.locator('.compact-flow a').all()) {
        await link.click();
        assert.ok(await page.locator('.full-flow:target').isVisible());
        await page.locator('.full-flow:target > a').click();
      }
    }
    assert.deepEqual(errors, []);
    await page.close();
  }
});
