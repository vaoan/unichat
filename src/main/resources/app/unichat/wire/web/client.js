// The web window's one way to the core: the session, calls, callbacks, events and uploads. Every request says which
// contract the window was built for (contract.js, generated from the core's roles), which window it is (an id of this
// tab's, not a secret) and that it takes files as handles. The token lives in memory only.
import { VERSION, CONTRACT } from './contract.js';

const WINDOW_KEY = 'unichat.window';
// A reload loses the token: the code the last session gave back opens the next one, once.
const AGAIN_KEY = 'unichat.again';
const checking = new URLSearchParams(location.search).has('check');
const load = crypto.randomUUID().slice(0, 8); // callbacks of this load, apart from a reload's
const handlers = new Map();
const rolesHeard = [];
let token = '';
let nextCallback = 0;

// Taken out of the tab's storage while the page lives, and put back only as it goes (a reload): a tab duplicated copies
// the storage, and would otherwise take this tab's window (its place, its events) and the code its reload needs.
const kept = {window: sessionStorage.getItem(WINDOW_KEY), again: sessionStorage.getItem(AGAIN_KEY)};
sessionStorage.removeItem(WINDOW_KEY);
sessionStorage.removeItem(AGAIN_KEY);
addEventListener('pagehide', () => {
  sessionStorage.setItem(WINDOW_KEY, windowId);
  if (kept.again) sessionStorage.setItem(AGAIN_KEY, kept.again);
});

/** This tab's window id: the same after a reload, its own in every tab. */
export const windowId = kept.window ?? crypto.randomUUID();

/** Trades the code from the address (or a reload's) for the token. */
export async function signIn() {
  const fromAddress = decodeURIComponent(location.hash.slice(1));
  history.replaceState(null, '', location.pathname + location.search);
  const code = fromAddress || kept.again || '';
  kept.again = null;
  const r = await fetch('session', {method: 'POST', headers: {'Content-Type': 'application/json'}, body: JSON.stringify({code})});
  if (!r.ok) throw new Error('session ' + r.status);
  const answer = await r.json();
  token = answer.token;
  kept.again = answer.again;
}

function headers(more) {
  return {'Authorization': 'Bearer ' + token, 'X-Unichat-Contract': VERSION, 'X-Unichat-Window': windowId,
    'X-Unichat-Files': 'handles', ...more};
}

/**
 * Something the core calls back: a function (a Runnable or a Consumer), or an object with one function per method of
 * a listener ({chatsChanged() {…}, …}). What it is given is what the core said.
 */
export function listener(heard) {
  const id = load + '-' + (++nextCallback);
  handlers.set(id, heard);
  return {callback: id};
}

/** Calls {@code method} of {@code role} with {@code args}; {@code types} names an overload's Java parameter types. */
export async function call(role, method, args, types) {
  const body = {role, method, args};
  if (types && types.length) body.types = types;
  calls(+1);
  let answer;
  try {
    const r = await fetch('rpc', {method: 'POST', headers: headers({'Content-Type': 'application/json'}), body: JSON.stringify(body)});
    answer = await r.json();
  } finally {
    calls(-1);
  }
  if (!answer.ok) throw Object.assign(new Error(answer.error.message), {type: answer.error.type});
  if (checking) check(role, method, types ?? [], answer.value);
  return answer.value;
}

/**
 * {@code ask} made one at a time: asked again while it is on its way, it is made once more when that one ends, however
 * many times it was asked meanwhile. A burst of changes costs the core two answers, not one each (a chat list is
 * megabytes), and the last answer drawn is always one asked for after the last change. One that fails is reported, and
 * a change heard meanwhile still asks again.
 */
export function latest(ask) {
  let running = null;
  let again = false;
  return () => {
    if (running) {
      again = true;
      return running;
    }
    running = (async () => {
      try {
        do {
          again = false;
          try {
            await ask();
          } catch (e) {
            reportError(e);
          }
        } while (again);
      } finally {
        running = null;
      }
    })();
    return running;
  };
}

// How many calls are on their way, on the page (a wait that says what it waits for: the tests read it too).
let inFlight = 0;
function calls(change) {
  inFlight += change;
  document.documentElement.dataset.calls = String(inFlight);
}

