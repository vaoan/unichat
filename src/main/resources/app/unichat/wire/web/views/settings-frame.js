// Settings as the core draws them (the settings role): the list of pages, the page or step shown, its back button and
// what the core refused. What the person types goes to the core in the order typed, and before anything they press.
import { html } from '../ui.js';
import { Component } from '../vendor/preact.module.js';
import { settings_show, settings_back, settings_set, settings_press, window_closeSheet } from '../contract.js';
import { Item } from './settings-items.js';

// A group is the same group while it holds the same secret (or, with none, the same first item), wherever it moves
// and whatever line comes above it or into it: it's never rebuilt, which would empty a secret the core still holds.
const groupKey = (g, i) => {
  const kept = g.items.find(item => item.kind === 'SECRET') ?? g.items[0];
  return kept ? 'g:' + kept.id : 'g' + i;
};

export class SettingsFrame extends Component {
  state = {error: ''};

  // One queue for everything this window sends: a set, then a press, in the order the person did them.
  queue = Promise.resolve();

  send(work) {
    const run = this.queue.then(() => { this.setState({error: ''}); return work(); });
    this.queue = run.catch(e => this.setState({error: e.message})).finally(() => this.props.onDone());
    return this.queue;
  }

  acts = {
    set: (id, value) => this.send(() => settings_set(id, value)),
    press: (id, option) => this.send(async () => {
      const copy = await settings_press(id, option);
      if (copy) await navigator.clipboard.writeText(copy);
    }),
  };

  // Opened, the keyboard goes to the page shown in the list: a dialog takes the focus in.
  componentDidMount() { this.base.querySelector('.settings-nav [aria-current=page]')?.focus(); }

  render({ t, settings }, { error }) {
    const { nav, page } = settings;
    return html`<div class="settings-sheet" role="dialog" aria-modal="true" aria-label=${t['settings.title']}
        onKeyDown=${e => { if (e.key === 'Escape') this.send(() => window_closeSheet()); }}>
      <nav class="settings-nav" aria-label=${t['settings.title']}>
        <ul>${nav.map(n => html`<li key=${n.id}><button type="button" data-page=${n.id}
          aria-current=${n.current ? 'page' : null} onClick=${() => this.send(() => settings_show(n.id))}>${n.title}</button></li>`)}</ul>
      </nav>
      <section id="settings" class="settings-page" data-page=${page.id} aria-labelledby="settings-title">
        <div class="settings-head">
          ${page.back && html`<button type="button" id="settings-back" onClick=${() => this.send(() => settings_back())}>${page.back}</button>`}
          <h2 id="settings-title">${page.title}</h2>
          <button type="button" id="settings-close" aria-label=${t['settings.close']} title=${t['settings.close']}
            onClick=${() => this.send(() => window_closeSheet())}>✕</button>
        </div>
        ${page.groups.map((g, i) => g.section
          ? html`<h3 key=${'s' + i} class="settings-section">${g.title}</h3>`
          : html`<div key=${groupKey(g, i)} class="settings-group" role="group" aria-label=${g.title || null}>
              ${g.title && html`<h4>${g.title}</h4>`}
              ${g.help && html`<p class="help">${g.help}</p>`}
              ${g.items.map(item => html`<${Item} key=${item.id} item=${item} acts=${this.acts} t=${t}/>`)}
            </div>`)}
        ${error && html`<p id="settings-error" role="alert" class="error">${error}</p>`}
      </section>
    </div>`;
  }
}
