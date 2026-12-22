// The chats, in the core's order.
import { html, cls } from '../ui.js';

export function Chats({ t, chats, place, onOpen }) {
  return html`<nav class="chats" aria-label=${t['web.chats']}>
    <ul>${chats.map(c => html`<li key=${c.id}>
      <button type="button" class=${cls('chat', c.id === place?.chatId && 'open')} data-id=${c.id}
        aria-current=${c.id === place?.chatId ? 'true' : null} onClick=${() => onOpen(c.id)}>
        <span class="title">${c.title}</span>
        <span class="network">${c.network}</span>
        ${c.unreadCount > 0 && html`<span class="unread">${String(c.unreadCount)}</span>`}
      </button>
    </li>`)}</ul>
  </nav>`;
}
