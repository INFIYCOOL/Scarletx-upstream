import test from 'node:test';
import assert from 'node:assert/strict';

// ---------------------------------------------------------------------------
// Global browser/DOM mocks installed BEFORE importing webSyncBridge.ts
// ---------------------------------------------------------------------------

const storageMap = new Map();
globalThis.localStorage = {
  getItem(key) {
    return storageMap.has(key) ? storageMap.get(key) : null;
  },
  setItem(key, value) {
    storageMap.set(key, String(value));
  },
  removeItem(key) {
    storageMap.delete(key);
  },
  clear() {
    storageMap.clear();
  },
};

const openedUrls = [];
let reloadCount = 0;

globalThis.location = {
  protocol: 'http:',
  host: '127.0.0.1:8765',
  reload() {
    reloadCount += 1;
  },
};

globalThis.window = {
  setInterval: (...args) => setInterval(...args),
  clearInterval: (id) => clearInterval(id),
  setTimeout: (...args) => setTimeout(...args),
  clearTimeout: (id) => clearTimeout(id),
  open: (url, target, features) => {
    openedUrls.push({ url, target, features });
    return null;
  },
};

if (!globalThis.navigator) {
  globalThis.navigator = {};
}
globalThis.navigator.clipboard = {
  writeText: async () => {},
};

class MockWebSocket {
  static CONNECTING = 0;
  static OPEN = 1;
  static CLOSING = 2;
  static CLOSED = 3;
  static instances = [];

  constructor(url) {
    this.url = url;
    this.readyState = MockWebSocket.CONNECTING;
    this.sentFrames = [];
    this.onopen = null;
    this.onmessage = null;
    this.onclose = null;
    this.onerror = null;
    MockWebSocket.instances.push(this);
  }

  send(data) {
    this.sentFrames.push(JSON.parse(data));
  }

  close() {
    this.readyState = MockWebSocket.CLOSED;
    if (this.onclose) this.onclose();
  }

  // Test helpers
  simulateOpen() {
    this.readyState = MockWebSocket.OPEN;
    if (this.onopen) this.onopen();
  }

  simulateServerMessage(obj) {
    if (this.onmessage) {
      this.onmessage({ data: JSON.stringify(obj) });
    }
  }
}

globalThis.WebSocket = MockWebSocket;

const fetchCalls = [];
let fetchImpl = async () => ({
  ok: true,
  status: 200,
  json: async () => ({ ok: true, data: {} }),
});

globalThis.fetch = async (url, init) => {
  fetchCalls.push({ url, init });
  return fetchImpl(url, init);
};

// Dynamic import after mocks are in place so module-level `new WebSyncBridge()` succeeds cleanly
const { WebSyncBridge } = await import('../webview/src/webSyncBridge.ts');

function resetHarness() {
  storageMap.clear();
  openedUrls.length = 0;
  reloadCount = 0;
  MockWebSocket.instances.length = 0;
  fetchCalls.length = 0;
  fetchImpl = async () => ({
    ok: true,
    status: 200,
    json: async () => ({ ok: true, data: {} }),
  });
}

function createConnectedBridge() {
  const bridge = new WebSyncBridge();
  const emitted = [];
  bridge.onMessage((m) => emitted.push(m));
  bridge.connect();
  const ws = MockWebSocket.instances[MockWebSocket.instances.length - 1];
  ws.simulateOpen();
  return { bridge, ws, emitted };
}

// ---------------------------------------------------------------------------
// Tests
// ---------------------------------------------------------------------------

