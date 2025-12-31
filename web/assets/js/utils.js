// Shared utility functions for DE-Store web interface

// Behind the Kubernetes ingress the console is same-origin; under docker-compose
// the gateway sits on its own port.
const BASE_URL = location.port === '8000' ? 'http://localhost:8080' : '';

// Check authentication
function checkAuth() {
    const token = sessionStorage.getItem('accessToken');
    if (!token) {
        // every page that loads this file lives under pages/
        window.location.href = '../login.html';
        return false;
    }
    return true;
}

// Get authorization headers
function getHeaders() {
    const token = sessionStorage.getItem('accessToken');
    return {
        'Content-Type': 'application/json',
        'Authorization': `Bearer ${token}`
    };
}

// Show loading state on button
function showLoading(button) {
    button.disabled = true;
    button.setAttribute('data-busy', '');
}

// Hide loading state on button
function hideLoading(button) {
    button.disabled = false;
    button.removeAttribute('data-busy');
}

/*
 * Payloads are records, so show them as records.
 *
 * Every panel used to be a JSON.stringify dump, which made reading a price breakdown or
 * a low-stock list a matter of counting braces. Lists of records become tables, a single
 * record becomes a field list, and anything genuinely tree-shaped keeps its JSON rather
 * than being flattened into columns that lie about its shape. The raw body stays one
 * click away, because this console is also how the APIs are demonstrated.
 *
 * ponytail: one renderer behind showResponse instead of a hand-written table in each of
 * the two dozen handlers. Give a section its own renderer if it ever needs columns this
 * cannot guess.
 */

const esc = value => String(value).replace(/[&<>"]/g, c =>
    ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c]);

// productCode -> "Product code", requestId -> "Request ID"
const columnLabel = key => key
    .replace(/([a-z0-9])([A-Z])/g, '$1 $2')
    .replace(/^./, c => c.toUpperCase())
    .replace(/\bId\b/g, 'ID');

const isRecord = value => value !== null && typeof value === 'object' && !Array.isArray(value);
const isScalar = value => value === null || typeof value !== 'object';

const jsonBlock = value => `<pre class="json">${esc(JSON.stringify(value, null, 2))}</pre>`;

const MONEY = /(price|amount|total|spend|discount|charge|subtotal|revenue)$/i;
const ENUMISH = /(status|state|tier|type)$/i;
const ISO_TIMESTAMP = /^\d{4}-\d{2}-\d{2}T/;

function formatCell(key, value, depth) {
    const nothing = value === null || value === undefined || value === ''
        || (typeof value === 'object' && !Object.keys(value).length);
    if (nothing) return '<span class="nil">&mdash;</span>';
    if (!isScalar(value)) return renderPayload(value, depth + 1);
    if (typeof value === 'boolean') return value ? 'yes' : 'no';
    if (ENUMISH.test(key) && /^[A-Z][A-Z_]*$/.test(value)) {
        return `<span class="status status-${String(value).toLowerCase()}">${esc(value)}</span>`;
    }
    if (MONEY.test(key) && value !== '' && !isNaN(Number(value))) return `£${Number(value).toFixed(2)}`;
    if (typeof value === 'string' && ISO_TIMESTAMP.test(value)) return esc(formatDate(value));
    return esc(value);
}

function renderPayload(value, depth = 0) {
    if (depth > 2) return jsonBlock(value);

    if (Array.isArray(value)) {
        if (!value.length) return '<p class="empty-state">Nothing to show.</p>';
        if (value.every(isScalar)) return esc(value.join(', '));
        if (!value.every(isRecord)) return jsonBlock(value);

        const columns = [...new Set(value.flatMap(Object.keys))];
        return `<table class="data-table">
            <thead><tr>${columns.map(c => `<th>${esc(columnLabel(c))}</th>`).join('')}</tr></thead>
            <tbody>${value.map(row =>
                `<tr>${columns.map(c => `<td>${formatCell(c, row[c], depth)}</td>`).join('')}</tr>`
            ).join('')}</tbody>
        </table>`;
    }

    if (isRecord(value)) {
        const keys = Object.keys(value);
        if (!keys.length) return '<p class="empty-state">Nothing to show.</p>';
        // a lone root field wrapping a list is the list; graphql answers arrive like that
        if (keys.length === 1 && Array.isArray(value[keys[0]])) return renderPayload(value[keys[0]], depth);

        return `<table class="data-table field-table"><tbody>${keys.map(key =>
            `<tr data-field="${esc(key)}"><th>${esc(columnLabel(key))}</th>` +
            `<td>${formatCell(key, value[key], depth)}</td></tr>`
        ).join('')}</tbody></table>`;
    }

    return esc(value);
}

// Show response in a designated area
function showResponse(elementId, data, isError = false) {
    const element = document.getElementById(elementId);
    if (!element) return;

    element.style.display = 'block';
    element.className = 'response-area ' + (isError ? 'error' : 'success');

    // services answer {success, message, data}; the graph router answers {data, errors}
    const envelope = isRecord(data) ? data : null;
    const note = envelope?.message;
    const body = envelope?.errors ?? (envelope && 'data' in envelope ? envelope.data : data);
    const empty = body === null || body === undefined;

    element.innerHTML =
        (note ? `<p class="result-note">${esc(note)}</p>` : '') +
        (empty ? (note ? '' : jsonBlock(data)) : renderPayload(body)) +
        `<details class="raw-json"><summary>Raw JSON</summary>${jsonBlock(data)}</details>`;
}

