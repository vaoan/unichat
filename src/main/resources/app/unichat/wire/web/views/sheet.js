// The sheet the core put over the window (place.sheet): drawn inside an overlay with a close button, which tells the
// core. Only the settings have a frame of their own yet; the others come with their phases.
import { html } from '../ui.js';
import { Settings } from './settings.js';

export function Sheet({ t, sheet, onClose }) {
  if (!sheet || sheet.kind === 'NONE') return null;
  return html`<div class="sheet-backdrop" onClick=${e => { if (e.target === e.currentTarget) onClose(); }}>
    <div id="sheet" class="sheet" role="dialog" aria-modal="true" data-kind=${sheet.kind} data-page=${sheet.page}
      onKeyDown=${e => { if (e.key === 'Escape') onClose(); }}>
      <button type="button" id="sheet-close" class="close" aria-label=${t['common.close']} title=${t['common.close']}
        onClick=${onClose}>✕</button>
      ${sheet.kind === 'SETTINGS' ? html`<${Settings} t=${t} page=${sheet.page}/>`
        : sheet.kind === 'NEW_CHAT' ? html`<h2>${t['chatList.newChat']}</h2>` : null}
    </div>
  </div>`;
}