test('root settings page emits Tools, Device & Pets along with Phase 1-3 and category links', () => {
  resetHarness();
  const { bridge, ws, emitted } = createConnectedBridge();

  ws.simulateServerMessage({
    type: 'snapshot',
    seq: 1,
    settings: [
      { key: 'command_sandbox_enabled', title: 'Sandbox', category: 'Commands & Permissions', type: 'boolean', value: true },
    ],
  });
  emitted.length = 0;

  bridge.send({ type: 'requestSettings', page: 'root' });

  const settingsMsg = emitted.find((m) => m.type === 'settings');
  assert.ok(settingsMsg, 'Expected settings message for root');
  const page = settingsMsg.page;
  assert.equal(page.id, 'root');

  const sectionById = Object.fromEntries(page.sections.map((s) => [s.id, s]));

  // Phase 4: Tools, Device & Pets
  assert.ok(sectionById['tools-device-pets'], 'Expected tools-device-pets section');
  assert.equal(sectionById['tools-device-pets'].title, 'Tools, Device & Pets');
  const phase4Ids = sectionById['tools-device-pets'].items.map((i) => i.id);
  assert.deepEqual(phase4Ids, [
    'MCP',
    'SKILLS_PLUGINS',
    'WEBVIEW_EXTENSIONS',
    'SERVERS',
    'GITHUB',
    'NETWORK_INTERCEPTOR',
    'ANDROID_AUTOMATION',
    'ADB_CONNECT',
    'REA',
    'ANDROID_DEV',
    'PETS',
  ]);

  // Phase 3: Agents & Jarvis
  assert.ok(sectionById['agents-jarvis'], 'Expected agents-jarvis section');
  assert.deepEqual(
    sectionById['agents-jarvis'].items.map((i) => i.id),
    ['AGENTS', 'ANTIGRAVITY', 'OPENCODE', 'CODEX', 'JARVIS'],
  );

  // Phase 2: Context, Memory & Commands
  assert.ok(sectionById['context-memory'], 'Expected context-memory section');
  assert.deepEqual(
    sectionById['context-memory'].items.map((i) => i.id),
    ['GLOBAL_CONTEXT', 'AGENT_MEMORY', 'AGENT_HISTORY', 'SLASH_COMMANDS', 'PROJECT_CHECKPOINTS'],
  );

  // Phase 1: System & Diagnostics
  assert.ok(sectionById['system-info'], 'Expected system-info section');
  assert.deepEqual(
    sectionById['system-info'].items.map((i) => i.id),
    ['UPDATES', 'DIAGNOSTICS', 'UTILITIES', 'TROUBLESHOOT', 'CHANGELOG', 'ABOUT'],
  );

  // Category links preserved; Themes, Appearance and Files open from the row list, not the page body
  assert.deepEqual(sectionById['categories'].items.map((i) => i.id), ['cat:Commands & Permissions']);
  assert.equal(sectionById['web-appearance'], undefined);

  bridge.disconnect();
});

test('settings_get_page resolves via WS ack correlated by reqId, normalizes page.id, and emits error page on failure', async () => {
  resetHarness();
  const { bridge, ws, emitted } = createConnectedBridge();

  // Request alias pageId 'agy.cli'; host responds with canonical page.id 'AGY_CLI'
  bridge.send({ type: 'requestSettings', page: 'agy.cli' });
  const getCmd = ws.sentFrames.find((f) => f.type === 'cmd' && f.action === 'settings_get_page');
  assert.ok(getCmd, 'Expected settings_get_page WS frame');
  assert.equal(getCmd.payload.page, 'agy.cli');
  assert.ok(typeof getCmd.reqId === 'string' && getCmd.reqId.length > 0);

  ws.simulateServerMessage({
    type: 'ack',
    reqId: getCmd.reqId,
    ok: true,
    data: {
      page: {
        id: 'AGY_CLI',
        title: 'Antigravity Account & CLI',
        sections: [{ id: 'sec1', title: 'CLI', items: [] }],
      },
    },
  });

  await new Promise((r) => setTimeout(r, 0));

  const loaded = emitted.find((m) => m.type === 'settings');
  assert.ok(loaded, 'Expected settings message after ack');
  assert.equal(loaded.page.id, 'agy.cli', 'page.id must be normalized to requested pageId');
  assert.equal(loaded.page.title, 'Antigravity Account & CLI');

  // Failure response emits error SettingsPage
  emitted.length = 0;
  bridge.send({ type: 'requestSettings', page: 'UNKNOWN_PAGE' });
  const failCmd = ws.sentFrames.filter((f) => f.action === 'settings_get_page').pop();
  ws.simulateServerMessage({
    type: 'ack',
    reqId: failCmd.reqId,
    ok: false,
    error: 'Unknown settings page: UNKNOWN_PAGE',
  });

  await new Promise((r) => setTimeout(r, 0));

  const errPageMsg = emitted.find((m) => m.type === 'settings');
  assert.ok(errPageMsg, 'Expected error SettingsPage on failed ack');
  assert.equal(errPageMsg.page.id, 'UNKNOWN_PAGE');
  assert.deepEqual(errPageMsg.page.sections, []);
  assert.equal(errPageMsg.page.error, 'Unknown settings page: UNKNOWN_PAGE');

  // Matched ack must suppress generic ack error toast
  const toasts = emitted.filter((m) => m.type === 'toast');
  assert.equal(toasts.length, 0);

  bridge.disconnect();
});

