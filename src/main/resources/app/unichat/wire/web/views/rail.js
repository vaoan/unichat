// The lists a window offers, as the core names them, settings, and signing out.
import { html } from '../ui.js';

export function Rail({ t, views, place, onShow, onSignOut, onSettings }) {
  return html`<nav class="rail" aria-label=${t['web.views']}>
    <ul>${views.map(v => html`<li key=${v.view}>
      <button type="button" data-view=${v.view} aria-pressed=${String(place?.view === v.view)} onClick=${() => onShow(v.view)}>${v.name}</button>
    </li>`)}</ul>
    <div>
      <button type="button" id="open-settings" onClick=${onSettings}>${t['settings.title']}</button>
      <button type="button" id="sign-out" onClick=${onSignOut}>${t['main.cmd.logout']}</button>
    </div>
  </nav>`;
}
