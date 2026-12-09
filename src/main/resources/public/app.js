'use strict';

// ---------- Small helpers ----------

const $ = (id) => document.getElementById(id);

/** Creates an element. Text is always set with textContent, so nothing typed by users can run as code. */
function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  for (const [key, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;
    if (key === 'className') node.className = value;
    else if (key === 'text') node.textContent = value;
    else if (key.startsWith('on')) node.addEventListener(key.slice(2), value);
    else node.setAttribute(key, value === true ? '' : value);
  }
  for (const child of children) {
    if (child !== null && child !== undefined) node.append(child);
  }
  return node;
}

function money(cents) {
  const abs = Math.abs(cents);
  const dollars = Math.floor(abs / 100).toLocaleString('en-US');
  const rest = String(abs % 100).padStart(2, '0');
  return (cents < 0 ? '-' : '') + '$' + dollars + '.' + rest;
}

function today() {
  const d = new Date();
  return d.getFullYear() + '-' + String(d.getMonth() + 1).padStart(2, '0') + '-' + String(d.getDate()).padStart(2, '0');
}

function debounce(fn, ms) {
  let timer;
  return (...args) => {
    clearTimeout(timer);
    timer = setTimeout(() => fn(...args), ms);
  };
}

let toastTimer;
function toast(message) {
  const t = $('toast');
  t.textContent = message;
  t.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => t.classList.remove('show'), 2600);
}

// ---------- Talking to the server ----------

class ApiError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

async function api(method, path, body) {
  const options = { method, headers: {}, credentials: 'same-origin' };
  if (body !== undefined) {
    options.headers['Content-Type'] = 'application/json';
    options.body = JSON.stringify(body);
  }
  let response;
  try {
    response = await fetch(path, options);
  } catch (e) {
    throw new ApiError(0, "Can't reach the server. Check your internet connection.");
  }
  let data = null;
  try {
    data = await response.json();
  } catch (e) {
    // not JSON
  }
  if (!response.ok) {
    const message = (data && data.error) || 'Something went wrong (error ' + response.status + ').';
    if (response.status === 401 && path !== '/api/login') {
      showLogin();
    }
    throw new ApiError(response.status, message);
  }
  return data;
}

// ---------- App state ----------

const state = {
  session: null,
  meta: null,
  members: [],
  transactions: [],
  tab: 'transactions',
  selectedMember: '',
};

// ---------- Theme ----------

function applyTheme(theme) {
  document.documentElement.dataset.theme = theme;
  localStorage.setItem('theme', theme);
}

function initTheme() {
  const saved = localStorage.getItem('theme');
  const prefersDark = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches;
  applyTheme(saved || (prefersDark ? 'dark' : 'light'));
  $('themeButton').addEventListener('click', () => {
    applyTheme(document.documentElement.dataset.theme === 'dark' ? 'light' : 'dark');
  });
}

// ---------- Login ----------

function showLogin() {
  state.session = null;
  $('appScreen').hidden = true;
  $('loginScreen').hidden = false;
  $('loginPassword').value = '';
  $('loginName').value = localStorage.getItem('name') || '';
  $('loginPassword').focus();
}

async function startApp(session) {
  state.session = session;
  document.body.classList.toggle('viewer', !session.canEdit);
  $('whoAmI').textContent = session.name + (session.canEdit ? ' · editor' : ' · viewer');
  $('loginScreen').hidden = true;
  $('appScreen').hidden = false;
  if (!state.meta) {
    state.meta = await api('GET', '/api/meta');
    fillMetaOptions();
  }
  await refreshAll();
}

function initLogin() {
  $('loginForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    const error = $('loginError');
    error.hidden = true;
    const button = e.submitter || $('loginForm').querySelector('button');
    button.disabled = true;
    try {
      const name = $('loginName').value.trim();
      const session = await api('POST', '/api/login', { password: $('loginPassword').value, name });
      if (name) localStorage.setItem('name', name);
      await startApp(session);
    } catch (err) {
      error.textContent = err.message;
      error.hidden = false;
    } finally {
      button.disabled = false;
    }
  });
  $('logoutButton').addEventListener('click', async () => {
    try {
      await api('POST', '/api/logout');
    } finally {
      showLogin();
    }
  });
}