/*
 * Results must not outlive the query that produced them.
 *
 * Every handler writes to its output only once the response lands, and none of them
 * clear it on the way in. So the previous result stayed on screen while the next query
 * was being typed and sent, which reads as though the answer arrived before the
 * question. Worse, if the new query fails you are left staring at old data.
 *
 * Editing any field in a section, or pressing any button in it, retires that section's
 * output. One listener here rather than a clearing line in twenty-odd handlers.
 *
 * ponytail: clears the panel but cannot cancel a request already in flight, so a slow
 * response can still repaint after the field was edited. Give each section a generation
 * token that handlers check before writing if that ever shows up in practice.
 */
function retireSectionOutput(node) {
    const section = node?.closest?.('.page-section');
    if (!section) return;

    section.querySelectorAll('.response-area, .result-panel').forEach(panel => {
        panel.innerHTML = '';
        if (panel.classList.contains('response-area')) panel.style.display = 'none';
    });
}

document.addEventListener('input', event => retireSectionOutput(event.target), true);
document.addEventListener('submit', event => retireSectionOutput(event.target), true);
document.addEventListener('click', event => retireSectionOutput(event.target.closest('.btn')), true);

// Notices: a corner stack, so a failed call never blocks the page like alert() did
function toast(message, isError) {
    let stack = document.querySelector('.toast-stack');
    if (!stack) {
        stack = document.createElement('div');
        stack.className = 'toast-stack';
        document.body.appendChild(stack);
    }
    const el = document.createElement('div');
    el.className = 'toast' + (isError ? ' err' : '');
    el.setAttribute('role', isError ? 'alert' : 'status');
    el.textContent = message;
    stack.appendChild(el);
    setTimeout(() => el.remove(), isError ? 8000 : 4000);
}

function showError(message) {
    toast(message, true);
}

function showSuccess(message) {
    toast(message, false);
}

// Handle API errors
function handleApiError(error, context = '') {
    console.error(`API Error ${context}:`, error);
    const message = error.message || 'An error occurred';
    showError(`Error ${context}: ${message}`);
}

// Navigate back to dashboard
function goToDashboard() {
    window.location.href = 'dashboard.html';
}

// Logout function
function handleLogout() {
    if (confirm('Are you sure you want to logout?')) {
        sessionStorage.clear();
        window.location.href = '../login.html';
    }
}

// Navigation lives here, not duplicated into eight pages.
const NAV = [
    ['Overview', [['dashboard.html', 'Overview']]],
    ['Trading', [['orders.html', 'Orders'], ['fulfilment.html', 'Fulfilment'], ['clients.html', 'Customers']]],
    ['Merchandising', [['pricing.html', 'Pricing & promotions'], ['inventory.html', 'Inventory']]],
    ['Finance', [['finance.html', 'Approvals']]],
    ['Platform', [['graph.html', 'Federated graph']]]
];

// ponytail: the rail is injected rather than pasted into every page. The console is
// behind a sessionStorage token and dead without JS anyway, so no-JS render is moot.
function renderRail() {
    if (document.querySelector('.rail')) return;
    const here = location.pathname.split('/').pop() || 'dashboard.html';

    const groups = NAV.map(([group, links]) => {
        const items = links.map(([href, label]) =>
            `<a href="${href}"${href === here ? ' class="active" aria-current="page"' : ''}>${label}</a>`
        ).join('');
        return `<div class="rail-group">${group}</div>${items}`;
    }).join('');

    const rail = document.createElement('nav');
    rail.className = 'rail';
    rail.setAttribute('aria-label', 'Console sections');
    rail.innerHTML =
        `<div class="rail-brand"><strong>DE-Store</strong><span>Retail operations console</span></div>
         <div class="rail-nav">${groups}</div>
         <div class="rail-foot"><span>Gateway :8080</span><span class="env-tag">LOCAL</span></div>`;
    document.body.prepend(rail);
}

// Initialize page header with user info
function initializePageHeader() {
    renderRail();

    const username = sessionStorage.getItem('username');
    const role = sessionStorage.getItem('role');
    const header = document.querySelector('.header');

    // The page's own <h1> stays the source of the title; the rail replaces the back button.
    if (header) {
        const title = header.querySelector('h1');
        header.innerHTML =
            `<div class="header-left"><h1>${title ? title.textContent : 'DE-Store'}</h1></div>
             <div class="user-info">
                 <span class="user-name" id="userName"></span>
                 <button class="logout-btn" onclick="handleLogout()">Sign out</button>
             </div>`;
    }

    const userNameElement = document.getElementById('userName');
    if (userNameElement && username) {
        userNameElement.innerHTML = `<b>${username}</b> · ${role || 'User'}`;
    }
}

// Format date for display
function formatDate(dateString) {
    if (!dateString) return 'N/A';
    const date = new Date(dateString);
    return date.toLocaleString();
}
