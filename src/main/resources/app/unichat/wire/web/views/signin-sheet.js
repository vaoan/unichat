// Signing in to a network (signIns): the core runs every step and says what to draw; this draws it over the window
// and tells the core what the person did. Every text, choice and check is the core's.
import { Component } from '../vendor/preact.module.js';
import { html } from '../ui.js';
import { listener, latest, upload } from '../client.js';
import {
  signIns_view, signIns_onChanged, signIns_choose, signIns_submit, signIns_back, signIns_useCookieFile, signIns_set, signIns_press,
  window_closeSheet,
} from '../contract.js';
import { Choices, Fields, Shown, Problem, Status } from './signin-parts.js';
import { Group } from './settings-items.js';

// The core's news of this page's sign-in, heard once for the page's life and passed to the sheet shown. A sheet that
// stopped hearing when closed raced the next one's start: its stop could reach the core last, and the page heard no more.
let shownSheet = null;
let hearing = null;

export class SignInSheet extends Component {
  state = {view: null};

  refresh = latest(async () => this.setState({view: await signIns_view()}));

  // What is typed in the keys' items, then pressed, reaches the core in the order the person did it.
  queue = Promise.resolve();

  inOrder(work) {
    this.queue = this.queue.then(() => this.props.ask(work));
    return this.queue;
  }

  acts = {
    set: (id, value) => this.inOrder(() => signIns_set(id, value)),
    press: (id, option) => this.inOrder(() => signIns_press(id, option)),
  };

  async componentDidMount() {
    shownSheet = this;
    hearing ??= signIns_onChanged(listener(() => shownSheet?.refresh())).catch(e => { hearing = null; throw e; });
    await hearing;
    await this.refresh();
  }

  componentWillUnmount() {
    if (shownSheet === this) shownSheet = null;
  }

  // A choice the person pressed; a FILE one is answered with the file they pick, sent to the core first.
  async choose(choice, file) {
    if (file) await signIns_useCookieFile(await upload(file));
    else await signIns_choose(choice.id);
  }

  render({ t, ask }, { view }) {
    if (!view || view.screen === 'NONE') return null;
    return html`<section id="sign-in" class="sign-in" role="dialog" aria-modal="true" aria-labelledby="sign-in-title"
        data-screen=${view.screen}>
      <header>
        ${view.back !== null && html`<button type="button" class="back" aria-label=${view.back} title=${view.back}
          onClick=${() => ask(() => signIns_back())}>‹</button>`}
        <h2 id="sign-in-title">${view.title}</h2>
        <button type="button" class="close" aria-label=${t['common.close']} title=${t['common.close']}
          onClick=${() => ask(() => window_closeSheet())}>✕</button>
      </header>
      <div class="sheet-body">
        ${view.step && html`<p class="step">${view.step}</p>`}
        ${view.heading && html`<p class="heading">${view.heading}</p>`}
        ${view.lines.length > 0 && html`<ol class="lines">${view.lines.map((l, i) => html`<li key=${i}>${l}</li>`)}</ol>`}
        ${view.note && html`<p class="note">${view.note}</p>`}
        <${Shown} shown=${view.shown}/>
        ${view.keys && html`<${Group} group=${view.keys} acts=${this.acts} t=${t}/>`}
        <${Fields} view=${view} onSubmit=${values => ask(() => signIns_submit(values))}/>
        <${Problem} view=${view}/>
        <${Status} view=${view}/>
        <${Choices} t=${t} choices=${view.choices} busy=${view.busy} onChoose=${(c, file) => ask(() => this.choose(c, file))}/>
      </div>
    </section>`;
  }
}