// ---------- Loading data ----------

async function refreshAll() {
  await Promise.all([loadSummary(), loadTransactions()]);
  if (state.tab === 'reports') await loadReport();
  if (state.tab === 'history') await loadHistory();
}

async function loadSummary() {
  const summary = await api('GET', '/api/summary');
  state.members = summary.members;
  $('clubTotal').textContent = money(summary.clubTotalCents);
  renderMembers();
  fillMemberFilter();
}

function filterParams() {
  const params = new URLSearchParams();
  const add = (key, value) => { if (value) params.set(key, value); };
  add('member', $('fMember').value);
  add('type', $('fType').value);
  add('category', $('fCategory').value);
  add('from', $('fFrom').value);
  add('to', $('fTo').value);
  add('min', validMoney($('fMin')));
  add('max', validMoney($('fMax')));
  add('q', $('fText').value.trim());
  add('sort', $('fSort').value);
  if ($('fVoided').checked) params.set('voided', 'true');
  return params;
}

/** Returns the box's amount if it's a valid number, marking it red if not. */
function validMoney(input) {
  const value = input.value.trim().replace(/[$,]/g, '');
  const ok = value === '' || /^\d+(\.\d{1,2})?$/.test(value);
  input.classList.toggle('invalid', !ok);
  return ok ? value : '';
}

async function loadTransactions() {
  const params = filterParams();
  state.transactions = await api('GET', '/api/transactions?' + params);
  $('exportTx').href = '/api/export/transactions.csv?' + params;
  const active = ['member', 'type', 'category', 'from', 'to', 'min', 'max', 'q', 'voided']
    .filter((k) => params.has(k)).length;
  $('filterCount').textContent = active;
  $('filterCount').hidden = active === 0;
  renderTransactions();
}

// ---------- Members ----------

function renderMembers() {
  const list = $('memberList');
  list.replaceChildren();
  $('noMembers').hidden = state.members.length > 0;
  for (const m of state.members) {
    const item = el('li', {
      className: String(m.id) === state.selectedMember ? 'selected' : '',
      title: 'Show only ' + m.name + "'s transactions",
      onclick: () => selectMember(String(m.id)),
    },
    el('span', { className: 'name', text: m.name }),
    el('span', { className: 'bal', text: money(m.balanceCents) }));
    if (state.session.canEdit) {
      item.append(el('button', {
        className: 'remove', type: 'button', title: 'Remove ' + m.name, 'aria-label': 'Remove ' + m.name, text: '×',
        onclick: (e) => { e.stopPropagation(); confirmRemoveMember(m); },
      }));
    }
    list.append(item);
  }
}

function selectMember(id) {
  state.selectedMember = state.selectedMember === id ? '' : id;
  $('fMember').value = state.selectedMember;
  renderMembers();
  showTab('transactions');
  loadTransactions().catch(showError);
}

function fillMemberFilter() {
  const select = $('fMember');
  const current = select.value;
  select.replaceChildren(el('option', { value: '', text: 'All members' }));
  for (const m of state.members) select.append(el('option', { value: m.id, text: m.name }));
  select.value = state.members.some((m) => String(m.id) === current) ? current : '';
  state.selectedMember = select.value;
}

function initMembers() {
  $('addMemberForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    const input = $('newMemberName');
    try {
      const m = await api('POST', '/api/members', { name: input.value });
      input.value = '';
      toast('Added ' + m.name);
      await refreshAll();
    } catch (err) {
      showError(err);
    }
  });
}

function confirmRemoveMember(m) {
  openConfirm({
    title: 'Remove ' + m.name + '?',
    text: 'Their past transactions will be kept. They must hold $0.00 before they can be removed.',
    okLabel: 'Remove',
    withReason: false,
    action: async () => {
      await api('DELETE', '/api/members/' + m.id);
      toast('Removed ' + m.name);
    },
  });
}

// ---------- Transactions ----------

