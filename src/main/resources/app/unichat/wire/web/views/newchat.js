// New chat (newChat): the core offers the networks and accounts, searches, looks up what was typed, opens the chat and
// closes the sheet; this draws its view and tells it what the person chose, typed and picked. Contact names are text.
import { Component } from '../vendor/preact.module.js';
import { html } from '../ui.js';
import { latest, heardWhileServed } from '../client.js';
import { newChat_view, newChat_onChanged, newChat_choose, newChat_search, newChat_pick } from '../contract.js';
import { Choices } from './chats.js';
import { Picture } from './row.js';
import { focusFirst } from './sheet.js';

// The core's news of this page's new chat, heard once while it's served and passed to the sheet shown.
const news = heardWhileServed(newChat_onChanged);

export class NewChat extends Component {
  state = {view: null};

  refresh = latest(async () => this.setState({view: await newChat_view()}));

  // What is typed, chosen and picked reaches the core in the order the person did it.
  queue = Promise.resolve();

  inOrder(work) {
    this.queue = this.queue.then(() => this.props.ask(work));
    return this.queue;
  }

  async componentDidMount() {
    await news.show(this);
    await this.refresh();
  }

  componentWillUnmount() { news.hide(this); }

  // The keyboard stays on something it can use: a search turned off ("connect first") leaves it nowhere.
  componentDidUpdate() {
    const sheet = this.base.closest('[role=dialog]');
    const at = document.activeElement;
    if (sheet && (at === null || at === document.body || at.disabled)) focusFirst(sheet);
  }

  // Enter picks the first row; the arrow down goes to the rows.
  key(e) {
    const rows = this.state.view?.rows ?? [];
    if (e.key === 'Enter' && rows.length > 0) {
      e.preventDefault();
      this.inOrder(() => newChat_pick(rows[0].id));
    } else if (e.key === 'ArrowDown') {
      e.preventDefault();
      this.base.querySelector('.contact')?.focus();
    }
  }

  render({ t }, { view }) {
    return html`<div class="new-chat">
      <h2 id="new-chat-title">${t['newChat.title']}</h2>
      ${view ? html`<${Choices} choices=${view.networks} label=${t['newChat.network']} kind="networks"
        onChoose=${id => this.inOrder(() => newChat_choose(id))}/>` : null}
      ${view ? html`<${Choices} choices=${view.accounts} label=${t['newChat.account']} kind="accounts"
        onChoose=${id => this.inOrder(() => newChat_choose(id))}/>` : null}
      <input id="new-chat-search" type="search" data-first aria-label=${view?.searchA11y ?? t['newChat.searchPrompt']}
        placeholder=${t['newChat.searchPrompt']} disabled=${view ? !view.searchable : false}
        onInput=${e => { const text = e.currentTarget.value; this.inOrder(() => newChat_search(text)); }}
        onKeyDown=${e => this.key(e)}/>
      <p id="new-chat-status" class="status" role="status" aria-busy=${view?.busy ? 'true' : 'false'}>${view?.status ?? ''}</p>
      <ul class="contacts" aria-label=${t['newChat.contacts']}>
        ${(view?.rows ?? []).map(r => html`<li key=${r.id}>
          <button type="button" class="contact" data-id=${r.id} aria-label=${r.a11y} onClick=${() => this.inOrder(() => newChat_pick(r.id))}>
            <${Picture} picture=${r.picture}/><span class="name">${r.name}</span>
            ${r.detail ? html`<span class="detail">${r.detail}</span>` : null}
          </button>
        </li>`)}
      </ul>
    </div>`;
  }
}
