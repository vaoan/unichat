// The lists a window offers, as the core names them, and signing out.
import { html } from '../ui.js';

export function Rail({ t, views, place, onShow, onSignOut }) {
  return html`<nav class="rail" aria-label=${t['web.views']}>
    <ul>${views.map(v => html`<li key=${v.view}>
      <button type="button" data-view=${v.view} aria-pressed=${String(place?.view === v.view)} onClick=${() => onShow(v.view)}>${v.name}</button>
    </li>`)}</ul>
    <button type="button" id="sign-out" onClick=${onSignOut}>${t['main.cmd.logout']}</button>
  </nav>`;
}