function renderTransactions() {
  const body = $('txBody');
  body.replaceChildren();
  let net = 0;
  for (const t of state.transactions) {
    if (!t.voided) net += t.type === 'INCOME' ? t.amountCents : t.type === 'EXPENSE' ? -t.amountCents : 0;
    const sign = t.type === 'INCOME' ? '+' : t.type === 'EXPENSE' ? '−' : '';
    const amountClass = t.type === 'INCOME' ? 'income' : t.type === 'EXPENSE' ? 'expense' : '';
    const actions = el('td', { className: 'row-actions editor-only' });
    if (!t.voided && state.session.canEdit) {
      actions.append(
        el('button', { className: 'link', type: 'button', text: 'Edit', onclick: () => openTxDialog(t.type, t) }),
        el('button', { className: 'link danger-text', type: 'button', text: 'Void', onclick: () => confirmVoid(t) }));
    }
    body.append(el('tr', { className: t.voided ? 'voided' : '' },
      el('td', { className: 'id', text: '#' + t.id }),
      el('td', { className: 'date', text: t.date }),
      el('td', { className: 'type', text: t.typeLabel }),
      el('td', { className: 'category', text: t.categoryLabel }),
      el('td', { className: 'members', text: t.members }),
      el('td', { className: 'num amount ' + (t.voided ? '' : amountClass), text: sign + money(t.amountCents) }),
      el('td', { className: 'note', text: t.note }),
      el('td', { className: 'status', text: t.status === 'Active' ? '' : t.status }),
      actions));
  }
  $('noTx').hidden = state.transactions.length > 0;
  const n = state.transactions.length;
  $('txCount').textContent = n + (n === 1 ? ' transaction' : ' transactions') + ' · net ' + money(net);
}

function fillMetaOptions() {
  for (const c of state.meta.categories) {
    $('fCategory').append(el('option', { value: c.id, text: c.label }));
  }
  for (const s of state.meta.sortOrders) {
    $('fSort').append(el('option', { value: s.id, text: s.label }));
  }
}

function initFilters() {
  const reload = debounce(() => loadTransactions().catch(showError), 250);
  for (const id of ['fType', 'fCategory', 'fSort', 'fFrom', 'fTo', 'fVoided']) {
    $(id).addEventListener('change', reload);
  }
  for (const id of ['fMin', 'fMax', 'fText']) {
    $(id).addEventListener('input', reload);
  }
  $('fMember').addEventListener('change', () => {
    state.selectedMember = $('fMember').value;
    renderMembers();
    reload();
  });
  $('clearFilters').addEventListener('click', () => {
    for (const id of ['fMember', 'fType', 'fCategory', 'fFrom', 'fTo', 'fMin', 'fMax', 'fText']) $(id).value = '';
    $('fSort').selectedIndex = 0;
    $('fVoided').checked = false;
    $('fMin').classList.remove('invalid');
    $('fMax').classList.remove('invalid');
    state.selectedMember = '';
    renderMembers();
    reload();
  });
  // Show filters open on big screens, closed on phones
  $('filters').open = window.innerWidth > 900;
}

// ---------- Add / edit dialog ----------

let editing = null;

function openTxDialog(type, transaction) {
  const needed = type === 'TRANSFER' ? 2 : 1;
  if (!transaction && state.members.length < needed) {
    showError(new Error(type === 'TRANSFER'
      ? 'You need at least two members to make a transfer.'
      : 'Add a member first, on the left (or above on a phone).'));
    return;
  }
  editing = transaction || null;
  $('txTitle').textContent = editing ? 'Edit transaction #' + editing.id : 'New ' + type.toLowerCase();
  $('txSave').textContent = editing ? 'Save changes' : 'Save';
  $('txType').value = type;
  for (const id of ['txMember', 'txTo']) {
    const select = $(id);
    select.replaceChildren();
    for (const m of state.members) {
      select.append(el('option', { value: m.id, text: m.name + '  (holds ' + money(m.balanceCents) + ')' }));
    }
  }
  $('txDate').value = editing ? editing.date : today();
  $('txAmount').value = editing ? (editing.amountCents / 100).toFixed(2) : '';
  $('txNote').value = editing ? editing.note : '';
  $('txReason').value = '';
  $('txReasonRow').hidden = !editing;
  $('txError').hidden = true;
  updateTxType(editing ? editing.category : null);
  if (editing) {
    $('txMember').value = editing.memberId;
    if (editing.toMemberId) $('txTo').value = editing.toMemberId;
  } else if (state.selectedMember) {
    $('txMember').value = state.selectedMember;
  }
  pickDifferentRecipient();
  $('txDialog').showModal();
  $('txAmount').focus();
}

