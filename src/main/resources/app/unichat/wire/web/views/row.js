// One row of the list as the core drew it (a chat, a server, one to add or join, a folder), and a row's picture: the
// initials and colour the core gave, the photo once the core has fetched it and the row can be seen.
import { Component } from '../vendor/preact.module.js';
import { html, cls } from '../ui.js';
import { fileAddress } from '../client.js';
import { chat_media_3 } from '../contract.js';

// Each photo asked once per page, by its address: the same picture in a row and a tile is one file.
const photos = new Map();

function photo(url) {
  if (!photos.has(url)) photos.set(url, chat_media_3(url, 88, 88).then(fileAddress).catch(() => null));
  return photos.get(url);
}

export class Picture extends Component {
  state = {src: null};

  componentDidMount() { this.watch(); }

  componentDidUpdate(before) { if (before.picture.url !== this.props.picture.url) { this.setState({src: null}); this.watch(); } }

  componentWillUnmount() { this.seen?.disconnect(); }

  // The photo only once the row is on screen: a long list asks for what's seen, not for all of it.
  watch() {
    this.seen?.disconnect();
    const url = this.props.picture.url;
    if (!url || !this.base) return;
    this.seen = new IntersectionObserver(entries => {
      if (!entries.some(e => e.isIntersecting)) return;
      this.seen.disconnect();
      photo(url).then(src => { if (src && this.props.picture.url === url) this.setState({src}); });
    });
    this.seen.observe(this.base);
  }

  render({ picture }, { src }) {
    return html`<span class="picture" style=${{background: picture.color}} aria-hidden="true">
      ${src ? html`<img src=${src} alt=""/>` : html`<span class="initials">${picture.initials}</span>`}
      ${picture.network && html`<span class="network" data-network=${picture.network}></span>`}
    </span>`;
  }
}

// One row and its "⋯": both open the row's menu as the core offers it (a right click, the menu key, the button).
export function Row({ t, row, onOpen, onMenu }) {
  const m = row.marks;
  const named = 'row:' + row.id;
  return html`<li key=${row.id} class="row-item">
    <button type="button" id=${named} class=${cls('row', row.kind.toLowerCase(), row.unread && 'unread', row.current && 'current')}
      data-id=${row.id} data-kind=${row.kind} aria-label=${row.a11y} aria-current=${row.current ? 'true' : null}
      onClick=${() => onOpen(row)} onContextMenu=${e => { e.preventDefault(); onMenu(row.id, e.currentTarget, e.clientX, e.clientY); }}>
      <${Picture} picture=${row.picture}/>
      <span class="text">
        <span class="top">
          <span class="title">${row.title}</span>
          ${row.account && html`<span class="account" title=${row.account.name} style=${{background: row.account.color}}>${row.account.shortName}</span>`}
          <span class="stamp">${row.stamp}</span>
        </span>
        <span class="bottom">
          <span class=${cls('preview', row.typing && 'typing')}>${row.preview}</span>
          ${m.reminder && html`<span class="mark reminder"></span>`}
          ${m.muted && html`<span class="mark muted"></span>`}
          ${m.pinned && html`<span class="mark pinned"></span>`}
          ${row.badge && html`<span class=${cls('badge', row.badge.dot && 'dot', row.badge.muted && 'muted')}>${row.badge.text}</span>`}
        </span>
      </span>
    </button>
    <button type="button" class="row-menu" aria-label=${t['web.rowMenu']} aria-describedby=${named} title=${t['web.rowMenu']}
      aria-haspopup="menu" onClick=${e => { const r = e.currentTarget.getBoundingClientRect(); onMenu(row.id, e.currentTarget, r.left, r.bottom); }}>⋯</button>
  </li>`;
}
