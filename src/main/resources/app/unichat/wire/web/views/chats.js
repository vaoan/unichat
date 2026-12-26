// The chat list as the core drew it (chatList.view): its title, new chat, the search (what's typed, until the core has
// it), the filters and accounts, the favorites and the rows, or a server's or folder's header over its rows, and the
// list's own actions (chatList.menu(chatList_HEADER)). What the person does is told to the core; a row's menu is asked of it.
import { Component } from '../vendor/preact.module.js';
import { html, cls } from '../ui.js';
import { Row, Picture } from './row.js';

// A row of the core's choices (filters, accounts, networks): each says whether it's on; none draws nothing.
export function Choices({ choices, label, onChoose, kind }) {
  if (choices.length === 0) return null;
  return html`<div class=${cls('choices', kind)} role="group" aria-label=${label}>
    ${choices.map(c => html`<button type="button" key=${c.id} class="choice" data-id=${c.id} aria-pressed=${c.on ? 'true' : 'false'}
      aria-label=${c.a11y} onClick=${() => onChoose(c.id)}>${c.label}</button>`)}
  </div>`;
}

// The favorites in one line: as many tiles as fit, then "+N" for the rest, named as the core names the first one cut.
class Favorites extends Component {
  state = {fit: Infinity};

  componentDidMount() {
    this.sized = new ResizeObserver(() => this.measure());
    this.sized.observe(this.base);
    this.measure();
  }

  componentDidUpdate(before) { if (before.tiles !== this.props.tiles) this.measure(); }

  componentWillUnmount() { this.sized?.disconnect(); }

  measure() {
    const tile = this.base?.querySelector('.tile');
    if (!tile) return;
    const fits = Math.max(1, Math.floor(this.base.clientWidth / tile.offsetWidth));
    const fit = fits >= this.props.tiles.length ? this.props.tiles.length : fits - 1;
    if (fit !== this.state.fit) this.setState({fit});
  }

  render({ t, tiles, onOpen, onMore, onMenu }, { fit }) {
    if (tiles.length === 0) return html`<div class="favorites empty-favorites"></div>`;
    const shown = tiles.slice(0, Math.max(fit, 0));
    const cut = tiles[shown.length];
    return html`<div class="favorites">
      ${shown.map(f => html`<button type="button" key=${f.rowId} class=${cls('tile', f.current && 'current')} data-id=${f.rowId}
        aria-label=${f.a11y} title=${f.whole} onClick=${() => onOpen({id: f.rowId, kind: f.kind})}
        onContextMenu=${e => { e.preventDefault(); onMenu(f.rowId, e.currentTarget, e.clientX, e.clientY); }}>
        <${Picture} picture=${f.picture}/>${f.unread && html`<span class="dot"></span>`}
        <span class="name">${f.name}</span>
      </button>`)}
      ${cut && html`<button type="button" class="tile more" aria-label=${cut.moreA11y} onClick=${onMore}>
        <span class="count">${'+' + (tiles.length - shown.length)}</span><span class="name">${t['chatList.favoritesMore']}</span>
      </button>`}
    </div>`;
  }
}

// The list's own actions as the core offers them (chatList.menu(chatList_HEADER): a server's channels read, a new folder).
function Actions({ actions, onAction }) {
  if (actions.length === 0) return null;
  return html`<div class="list-actions">
    ${actions.map(a => html`<button type="button" key=${a.id} class="list-action" data-id=${a.id} disabled=${!a.enabled}
      onClick=${e => onAction(a, e.currentTarget)}>${a.label}</button>`)}
  </div>`;
}

export function Chats({ t, list, actions, search, onChoose, onSearch, onOpen, onMenu, onAction }) {
  if (!list) return html`<nav class="chats" aria-label=${t['web.chats']}></nav>`;
  const header = list.header;
  return html`<nav class="chats" aria-label=${t['web.chats']}>
    <div class="list-head">
      <h2 id="list-title">${list.title}</h2>
      ${list.offersNewChat && html`<button type="button" id="new-chat" aria-label=${t['chatList.newChat']} title=${t['chatList.newChat']}
        onClick=${() => onChoose('newChat')}>+</button>`}
    </div>
    <div class="search" role="search">
      <input id="search" type="search" aria-label=${t['chatList.searchLabel']} placeholder=${t['chatList.searchLabel']}
        value=${search} onInput=${e => onSearch(e.currentTarget.value)}
        onKeyDown=${e => { if (e.key === 'Escape') onSearch(''); }}/>
      ${search && html`<button type="button" id="search-clear" aria-label=${t['search.clear']} title=${t['search.clear']}
        onClick=${() => onSearch('')}>✕</button>`}
    </div>
    <${Choices} choices=${list.filters} label=${t['chatList.filters']} onChoose=${onChoose} kind="filters"/>
    <${Choices} choices=${list.accounts} label=${t['chatList.accounts']} onChoose=${onChoose} kind="accounts"/>
    <${Favorites} t=${t} tiles=${list.favorites} onOpen=${onOpen} onMenu=${onMenu} onMore=${() => onChoose('view:FAVORITES')}/>
    ${header && html`<div class="list-header">
      <button type="button" class="back" aria-label=${header.back} title=${header.back} onClick=${() => onChoose('back')}>‹</button>
      <h3 class="header-title">${header.title}</h3>
    </div>`}
    <${Actions} actions=${actions} onAction=${onAction}/>
    ${list.rows.length > 0
      ? html`<ul class="rows">${list.rows.map(r => html`<${Row} key=${r.id} t=${t} row=${r} onOpen=${onOpen} onMenu=${onMenu}/>`)}</ul>`
      : html`<div class="empty-state">
          <p class="empty">${list.empty}</p>
          ${list.offersRecover && html`<button type="button" id="recover" class="primary" onClick=${() => onChoose('recover')}>${t['recover.button']}</button>`}
        </div>`}
  </nav>`;
}
