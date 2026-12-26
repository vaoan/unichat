// One drawing per kind of item the core sends (SettingsPages.Kind). Each is [data-item=<id>], named by the core's a11y,
// and tells the core what the person typed, chose or pressed; nothing here decides what an item offers.
import { html, cls } from '../ui.js';
import { Component, createRef } from '../vendor/preact.module.js';
import { Code } from './settings-code.js';
import { settings_HELD as HELD } from '../contract.js'; // a SECRET's value while the core holds what was typed in it

/**
 * A text input the core fills, which keeps what is being typed while it has the focus, and what was typed until the
 * core has answered it: an answer the page read before the core heard it ("" read earlier, landing once the focus
 * left) must not empty it, and one read after is the core's word (a refusal, or a secret it let go of shows).
 */
class Typed extends Component {
  ref = createRef();

  componentDidMount() {
    this.ref.current.value = this.props.as === 'secret' && this.props.item.value === HELD ? '' : this.props.item.value;
  }

  // What the person typed that the core hasn't answered yet: acts.set gives back once the core has, and a read made after.
  saving = 0;

  componentDidUpdate() {
    const el = this.ref.current;
    if (this.saving > 0 || document.activeElement === el) return;
    // A secret the core holds keeps what it shows (its text never comes back); "" means it holds nothing.
    if (this.props.as === 'secret' && this.props.item.value === HELD) return;
    if (el.value !== this.props.item.value) el.value = this.props.item.value;
  }

  typed(value) {
    this.saving++;
    Promise.resolve(this.props.acts.set(this.props.item.id, value)).finally(() => {
      this.saving--;
      this.forceUpdate();
    });
  }

  render({ item, as }) {
    const common = {ref: this.ref, id: 'in-' + item.id, 'aria-label': item.a11y, placeholder: item.detail || null,
      disabled: !item.enabled, onInput: e => this.typed(e.target.value), onBlur: () => this.forceUpdate()};
    if (as === 'area') return html`<textarea rows="6" ...${common}></textarea>`;
    return html`<input type=${as === 'secret' ? 'password' : 'text'} autocomplete=${as === 'secret' ? 'off' : null} ...${common}/>`;
  }
}

/** A menu's button and, while open, its options. */
class Menu extends Component {
  state = {open: false};

  render({ item, acts }, { open }) {
    const esc = e => { if (e.key === 'Escape' && open) { e.stopPropagation(); this.setState({open: false}); } };
    return html`<span class="menu" onKeyDown=${esc}>
      <button type="button" aria-haspopup="menu" aria-expanded=${String(open)} aria-label=${item.a11y} disabled=${!item.enabled}
        onClick=${() => this.setState({open: !open})}>${item.label}</button>
      ${open && html`<ul role="menu">${item.options.map(o => html`<li key=${o.id} role="none">
        <button type="button" role="menuitem" data-option=${o.id} aria-label=${o.a11y}
          onClick=${() => { this.setState({open: false}); acts.press(item.id, o.id); }}>${o.label}</button></li>`)}</ul>`}
    </span>`;
  }
}

function control(item, acts, t) {
  const off = !item.enabled;
  switch (item.kind) {
    case 'TOGGLE':
      return html`<input type="checkbox" role="switch" id=${'in-' + item.id} aria-label=${item.a11y} disabled=${off}
        checked=${item.value === 'true'} onChange=${e => acts.set(item.id, String(e.target.checked))}/>`;
    case 'CHOICE':
      return html`<span role="radiogroup" aria-label=${item.a11y}>${item.options.map(o => html`<button type="button" key=${o.id}
        data-option=${o.id} role="radio" aria-checked=${String(o.id === item.value)} aria-label=${o.a11y} title=${o.label}
        class=${cls('chip', o.color && 'swatch')} style=${o.color ? {'--swatch': o.color} : null} disabled=${off}
        onClick=${() => acts.set(item.id, o.id)}>${o.color ? '' : o.label}</button>`)}</span>`;
    case 'SLIDER':
      return html`<input type="range" id=${'in-' + item.id} aria-label=${item.a11y} disabled=${off} min=${item.range.min}
        max=${item.range.max} step=${item.range.step} value=${item.value} onChange=${e => acts.set(item.id, e.target.value)}/>`;
    case 'FIELD': return html`<${Typed} item=${item} acts=${acts} as="field"/>`;
    case 'SECRET': return html`<${Typed} item=${item} acts=${acts} as="secret"/>`;
    case 'AREA': return html`<${Typed} item=${item} acts=${acts} as="area"/>`;
    case 'BUTTON':
      return html`<button type="button" class=${cls('tone-' + item.tone.toLowerCase())} aria-label=${item.a11y} disabled=${off}
        onClick=${() => acts.press(item.id, '')}>${item.label}</button>`;
    case 'MENU': return html`<${Menu} item=${item} acts=${acts}/>`;
    case 'LINK':
      return html`<a href=${item.detail} target="_blank" rel="noopener noreferrer" aria-label=${item.a11y}>${item.label}</a>`;
    case 'PROGRESS':
      return html`<progress aria-label=${item.a11y} max="1" value=${item.value === '' ? null : item.value}></progress>`;
    case 'KEYS': return html`<kbd>${item.value}</kbd> <span>${item.label}</span>`;
    case 'AVATAR':
      return html`<span class="avatar" role="img" aria-label=${item.a11y} style=${{'--c': item.detail}}>${item.value}</span>`;
    case 'CODE': return html`<${Code} item=${item} t=${t}/>`;
    case 'FOLDER':
      return html`<span class="folder"><span class="path">${item.value}</span>${item.options.map(o => html`<button type="button"
        key=${o.id} data-option=${o.id} aria-label=${o.a11y} disabled=${off} onClick=${() => acts.press(item.id, o.id)}>${o.label}</button>`)}</span>`;
    default: {
      const role = item.tone === 'ERROR' ? 'alert' : item.tone === 'OK' || item.tone === 'WARNING' ? 'status' : null;
      return html`<p role=${role} class=${cls('line', 'tone-' + item.tone.toLowerCase())}>${item.label}</p>`;
    }
  }
}

/** One item: its label (for those that take something) and help around its control. */
export function Item({ item, acts, t }) {
  const labelled = ['TOGGLE', 'SLIDER', 'FIELD', 'SECRET', 'AREA'].includes(item.kind);
  const titled = labelled || ['CHOICE', 'FOLDER', 'CODE'].includes(item.kind);
  return html`<div class=${cls('item', 'kind-' + item.kind.toLowerCase(), !item.enabled && 'off')} data-item=${item.id}>
    ${titled && (labelled
      ? html`<label for=${'in-' + item.id}>${item.label}</label>`
      : html`<span class="label">${item.label}</span>`)}
    ${control(item, acts, t)}
    ${item.help && html`<p class="help">${item.help}</p>`}
  </div>`;
}

/** A group of items under its title and help: a settings page's, or a sign-in's (Telegram's keys). */
export function Group({ group, acts, t }) {
  return html`<div class="settings-group" role="group" aria-label=${group.title || null}>
    ${group.title && html`<h4>${group.title}</h4>`}
    ${group.help && html`<p class="help">${group.help}</p>`}
    ${group.items.map(item => html`<${Item} key=${item.id} item=${item} acts=${acts} t=${t}/>`)}
  </div>`;
}