/** Hears the core's events from now on; {@code lost} when they end. Gives back once they flow. */
export function events(lost) {
  return new Promise(ready => {
    const source = new EventSource('events?token=' + encodeURIComponent(token) + '&contract=' + encodeURIComponent(VERSION)
      + '&window=' + encodeURIComponent(windowId));
    source.onopen = () => ready(source);
    source.onerror = () => { source.close(); lost(); };
    source.onmessage = e => {
      const event = JSON.parse(e.data);
      if (event.event === 'roles') { rolesHeard.forEach(f => f()); return; }
      const heard = handlers.get(event.callback);
      if (typeof heard === 'function') heard(...event.args);
      else heard?.[event.method]?.(...event.args);
    };
  });
}

/** Runs {@code then} each time the core serves or withdraws a role (signing in or out). */
export function onRoles(then) { rolesHeard.push(then); }

// How many times the roles changed: a call asked before a change was asked of a session gone since.
let rolesChanged = 0;
onRoles(() => { rolesChanged++; });

/** The roles' changes so far: compared before and after a call, whether its session went meanwhile. */
export function rolesTurn() { return rolesChanged; }

/**
 * A role's news ({@code subscribe}, its on…Changed) heard once while the role is served, and handed to whichever view
 * shows it now ({@code show}, {@code hide}; the view's {@code refresh} hears it). A view that stopped hearing as it went
 * raced the next one's start; signing out withdraws the role, and the callback with it, so the next sign-in hears it again.
 */
export function heardWhileServed(subscribe) {
  let shown = null;
  let heard = null;
  onRoles(() => { heard = null; });
  return {
    async show(view) {
      shown = view;
      heard ??= subscribe(listener(() => shown?.refresh())).catch(e => { heard = null; throw e; });
      await heard;
    },
    hide(view) { if (shown === view) shown = null; },
  };
}

/** The address of a file the core handed out as {@code handle}, for an {@code <img>} (which can't send headers). */
export function fileAddress(handle) {
  return 'file/' + encodeURIComponent(handle) + '?token=' + encodeURIComponent(token) + '&window=' + encodeURIComponent(windowId);
}

/** Sends a file the person chose to the core, and gives its handle. */
export async function upload(file) {
  const r = await fetch('upload', {method: 'POST', headers: headers({'X-Unichat-Name': encodeURIComponent(file.name)}), body: file});
  if (!r.ok) throw new Error('upload ' + r.status);
  return (await r.json()).value;
}

// With ?check (the tests), every answer is held to the contract: a core and a page that drift apart fail at once.
function check(role, method, types, value) {
  const forms = CONTRACT.roles[role]?.[method];
  if (!forms) return; // a role handed out: described under handedOut
  const form = forms.find(f => JSON.stringify(f.types) === JSON.stringify(types)) ?? forms[0];
  const wrong = mismatch(form.result, value, '');
  if (wrong) throw new Error('contract ' + role + '.' + method + wrong);
}

function mismatch(schema, value, at) {
  if (!schema || schema['x-role']) return '';
  if (schema.$ref) return mismatch(CONTRACT.$defs[schema.$ref.slice('#/$defs/'.length)], value, at);
  for (const any of ['oneOf', 'anyOf']) {
    if (schema[any]) return schema[any].some(s => !mismatch(s, value, at)) ? '' : at + '=' + JSON.stringify(value);
  }
  if ('const' in schema) return value === schema.const ? '' : at;
  if (schema.enum && !schema.enum.includes(value)) return at;
  const types = [].concat(schema.type ?? []);
  if (types.length && !types.some(t => is(t, value))) return at + ':' + types.join('|');
  if (Array.isArray(value) && schema.items) {
    for (let i = 0; i < value.length; i++) { const w = mismatch(schema.items, value[i], at + '[' + i + ']'); if (w) return w; }
  }
  if (value && typeof value === 'object' && !Array.isArray(value) && schema.properties) {
    for (const [k, v] of Object.entries(value)) {
      if (!(k in schema.properties)) { if (schema.additionalProperties === false) return at + '.' + k; continue; }
      const w = mismatch(schema.properties[k], v, at + '.' + k);
      if (w) return w;
    }
    for (const k of schema.required ?? []) if (!(k in value)) return at + '.' + k;
  }
  return '';
}

function is(type, value) {
  switch (type) {
    case 'null': return value === null;
    case 'array': return Array.isArray(value);
    case 'object': return value !== null && typeof value === 'object' && !Array.isArray(value);
    case 'integer': return Number.isInteger(value);
    case 'number': return typeof value === 'number';
    default: return typeof value === type;
  }
}