/** Updates labels and the category list to fit income, expense or transfer. */
function updateTxType(keepCategory) {
  const type = $('txType').value;
  const previous = keepCategory || $('txCategory').value;
  const select = $('txCategory');
  select.replaceChildren();
  const key = type === 'INCOME' ? 'income' : type === 'EXPENSE' ? 'expense' : 'transfer';
  for (const c of state.meta.categories.filter((c) => c[key])) {
    select.append(el('option', { value: c.id, text: c.label }));
  }
  if ([...select.options].some((o) => o.value === previous)) select.value = previous;
  $('txCategoryRow').hidden = type === 'TRANSFER';
  $('txToRow').hidden = type !== 'TRANSFER';
  $('txMemberLabel').textContent = type === 'INCOME' ? 'Now held by' : type === 'EXPENSE' ? 'Paid by' : 'From';
  $('txNote').placeholder = type === 'INCOME' ? 'e.g. Dues from Alex Kim'
    : type === 'EXPENSE' ? 'e.g. Fall conference registration' : 'e.g. Handing over the cash box';
  pickDifferentRecipient();
}

function pickDifferentRecipient() {
  if ($('txType').value !== 'TRANSFER' || $('txTo').value !== $('txMember').value) return;
  const other = [...$('txTo').options].find((o) => o.value !== $('txMember').value);
  if (other) $('txTo').value = other.value;
}

function initTxDialog() {
  document.querySelectorAll('[data-new]').forEach((b) => b.addEventListener('click', () => openTxDialog(b.dataset.new)));
  $('txType').addEventListener('change', () => updateTxType(null));
  $('txMember').addEventListener('change', pickDifferentRecipient);
  $('txCancel').addEventListener('click', () => $('txDialog').close());
  $('txForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    const body = {
      type: $('txType').value,
      date: $('txDate').value,
      amount: $('txAmount').value,
      category: $('txType').value === 'TRANSFER' ? 'TRANSFER' : $('txCategory').value,
      memberId: Number($('txMember').value),
      toMemberId: $('txType').value === 'TRANSFER' ? Number($('txTo').value) : null,
      note: $('txNote').value,
      reason: $('txReason').value,
    };
    $('txSave').disabled = true;
    try {
      if (editing) {
        await api('PUT', '/api/transactions/' + editing.id, body);
        toast('Changes saved — the old version is kept in the history');
      } else {
        await api('POST', '/api/transactions', body);
        toast('Saved');
      }
      $('txDialog').close();
      await refreshAll();
    } catch (err) {
      $('txError').textContent = err.message;
      $('txError').hidden = false;
    } finally {
      $('txSave').disabled = false;
    }
  });
}

// ---------- Confirm dialog (void / remove) ----------

let confirmAction = null;

function openConfirm({ title, text, okLabel, withReason, action }) {
  $('confirmTitle').textContent = title;
  $('confirmText').textContent = text;
  $('confirmOk').textContent = okLabel;
  $('confirmReasonRow').hidden = !withReason;
  $('confirmReason').value = '';
  $('confirmError').hidden = true;
  confirmAction = action;
  $('confirmDialog').showModal();
}

function confirmVoid(t) {
  openConfirm({
    title: 'Void transaction #' + t.id + '?',
    text: t.typeLabel + ' of ' + money(t.amountCents) + ' (' + t.members + ', ' + t.date + '). '
      + 'It stays in the records, marked as voided, and stops counting toward balances.',
    okLabel: 'Void',
    withReason: true,
    action: async (reason) => {
      await api('POST', '/api/transactions/' + t.id + '/void', { reason });
      toast('Voided #' + t.id);
    },
  });
}

function initConfirm() {
  $('confirmCancel').addEventListener('click', () => $('confirmDialog').close());
  $('confirmForm').addEventListener('submit', async (e) => {
    e.preventDefault();
    $('confirmOk').disabled = true;
    try {
      await confirmAction($('confirmReason').value);
      $('confirmDialog').close();
      await refreshAll();
    } catch (err) {
      $('confirmError').textContent = err.message;
      $('confirmError').hidden = false;
    } finally {
      $('confirmOk').disabled = false;
    }
  });
}

