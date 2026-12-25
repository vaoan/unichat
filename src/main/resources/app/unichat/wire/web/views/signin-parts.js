// The pieces of a sign-in screen, each drawn from the core's view: the fields, the choices, what is shown to scan or
// type, the problem and the status. What a bridge or a bot wrote is put in as text, never markup.
import { Component, createRef } from '../vendor/preact.module.js';
import { html, cls } from '../ui.js';
import { fileAddress } from '../client.js';

const TYPES = {TEXT: 'text', PASSWORD: 'password', PHONE: 'tel', CODE: 'text', EMAIL: 'email'};
const COMPLETE = {PASSWORD: 'current-password', PHONE: 'tel', CODE: 'one-time-code', EMAIL: 'email'};

/** The view's fields, sent as one map by id; the field the problem is about is marked and focused. */
export class Fields extends Component {
  form = createRef();

  componentDidMount() { this.focus(); }

  componentDidUpdate(before) {
    const was = before.view;
    const now = this.props.view;
    if (was.problem !== now.problem || was.problemField !== now.problemField || ids(was) !== ids(now)) this.focus();
  }

  focus() {
    const view = this.props.view;
    const at = view.problemField ?? view.fields[0]?.id;
    if (at) this.form.current?.elements.namedItem(at)?.focus();
  }

  render({ view, onSubmit }) {
    if (view.fields.length === 0) return null;
    const submit = e => {
      e.preventDefault();
      onSubmit(Object.fromEntries(view.fields.map(f => [f.id, this.form.current.elements.namedItem(f.id).value])));
    };
    // Keyed by its step and fields: a next step's fields start empty, even under the same ids.
    return html`<form key=${view.step + '|' + ids(view)} class="fields" ref=${this.form} onSubmit=${submit}>
      ${view.fields.map(f => html`<label key=${f.id}>${f.label}${input(f, view.problemField === f.id)}
        ${f.help && html`<span class="help">${f.help}</span>`}</label>`)}
      <button type="submit" class="primary" disabled=${view.busy}>${view.submit}</button>
    </form>`;
  }
}

function ids(view) { return view.fields.map(f => f.id).join(); }

function input(f, wrong) {
  if (f.input === 'CHOICE') {
    return html`<select id=${'field-' + f.id} name=${f.id} aria-invalid=${wrong}>${f.options.map(o => html`<option key=${o} selected=${o === f.initial}>${o}</option>`)}</select>`;
  }
  if (f.input === 'LONG_TEXT') return html`<textarea id=${'field-' + f.id} name=${f.id} aria-invalid=${wrong} placeholder=${f.placeholder}>${f.initial}</textarea>`;
  return html`<input id=${'field-' + f.id} name=${f.id} type=${TYPES[f.input]} aria-invalid=${wrong} placeholder=${f.placeholder} defaultValue=${f.initial}
    autocomplete=${COMPLETE[f.input] ?? 'off'} inputmode=${f.input === 'CODE' ? 'numeric' : undefined}/>`;
}

/** The choices, those under "More options" behind a toggle; a FILE one opens the file picker. */
export class Choices extends Component {
  state = {more: false};

  render({ t, choices, busy, onChoose }, { more }) {
    const shown = choices.filter(c => !c.more);
    const hidden = choices.filter(c => c.more);
    if (choices.length === 0) return null;
    // One root: a component whose several roots come and go breaks the page's redraw.
    return html`<div class="choice-list">
      ${shown.length > 0 && html`<div class="choices">${shown.map(c => choice(c, busy, onChoose))}</div>`}
      ${hidden.length > 0 && html`<button type="button" class="more" aria-expanded=${more}
        onClick=${() => this.setState({more: !more})}>${t['login.pane.moreOptions']}</button>`}
      ${hidden.length > 0 && more && html`<div class="choices more">${hidden.map(c => choice(c, busy, onChoose))}</div>`}
    </div>`;
  }
}

function choice(c, busy, onChoose) {
  const body = html`<span class="title">${c.title}</span>${c.detail && html`<span class="detail">${c.detail}</span>`}
    ${c.badge && html`<span class="badge">${c.badge}</span>`}`;
  const look = cls('choice', c.look.toLowerCase());
  if (c.look === 'FILE') {
    return html`<label key=${c.id} class=${look} aria-label=${c.a11y || c.title} data-id=${c.id}>${body}
      <input type="file" disabled=${!c.enabled || busy} onChange=${e => e.target.files[0] && onChoose(c, e.target.files[0])}/></label>`;
  }
  return html`<button type="button" key=${c.id} class=${look} data-id=${c.id} aria-label=${c.a11y || c.title}
    disabled=${!c.enabled || busy} onClick=${() => onChoose(c, null)}>${body}</button>`;
}

/** What the person scans or types elsewhere: the QR drawn from its modules, a picture of one, or a code to copy. */
export function Shown({ shown }) {
  if (!shown) return null;
  return html`<figure class=${cls('shown', shown.kind.toLowerCase())}>
    ${shown.qr && qr(shown.qr, shown.a11y)}
    ${!shown.qr && shown.picture && html`<img class="qr" src=${fileAddress(shown.picture)} alt=${shown.a11y}/>`}
    ${shown.text && html`<p class="code" aria-label=${shown.a11y}>${shown.text}</p>`}
    ${shown.copy && html`<button type="button" class="copy" onClick=${() => navigator.clipboard.writeText(shown.text)}>${shown.copy}</button>`}
    ${shown.note && html`<figcaption>${shown.note}</figcaption>`}
  </figure>`;
}

function qr({ size, rows }, label) {
  const dark = [];
  rows.forEach((row, y) => { for (let x = 0; x < size; x++) if (row[x] === '1') dark.push(html`<rect x=${x} y=${y} width="1" height="1"/>`); });
  return html`<svg class="qr" role="img" aria-label=${label} viewBox=${'0 0 ' + size + ' ' + size} shape-rendering="crispEdges">
    <rect class="light" width=${size} height=${size}/>${dark}</svg>`;
}

export function Problem({ view }) {
  return !view.problem ? null : html`<p id="problem" class="problem" role="alert">${view.problem}</p>`;
}

export function Status({ view }) {
  return !view.status ? null : html`<p class=${cls('status', view.busy && 'busy')} role="status">${view.status}</p>`;
}
