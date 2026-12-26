// The task bars the core says (bars.tasks), one above the other in its order: files going up, a chat's past explored,
// what rested waking, a picture protected, older chats loading. Every text is the core's, put in as text; a button tells
// the core (bars.actOnTask), the chat's link opens it through the core.
import { html } from '../ui.js';

// A screen reader hears what each task does (one region, always there, with each line's "what") when that changes, never
// each count or second: the lines themselves aren't live regions. One element holds both: a view never draws several
// roots, some coming and going.
export function Tasks({ tasks, onAct, onOpenChat }) {
  return html`<div class="task-bars"><p class="tasks-said hidden" role="status">${tasks.map(task => task.what).join('. ')}</p>
  ${tasks.length > 0 ? html`<ul class="tasks">${tasks.map(task => html`<li key=${task.id} class="task"
      data-id=${task.id} aria-label=${task.a11y}>
    <div class="texts">
      <span class="what">${task.what}</span>
      ${(task.detail || task.where) && html`<span class="detail-row">
        ${task.detail && html`<span class="detail">${task.detail}</span>`}
        ${task.where && task.chatId && html`<button type="button" class="where" aria-label=${task.whereA11y || null}
          onClick=${() => onOpenChat(task.chatId)}>${task.where}</button>`}
      </span>`}
      ${task.stage && html`<span class="stage">${task.stage}</span>`}
      ${task.done !== null && html`<progress value=${task.done < 0 ? undefined : task.done} max="1"></progress>`}
    </div>
    ${(task.count || task.countDetail) && html`<span class="numbers">
      ${task.count && html`<span class="count">${task.count}</span>`}
      ${task.countDetail && html`<span class="count-detail">${task.countDetail}</span>`}
    </span>`}
    ${task.actions.length > 0 && html`<span class="actions">${task.actions.map(a => html`<button type="button" key=${a.id}
      aria-label=${a.a11y} disabled=${!a.enabled} onClick=${() => onAct(task.id, a.id)}>${a.label}</button>`)}</span>`}
  </li>`)}</ul>` : null}</div>`;
}
