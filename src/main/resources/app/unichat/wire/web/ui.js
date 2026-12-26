// The web window: it draws what the core gives it and tells the core what the person did, nothing else. Every text is
// the core's (texts), every list and place too (window, chat); what strangers write is put in as text, never markup.
import { h, render, Component } from './vendor/preact.module.js';
import htm from './vendor/htm.module.js';
import { signIn, events, listener, latest, rolesTurn } from './client.js';
import {
  texts_text, texts_language, welcome_signedIn, welcome_onSignedIn, welcome_onSignedOut, welcome_localAvailable,
  welcome_login, welcome_useLocal, welcome_demo, welcome_helpAddress, window_place, window_onPlace, window_open,
  window_draft, window_setDraft, window_focus, window_canNotify, window_onNotice, window_onTitle, chat_chat, chat_messages,
  chat_addListener, chat_sendText, session_logout, bars_banner, bars_alerts, bars_update, bars_dismissUpdate, bars_fixAlert,
  bars_tasks, bars_actOnTask, bars_onChanged, bars_onToast, chatList_view, chatList_rail, chatList_choose, chatList_open, chatList_openChat, chatList_onChanged,
  window_search, window_openSpace, window_closeSheet, chatList_menu, chatList_act, chatList_HEADER,
  settings_nav, settings_page, settings_onChanged, look_look, look_onChanged, signIns_PAGE,
} from './contract.js';
import { apply as applyLook } from './look.js';
import { SignIn } from './views/signin.js';
import { Rail } from './views/rail.js';
import { Chats } from './views/chats.js';
import { Chat } from './views/chat.js';
import { Composer } from './views/composer.js';
import { Bars, Toast } from './views/bars.js';
import { Tasks } from './views/tasks.js';
import { Sheet, Ask } from './views/sheet.js';
import { Menu } from './views/menu.js';
import { SignInSheet } from './views/signin-sheet.js';
import { SettingsFrame } from './views/settings-frame.js';

export const html = htm.bind(h);

/** Class names from those given that aren't false. */
export function cls(...names) { return names.filter(Boolean).join(' '); }

const KEYS = ['web.title', 'web.views', 'web.chats', 'web.messages', 'web.write', 'web.send', 'web.pick', 'web.me',
  'web.lost', 'main.cmd.logout', 'login.welcome', 'login.subtitle', 'login.server.prompt', 'login.user.prompt',
  'login.password.prompt', 'login.signIn', 'login.useLocal', 'login.localInfo', 'login.orOwnServer', 'login.or',
  'login.tryDemo', 'login.noServerHelp', 'web.allowNotices', 'chatList.newChat', 'chatList.searchLabel', 'search.clear',
  'chatList.filters', 'chatList.accounts', 'chatList.favoritesMore', 'recover.button', 'common.close', 'login.pane.moreOptions',
  'settings.title', 'web.rowMenu', 'newChat.title', 'newChat.network', 'newChat.account', 'newChat.contacts', 'newChat.searchPrompt',
  'settings.close', 'settings.vault.code.copied', 'a11y.reminder', 'a11y.muted', 'a11y.pinned'];

const NO_BARS = {banner: null, alerts: [], update: null, tasks: []};

// A refresh of what the session serves: one that fails because the session went as it was asked (signed out: its roles
// went with it) is let go, as the page hears it's signed out next; any other failure is said ({@code said}, then thrown).
function whileSignedIn(ask, said = () => {}) {
  return async () => {
    const turn = rolesTurn();
    try {
      await ask(turn);
    } catch (e) {
      if (await sessionWent(turn)) return;
      said(e);
      throw e;
    }
  };
}

// Whether the session went since {@code turn} (its roles changed, or it's signed out): what failed since is let go.
async function sessionWent(turn) { return turn !== rolesTurn() || !(await welcome_signedIn()); }

export class App extends Component {
  state = {stage: 'starting', t: {}, lost: false, error: '', busy: false, local: false, progress: '',
    rail: null, place: null, chat: null, list: null, actions: [], menu: null, asking: null, search: '', messages: [], draft: '',
    notices: '', bars: NO_BARS, toast: null, settings: null};

