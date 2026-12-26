// "Load older chats" (loadOlder): the core words what each network's step will do, says whether Load would run anything
// for the networks ticked (asked again on each tick), runs what runs and closes the sheet; the run's answers are the
// bars' task line. This draws its view and tells it each tick and Load. Every text is the core's.
import { Component } from '../vendor/preact.module.js';
import { html } from '../ui.js';
import { latest } from '../client.js';
import { loadOlder_view, loadOlder_load } from '../contract.js';

export class OlderChats extends Component {
  // The risky networks ticked: none on each opening.
  state = {view: null, ticked: []};

  refresh = latest(async () => this.setState({view: await loadOlder_view(this.state.ticked)}));

  componentDidMount() { this.refresh(); }

  // Once drawn, the keyboard starts on Cancel: neither a stray Enter nor a click loads.
  componentDidUpdate(_, before) {
    if (!before.view && this.state.view) this.base.querySelector('#older-cancel')?.focus();
  }

  tick(network, on) {
    const ticked = on ? [...this.state.ticked, network] : this.state.ticked.filter(n => n !== network);
    this.setState({ticked}, () => this.refresh());
  }

  render({ ask, onClose }, { view, ticked }) {
    if (!view) return html`<div class="older-chats"></div>`;
    return html`<div class="older-chats">
      <h2 id="older-chats-title">${view.title}</h2>
      <ul class="plans">${view.plans.map(p => html`<li key=${p.network}>
        <div class="plan" data-network=${p.network} role="group" tabindex="0" aria-label=${p.a11y}>
          <span class="name">${p.name}</span>
          ${p.lines.map(line => html`<span class="line">${line}</span>`)}
        </div>
        ${p.tick !== null && html`<label class="tick" data-network=${p.network}><input type="checkbox"
          checked=${ticked.includes(p.network)} onChange=${e => this.tick(p.network, e.currentTarget.checked)}/>${p.tick}</label>`}
        ${p.risk !== null && html`<p class="risk" data-network=${p.network}>${p.risk}</p>`}
      </li>`)}</ul>
      <p id="older-chats-traffic" class="traffic">${view.traffic}</p>
      <div class="buttons">
        <button type="button" id="older-cancel" aria-describedby="older-chats-traffic"
          onClick=${onClose}>${view.cancel}</button>
        <button type="button" id="older-load" class="primary" disabled=${!view.loadable}
          onClick=${() => ask(() => loadOlder_load(ticked))}>${view.load}</button>
      </div>
    </div>`;
  }
}