test('settingAction and settingChange route host-managed vs cat:* vs root, suppress duplicate toasts, handle warning fallback & openUrl', async () => {
  resetHarness();
  const { bridge, ws, emitted } = createConnectedBridge();

  ws.simulateServerMessage({
    type: 'snapshot',
    seq: 1,
    settings: [
      { key: 'command_sandbox_enabled', title: 'Sandbox', category: 'Commands & Permissions', type: 'boolean', value: true },
      { key: 'max_steps', title: 'Max Steps', category: 'Agent', type: 'number', value: 10 },
    ],
  });
  emitted.length = 0;

  // 1. Host-managed settingChange (checklist string[] + rowId toggle) -> settings_change
  bridge.send({
    type: 'settingChange',
    page: 'AGENT_MEMORY',
    id: 'mem_agents',
    value: ['AGY', 'CODEX'],
  });
  let cmd = ws.sentFrames.pop();
  assert.equal(cmd.action, 'settings_change');
  assert.deepEqual(cmd.payload, {
    page: 'AGENT_MEMORY',
    id: 'mem_agents',
    value: ['AGY', 'CODEX'],
    rowId: null,
  });
  // settingDone must NOT emit before ack arrives
  assert.equal(emitted.filter((m) => m.type === 'settingDone').length, 0);

  ws.simulateServerMessage({
    type: 'ack',
    reqId: cmd.reqId,
    ok: true,
    data: {
      ok: true,
      message: 'Memory agents updated',
      level: 'info',
      page: { id: 'CANONICAL_IGNORED', title: 'Agent Memory', sections: [] },
    },
  });
  await new Promise((r) => setTimeout(r, 0));

  assert.equal(emitted.find((m) => m.type === 'settings').page.id, 'AGENT_MEMORY');
  assert.deepEqual(emitted.find((m) => m.type === 'toast'), {
    type: 'toast',
    level: 'info',
    message: 'Memory agents updated',
  });
  assert.deepEqual(emitted.find((m) => m.type === 'settingDone'), {
    type: 'settingDone',
    page: 'AGENT_MEMORY',
    id: 'mem_agents',
    rowId: null,
    actionId: null,
    ok: true,
    error: null,
  });

  // Row toggle preserves rowId
  emitted.length = 0;
  bridge.send({
    type: 'settingChange',
    page: 'MCP',
    id: 'mcp_servers_list',
    rowId: 'browser_mcp',
    value: false,
  });
  cmd = ws.sentFrames.pop();
  assert.equal(cmd.action, 'settings_change');
  assert.equal(cmd.payload.rowId, 'browser_mcp');
  assert.equal(cmd.payload.value, false);
  ws.simulateServerMessage({ type: 'ack', reqId: cmd.reqId, ok: true, data: { ok: true } });
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(emitted.find((m) => m.type === 'settingDone').rowId, 'browser_mcp');

  // 2. cat:* and root settingChange -> update_setting
  emitted.length = 0;
  bridge.send({
    type: 'settingChange',
    page: 'cat:Commands & Permissions',
    id: 'command_sandbox_enabled',
    value: false,
  });
  cmd = ws.sentFrames.pop();
  assert.equal(cmd.action, 'update_setting');
  assert.deepEqual(cmd.payload, { key: 'command_sandbox_enabled', value: false });
  ws.simulateServerMessage({ type: 'ack', reqId: cmd.reqId, ok: true, data: {} });
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(emitted.find((m) => m.type === 'settingDone').ok, true);

  emitted.length = 0;
  bridge.send({
    type: 'settingChange',
    page: 'root',
    id: 'max_steps',
    value: '25',
  });
  cmd = ws.sentFrames.pop();
  assert.equal(cmd.action, 'update_setting');
  assert.deepEqual(cmd.payload, { key: 'max_steps', value: 25 });
  ws.simulateServerMessage({ type: 'ack', reqId: cmd.reqId, ok: true, data: {} });
  await new Promise((r) => setTimeout(r, 0));
  assert.equal(emitted.find((m) => m.type === 'settingDone').ok, true);

  // 3. settingAction with androidOnlyFallback -> single warning toast, NO duplicate generic error toast
  emitted.length = 0;
  bridge.send({
    type: 'settingAction',
    page: 'PETS',
    id: 'import_pet_zip',
  });
  cmd = ws.sentFrames.pop();
  assert.equal(cmd.action, 'settings_action');
  assert.deepEqual(cmd.payload, {
    page: 'PETS',
    id: 'import_pet_zip',
    rowId: null,
    actionId: null,
    values: null,
  });
  ws.simulateServerMessage({
    type: 'ack',
    reqId: cmd.reqId,
    ok: false,
    error: 'Import Pet Pack (.zip) is only available in the AntiGem Android app',
    data: {
      ok: false,
      androidOnlyFallback: true,
      level: 'warning',
      message: 'Import Pet Pack (.zip) is only available in the AntiGem Android app: use Settings -> Pets.',
    },
  });
  await new Promise((r) => setTimeout(r, 0));

  const toasts = emitted.filter((m) => m.type === 'toast');
  assert.equal(toasts.length, 1, 'Duplicate generic error toast must be suppressed');
  assert.equal(toasts[0].level, 'warning');
  assert.match(toasts[0].message, /Android app/);
  const done = emitted.find((m) => m.type === 'settingDone');
  assert.equal(done.ok, false);

  // 4. settingAction with openUrl triggers window.open
  emitted.length = 0;
  bridge.send({
    type: 'settingAction',
    page: 'ABOUT',
    id: 'open_github',
  });
  cmd = ws.sentFrames.pop();
  ws.simulateServerMessage({
    type: 'ack',
    reqId: cmd.reqId,
    ok: true,
    data: {
      ok: true,
      openUrl: 'https://github.com/pranay-shah-live/antigem-fork',
      message: 'Opening GitHub',
      level: 'info',
    },
  });
  await new Promise((r) => setTimeout(r, 0));

  assert.deepEqual(openedUrls, [
    {
      url: 'https://github.com/pranay-shah-live/antigem-fork',
      target: '_blank',
      features: 'noopener,noreferrer',
    },
  ]);

  // 5. Unmatched WS ack with ok: false still retains fallback error toast
  emitted.length = 0;
  ws.simulateServerMessage({
    type: 'ack',
    reqId: 'unmatched-req-id',
    ok: false,
    error: 'Unmatched background failure',
  });
  assert.deepEqual(emitted.filter((m) => m.type === 'toast'), [
    { type: 'toast', level: 'error', message: 'Unmatched background failure' },
  ]);

  bridge.disconnect();
});

