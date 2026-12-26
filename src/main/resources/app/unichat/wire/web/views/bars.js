// What the core says around the list (bars): the banner, a newer Unichat, the accounts that need a hand; and the toast
// above the message box. Every text is the core's, put in as text.
import { html, cls } from '../ui.js';

export function Bars({ bars, onDismiss, onFix }) {
  const { banner, update, alerts } = bars;
  return html`<div class="bars">
    ${banner && html`<p id="banner" class=${cls('banner', banner.error && 'error')} aria-live="polite">${banner.text}</p>`}
    ${update && html`<div id="update" class="update">
      <span class="text">${update.text}</span>
      <a class="download" href=${update.address} target="_blank" rel="noopener noreferrer"
        aria-label=${update.downloadA11y}>${update.download}</a>
      <button type="button" class="dismiss" aria-label=${update.dismiss} title=${update.dismiss} onClick=${onDismiss}>✕</button>
    </div>`}
    ${alerts.length > 0 && html`<ul class="alerts">${alerts.map(a => html`<li key=${a.network + a.line} class="alert" title=${a.detail}>
      <span class="line">${a.line}</span>
      ${a.fix && html`<button type="button" class="fix" aria-label=${a.fixA11y} onClick=${() => onFix(a.network)}>${a.fix}</button>`}
    </li>`)}</ul>`}
  </div>`;
}

export function Toast({ toast }) {
  return toast ? html`<p id="toast" role="status" class="toast" data-millis=${String(toast.millis)}>${toast.text}</p>` : null;
}
