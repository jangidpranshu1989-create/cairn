// @ts-check
// Agent-tab bookkeeping shared by the app (main.js) and the benchmark harness: which tab the agent works in, the tabs
// it opened, and following a tab its click opened (target=_blank / window.open), like a user would.
'use strict';
const { driverFor } = require('./driver');
const actions = require('./actions');

class AgentHost {
  /** @param {any} tabs Tabs instance @param {{ reuseBlank?: boolean, logger?: any }} [o] */
  constructor(tabs, o = {}) {
    this.tabs = tabs; this.o = o;
    /** @type {number|null} */ this.currentId = null;
    /** @type {Set<number>} */ this.ids = new Set();
    tabs.on('created', (/** @type {any} */ t, /** @type {any} */ opener) => {
      if (!opener || !this.ids.has(opener.id)) return;
      t.agent = true; this.ids.add(t.id);
      if (t.view && t.view.webContents) prepareTab(t.view.webContents);
      this.currentId = t.id; tabs.emitUpdate?.();
    });
    tabs.on?.('closed', (/** @type {number} */ id) => { this.ids.delete(id); if (this.currentId === id) this.currentId = [...this.ids].pop() ?? null; });
  }
  live(/** @type {number|null} */ id) { const t = id != null && this.tabs.tabs.get(id); return t && !t.view.webContents.isDestroyed() ? t : null; }
  /** The tab the agent works in; opens a dedicated one (or reuses a blank new tab) when needed. */
  agentTab() {
    let t = this.live(this.currentId);
    if (!t) {
      const a = this.tabs.active;
      if (this.o.reuseBlank !== false && a && /^cairn:\/\/newtab/.test(a.url)) t = a;
      else t = this.tabs.create('about:blank', { active: true, agent: true, openerIndex: this.tabs.order.indexOf(this.tabs.activeId) });
      this.adopt(t);
    }
    return t;
  }
  /** @param {string} url */
  newAgentTab(url) { const t = this.tabs.create(url, { active: true, agent: true }); this.adopt(t); return t; }
  /** @param {any} t */
  adopt(t) { t.agent = true; this.ids.add(t.id); this.currentId = t.id; prepareTab(t.view.webContents); this.tabs.emitUpdate?.(); }
  listTabs() { return [...this.ids].map(id => this.live(id)).filter(Boolean).map((/** @type {any} */ t) => ({ id: t.id, url: t.view.webContents.getURL(), title: t.view.webContents.getTitle(), active: t.id === this.currentId })); }
  /** @param {number} id */
  switchTab(id) { const t = this.ids.has(id) && this.live(id); if (!t) return false; this.currentId = id; this.tabs.activate?.(id); return true; }
  reset() { this.currentId = null; this.ids.clear(); }
  hooks() { return { agentTab: () => this.agentTab(), newAgentTab: (/** @type {string} */ u) => this.newAgentTab(u), listTabs: () => this.listTabs(), switchTab: (/** @type {number} */ id) => this.switchTab(id) }; }
}

/** Agent tabs keep running at full speed in the background and get a page driver (dialogs, network, deadlines). @param {any} wc */
function prepareTab(wc) {
  try { wc.setBackgroundThrottling(false); } catch { /* destroyed */ }
  driverFor(wc);
}

module.exports = { AgentHost, prepareTab, actions };
