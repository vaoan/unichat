// The web window's one way to the core: the session, calls, events. Every request says which contract the window was
// built for (contract.js, generated from the core's roles); a core of another major refuses it.
import { VERSION } from './contract.js';

let token = "";

/** Trades the one-time code from the address for the token (kept in memory only). */
export async function signIn(code) {
  const session = await fetch("session", {method: "POST", headers: {"Content-Type": "application/json"}, body: JSON.stringify({code})});
  if (!session.ok) throw new Error("session " + session.status);
  token = (await session.json()).token;
}

/** Calls {@code method} of {@code role} with {@code args}; {@code types} names an overload's Java parameter types. */
export async function call(role, method, args, types) {
  const body = {role, method, args};
  if (types && types.length) body.types = types;
  const r = await fetch("rpc", {
    method: "POST",
    headers: {"Authorization": "Bearer " + token, "X-Unichat-Contract": VERSION, "Content-Type": "application/json"},
    body: JSON.stringify(body),
  });
  const answer = await r.json();
  if (!answer.ok) throw new Error(answer.error.type + ": " + answer.error.message);
  return answer.value;
}

/** The core's events, each given to {@code heard}; {@code lost} when they end. */
export function events(heard, lost) {
  const source = new EventSource("events?token=" + encodeURIComponent(token) + "&contract=" + encodeURIComponent(VERSION));
  source.onmessage = e => heard(JSON.parse(e.data));
  source.onerror = lost;
  return source;
}
