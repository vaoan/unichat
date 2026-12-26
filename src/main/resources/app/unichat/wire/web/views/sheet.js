// What covers the window: the sheet the core put in its place (place.sheet: new chat, newchat.js; older chats,
// olderchats.js), with a close button that tells the core,
// and the question a menu item asks (its Ask, as the core words it). Each closes on Esc or a click outside, and gives
// the keyboard back to what was focused before it.
import { Component } from '../vendor/preact.module.js';
import { html } from '../ui.js';
import { NewChat } from './newchat.js';
import { OlderChats } from './olderchats.js';

// The frame every sheet shares: over a backdrop, Esc anywhere and a click outside close it, the focus starts inside.
class Frame extends Component {
  componentDidMount() {
    this.before = document.activeElement;
    this.esc = e => { if (e.key === 'Escape') { e.preventDefault(); this.props.onClose(); } };
    document.addEventListener('keydown', this.esc);
    (this.base.querySelector('[data-first]') ?? this.base.querySelector('button, input'))?.focus();
  }

  componentWillUnmount() {
    document.removeEventListener('keydown', this.esc);
    const back = this.props.back ?? this.before;
    if (back?.isConnected) back.focus();
  }

  render({ id, kind, page, label, labelledby, onClose, children }) {
    return html`<div class="sheet-backdrop" onClick=${e => { if (e.target === e.currentTarget) onClose(); }}>
      <div id=${id} class="sheet" role="dialog" aria-modal="true" aria-label=${label}
        aria-labelledby=${labelledby} data-kind=${kind} data-page=${page}>
        ${children}
      </div>
    </div>`;
  }
}

// Settings are drawn by their own frame (settings-frame.js), from the settings role. Older chats' is named by its title.
export function Sheet({ t, sheet, ask, onClose }) {
  if (!sheet || sheet.kind === 'NONE' || sheet.kind === 'SETTINGS') return null;
  const older = sheet.kind === 'OLDER_CHATS';
  return html`<${Frame} id="sheet" kind=${sheet.kind} page=${sheet.page} label=${sheet.kind === 'NEW_CHAT' ? t['newChat.title'] : null}
      labelledby=${older ? 'older-chats-title' : null} onClose=${onClose}>
    <button type="button" id="sheet-close" class="close" aria-label=${t['common.close']} title=${t['common.close']}
      onClick=${onClose}>✕</button>
    ${sheet.kind === 'NEW_CHAT' ? html`<${NewChat} t=${t} ask=${ask}/>` : null}
    ${older ? html`<${OlderChats} ask=${ask} onClose=${onClose}/>` : null}
  </${Frame}>`;
}

// A menu item's question: a name to write (field) or a yes or no. The answer goes to the core (onAnswer, a promise);
// what it refuses is said here and the sheet stays, what it takes closes it.
export class Ask extends Component {
  state = {text: null, error: '', busy: false};

  componentWillUnmount() { this.gone = true; }

  // The answer, given to the core: the sheet closes once it took it. One that comes after this question was closed
  // (or replaced by another) closes nothing, and a refusal then is said by the window (onLate).
  async answer() {
    const asked = this.props.ask;
    const ask = asked.ask;
    this.setState({busy: true, error: ''});
    const current = () => !this.gone && this.props.ask === asked;
    try {
      await this.props.onAnswer(ask.field === null ? '' : (this.state.text ?? ask.initial));
      if (current()) this.props.onClose();
    } catch (e) {
      if (current()) this.setState({error: e.message, busy: false});
      else this.props.onLate(e.message);
    }
  }

  render({ ask: { ask, back }, onClose }, { text, error, busy }) {
    return html`<${Frame} id="ask" kind="ASK" label=${ask.question} back=${back} onClose=${onClose}>
      <form class="ask" onSubmit=${e => { e.preventDefault(); this.answer(); }}>
        <h2 id="ask-question">${ask.question}</h2>
        ${ask.field !== null && html`<input id="ask-field" type="text" data-first aria-label=${ask.field}
          value=${text ?? ask.initial} onInput=${e => this.setState({text: e.currentTarget.value})}/>`}
        ${error && html`<p id="ask-error" role="alert" class="status">${error}</p>`}
        <div class="buttons">
          <button type="button" id="ask-cancel" data-first=${ask.field === null ? '' : null}
            aria-describedby="ask-question" onClick=${onClose}>${ask.cancel}</button>
          <button type="submit" id="ask-confirm" class=${ask.danger ? 'danger' : 'primary'} disabled=${busy}>${ask.confirm}</button>
        </div>
      </form>
    </${Frame}>`;
  }
}
