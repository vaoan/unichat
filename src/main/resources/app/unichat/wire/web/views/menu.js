// A menu as the core offers it (chatList.menu): its items in order, lines, ticks, dangerous ones, submenus, as a
// role=menu popup at where it was asked. The arrows go along it (right into a submenu, left out), Enter or a click
// chooses, Esc or a click outside closes it; the keyboard goes back to whatever opened it.
import { Component } from '../vendor/preact.module.js';
import { html, cls } from '../ui.js';

function Items({ items, onChoose, label }) {
  return html`<ul role="menu" class="menu-items" aria-label=${label}>
    ${items.map(i => html`<${Item} key=${i.id} item=${i} onChoose=${onChoose}/>`)}
  </ul>`;
}

class Item extends Component {
  state = {open: false};

  // A submenu opened takes the keyboard to its first item; closed, back to the item that opened it.
  componentDidUpdate(_, before) {
    if (before.open === this.state.open) return;
    (this.state.open ? this.base.querySelector('.submenu .menu-item:not([disabled])') : this.base.querySelector('.menu-item'))?.focus();
  }

  render({ item, onChoose }, { open }) {
    const sub = item.items.length > 0;
    const role = item.check === 'NONE' ? 'menuitem' : 'menuitemcheckbox';
    return html`<li role="none" class=${cls('menu-entry', item.separatorBefore && 'lined')}><button type="button" role=${role} class=${cls('menu-item', item.danger && 'danger', sub && 'sub')}
        data-id=${item.id} disabled=${!item.enabled} aria-disabled=${item.enabled ? null : 'true'}
        aria-checked=${item.check === 'NONE' ? null : String(item.check === 'ON')}
        aria-haspopup=${sub ? 'menu' : null} aria-expanded=${sub ? String(open) : null}
        onClick=${() => sub ? this.setState({open: true}) : onChoose(item)}
        onKeyDown=${e => {
          if (sub && e.key === 'ArrowRight') { e.preventDefault(); e.stopPropagation(); e.currentTarget.click(); }
        }}>
        ${item.check !== 'NONE' && html`<span class="tick" aria-hidden="true">${item.check === 'ON' ? '✓' : ''}</span>`}
        <span class="label">${item.label}</span>
        ${sub && html`<span class="more" aria-hidden="true">›</span>`}
      </button>
      ${sub && open && html`<div class="submenu" onKeyDown=${e => {
          if (e.key === 'ArrowLeft' || e.key === 'Escape') { e.preventDefault(); e.stopPropagation(); this.setState({open: false}); }
        }}><${Items} items=${item.items} onChoose=${onChoose} label=${item.label}/></div>`}</li>`;
  }
}

export class Menu extends Component {
  componentDidMount() {
    this.place();
    this.first()?.focus();
  }

  // Inside the window: one that would go past an edge moves back in, as a menu does near the screen's edge.
  place() {
    const box = this.base.querySelector('#menu');
    const r = box.getBoundingClientRect();
    if (r.bottom > innerHeight) box.style.top = Math.max(0, innerHeight - r.height) + 'px';
    if (r.right > innerWidth) box.style.left = Math.max(0, innerWidth - r.width) + 'px';
  }

  componentWillUnmount() {
    const back = this.props.menu.opener;
    if (back?.isConnected) back.focus();
  }

  // The enabled items of the level the keyboard is in.
  level(from) {
    const list = from?.closest('.menu-items') ?? this.base.querySelector('.menu-items');
    return [...list.children].map(li => li.querySelector(':scope > .menu-item')).filter(b => !b.disabled);
  }

  first() { return this.level(null)[0]; }

  keys(e) {
    // Tab leaves a menu as Esc does (the keyboard back where it was), never to the page under it with the menu open.
    if (e.key === 'Escape' || e.key === 'Tab') { e.preventDefault(); this.props.onClose(); return; }
    if (e.key !== 'ArrowDown' && e.key !== 'ArrowUp' && e.key !== 'Home' && e.key !== 'End') return;
    e.preventDefault();
    const items = this.level(document.activeElement);
    const at = items.indexOf(document.activeElement);
    const next = e.key === 'Home' ? 0 : e.key === 'End' ? items.length - 1
      : (at + (e.key === 'ArrowDown' ? 1 : -1) + items.length) % items.length;
    items[next]?.focus();
  }

  render({ menu, onChoose, onClose }) {
    return html`<div class="menu-backdrop" onMouseDown=${e => { if (e.target === e.currentTarget) onClose(); }}
        onContextMenu=${e => { e.preventDefault(); if (e.target === e.currentTarget) onClose(); }}>
      <div id="menu" class="menu" style=${{left: menu.x + 'px', top: menu.y + 'px'}} onKeyDown=${e => this.keys(e)}>
        <${Items} items=${menu.items} onChoose=${onChoose} label=${menu.label}/>
      </div>
    </div>`;
  }
}
