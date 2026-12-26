// The rail as the core draws it (chatList.rail): its places, a button per network in use with its mark and unread
// badge, the places below them (the archive), adding an account and the settings' gear with the cloud's round on it; then signing out. Each button chosen
// is told to the core (chatList.choose); a network's menu (a right click, the menu key, Shift+F10) is the core's
// (chatList.menu, by the button's id). Every word is the core's, a name put in as text.
import { html, cls } from '../ui.js';

function Button({ b, onChoose, onMenu }) {
  const atButton = e => { const r = e.currentTarget.getBoundingClientRect(); onMenu(b.id, e.currentTarget, r.right, r.top); };
  return html`<li><button type="button" class=${cls('rail-button', b.active && 'active')} data-id=${b.id}
      data-network=${b.network} data-mark=${b.mark} aria-label=${b.a11y} title=${b.label} aria-current=${b.active ? 'page' : null}
      onClick=${() => onChoose(b.id)}
      onContextMenu=${e => { e.preventDefault(); onMenu(b.id, e.currentTarget, e.clientX, e.clientY); }}
      onKeyDown=${e => {
        if (e.key === 'ContextMenu' || (e.shiftKey && e.key === 'F10')) { e.preventDefault(); atButton(e); }
      }}>
    <span class="label">${b.label}</span>
    ${b.badge && html`<span class="badge" aria-hidden="true">${b.badge}</span>`}
    ${b.ring >= 0 && html`<span class="ring" aria-hidden="true" style=${{'--ring': String(b.ring)}}></span>`}
  </button></li>`;
}

function Buttons({ kind, buttons, onChoose, onMenu }) {
  return html`<ul class=${kind}>${buttons.map(b => html`<${Button} key=${b.id} b=${b} onChoose=${onChoose} onMenu=${onMenu}/>`)}</ul>`;
}

export function Rail({ t, rail, onChoose, onMenu, onSignOut }) {
  return html`<nav class="rail" aria-label=${t['web.views']}>
    ${rail && html`<${Buttons} kind="places" buttons=${rail.places} onChoose=${onChoose} onMenu=${onMenu}/>
      <${Buttons} kind="networks" buttons=${rail.networks} onChoose=${onChoose} onMenu=${onMenu}/>
      <${Buttons} kind="below" buttons=${rail.below} onChoose=${onChoose} onMenu=${onMenu}/>`}
    <div class="foot">
      ${rail && html`<${Buttons} kind="tools" buttons=${[rail.addAccount, rail.settings]} onChoose=${onChoose} onMenu=${onMenu}/>`}
      <button type="button" id="sign-out" onClick=${onSignOut}>${t['main.cmd.logout']}</button>
    </div>
  </nav>`;
}
