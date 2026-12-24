// The web window: it draws what the core gives it and tells the core what the person did, nothing else. Every text is
// the core's (texts), every list and place too (window, chat); what strangers write is put in as text, never markup.
import { h, render, Component } from './vendor/preact.module.js';
import htm from './vendor/htm.module.js';
import { signIn, events, listener, latest } from './client.js';
import {
  texts_text, texts_language, welcome_signedIn, welcome_onSignedIn, welcome_onSignedOut, welcome_localAvailable,
  welcome_login, welcome_useLocal, welcome_demo, welcome_helpAddress, window_views, window_place, window_onPlace, window_show, window_open,
  window_draft, window_setDraft, window_focus, window_canNotify, window_onNotice, window_onTitle, chat_chats, chat_messages,
  chat_addListener, chat_sendText, session_logout, bars_banner, bars_alerts, bars_update, bars_dismissUpdate, bars_fixAlert,
  bars_onChanged, bars_onToast, settings_nav, settings_page, settings_onChanged, settings_show, look_look, look_onChanged,
  signIns_PAGE,
} from './contract.js';
import { apply as applyLook } from './look.js';
import { SignIn } from './views/signin.js';
import { Rail } from './views/rail.js';
import { Chats } from './views/chats.js';
import { Chat } from './views/chat.js';
import { Composer } from './views/composer.js';
import { Bars, Toast } from './views/bars.js';
import { SignInSheet } from './views/signin-sheet.js';
import { SettingsFrame } from './views/settings-frame.js';

export const html = htm.bind(h);

/** Class names from those given that aren't false. */
export function cls(...names) { return names.filter(Boolean).join(' '); }

const KEYS = ['web.title', 'web.views', 'web.chats', 'web.messages', 'web.write', 'web.send', 'web.pick', 'web.me',
  'web.lost', 'main.cmd.logout', 'login.welcome', 'login.subtitle', 'login.server.prompt', 'login.user.prompt',
  'login.password.prompt', 'login.signIn', 'login.useLocal', 'login.localInfo', 'login.orOwnServer', 'login.or',
  'login.tryDemo', 'login.noServerHelp', 'web.allowNotices', 'common.close', 'login.pane.moreOptions', 'settings.title',
  'settings.close', 'settings.vault.code.copied'];

const NO_BARS = {banner: null, alerts: [], update: null};