test('HTTP POST /api/web-sync/cmd fallback parses JSON even on HTTP 400 responses', async () => {
  resetHarness();
  const bridge = new WebSyncBridge();
  bridge.setCsrfToken('csrf-test-token');
  const emitted = [];
  bridge.onMessage((m) => emitted.push(m));

  // No WS connection -> sendCmd falls back to fetch('/api/web-sync/cmd')
  fetchImpl = async () => ({
    ok: false,
    status: 400,
    json: async () => ({
      ok: false,
      error: 'Android app required',
      data: {
        ok: false,
        androidOnlyFallback: true,
        level: 'warning',
        message: 'Share Troubleshoot Report is only available in the AntiGem Android app.',
        openUrl: 'https://github.com/pranay-shah-live/antigem-fork/releases',
      },
    }),
  });

  bridge.send({
    type: 'settingAction',
    page: 'TROUBLESHOOT',
    id: 'share_report',
  });

  await new Promise((r) => setTimeout(r, 10));

  assert.equal(fetchCalls.length, 1);
  assert.equal(fetchCalls[0].url, '/api/web-sync/cmd');
  assert.equal(fetchCalls[0].init.method, 'POST');
  assert.equal(fetchCalls[0].init.headers['X-WebSync-CSRF'], 'csrf-test-token');
  assert.deepEqual(JSON.parse(fetchCalls[0].init.body), {
    action: 'settings_action',
    payload: {
      page: 'TROUBLESHOOT',
      id: 'share_report',
      rowId: null,
      actionId: null,
      values: null,
    },
  });

  const toasts = emitted.filter((m) => m.type === 'toast');
  assert.deepEqual(toasts, [
    {
      type: 'toast',
      level: 'warning',
      message: 'Share Troubleshoot Report is only available in the AntiGem Android app.',
    },
  ]);
  assert.equal(openedUrls.length, 1);
  assert.equal(openedUrls[0].url, 'https://github.com/pranay-shah-live/antigem-fork/releases');
  assert.deepEqual(emitted.find((m) => m.type === 'settingDone'), {
    type: 'settingDone',
    page: 'TROUBLESHOOT',
    id: 'share_report',
    rowId: null,
    actionId: null,
    ok: false,
    error: 'Android app required',
  });

  // HTTP 400 fallback for settings_get_page emits error SettingsPage with parsed server error
  emitted.length = 0;
  fetchImpl = async () => ({
    ok: false,
    status: 400,
    json: async () => ({ ok: false, error: 'Unknown settings page: BAD_ID' }),
  });

  bridge.send({ type: 'requestSettings', page: 'BAD_ID' });
  await new Promise((r) => setTimeout(r, 10));

  const errPage = emitted.find((m) => m.type === 'settings');
  assert.ok(errPage);
  assert.equal(errPage.page.id, 'BAD_ID');
  assert.equal(errPage.page.error, 'Unknown settings page: BAD_ID');
});

