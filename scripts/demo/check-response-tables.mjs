// Asserts that showResponse turns the shapes the services actually return into tables,
// and leaves genuinely tree-shaped payloads as JSON rather than inventing columns.
//
//   node check-response-tables.mjs
//
// Runs against the source, so it needs neither a browser nor a running stack.

import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import path from 'node:path';
import vm from 'node:vm';
import assert from 'node:assert/strict';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const source = readFileSync(path.resolve(HERE, '../../web/assets/js/utils.js'), 'utf8');

// utils.js is a browser script; give it just enough window to load.
const panel = { style: {}, className: '', innerHTML: '' };
const sandbox = {
  location: { port: '8000', pathname: '/pages/orders.html' },
  sessionStorage: { getItem: () => null },
  document: {
    addEventListener() {},
    getElementById: id => (id === 'panel' ? panel : null),
    querySelector: () => null,
  },
};
vm.createContext(sandbox);
vm.runInContext(source, sandbox);

const render = data => {
  sandbox.showResponse('panel', data);
  return panel.innerHTML;
};

// a list of records is a table, one column per field
const lowStock = render({
  success: true,
  data: [
    { productCode: 'OUT-4002', quantity: 13, lowStockThreshold: 15, storeId: 'GLA-02' },
    { productCode: 'GRO-1008', quantity: 8, lowStockThreshold: 10, storeId: 'LON-03' },
  ],
});
assert.match(lowStock, /<th>Product Code<\/th>/);
assert.match(lowStock, /<th>Low Stock Threshold<\/th>/);
assert.equal(lowStock.match(/<tr>/g).length, 3, 'header row plus one row per record');

// a single record is a field list, addressable by the field it came from
const order = render({ success: true, data: { orderId: 'a1b2c3d4', status: 'PENDING', total: 24.5 } });
assert.match(order, /data-field="orderId"[^]*?a1b2c3d4/);
assert.match(order, /class="status status-pending"/, 'enum-looking values keep their state styling');
assert.match(order, /£24\.50/, 'money reads as money');

// the price breakdown nests a list inside a record, and both should render
const quote = render({
  success: true,
  data: {
    subtotal: 20.85,
    grandTotal: 13.9,
    appliedPromotions: ['SPRING-BREAKFAST'],
    itemBreakdown: [{ productCode: 'GRO-1001', quantity: 3, unitPrice: 4.25 }],
  },
});
assert.match(quote, /data-field="itemBreakdown"/);
assert.match(quote, /<th>Unit Price<\/th>/, 'the nested breakdown is a table too');
assert.match(quote, /SPRING-BREAKFAST/);

// the message on the envelope is worth showing; the raw body stays one click away
const created = render({ success: true, message: 'Product created', data: { productCode: 'GRO-1001' } });
assert.match(created, /<p class="result-note">Product created<\/p>/);
assert.match(created, /<details class="raw-json">/);

// nothing to show should say so rather than printing an empty table
assert.match(render({ success: true, data: [] }), /class="empty-state"/);

// a payload that is genuinely a tree keeps its JSON
const tree = render({ data: { a: { b: { c: { d: 1 } } } } });
assert.match(tree, /<pre class="json">/);

// values are escaped, not injected
const hostile = render({ success: true, data: { name: '<img src=x onerror=alert(1)>' } });
assert.ok(!hostile.includes('<img'), 'markup in the payload must not become markup');

console.log('ok: responses render as tables, trees stay JSON');
