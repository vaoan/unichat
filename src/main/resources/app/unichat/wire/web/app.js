// A window for Unichat in the browser: the same core and the same protocol as the desktop window (app.unichat.wire).
// Everything strangers write is put in as text (textContent), never as HTML.
"use strict";

// The address carries a one-time code, not the token: traded once for it, then gone from the address bar.
const code = decodeURIComponent(location.hash.slice(1));
history.replaceState(null, "", location.pathname);
let token = "";
const texts = {};
let current = null;

async function call(role, method, ...args) {
  const r = await fetch("rpc", {
    method: "POST",
    headers: {"Authorization": "Bearer " + token, "Content-Type": "application/json"},
    body: JSON.stringify({role, method, args}),
  });
  const answer = await r.json();
  if (!answer.ok) throw new Error(answer.error.type + ": " + answer.error.message);
  return answer.value;
}

function element(tag, cls, text) {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text !== undefined) e.textContent = text;
  return e;
}

async function loadChats() {
  const chats = await call("chat", "chats");
  const list = document.getElementById("chats");
  list.replaceChildren(...chats.map(c => {
    const b = element("button", c.id === current ? "chat open" : "chat");
    b.dataset.id = c.id;
    b.append(element("span", "title", c.title), element("span", "network", c.network));
    if (c.unreadCount > 0) b.append(element("span", "unread", String(c.unreadCount)));
    b.addEventListener("click", () => open(c));
    const li = element("li");
    li.append(b);
    return li;
  }));
}

async function open(chat) {
  current = chat.id;
  document.getElementById("chat-title").textContent = chat.title;
  document.getElementById("composer").hidden = false;
  document.querySelectorAll("#chats .chat").forEach(b => b.classList.toggle("open", b.dataset.id === current));
  await loadMessages();
  document.getElementById("text").focus();
}

async function loadMessages() {
  if (current === null) return;
  const messages = await call("chat", "messages", current);
  const list = document.getElementById("messages");
  list.replaceChildren(...messages.map(m => {
    const li = element("li", m.outgoing ? "message mine" : "message");
    li.append(element("span", "sender", m.outgoing ? texts["web.me"] : (m.senderName || m.senderId)),
      element("span", "body", m.body),
      element("time", "when", new Date(m.timestamp).toLocaleTimeString([], {hour: "2-digit", minute: "2-digit"})));
    return li;
  }));
  list.lastElementChild?.scrollIntoView({block: "end"});
}

async function start() {
  const session = await fetch("session", {method: "POST", headers: {"Content-Type": "application/json"}, body: JSON.stringify({code})});
  if (!session.ok) throw new Error("This address was already used: open the web window from Unichat again.");
  token = (await session.json()).token;
  for (const key of ["web.title", "web.chats", "web.messages", "web.write", "web.send", "web.pick", "web.me", "web.lost"]) {
    texts[key] = await call("texts", "text", key);
  }
  document.title = texts["web.title"];
  document.documentElement.lang = await call("texts", "language");
  document.getElementById("chats-title").textContent = texts["web.chats"];
  document.getElementById("chat-title").textContent = texts["web.pick"];
  document.getElementById("messages").setAttribute("aria-label", texts["web.messages"]);
  document.getElementById("text-label").textContent = texts["web.write"];
  document.getElementById("send").textContent = texts["web.send"];
  document.getElementById("composer").addEventListener("submit", async e => {
    e.preventDefault();
    const input = document.getElementById("text");
    const text = input.value.trim();
    if (!text || current === null) return;
    input.value = "";
    await call("chat", "sendText", current, text, null);
  });
  const events = new EventSource("events?token=" + encodeURIComponent(token));
  events.onmessage = e => {
    const event = JSON.parse(e.data);
    if (event.callback !== "web") return;
    if (event.method === "chatsChanged") loadChats();
    if (event.method === "messagesChanged" && event.args[0] === current) loadMessages();
  };
  events.onerror = () => { document.getElementById("status").textContent = texts["web.lost"]; };
  await call("chat", "addListener", {callback: "web"});
  await loadChats();
  document.body.dataset.ready = "true";
}

start().catch(e => { document.getElementById("status").textContent = String(e); });