export class App extends Component {
  state = {stage: 'starting', t: {}, lost: false, error: '', busy: false, local: false, progress: '',
    views: [], place: null, chats: [], messages: [], draft: '', notices: '', bars: NO_BARS, toast: null, settings: null};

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
      chatsChanged: () => this.refreshChats(),
      messagesChanged: id => { if (id === this.state.place?.chatId) this.refreshMessages(); },
    }));
    await window_onPlace(listener(p => { this.placesTold++; this.moved(p); }));
    await window_onNotice(listener(n => this.notice(n)));
    await window_onTitle(listener(title => { document.title = title; }));
    await bars_onChanged(listener(() => this.refreshBars().catch(reportError)));
    await bars_onToast(listener(t => this.toast(t)));
    await settings_onChanged(listener(() => { if (this.inSettings()) this.refreshSettings(); }));
    await look_onChanged(listener(applyLook));
    applyLook(await look_look());
    await this.refreshBars();
    await this.followNotices();
    await this.followFocus();
    this.setState({error: ''});
    const [views] = await Promise.all([window_views(), this.refreshChats()]); // with any change heard meanwhile
    this.setState({stage: 'main', views, busy: false});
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
    shown.onclick = () => { focus(); window_open(n.chatId).catch(reportError); };
    this.shown.set(n.chatId, shown);
  }

  // The bars as the core says them now; an answer older than the last one asked changes nothing.
  barsAsked = 0;

  async refreshBars() {
    const asked = ++this.barsAsked;
    const [banner, alerts, update] = await Promise.all([bars_banner(), bars_alerts(), bars_update()]);
    if (asked === this.barsAsked) this.setState({bars: {banner, alerts, update}});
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
    this.setState({stage: 'signin', local, help, busy: false, progress: '', place: null, chats: [], messages: [], draft: '', bars: NO_BARS});
  }

  async moved(place) {
    const before = this.state.place?.chatId;
    this.setState({place});
    if (place.sheet.kind === 'SETTINGS') this.refreshSettings(); // this.state has it only once drawn
    if (place.chatId === before && this.state.messages.length) return;
    if (place.chatId === null) { this.setState({messages: [], draft: ''}); return; }
    const [messages, draft] = await Promise.all([chat_messages(place.chatId), window_draft(place.chatId)]);
    if (this.isOpen(place.chatId)) this.setState({messages, draft});
  }

  // Whether {@code id} is still the chat open: what was asked for one left meanwhile is never drawn under another.
  isOpen(id) { return this.state.place?.chatId === id; }

  // On a change, asked again one at a time (client.js latest): a burst of changes asks twice, and draws the newest.
  // A list that fails is said on the page, as a call the person made, until a list comes again.
  listError = '';

  refreshChats = latest(async () => {
    try {
      const chats = await chat_chats();
      this.setState(s => ({chats, error: s.error === this.listError ? '' : s.error}));
      this.listError = '';
    } catch (e) {
      this.listError = e.message;
      this.setState({error: e.message});
      throw e;
    }
  });

  // Settings, while the place is the settings sheet: the core's pages and the one shown, asked again as it changes.
  // The settings' frame, but not on a sign-in: that page is the sign-in sheet's.
  inSettings() { return this.state.place?.sheet?.kind === 'SETTINGS' && !signingIn(this.state.place); }

  refreshSettings = latest(async () => {
    try {
      const [nav, page] = await Promise.all([settings_nav(), settings_page()]);
      if (this.inSettings()) this.setState({settings: {nav, page}});
    } catch (e) {
      if (await welcome_signedIn()) throw e; // signed out meanwhile (Perfil's "log out"): its settings went with it
    }
  });

  refreshMessages = latest(async () => {
    const id = this.state.place?.chatId;
    if (!id) return;
    const messages = await chat_messages(id);
    if (this.isOpen(id)) this.setState({messages});
  });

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
    const chat = s.chats.find(c => c.id === s.place?.chatId);
    const allow = s.notices === 'prompt' && html`<button id="allow-notices" class="allow-notices"
      onClick=${() => Notification.requestPermission()}>${t['web.allowNotices']}</button>`;
    return html`${lost}${allow}<div class="shell">
      <${Rail} t=${t} views=${s.views} place=${s.place} onShow=${v => window_show(v)} onSignOut=${() => this.ask(() => session_logout())}
        onSettings=${() => this.ask(() => settings_show(''))}/>
      <div class="list">
        <${Bars} bars=${s.bars} onDismiss=${() => this.ask(() => bars_dismissUpdate())} onFix=${n => this.ask(() => bars_fixAlert(n))}/>
        <${Chats} t=${t} chats=${s.chats} place=${s.place} onOpen=${id => window_open(id)}/>
      </div>
      <main class="chat">
        <${Chat} t=${t} chat=${chat} messages=${s.messages}/>
        <${Toast} toast=${s.toast}/>
        ${chat && html`<${Composer} t=${t} draft=${s.draft}
          onDraft=${text => { this.setState({draft: text}); this.saveDraft(chat.id, text); }}
          onSend=${text => this.send(chat.id, text)}/>`}
        ${s.error && html`<p id="error" role="alert" class="status">${s.error}</p>`}
      </main>
      ${signingIn(s.place) && html`<${SignInSheet} t=${t} ask=${work => this.ask(work)}/>`}
    </div>${this.inSettings() && s.settings && html`<${SettingsFrame} t=${t} settings=${s.settings} onDone=${() => this.refreshSettings()}/>`}`;
  }
}

// Whether the place's sheet is a sign-in (the settings' page the core names signIns_PAGE): the core runs it while it is.
function signingIn(place) {
  return place?.sheet?.kind === 'SETTINGS' && place.sheet.page === signIns_PAGE;
}

render(h(App, null), document.body);
