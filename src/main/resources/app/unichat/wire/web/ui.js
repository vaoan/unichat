// The web window: it draws what the core gives it and tells the core what the person did, nothing else. Every text is
// the core's (texts), every list and place too (window, chat); what strangers write is put in as text, never markup.
import { h, render, Component } from './vendor/preact.module.js';
import htm from './vendor/htm.module.js';
import { signIn, events, listener } from './client.js';
import {
  texts_text, texts_language, welcome_signedIn, welcome_onSignedIn, welcome_onSignedOut, welcome_localAvailable,
  welcome_login, welcome_useLocal, welcome_demo, window_views, window_place, window_onPlace, window_show, window_open,
  window_draft, window_setDraft, chat_chats, chat_messages, chat_addListener, chat_sendText, session_logout,
} from './contract.js';
import { SignIn } from './views/signin.js';
import { Rail } from './views/rail.js';
import { Chats } from './views/chats.js';
import { Chat } from './views/chat.js';
import { Composer } from './views/composer.js';

export const html = htm.bind(h);

/** Class names from those given that aren't false. */
export function cls(...names) { return names.filter(Boolean).join(' '); }

const KEYS = ['web.title', 'web.views', 'web.chats', 'web.messages', 'web.write', 'web.send', 'web.pick', 'web.me',
  'web.lost', 'main.cmd.logout', 'login.welcome', 'login.subtitle', 'login.server.prompt', 'login.user.prompt',
  'login.password.prompt', 'login.signIn', 'login.useLocal', 'login.localInfo', 'login.orOwnServer', 'login.or',
  'login.tryDemo'];

export class App extends Component {
  state = {stage: 'starting', t: {}, lost: false, error: '', busy: false, local: false, progress: '',
    views: [], place: null, chats: [], messages: [], draft: ''};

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
    await window_onPlace(listener(p => this.moved(p)));
    const [views, chats] = await Promise.all([window_views(), chat_chats()]);
    this.setState({stage: 'main', views, chats, busy: false, error: ''});
    await this.moved(await window_place());
  }

  async leave() {
    const local = await welcome_localAvailable();
    this.setState({stage: 'signin', local, busy: false, progress: '', place: null, chats: [], messages: [], draft: ''});
  }

  async moved(place) {
    const before = this.state.place?.chatId;
    this.setState({place});
    if (place.chatId === before && this.state.messages.length) return;
    if (place.chatId === null) { this.setState({messages: [], draft: ''}); return; }
    const [messages, draft] = await Promise.all([chat_messages(place.chatId), window_draft(place.chatId)]);
    this.setState({messages, draft});
  }

  async refreshChats() { this.setState({chats: await chat_chats()}); }

  async refreshMessages() {
    const id = this.state.place?.chatId;
    if (id) this.setState({messages: await chat_messages(id)});
  }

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
      return html`${lost}<${SignIn} t=${t} local=${s.local} progress=${s.progress} error=${s.error} busy=${s.busy}
        onLogin=${(server, user, password) => this.ask(() => welcome_login(server, user, password))}
        onLocal=${() => this.ask(() => welcome_useLocal(listener(progress => this.setState({progress}))))}
        onDemo=${() => this.ask(() => welcome_demo())}/>`;
    }
    const chat = s.chats.find(c => c.id === s.place?.chatId);
    return html`${lost}<div class="shell">
      <${Rail} t=${t} views=${s.views} place=${s.place} onShow=${v => window_show(v)} onSignOut=${() => this.ask(() => session_logout())}/>
      <${Chats} t=${t} chats=${s.chats} place=${s.place} onOpen=${id => window_open(id)}/>
      <main class="chat">
        <${Chat} t=${t} chat=${chat} messages=${s.messages}/>
        ${chat && html`<${Composer} t=${t} draft=${s.draft}
          onDraft=${text => { this.setState({draft: text}); this.saveDraft(chat.id, text); }}
          onSend=${text => this.send(chat.id, text)}/>`}
        ${s.error && html`<p id="error" role="alert" class="status">${s.error}</p>`}
      </main>
    </div>`;
  }
}

render(h(App, null), document.body);
