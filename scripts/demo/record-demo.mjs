// Records the console walkthrough used in the README.
//
//   cd scripts/demo && npm install && npm run record
//
// Expects a running stack (docker/docker-compose.yml) seeded with ../seed-demo.sh.
// Writes docs/demo.webm, and docs/demo.mp4 when ffmpeg is on the PATH.

import { chromium } from 'playwright';
import { mkdir, rm, readdir, rename } from 'node:fs/promises';
import { execFile } from 'node:child_process';
import { promisify } from 'node:util';
import { fileURLToPath } from 'node:url';
import path from 'node:path';

const run = promisify(execFile);
const HERE = path.dirname(fileURLToPath(import.meta.url));
const REPO = path.resolve(HERE, '../..');
const DOCS = path.join(REPO, 'docs');
const RAW = path.join(HERE, '.recording');

const CONSOLE_URL = process.env.CONSOLE_URL ?? 'http://localhost:8000';
const SIZE = { width: 1440, height: 900 };

// A recording with no visible pointer looks like things happen by themselves, and
// a silent one needs the viewer to guess what they are looking at. Both are drawn
// into the page itself so they land in the video.
const OVERLAY = `
  (() => {
    const paint = () => {
      if (document.getElementById('__demo_cursor')) return;

      const cursor = document.createElement('div');
      cursor.id = '__demo_cursor';
      cursor.style.cssText = 'position:fixed;z-index:2147483647;width:16px;height:16px;' +
        'margin:-8px 0 0 -8px;border-radius:50%;border:2px solid #0f5566;' +
        'background:rgba(15,85,102,.25);pointer-events:none;transition:transform .08s;' +
        'left:-50px;top:-50px';
      document.body.appendChild(cursor);

      const caption = document.createElement('div');
      caption.id = '__demo_caption';
      caption.style.cssText = 'position:fixed;z-index:2147483646;left:50%;bottom:28px;' +
        'transform:translateX(-50%);max-width:80vw;padding:10px 18px;border-radius:3px;' +
        'background:rgba(20,23,26,.92);color:#f1f0ed;font:500 15px/1.4 "Segoe UI",system-ui,sans-serif;' +
        'letter-spacing:.01em;pointer-events:none;opacity:0;transition:opacity .35s';
      document.body.appendChild(caption);

      addEventListener('mousemove', e => {
        cursor.style.left = e.clientX + 'px';
        cursor.style.top = e.clientY + 'px';
      }, true);

      addEventListener('mousedown', () => { cursor.style.transform = 'scale(.6)'; }, true);
      addEventListener('mouseup', () => { cursor.style.transform = 'scale(1)'; }, true);

      window.__caption = text => {
        caption.textContent = text ?? '';
        caption.style.opacity = text ? '1' : '0';
      };
    };

    if (document.body) paint();
    else addEventListener('DOMContentLoaded', paint);
  })();
`;

const beat = ms => new Promise(r => setTimeout(r, ms));

async function say(page, text, hold = 1200) {
  await page.evaluate(t => window.__caption?.(t), text);
  await beat(hold);
}

// Move before clicking so the cursor visibly travels rather than teleporting
async function click(page, target, { hold = 600 } = {}) {
  const locator = typeof target === 'string' ? page.locator(target) : target;
  await locator.scrollIntoViewIfNeeded();
  const box = await locator.boundingBox();
  if (box) await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2, { steps: 18 });
  await beat(220);
  await locator.click();
  await beat(hold);
}

async function type(page, selector, value, { clear = true } = {}) {
  const field = page.locator(selector);
  await click(page, field, { hold: 120 });
  if (clear) await field.fill('');
  await field.pressSequentially(value, { delay: 55 });
  await beat(320);
}

const visited = new Set();

async function nav(page, label) {
  await click(page, `.rail-nav a:text-is("${label}")`, { hold: 900 });
  visited.add(label);
}

/** The demo is meant to cover the whole console; say so out loud if it stops doing that. */
async function assertEveryPageVisited(page) {
  const links = await page.locator('.rail-nav a').allInnerTexts();
  const missed = links.map(l => l.trim()).filter(l => !visited.has(l));
  if (missed.length) throw new Error(`never visited: ${missed.join(', ')}`);
  console.log(`covered all ${links.length} console pages`);
}