  async componentDidMount() {
    try {
      await signIn();
      const values = await Promise.all(KEYS.map(k => texts_text(k)));
      const t = Object.fromEntries(KEYS.map((k, i) => [k, values[i]]));
      document.title = t['web.title'];
      document.documentElement.lang = await texts_language();
      this.setState({t});
      await events(() => this.setState({lost: true}));
      await welcome_onSignedIn(listener(() => this.enter()));
      await welcome_onSignedOut(listener(() => this.leave()));
      if (await welcome_signedIn()) await this.enter();
      else await this.leave();
    } catch (e) {
      this.setState({error: e.message});
      reportError(e);
    }
  }

  async enter() {
    await chat_addListener(listener({
      chatsChanged: () => this.refreshChat(),
      messagesChanged: id => { if (id === this.state.place?.chatId) this.refreshMessages(); },
    }));
    await window_onPlace(listener(p => { this.placesTold++; this.moved(p); }));
    await window_onNotice(listener(n => this.notice(n)));
    await window_onTitle(listener(title => { document.title = title; }));
    await bars_onChanged(listener(() => this.refreshBars()));
    await chatList_onChanged(listener(() => this.refreshList()));
    await bars_onToast(listener(t => this.toast(t)));
    await settings_onChanged(listener(() => { if (this.inSettings()) this.refreshSettings(); }));
    await look_onChanged(listener(applyLook));
    applyLook(await look_look());
    this.setState({error: ''});
    await this.refreshBars();
    await this.refreshList();
    await this.followNotices();
    await this.followFocus();
    this.setState({stage: 'main', busy: false});
    // The place as it is, unless the core told another while it was asked: that one is newer.
    const told = this.placesTold;
    const place = await window_place();
    if (told === this.placesTold) await this.moved(place);
  }

  placesTold = 0;

  // Whether the browser lets this page show notices, told to the core as it changes: the core sends this window a
  // message's notice only when it can show it.
  async followNotices() {
    const allowed = await navigator.permissions.query({name: 'notifications'});
    const tell = async () => {
      document.documentElement.dataset.notices = allowed.state;
      this.setState({notices: allowed.state});
      await window_canNotify(allowed.state === 'granted');
    };
    allowed.onchange = () => tell().catch(reportError);
    await tell();
  }

  // The focus, told to the core: notices go to the window that had it last, and none for a chat it shows focused.
  focusFollowed = false;

  async followFocus() {
    if (!this.focusFollowed) {
      this.focusFollowed = true;
      addEventListener('focus', () => window_focus(true).catch(reportError));
      addEventListener('blur', () => window_focus(false).catch(reportError));
    }
    await window_focus(document.hasFocus());
  }

  // The browser's notices this page shows, by chat: a newer one or the chat read takes the one before away.
  shown = new Map();

  notice(n) {
    this.shown.get(n.chatId)?.close();
    this.shown.delete(n.chatId);
    if (n.kind === 'CLEAR') return;
    const shown = new Notification(n.title, {body: n.body, tag: n.chatId});
    shown.onclick = () => { focus(); chatList_openChat(n.chatId).catch(reportError); };
    this.shown.set(n.chatId, shown);
  }

  // The bars as the core says them now, asked again on a change one at a time (client.js latest): a burst of changes
  // asks twice, and draws the newest.
  refreshBars = latest(whileSignedIn(async () => {
    const [banner, alerts, update, tasks] = await Promise.all([bars_banner(), bars_alerts(), bars_update(), bars_tasks()]);
    this.setState({bars: {banner, alerts, update, tasks}});
  }));

  // The list and the rail as the core draws them now, asked again on a change one at a time (client.js latest): a
  // burst of changes asks twice (each answer is megabytes for a big account), and draws the newest. A list that fails
  // is said on the page, as a call the person made, until a list comes again.
  listError = '';

  refreshList = latest(whileSignedIn(async turn => {
    const [list, rail] = await Promise.all([chatList_view(), chatList_rail()]);
    // A header (a server's channels) carries its own actions; otherwise the list's own menu says what it offers, and
    // a menu that failed leaves the list drawn, with its reason said.
    let actions = list.header ? list.header.actions : [];
    if (!list.header) {
      try { actions = await chatList_menu(chatList_HEADER); } catch (e) { if (!(await sessionWent(turn))) this.setState({error: e.message}); }
    }
    this.setState(s => ({list, rail, actions, error: s.error === this.listError ? '' : s.error}));
    this.listError = '';
  }, e => {
    this.listError = e.message;
    this.setState({error: e.message});
  }));

