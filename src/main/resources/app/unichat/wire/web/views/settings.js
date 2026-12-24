// The settings sheet's frame: its title, and the page the core names. Its pages come with phase 6.
import { html } from '../ui.js';

export function Settings({ t, page }) {
  return html`<section class="settings" data-page=${page} aria-labelledby="settings-title">
    <h2 id="settings-title">${t['settings.title']}</h2>
  </section>`;
}