/** Brings the end of a panel up the page, so the rows below the fold are on screen. */
async function revealEnd(page, selector) {
  await page.evaluate(sel => {
    document.querySelector(sel)?.scrollIntoView({ block: 'end', behavior: 'smooth' });
  }, selector);
  await beat(700);
  await page.mouse.wheel(0, 110); // clear the caption bar
  await beat(500);
}

/** Re-runs the saga timeline lookup until the saga settles or we run out of patience. */
async function watchSaga(page, orderId, { tries = 14 } = {}) {
  await type(page, '#sagaOrderId', orderId);
  for (let i = 0; i < tries; i++) {
    await page.locator('button:text-is("Show Timeline")').click();
    await beat(1600);
    // the panel leads with the saga's own status; steps below it churn while it runs
    const status = await page.locator('#sagaTimeline strong').first().innerText().catch(() => '');
    if (['COMPLETED', 'COMPENSATED', 'FAILED'].includes(status.trim())) {
      await revealEnd(page, '#sagaTimeline');
      return status.trim();
    }
  }
  await revealEnd(page, '#sagaTimeline');
  return page.locator('#sagaTimeline').innerText().catch(() => '');
}

async function placeOrder(page, { customer, store, address, sku, qty }) {
  await type(page, '#customerId', customer);
  await type(page, '#storeId', store);
  await type(page, '#deliveryAddress', address, { clear: true });
  await type(page, '.item-row .item-code', sku);
  await type(page, '.item-row .item-qty', String(qty));

  await click(page, 'button:text-is("Place Order")', { hold: 800 });

  // pressing the button retires the panel, so whatever lands in it next is this order
  const field = page.locator('#placeResponse [data-field="orderId"] td');
  await field.waitFor({ timeout: 15000 });
  await beat(700);

  const orderId = (await field.innerText()).trim();
  if (!orderId) throw new Error('the response panel carried no order id');
  return orderId;
}

