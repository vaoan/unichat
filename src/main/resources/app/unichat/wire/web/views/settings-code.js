// A recovery code the core shows once (SettingsPages.Kind.CODE): the code itself, selectable, and its three ways to keep
// it, which the window does itself: copy (the clipboard), save (a text file downloaded) and print (only the code on the
// page). Gone from the page, the code is taken off the clipboard if the clipboard still holds it, never anything else.
import { html } from '../ui.js';
import { Component } from '../vendor/preact.module.js';

/** The code as two lines of its groups, so large text never cuts it; typed back, the line break counts as a space. */
export function lines(code) {
  const groups = code.split('-');
  const half = Math.floor(groups.length / 2);
  return groups.slice(0, half).join('-') + '-\n' + groups.slice(half).join('-');
}

export class Code extends Component {
  state = {said: ''};
  copied = false;

  componentWillUnmount() {
    if (!this.copied) return;
    const code = this.props.item.value;
    // Reading needs the person's leave: without it, nothing is written over what they may have copied since.
    navigator.clipboard.readText().then(now => { if (now === code) return navigator.clipboard.writeText(''); })
      .catch(() => {});
  }

  act(option) {
    const { item, t } = this.props;
    if (option.id === 'copy') {
      navigator.clipboard.writeText(item.value).then(() => { this.copied = true; this.setState({said: t['settings.vault.code.copied']}); },
        e => this.setState({said: e.message}));
    } else if (option.id === 'save') {
      const a = document.createElement('a');
      const href = URL.createObjectURL(new Blob([item.detail], {type: 'text/plain;charset=utf-8'}));
      a.href = href;
      a.download = option.a11y;
      a.click();
      setTimeout(() => URL.revokeObjectURL(href), 0); // some browsers start the download after this tick
    } else if (option.id === 'print') {
      document.body.classList.add('printing-code');
      try { window.print(); } finally { document.body.classList.remove('printing-code'); }
    }
  }

  render({ item }, { said }) {
    return html`<div class="code">
      <pre class="vault-code" tabindex="0" aria-label=${item.a11y}>${lines(item.value)}</pre>
      <pre class="code-print" aria-hidden="true">${item.detail}</pre>
      <span class="code-actions">${item.options.map(o => html`<button type="button" key=${o.id} data-option=${o.id}
        aria-label=${o.label} disabled=${!item.enabled} onClick=${() => this.act(o)}>${o.label}</button>`)}</span>
      ${said && html`<p role="status" class="help">${said}</p>`}
    </div>`;
  }
}