test('WS disconnect while pendingCmds are in-flight rejects cleanly and emits error page / settingDone', async () => {
  resetHarness();
  const { bridge, ws, emitted } = createConnectedBridge();

  bridge.send({ type: 'requestSettings', page: 'AGY_CLI' });
  bridge.send({ type: 'settingAction', page: 'ABOUT', id: 'check_updates' });
  bridge.send({ type: 'settingChange', page: 'UPDATES', id: 'bg_enabled', value: true });

  assert.equal(ws.sentFrames.filter((f) => f.type === 'cmd').length, 3);

  // Close WebSocket before any ack arrives
  ws.close();
  await new Promise((r) => setTimeout(r, 10));

  const errPage = emitted.find((m) => m.type === 'settings' && m.page.id === 'AGY_CLI');
  assert.ok(errPage, 'Expected error SettingsPage when WS closes mid-request');
  assert.deepEqual(errPage.page.sections, []);
  assert.match(errPage.page.error, /WebSocket closed/);

  const doneMsgs = emitted.filter((m) => m.type === 'settingDone');
  assert.equal(doneMsgs.length, 2);
  for (const d of doneMsgs) {
    assert.equal(d.ok, false);
    assert.match(d.error, /WebSocket closed/);
  }

  const errorToasts = emitted.filter((m) => m.type === 'toast' && m.level === 'error');
  assert.equal(errorToasts.length, 2);

  bridge.disconnect();
});

test('settingChange validates number descriptors on cat:* / root and routes local: / cat:* without settings_get_page', async () => {
  resetHarness();
  const { bridge, ws, emitted } = createConnectedBridge();

  ws.simulateServerMessage({
    type: 'snapshot',
    seq: 1,
    settings: [
      { key: 'context_window_limit', title: 'Context Window', category: 'AI & Context', type: 'number', min: 4096, max: 1000000, value: 32768 },
    ],
  });
  emitted.length = 0;

  // local: pages must NOT send settings_get_page
  bridge.send({ type: 'requestSettings', page: 'local:themes' });
  assert.equal(ws.sentFrames.filter((f) => f.action === 'settings_get_page').length, 0);

  // cat:* pages resolve from cached descriptors without settings_get_page
  bridge.send({ type: 'requestSettings', page: 'cat:AI & Context' });
  assert.equal(ws.sentFrames.filter((f) => f.action === 'settings_get_page').length, 0);
  const catPage = emitted.find((m) => m.type === 'settings' && m.page.id === 'cat:AI & Context');
  assert.ok(catPage);
  assert.equal(catPage.page.sections[0].items[0].id, 'context_window_limit');

  // Invalid number on cat:* emits toast + settingDone(ok: false) and does NOT send update_setting
  emitted.length = 0;
  for (const bad of ['not-a-number', 'NaN', 'Infinity']) {
    bridge.send({ type: 'settingChange', page: 'cat:AI & Context', id: 'context_window_limit', value: bad });
  }
  assert.equal(ws.sentFrames.filter((f) => f.action === 'update_setting').length, 0);
  const badDone = emitted.filter((m) => m.type === 'settingDone');
  assert.equal(badDone.length, 3);
  for (const d of badDone) {
    assert.equal(d.ok, false);
    assert.equal(d.error, 'Invalid number');
  }

  bridge.disconnect();
});