async function main() {
  await rm(RAW, { recursive: true, force: true });
  await mkdir(RAW, { recursive: true });
  await mkdir(DOCS, { recursive: true });

  const browser = await chromium.launch();
  const context = await browser.newContext({
    viewport: SIZE,
    recordVideo: { dir: RAW, size: SIZE },
    deviceScaleFactor: 1,
  });
  await context.addInitScript(OVERLAY);
  const page = await context.newPage();

  // ---------------------------------------------------------------- sign in
  await page.goto(`${CONSOLE_URL}/login.html`);
  await beat(1200);
  await say(page, 'DE-Store: retail operations across a nationwide estate', 2200);
  await type(page, '#username', 'admin');
  await type(page, '#password', 'Admin123!');
  await click(page, '#loginBtn', { hold: 2200 });

  // ---------------------------------------------------------------- overview
  await page.waitForSelector('.data-table tbody tr');
  visited.add('Overview'); // arrived by redirect rather than through the rail
  await say(page, 'Every route through the gateway carries its own circuit breaker', 3800);
  await say(page, '', 200);

  // ---------------------------------------------------------------- pricing
  await nav(page, 'Pricing & promotions');
  await say(page, 'Pricing is where the catalogue and the promotions live', 1600);
  await type(page, '#productSearch', 'Cairngorm');
  await click(page, 'button:text-is("Search")', { hold: 2600 });

  await say(page, 'A three-for-two on the breakfast range, applied when the basket is quoted', 1400);
  await type(page, '#calcProductCode', 'GRO-1001');
  await type(page, '#calcQuantity', '3');
  await click(page, 'button:text-is("Calculate Price")', { hold: 3600 });
  await revealEnd(page, '#priceResponse');
  await say(page, '', 200);

  // ---------------------------------------------------------------- inventory
  await nav(page, 'Inventory');
  await say(page, 'Inventory keeps stock per store, in its own database', 1500);
  await type(page, '#invProductCode', 'GRO-1003');
  await type(page, '#invStoreId', 'MAN-01');
  await click(page, 'button:text-is("Get Inventory")', { hold: 3000 });

  await say(page, 'Each line sets the point where it needs reordering', 1400);
  await click(page, 'button:text-is("Check Low Stock")', { hold: 3600 });
  await revealEnd(page, '#lowStockResponse');
  await say(page, '', 200);

  // ---------------------------------------------------------------- happy path
  await nav(page, 'Orders');
  await say(page, 'The order is accepted straight away; the saga takes over from there', 2000);

  const confirmed = await placeOrder(page, {
    customer: 'CUST-2026-0009',
    store: 'EDI-01',
    address: '14 Dundas Street, Edinburgh EH3 6JG',
    sku: 'GRO-1003',
    qty: 2,
  });

  await say(page, 'Six steps: price, stock, finance, confirm, points, shipment', 1200);
  await watchSaga(page, confirmed);
  await say(page, 'Each step ran on the service that owns that data', 3200);
  await say(page, '', 200);

  // ---------------------------------------------------------------- compensation
  await page.locator('#placeResponse').scrollIntoViewIfNeeded();
  await say(page, 'Now the same order with no delivery address', 2000);

  const cancelled = await placeOrder(page, {
    customer: 'CUST-2026-0009',
    store: 'EDI-01',
    address: '',
    sku: 'GRO-1003',
    qty: 2,
  });

  await say(page, 'This one fails at the last step, once stock and points were already taken', 1600);
  await watchSaga(page, cancelled);
  await say(page, 'Every completed step is undone in reverse, so no stock stays held', 4000);
  await say(page, '', 200);

  // ---------------------------------------------------------------- fulfilment
  await nav(page, 'Fulfilment');
  await page.waitForSelector('.data-table tbody tr', { timeout: 15000 }).catch(() => {});
  await say(page, 'Shipments raised by the orders that confirmed', 3200);
  await say(page, '', 200);

  // ---------------------------------------------------------------- customers
  await nav(page, 'Customers');
  await click(page, 'button:text-is("Refresh")', { hold: 2600 });
  await say(page, 'Tiers are earned as the saga awards points', 2600);

  await type(page, '#historyCustomer', 'CUST-2026-0009');
  await click(page, 'button:text-is("Show History")', { hold: 3400 });
  await revealEnd(page, '#historyTable');
  await say(page, 'Every award and reversal against one customer', 2600);
  await say(page, '', 200);

  // ---------------------------------------------------------------- approvals
  await nav(page, 'Approvals');
  await say(page, 'Credit over £1,000 is the only thing that leaves the estate', 1800);
  await type(page, '#customerId', 'CUST-2026-0014');
  await type(page, '#amount', '3250');
  await type(page, '#purpose', 'Trade account for Loch Lomond coffee, Q4');
  await click(page, 'button:text-is("Submit Request")', { hold: 3600 });

  await say(page, 'Answered by the external Enabling system, the one call wrapped in a circuit breaker', 2400);
  await click(page, 'button:text-is("View Queue Stats")', { hold: 3400 });
  await say(page, 'When Enabling goes quiet the request is declined, never approved', 2600);
  await say(page, '', 200);

  // ---------------------------------------------------------------- graph
  await nav(page, 'Federated graph');
  await say(page, 'One GraphQL request, answered by seven subgraphs', 1800);
  await click(page, 'button:text-is("Product across 3 services")', { hold: 1200 });
  await click(page, 'button:text-is("Run")', { hold: 4000 });
  await revealEnd(page, '#result');
  await say(page, 'Pricing owns this product; inventory and analytics extend it', 4200);
  await say(page, '', 400);

  await assertEveryPageVisited(page);

  await context.close();
  await browser.close();

  // ---------------------------------------------------------------- output
  const [recorded] = await readdir(RAW);
  const webm = path.join(DOCS, 'demo.webm');
  await rename(path.join(RAW, recorded), webm);
  await rm(RAW, { recursive: true, force: true });
  console.log(`wrote ${path.relative(REPO, webm)}`);

  try {
    const mp4 = path.join(DOCS, 'demo.mp4');
    await run('ffmpeg', ['-y', '-i', webm, '-movflags', 'faststart',
      '-pix_fmt', 'yuv420p', '-vf', 'scale=1280:-2', '-crf', '28', mp4]);
    console.log(`wrote ${path.relative(REPO, mp4)}`);
  } catch {
    console.log('ffmpeg not available, keeping the webm only');
  }
}

main().catch(err => {
  console.error(err);
  process.exit(1);
});