  // A row's menu, as the core offers it now, at where it was asked; none shows nothing.
  async openMenu(rowId, opener, x, y) {
    try {
      const items = await chatList_menu(rowId);
      if (items.length > 0) this.setState({menu: {rowId, items, opener, x, y, label: this.state.t['web.rowMenu']}});
    } catch (e) { this.setState({error: e.message}); }
  }

  // An item chosen (from a menu, or one of the list's own actions): its question first, if it asks one, then the core
  // does it; what the core refuses is said.
  choose(rowId, item, opener) {
    this.setState({menu: null});
    if (item.ask) this.setState({asking: {rowId, item, ask: item.ask, back: opener}});
    else this.ask(() => chatList_act(rowId, item.id, ''));
  }

  // What's typed in the search, told in order; the core's search is shown only once none is on its way.
  searches = Promise.resolve();
  searching = 0;

  search(text) {
    this.searching++;
    this.setState({search: text});
    this.searches = this.searches.then(() => window_search(text)).catch(reportError).finally(() => { this.searching--; });
  }

  // A row chosen: the core opens it, whatever it is (a chat, a server, a folder, one to add or join).
  open(row) {
    this.ask(() => chatList_open(row.id));
  }

  // A toast for as long as the core says, the longer time where the person reduced motion.
  toastTimer = 0;

  toast(t) {
    const millis = matchMedia('(prefers-reduced-motion: reduce)').matches ? t.reducedMotionMillis : t.millis;
    clearTimeout(this.toastTimer);
    this.setState({toast: {text: t.text, millis}});
    this.toastTimer = setTimeout(() => this.setState({toast: null}), millis);
  }

  async leave() {
    const [local, help] = await Promise.all([welcome_localAvailable(), welcome_helpAddress()]);
    this.setState({stage: 'signin', local, help, busy: false, progress: '', place: null, list: null, rail: null, actions: [], menu: null,
      asking: null, search: '', messages: [], draft: '', bars: NO_BARS, chat: null});
  }

  async moved(place) {
    const before = this.state.place?.chatId;
    this.setState(this.searching ? {place} : {place, search: place.search});
    if (place.sheet.kind === 'SETTINGS') this.refreshSettings(); // this.state has it only once drawn
    if (place.chatId === before && this.state.messages.length) return;
    if (place.chatId === null) { this.setState({chat: null, messages: [], draft: ''}); return; }
    const [chat, messages, draft] = await Promise.all([chat_chat(place.chatId), chat_messages(place.chatId), window_draft(place.chatId)]);
    if (this.isOpen(place.chatId)) this.setState({chat, messages, draft});
  }

  // Whether {@code id} is still the chat open: what was asked for one left meanwhile is never drawn under another.
  isOpen(id) { return this.state.place?.chatId === id; }

  // The chat open as the core has it now (its title, its network), asked alone on a change, one at a time (client.js
  // latest): never every chat of the session, which is megabytes.
  refreshChat = latest(whileSignedIn(async () => {
    const id = this.state.place?.chatId;
    if (!id) return;
    const chat = await chat_chat(id);
    if (this.isOpen(id)) this.setState({chat});
  }));

  // Settings, while the place is the settings sheet: the core's pages and the one shown, asked again as it changes.
  // The settings' frame, but not on a sign-in: that page is the sign-in sheet's.
  inSettings() { return this.state.place?.sheet?.kind === 'SETTINGS' && !signingIn(this.state.place); }

  refreshSettings = latest(whileSignedIn(async () => {
    const [nav, page] = await Promise.all([settings_nav(), settings_page()]);
    if (this.inSettings()) this.setState({settings: {nav, page}});
  }));

  refreshMessages = latest(whileSignedIn(async () => {
    const id = this.state.place?.chatId;
    if (!id) return;
    const messages = await chat_messages(id);
    if (this.isOpen(id)) this.setState({messages});
  }));

  /** The core's answer to something the person did: a failure is said, the busy state ends. */
  // One draft on its way at a time, in the order typed: answers can come back in any order, and the last keystroke wins.
  drafts = Promise.resolve();

  saveDraft(chatId, text) {
    this.drafts = this.drafts.then(() => window_setDraft(chatId, text)).catch(reportError);
    return this.drafts;
  }

