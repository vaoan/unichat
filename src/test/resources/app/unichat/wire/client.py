"""A window in another language: lists the demo's chats, sends a text, hears the core say so.

Run by WireOtherLanguageTest as `python3 -I client.py <address> <token> <contract.json>`; prints what it saw, one fact a line.
Only the standard library: the protocol needs nothing else.
"""
import json
import sys
import threading
import urllib.request

base, token = sys.argv[1], sys.argv[2]
with open(sys.argv[3], encoding="utf-8") as f:
    contract = json.load(f)["version"]  # the contract this window was built for
headers = {"Authorization": "Bearer " + token, "X-Unichat-Contract": contract}


def call(role, method, *args):
    body = json.dumps({"role": role, "method": method, "args": list(args)}).encode()
    req = urllib.request.Request(base + "rpc", body, {**headers, "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=30) as r:
        answer = json.load(r)
    if not answer["ok"]:
        raise RuntimeError(answer["error"])
    return answer.get("value")


heard = threading.Event()
seen = []


def listen():
    req = urllib.request.Request(base + "events", headers=headers)
    with urllib.request.urlopen(req, timeout=60) as r:
        for raw in r:
            line = raw.decode().strip()
            if line.startswith("data: "):
                event = json.loads(line[6:])
                seen.append(event["method"])
                if event["method"] == "messagesChanged":
                    heard.set()
                    return


threading.Thread(target=listen, daemon=True).start()
call("chat", "addListener", {"callback": "py"})
chats = call("chat", "chats")
print("chats", len(chats))
first = chats[0]
print("title", first["title"])
call("chat", "sendText", first["id"], "hola desde Python", None)
print("heard", heard.wait(30))
last = call("chat", "messages", first["id"])[-1]
print("last", last["body"])
print("language", call("texts", "language"))
