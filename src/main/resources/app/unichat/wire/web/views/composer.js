// What the person writes: the chat's draft (the core's, saved at each change), sent with Enter.
import { html } from '../ui.js';

export function Composer({ t, draft, onDraft, onSend }) {
  const submit = e => {
    e.preventDefault();
    const text = draft.trim();
    if (text) onSend(text);
  };
  return html`<form id="composer" onSubmit=${submit}>
    <label for="text" class="hidden">${t['web.write']}</label>
    <input id="text" autocomplete="off" value=${draft} onInput=${e => onDraft(e.currentTarget.value)}/>
    <button id="send" type="submit">${t['web.send']}</button>
  </form>`;
}