  // Sent first, emptied after: a send the core refuses says why, and what was written stays.
  async send(chatId, text) {
    await this.ask(async () => {
      await chat_sendText(chatId, text, null);
      this.setState({draft: ''});
      await this.saveDraft(chatId, '');
    });
  }

  async ask(work) {
    this.setState({busy: true, error: ''});
    try { await work(); } catch (e) { this.setState({error: e.message}); } finally { this.setState({busy: false}); }
  }

  render(_, s) {
    const t = s.t;
    if (s.stage === 'starting') return html`<p role="status" class="status">${s.error}</p>`;
    const lost = s.lost && html`<p role="alert" class="status">${t['web.lost']}</p>`;
    if (s.stage === 'signin') {
      return html`${lost}<${SignIn} t=${t} local=${s.local} help=${s.help} progress=${s.progress} error=${s.error} busy=${s.busy}
        onLogin=${(server, user, password) => this.ask(() => welcome_login(server, user, password))}
        onLocal=${() => this.ask(() => welcome_useLocal(listener(progress => this.setState({progress}))))}
        onDemo=${() => this.ask(() => welcome_demo())}/>`;
    }
    const chat = s.chat !== null && s.chat.id === s.place?.chatId ? s.chat : null;
    const allow = s.notices === 'prompt' && html`<button id="allow-notices" class="allow-notices"
      onClick=${() => Notification.requestPermission()}>${t['web.allowNotices']}</button>`;
    return html`${lost}${allow}<div class="shell">
      <${Rail} t=${t} rail=${s.rail} onChoose=${id => this.ask(() => chatList_choose(id))}
        onMenu=${(id, opener, x, y) => this.openMenu(id, opener, x, y)} onSignOut=${() => this.ask(() => session_logout())}/>
      <div class="list">
        <${Bars} bars=${s.bars} onDismiss=${() => this.ask(() => bars_dismissUpdate())} onFix=${n => this.ask(() => bars_fixAlert(n))}/>
        <${Chats} t=${t} list=${s.list} actions=${s.actions} search=${s.search} onSearch=${text => this.search(text)}
          onChoose=${id => this.ask(() => chatList_choose(id))} onOpen=${row => this.open(row)}
          onMenu=${(id, opener, x, y) => this.openMenu(id, opener, x, y)} onAction=${(a, opener) => this.choose(chatList_HEADER, a, opener)}/>
      </div>
      <main class="chat">
        <${Tasks} tasks=${s.bars.tasks} onAct=${(task, action) => this.ask(() => bars_actOnTask(task, action))}
          onOpenChat=${id => this.ask(() => chatList_openChat(id))}/>
        <${Chat} t=${t} chat=${chat} messages=${s.messages}/>
        <${Toast} toast=${s.toast}/>
        ${chat && html`<${Composer} t=${t} draft=${s.draft}
          onDraft=${text => { this.setState({draft: text}); this.saveDraft(chat.id, text); }}
          onSend=${text => this.send(chat.id, text)}/>`}
        ${s.error && html`<p id="error" role="alert" class="status">${s.error}</p>`}
      </main>
      ${signingIn(s.place) && html`<${SignInSheet} t=${t} ask=${work => this.ask(work)}/>`}
    </div>
    <${Sheet} t=${t} sheet=${s.place?.sheet} ask=${work => this.ask(work)} onClose=${() => this.ask(() => window_closeSheet())}/>
    ${this.inSettings() && s.settings && html`<${SettingsFrame} t=${t} settings=${s.settings} onDone=${() => this.refreshSettings()}/>`}
    ${s.menu && html`<${Menu} menu=${s.menu} onClose=${() => this.setState({menu: null})}
      onChoose=${item => this.choose(s.menu.rowId, item, s.menu.opener)}/>`}
    ${s.asking && html`<${Ask} ask=${s.asking} onClose=${() => this.setState({asking: null})}
      onLate=${error => this.setState({error})} onAnswer=${text => chatList_act(s.asking.rowId, s.asking.item.id, text)}/>`}`;
  }
}

// Whether the place's sheet is a sign-in (the settings' page the core names signIns_PAGE): the core runs it while it is.
function signingIn(place) {
  return place?.sheet?.kind === 'SETTINGS' && place.sheet.page === signIns_PAGE;
}

render(h(App, null), document.body);
