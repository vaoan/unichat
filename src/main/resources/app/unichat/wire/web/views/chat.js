// The open chat's messages, as text.
import { html, cls } from '../ui.js';

export function Chat({ t, chat, messages }) {
  if (!chat) return html`<div class="chat-view"><h2 id="chat-title">${t['web.pick']}</h2></div>`;
  return html`<div class="chat-view"><h2 id="chat-title">${chat.title}</h2>
    <ol id="messages" aria-label=${t['web.messages']} aria-live="polite">${messages.map(m => html`<li key=${m.id} class=${cls('message', m.outgoing && 'mine')}>
      <span class="sender">${m.outgoing ? t['web.me'] : (m.senderName || m.senderId)}</span>
      <span class="body">${m.body}</span>
    </li>`)}</ol></div>`;
}