// ---------- Reports ----------

async function loadReport() {
  const group = $('reportGroup').value;
  const report = await api('GET', '/api/reports?group=' + group);
  $('exportReport').href = '/api/export/summary.csv?group=' + group;
  $('reportLabel').textContent = group === 'month' ? 'Month' : 'Category';

  const totals = $('reportTotals');
  totals.replaceChildren(
    el('div', {}, el('span', { className: 'muted small', text: 'Total income' }),
      el('strong', { className: 'income', text: money(report.incomeCents) })),
    el('div', {}, el('span', { className: 'muted small', text: 'Total expenses' }),
      el('strong', { className: 'expense', text: money(report.expenseCents) })),
    el('div', {}, el('span', { className: 'muted small', text: 'Net' }),
      el('strong', { text: money(report.netCents) })));

  const max = Math.max(1, ...report.rows.map((r) => Math.max(r.incomeCents, r.expenseCents)));
  const chart = $('chart');
  chart.replaceChildren();
  if (report.rows.length === 0) {
    chart.append(el('p', { className: 'empty', text: 'No income or expenses recorded yet.' }));
  }
  const barLine = (cents, kind) => {
    const line = el('div', { className: 'bar-line' });
    if (cents > 0) {
      const bar = el('div', { className: 'bar ' + kind });
      bar.style.width = Math.max(1, (cents / max) * 80) + '%';
      line.append(bar, el('span', { text: money(cents) }));
    }
    return line;
  };
  const body = $('reportBody');
  body.replaceChildren();
  for (const r of report.rows) {
    chart.append(el('div', { className: 'chart-row' },
      el('div', { className: 'chart-label', text: r.label, title: r.label }),
      el('div', { className: 'bars' }, barLine(r.incomeCents, 'income'), barLine(r.expenseCents, 'expense'))));
    body.append(el('tr', {},
      el('td', { text: r.label }),
      el('td', { className: 'num income', text: money(r.incomeCents) }),
      el('td', { className: 'num expense', text: money(r.expenseCents) }),
      el('td', { className: 'num' + (r.netCents < 0 ? ' expense' : ''), text: money(r.netCents) })));
  }
}

// ---------- History ----------

async function loadHistory() {
  const entries = await api('GET', '/api/history');
  const list = $('historyList');
  list.replaceChildren();
  if (entries.length === 0) list.append(el('li', { className: 'empty', text: 'Nothing has happened yet.' }));
  for (const h of entries) {
    const when = new Date(h.time).toLocaleString([], { dateStyle: 'medium', timeStyle: 'short' });
    list.append(el('li', {},
      el('div', { className: 'meta' },
        el('span', { className: 'action', text: h.action + (h.transactionId ? ' #' + h.transactionId : '') }),
        el('span', { text: when }),
        h.actor ? el('span', { text: 'by ' + h.actor }) : null),
      el('div', { className: 'details', text: h.details })));
  }
}

// ---------- Tabs ----------

function showTab(name) {
  state.tab = name;
  document.querySelectorAll('.tab').forEach((t) => t.classList.toggle('active', t.dataset.tab === name));
  for (const panel of ['transactions', 'reports', 'history']) {
    $('tab-' + panel).hidden = panel !== name;
  }
  if (name === 'reports') loadReport().catch(showError);
  if (name === 'history') loadHistory().catch(showError);
}

function showError(err) {
  if (err instanceof ApiError && err.status === 401) return; // the login screen is already showing
  toast(err.message);
}

// ---------- Start ----------

document.addEventListener('DOMContentLoaded', async () => {
  initTheme();
  initLogin();
  initMembers();
  initFilters();
  initTxDialog();
  initConfirm();
  document.querySelectorAll('.tab').forEach((t) => t.addEventListener('click', () => showTab(t.dataset.tab)));
  $('reportGroup').addEventListener('change', () => loadReport().catch(showError));
  // Refresh when coming back to the tab, so you see what others changed
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && state.session) refreshAll().catch(showError);
  });
  try {
    const session = await api('GET', '/api/session');
    await startApp(session);
  } catch (err) {
    if (!(err instanceof ApiError && err.status === 401)) {
      showLogin();
      $('loginError').textContent = err.message;
      $('loginError').hidden = false;
    }
  }
});
