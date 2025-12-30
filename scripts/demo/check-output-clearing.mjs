// Asserts that a section's results are retired as soon as the next query is composed,
// so a stale answer is never on screen next to a question that has not been asked yet.
//
//   node check-output-clearing.mjs
//
// Expects a running stack with the console on :8000 and some order history.

import { chromium } from 'playwright';
import assert from 'node:assert/strict';

const CONSOLE_URL = process.env.CONSOLE_URL ?? 'http://localhost:8000';
const GATEWAY = process.env.GATEWAY_URL ?? 'http://localhost:8080';

const login = async () => {
  const res = await fetch(`${GATEWAY}/auth/login`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'admin', password: 'Admin123!' }),
  });
  return (await res.json()).data;
};

const browser = await chromium.launch();
const page = await browser.newPage();

try {
  const session = await login();
  const orders = await fetch(`${GATEWAY}/api/orders?limit=1`, {
    headers: { Authorization: `Bearer ${session.accessToken}` },
  }).then(r => r.json());
  const orderId = orders.data?.[0]?.orderId;
  assert.ok(orderId, 'need at least one order; run ../seed-demo.sh first');

  await page.addInitScript(([token, user]) => {
    sessionStorage.setItem('accessToken', token);
    sessionStorage.setItem('username', user);
    sessionStorage.setItem('role', 'ADMINISTRATOR');
  }, [session.accessToken, session.username]);

  await page.goto(`${CONSOLE_URL}/pages/orders.html`);

  // a result on screen
  await page.fill('#sagaOrderId', orderId);
  await page.click('button:text-is("Show Timeline")');
  await page.waitForSelector('#sagaTimeline table');
  assert.ok((await page.innerText('#sagaTimeline')).length > 0, 'timeline should have rendered');

  // composing the next query retires it
  await page.type('#sagaOrderId', 'x');
  assert.equal(await page.innerHTML('#sagaTimeline'), '', 'timeline should clear once the id is edited');

  // and the same for a response panel in a different section
  await page.fill('#customerId', 'CUST-2026-0009');
  await page.fill('.item-row .item-code', 'GRO-1003');
  await page.click('button:text-is("Place Order")');
  await page.waitForSelector('#placeResponse [data-field="orderId"]');
  await page.type('#customerId', 'x');
  assert.equal(await page.innerHTML('#placeResponse'), '', 'response should clear once the form is edited');

  console.log('ok: section output is retired when the next query is composed');
} finally {
  await browser.close();
}
