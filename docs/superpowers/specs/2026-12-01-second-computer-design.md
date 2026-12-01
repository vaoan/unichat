# A second computer — design

## Intent
The person uses two computers **at the same time** and wants to sign in on the second one and have Unichat back as it
is on the first, then stay in step. Today a new computer starts empty: the cloud and the vault are only found later in
Ajustes → Nube, every network has to be signed in again by hand, and the chats start with whatever each network sends.

## Decided with the person (2026-12-01)
- **Each computer runs its own server and its own sessions** (option 1 of three: not a shared server reached over a
  private network, not a rented one). Each computer works on its own; neither depends on the other being on.
- **Sessions that can be shared travel in the vault**, sealed: the networks signed in with a browser session (cookies
  or a token: Discord, X, Instagram, Messenger, LinkedIn, and any other cookie network), so the second computer signs
  them in by itself. The person accepted the cost: whoever had the cloud account **and** a way into the vault would have
  those sessions.
- **Networks that link a device are linked again on each computer** (WhatsApp, Telegram, Signal: a QR or a code), each
  computer being a device of its own; Unichat guides it.
- **Google Messages** is open on one computer at a time (the network allows one web session): the second computer says
  where it is and offers to bring it here, warning the other loses it.
- **History:** each network sends what it sends (Telegram and Discord nearly everything, WhatsApp months, Signal none).
  Where the kept texts (`Unichat/Texts`, chats with "guardar textos") go further back than the chat here, those older
  texts show above it, marked as from the other computer: text only, no media, reactions or replies.

## Goals
1. **"Recuperar desde la nube" from the first screen.** A fresh Unichat (no networks signed in) offers it next to
   signing in to a network: connect the cloud (the existing sign-ins), open the vault (any way in), and what the vault
   carries is applied live (settings, keys, preferences, what the AI learned, texts kept, pinned messages, transcripts).
2. **Shared sessions in the vault.** A new shared part, `sessions`, holds for each cookie network and account the
   values its bridge's login needs. Read from the bridge's own database (bridgev2's `user_login`, metadata), so sessions
   signed in before this feature, and sessions the bridge renewed, are there too; sent when they change; never logged.
3. **Signed in by itself.** A computer whose vault is open and that lacks one of those accounts signs it in through the
   bridge's normal login (the same steps as by hand, values submitted from the vault). One that fails (expired) shows
   that network as "sign in again", as a device network.
4. **What's missing here.** After recovery, and in Ajustes → Cuentas, a list of the networks the person has on another
   computer and not here, each with its way in (QR, code), and Google Messages as "on <computer>" with "bring it here".
   The vault says which networks each computer has (a small sealed file per computer: network and account names, no
   secrets).
5. **Older texts above a chat** from the kept texts, when they reach further back than the timeline here; marked; text
   only; not replied to, not forwarded as messages, not counted as unread.

## Non-goals
- Sharing a device-linked session (WhatsApp, Telegram, Signal, Google Messages) between computers running at once.
- Copying the homeserver's database or the bridges' databases between computers.
- Media history beyond what the network sends again.
- Reads and archived state beyond what each network and `preferences.json` already keep in step.

## Anti-goals
- A session readable in the cloud without the vault: `sessions` exists only sealed; with the vault off, nothing of it
  goes up (and turning the vault off deletes it, never puts it back plain).
- A computer signing in an account the person removed: removing an account on one computer removes it from `sessions`;
  the others stop being given it, but are never signed out by it (each computer's sign-out is its own).
- Two computers fighting over Google Messages without the person saying so.
- Any value from the cloud reaching a shell, a path or the bridge other than as a login field of that network.

## Approaches (for the shared sessions)
1. **Read from the bridge's database, submit through its login** (chosen): one source of truth, covers old and renewed
   sessions, uses the bridges' supported login path. Needs, per bridge, the metadata's field names (a short spike).
2. Capture at login only: simpler, but misses every session made before and every renewal.
3. Copy the bridge's login rows into the other bridge's database: fragile, bypasses the network's own checks.

## Settled from the code and the review (my calls, marked)
- `sessions` is one more vault part through `SyncedPart`/`SealedStorage`, added to `VaultMove`'s and `VaultOut`'s
  rules: turning the vault off **deletes** it (never written back plain), and a computer `NONE`, `LOCKED`, `DECLINED`,
  `REMOVED`, `UNRECOGNIZED` or `MISSING` sends nothing of it.
- Read from the bridges' SQLite databases as `server/MetaSessions` does (the no-Docker stack, the one the person runs);
  the Docker stack is out of scope.
- Per account, a removal is kept as a marker in `sessions` (a tombstone), so a computer still signed in never sends it
  back; accounts come from `BridgeLogin.accounts()`/`AccountCheck`.
- Google Messages is in `CookieSpec` as a cookie network but is **excluded** from `sessions` by name; where it's open is
  in each computer's sealed file.
- Messenger/Instagram renew and drop cookies (`MetaSessions`): the vault keeps the last values that signed in, replaced
  only by values read from a login the bridge reports as working.
- Slack is a cookie network too (its own cookie step). LinkedIn needs captured headers: if replaying fails, it's a
  "link again" network.
- The person's choice (2026-12-01): every shared session is signed in **by itself**, no list to confirm first (the
  risk of a network flagging a new device was explained and accepted); each sign-in, and each one that failed, is shown.
- My call: a computer's name is its hostname, changeable in Ajustes; "on <computer>" says when it was last seen.
- My call: without a vault, "Recuperar desde la nube" brings back what travels plain (settings, preferences, AI, texts)
  and says sessions need the vault, with a way to create it on the computer that has them.

## Left to the builder
- Per bridge, which `user_login` metadata fields map to which login step fields (spike first; a bridge whose values
  don't sign in again stays a "link again" network).
- How the kept texts are matched: today `TextLog.key` hashes the Matrix **room id** (`TextKeeping`), which differs on
  each computer now that each has its own server. Goal 5 needs the network's identity (`Chat.prefKey()`,
  `ChatKeys.of`: `protocol:channel`, what `preferences.json` already uses), plus the account when one network has two.
  Existing files keep room-id keys: the first computer, which knows both, writes a sealed map of its old keys to the
  new ones (or the files move to the new key once); the builder picks, tested both ways.
- Where in the timeline the older texts sit, how they look (`.claude/rules/css-icons.md`, accessibility, 160 % text).
- Tests for each goal with the existing fakes (`FakeDav`, bridges' fakes); the first screen's new path headless.