test('all web-sync-ui frontend agent and jarvis alias pageIds pass through settings_get_page cleanly', async () => {
  resetHarness();
  const { bridge, ws, emitted } = createConnectedBridge();

  const frontendAliases = [
    'agents',
    'agy',
    'agy.cli',
    'opencode',
    'opencode.cli',
    'opencode.providers',
    'opencode.mcp',
    'codex',
    'codex.cli',
    'codex.mcp',
    'claude',
    'claude.cli',
    'claude.mcp',
    'jarvis',
    'jarvis.setup',
  ];

  for (const alias of frontendAliases) {
    emitted.length = 0;
    bridge.send({ type: 'requestSettings', page: alias });
    const frame = ws.sentFrames.pop();
    assert.equal(frame.action, 'settings_get_page');
    assert.equal(frame.payload.page, alias);
    ws.simulateServerMessage({
      type: 'ack',
      reqId: frame.reqId,
      ok: true,
      data: { page: { id: alias.toUpperCase(), title: alias, sections: [] } },
    });
    await new Promise((r) => setTimeout(r, 0));
    const pageMsg = emitted.find((m) => m.type === 'settings');
    assert.ok(pageMsg, `Expected settings page for ${alias}`);
    assert.equal(pageMsg.page.id, alias);
  }

  bridge.disconnect();
});

test('connection state reaches the view and flips to disconnected when the phone closes the socket', () => {
  resetHarness();
  const bridge = new WebSyncBridge();
  const emitted = [];
  bridge.onMessage((m) => emitted.push(m));
  const states = () => emitted.filter((m) => m.type === 'connection').map((m) => m.state);

  bridge.connect();
  const ws = MockWebSocket.instances[MockWebSocket.instances.length - 1];
  assert.deepEqual(states(), ['connecting']);

  ws.simulateOpen();
  assert.deepEqual(states(), ['connecting', 'connected']);

  // Web Sync was stopped on the phone (or the app was killed): the gateway closes the socket
  ws.close();
  assert.deepEqual(states(), ['connecting', 'connected', 'disconnected']);

  // retries must not flip the banner back to "connecting" on every attempt
  assert.equal(MockWebSocket.instances.length, 1);

  bridge.disconnect();
});

test('HTTP fallback network failure or invalid JSON emits error toast and settingDone(ok: false)', async () => {
  resetHarness();
  const bridge = new WebSyncBridge();
  const emitted = [];
  bridge.onMessage((m) => emitted.push(m));

  // Invalid JSON on HTTP 502
  fetchImpl = async () => ({
    ok: false,
    status: 502,
    json: async () => {
      throw new SyntaxError('Unexpected token');
    },
  });

  bridge.send({ type: 'settingAction', page: 'GITHUB', id: 'refresh_github' });
  await new Promise((r) => setTimeout(r, 10));

  const toast = emitted.find((m) => m.type === 'toast' && m.level === 'error');
  assert.ok(toast);
  assert.match(toast.message, /HTTP 502/);
  const done = emitted.find((m) => m.type === 'settingDone');
  assert.equal(done.ok, false);
  assert.match(done.error, /HTTP 502/);

  // Network throw on settings_get_page
  emitted.length = 0;
  fetchImpl = async () => {
    throw new Error('Network unreachable');
  };
  bridge.send({ type: 'requestSettings', page: 'SERVERS' });
  await new Promise((r) => setTimeout(r, 10));

  const errPage = emitted.find((m) => m.type === 'settings' && m.page.id === 'SERVERS');
  assert.ok(errPage);
  assert.match(errPage.page.error, /Network unreachable/);
});
