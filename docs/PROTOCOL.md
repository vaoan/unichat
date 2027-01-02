# The protocol: how any window speaks to Unichat's core

Unichat is a core with many windows: the Java window, the web window, and any other (a terminal, a phone, Qt). Every
window is only a window. It draws what the core gives it and tells the core what the person did. Everything Unichat
does lives in the core and reaches windows through roles: the interfaces in `app.unichat.api` and `app.unichat.service`,
served on HTTP by `app.unichat.wire.WireServer`. This page is all a new window needs. The contract
(`src/main/resources/app/unichat/wire/contract.json`) is the machine-readable half.

## Where the core is

- A core alone (`Unichat --core`) serves on `127.0.0.1` at a random port. Its address and token are in
  `<data>/core-link.json`, readable by the computer's owner only. A window on this disk reads that file. The link
  counts only while the core holds `<data>/unichat.lock`.
- A page opened by address (the web window, `--core --web-front`) gets a one-time code after `#`, never the token.
- Requests from another site (a `Host` or `Origin` that isn't the core's own address) are refused.

## Endpoints

| Endpoint | What it does |
|---|---|
| `POST /session` `{"code"}` | Trades a one-time code, once and within its time, for `{"token", "again"}`. `again` is the code for the next session (a reload); it is rotated at each use and lasts 12 hours. Keep the token in memory only. |
| `POST /rpc` `{"role", "method", "args", "types"?}` | Calls a role's method. `types` names an overload's Java parameter types, as the contract lists them. Answer: `{"ok": true, "value"}` or `{"ok": false, "error": {"type", "message"}}`. A role the core hands out comes back as `{"ref": id}` and is called with that id as its role. |
| `GET /events?token=…&contract=…&window=…` | Server-sent events: `{"callback", "method", "args"}` for a callback, and `{"event": "roles"}` when the core serves or withdraws roles (signing in or out). A quiet window is pinged; a window that stops reading is dropped. |
| `GET /roles` | The contract the core speaks now, as `contract.json`. |
| `GET` or `HEAD /file/<handle>?window=…&token=…` | A file the core handed this window, with `Range`. Only pictures, video and sound are shown inline. Anything else is an attachment, and every answer is `CSP: sandbox` and `nosniff`. |
| `POST /upload` | A file for the core, its name in `X-Unichat-Name` (URL-encoded). Answered `{"ok": true, "value": handle}`; 413 past the core's size limit or without a length. |

## Headers on every request

- `Authorization: Bearer <token>` (in the query, as `token`, for `/events` and `/file`, where a browser can't set headers).
- `X-Unichat-Contract: <major.minor>`, the contract the window was built for. Another major gets 426 before anything
  is read.
- `X-Unichat-Window: <id>`, the window's own id (`[A-Za-z0-9_-]{1,64}`, not a secret). The core keeps each window's
  callbacks, files and place by it. A tab keeps its id across reloads.
- `X-Unichat-Files: handles` (the default): every path the window gets is a handle of its own, and a path it sends
  names nothing. Only the Java window on the core's own disk says `paths`.
- `X-Unichat-Plays: <formats>`, what the window can show, so the core gives media in a form it plays.

## The contract

`contract.json` lists every role and method: its parameters (`x-role` marks one the core calls back), Java `types`,
the result as JSON Schema (`x-job` marks a future the call waits for), the roles it hands out (`handedOut`), every
record and enum (`$defs`) and an example of each (`examples`). `web/contract.js` is the same contract as JavaScript: one
function per method (`chat_chats()`), JSDoc types, `VERSION` and `CONTRACT`.

- Regenerate both after changing a role:
  `./mvnw -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract`. Commit both (`ContractTest`).
- Removing or changing a method is a new major (`ContractTest.aBreakingChangeNeedsANewMajor`); adding one is not.
- Answers can be checked against it: the Java window does it in tests, and the web window with `?check`.
- What each window calls is written in `docs/protocol/uses-web.txt` and `uses-java.txt`, and held to the contract
  (`WebUsageTest`).

## Callbacks

A parameter the core calls back is passed as `{"callback": id}`, an id the window chooses. What it hears arrives on
`/events` with that id. Single-method callbacks get their arguments; a listener gets the method's name.

When the core lets go of a callback:
- a `remove…` call lets go of its arguments;
- a call that answers a future holds its callbacks (a job's progress) until the future ends;
- `on…(callback)` keeps only the latest, and `null` takes it away;
- when a window's events end, the core undoes everything it registered.

A callback that answers (a `Supplier`) is refused: pass what it would give.

A change heard (`chatsChanged`, `messagesChanged`) is asked about one call at a time: while an answer is on its way,
later changes ask once more when it comes, never once each. A sync changes the list dozens of times a second and the
whole list is megabytes for a big account; answers asked for at once can also come back in any order, and only the last
one asked is the newest (the web window's `latest`, `client.js`). The core builds a few answers at a time
(`Limits.answering`) and makes the rest wait their turn.

## A window's state

The core keeps each window's place (`window` role: the list shown, the search, the chat open, the side panel's tab,
the network and account the list shows, the folder and the server open in it, and the sheet over the window) and every
chat's draft and where it was being read (`window_scrolledTo`, `window_scrolled`: the message at the top, "" at
the newest). A window closed, or its process ended, and opened again finds it as it was. A window tells the core what
the person did (`window_open`, `window_setDraft`) and draws what `window_place` and `onPlace` say. A window names itself
(`X-Unichat-Window`); the Java window is always `java`, so a new process of it finds the last one's place. A window
going says why first (`window_ending`: `CLOSED`, `QUIT`, `CORE_QUIT`, `RESTART`, `SYSTEM`, `CORE_GONE`, `DONE`; the first
said is kept), and the core's log says it as the window's events end; one that goes without saying is logged as such.

Moving follows the core's rules, so a window only says where the person went: `window_show` leaves the server and the
folder open (the folders show every network, unsearched), `window_showNetwork` leaves the archive and the folders,
`window_search` with text leaves the folders and the server, and `window_openFolder` goes into the folders.

What a window says around its list is the core's too (`bars` role, per window like `window`): the banner on top
(`bars_banner`: the connection, the disk first, networks reconnecting; `error` for one to fix), the account alerts at
the list's foot (`bars_alerts`, each with its fix's words and, for one the person may dismiss, its cross's name:
`bars_dismissAlert`), a newer Unichat (`bars_update`, with the page to download it
from; `bars_dismissUpdate`), and toasts (`bars_onToast`: the text and how long it shows, longer with reduced motion; the
preferences' warning comes first), and the task bars (`bars_tasks`: one line per piece of work going, in the bars'
order: files going up, a chat's past explored, what rested waking, a picture protected, older chats loading; each with
its texts, its chat, how far (`done`, null for no bar, -1 for one that moves without a count) and its buttons, pressed
with `bars_actOnTask`, which refuses a button no longer offered). `bars_onChanged` says when to ask again (at most every
100 ms for the task bars); `bars_fixAlert` puts the settings' sheet for that network's new account in the window's place.
A window's files to send go to the session's queue through its box and its forwards (`messageBox`, `forwards`), so every
window's task bars show them. The core's own roles (`api.CoreOnly`: the AI's prompts and programs, the learned style, the
stores behind the settings' pages, the sign-ins' cookies) are never served: a window does what they do through its own.

The chat list is the core's drawing (`chatList` role, per window): `chatList_view` gives the whole list as it shows now
for that window's place: its title, whether it offers a new chat, the filters and accounts as choices (`on` for the one
chosen), the favorites as tiles (each with what "+N" says when the row is cut before it), the header of a server or a
folder open (its back button's words), the rows (a chat, a server standing for its channels, a server to add
(`offer:<id>`), a channel not joined, a folder (`folder:<id>`); each with its title, picture (initials, colour, photo
address, network), account tag, time, last line or who's typing, marks, badge and what a screen reader says), the empty
text and whether "Recover from cloud" is offered. A window only says what the person chose: `chatList_choose` with a
choice's id (`view:<View>`, `go:<View>` as ⌘1–4 and the command bar go, the search cleared, `account:<id>` or
`account:` for all, `newChat`, `recover`, `back`), which moves the place by the core's rules (`newChat` and `recover`
put their sheet in it: new chat on the network shown, the settings' recover page); a choice the list doesn't offer
now (an account it doesn't show, recovering or going back where they aren't offered, a network not on the rail)
changes nothing. `chatList_open(rowId)` opens any row: a chat (an archived one in the archive), a server's channels,
a folder (one that is there), a server to add (added, said in toasts), a channel to join (joined, opened once the
bridge has it within 30 s). `chatList_openChat(chatId)` opens a chat from outside the list (a notice, a new chat's
room): a channel inside its server, one not here yet once it arrives within 20 s, else the window is told it's slow,
and it never opens later. `chatList_recentPictures` gives the pictures of the newest chats (at most 150), for a window
to have ready before they're shown. `chatList_onChanged`
says when to ask again: at most every 250 ms for the chats, accounts and connection, and at once when the window's
place moved. A row's photo is the core's file through `chat_media` (a handle; a browser loads it from
`/file/<handle>?window=…&token=…`).

The rail beside the list is the core's too: `chatList_rail` gives, top to bottom, its places (the inbox, the folders),
a button per network in use, the places below them (the archive), adding an account and the settings' gear. Each
button carries its id, its tooltip (a network's name, accounts and how it is; on the gear what the cloud is doing), its
network, whether it's where the window is, its unread count and the badge to show ("" for none), what a screen reader
says, a mark (`NONE`, `BROKEN`: a session closed, `RECOVERING`) and on the gear the cloud's round (0 to 1, -1 for none).
A button chosen is `chatList_choose(id)` (`rail:inbox`, `view:FOLDERS`, `view:ARCHIVED`, `network:<Network>`,
`addAccount`, `settings`: the latter on the settings' cloud page while files go up); a network's menu is
`chatList_menu("network:<Network>")` (all its accounts, each account with two or more, loading older chats, adding
another), acted on as a row's. The rail changes are the list's (`chatList_onChanged`), the cloud's too.

A row's menu is the core's too: `chatList_menu(rowId)` gives a chat's or a server's (by its id), a folder's
(`folder:<id>`) or the list's own (`header`: a server's channels all read, a new folder among the folders) as items in
order, each with its id, label, whether it's enabled, its tick (`NONE`, `ON`, `OFF`), whether it's dangerous, a line
before it, the question it asks first (`ask`: the question, a field's prompt or null for a yes or no, the first text,
the answers' words, whether yes destroys something) and its own items (a submenu). The window draws them and gives the
choice back with `chatList_act(rowId, itemId, text)`, `text` being the answer to the question ("" for none). The core
works the menu out again first: an item it no longer offers (the chat changed meanwhile) or offers disabled fails with
the words to show, and so does a blank name; nothing is done from what the window drew. Item ids are the core's and say
what the item does now (`favorite` or `unfavorite`, `folder:<id>` or `unfolder:<id>`); a window reads none of them,
except to give a key of its own to the item it names (F2 `rename`, Delete `delete`).
A chat's panel beside it is `chatList_info(chatId)`: its subtitle (the network, group or direct), the reminder's line
("" for none), its round actions in order (each an icon's name, `mute`, `favorite`, `pin`, `archive`, `lowPriority`,
`options`, and a menu item: the menu's own id, the words a tooltip and a screen reader say, ticked `ON` while on), the
members' heading and the members (id, name, as shown: oneself "Ana (you)", at most 100; none for a direct chat of two).
An action is done with `chatList_act(chatId, itemId, "")` like the menu's; `options` (the open chat's only) puts the
settings page `chatOptions` in the window's place.
The open chat is the core's too (`timeline` role, per window). `timeline_rows(chatId, kept)` gives its rows in order:
day lines with their words, messages with their place in their sender's group, a revision and their content, and the
texts kept from other computers above the chat's start. A message's content is its shape (`DELETED`, `PICTURE`,
`INLINE_VIDEO`, `AUDIO`, `FILE`, `JUMBO`, `WORDS`), its words as a tree of parts (`api/MessageTree`: text with its
style, web links, server pictures, spoilers, paragraphs, quotes, lists, tables, rules; nothing else of a stranger's HTML
gets in) and the web addresses it leads to. A window draws the tree; it never reads the HTML. `timeline_menu(chatId,
messageId, asking)` and `timeline_hover` give a message's menu (items in order, each with its id, act, value, label,
whether it's dangerous and a line before it) and what its hover offers; `asking` carries what only the window knows
until its library is the core's (the most used reactions, a sticker's favourite state, a fix under way).
`timeline_act(chatId, messageId, itemId, asking)` does what the core does itself (pin, unpin, save a link) after
working the menu out again: an item no longer offered, or one the window does (`Act.windows()`), fails with the words
to show. `timeline_pins(chatId)` is the pinned bar as this window shows it (null for none), `timeline_goToPin` moves to
the next pin and answers its message's id once it's loaded (the history loaded page by page; a pin whose message is
gone fails with the words to show), `timeline_unpin` unpins the one shown. `timeline_older(chatId)` is the "Load older
messages" bar, `timeline_loadOlder` loads a page (one at a time per chat; its answer says whether there's more), and
`timeline_opened(chatId)` says the window opened the chat: under 20 messages, more are loaded by themselves.
`timeline_header(chatId)` is its header (its name, what's under it, what a capture says there, the server a channel
belongs to), `timeline_reactions(chatId, messageId)` the pills under a message (who gave each, whether you did).
`timeline_shared(chatId)` is what was shared in it by kind (none when the chat hides it), `timeline_gallery(chatId,
messageId)` the pictures a viewer opened on a message steps through. `timeline_onChanged` names a chat whose pins or
older bar changed.
New chat is the core's too (`newChat` role, per window), started afresh each time the window's place shows the sheet
`NEW_CHAT`: `newChat_view` gives the networks with a connected account as choices (`network:<Network>`, the list's
network first and chosen), the chosen network's accounts when it has two or more (`account:<id>`), whether there is a
search and its name for a screen reader, the contacts found (each with its id, name, what tells it apart and its
picture; `typed:` offers to write to the number or username typed), what the sheet says now (null for nothing) and
whether it waits for an answer. A window tells `newChat_choose(id)`, `newChat_search(text)` (the contacts loaded that
match show at once; the bridge is asked after 300 ms with no more typing, and an answer to an older text is dropped)
and `newChat_pick(rowId)`: the core looks up what was typed, opens the chat (the room a bridge makes is waited for up
to 30 s, then only said in a toast) and closes the sheet; one closed meanwhile never opens it. `newChat_onChanged` says
when to ask again.
"Load older chats" is the core's (`loadOlder` role, per window), for the sheet `OLDER_CHATS` the window's place shows
(its network, or every bridged network with an account for none): `loadOlder_view(ticked)` gives the sheet's title,
each network's plan in the order they'd run (its name, the lines that say what its step does, the box to tick for a
risky one with its warning, and what a screen reader says), the traffic line, the Load and Cancel labels, and whether
Load would run anything with `ticked` the networks ticked; a window asks it again on each tick. `loadOlder_load(ticked)`
runs the plans that run (none in its pause, no risky one unticked) and closes the sheet; it answers once the run is
asked (a run outlasts any wait for an answer), and with no such sheet shown it does nothing. The run's progress and
answers are the bars' task line `olderChats`; a run failing as a whole is a toast to the window that asked.
`loadOlder_offer(network)` is the menu item that opens the sheet (`loadOlder_OFFER`): none without a step, disabled
while a run is under way.
Settings are the core's pages (`settings` role, per window): `settings_nav` lists them, `settings_page` is the one the
window's place shows (`window` sheet `SETTINGS`), as groups of typed items. A window draws each item by its kind and
sends only what the item offers: `settings_set(item, value)` for what is typed or chosen, `settings_press(item, option)`
for a button or a menu (its answer, when not empty, is text to copy), `settings_show(page)` (`""` for the first) and
`settings_back` for a step's back button. Anything else is refused with a sentence to show. The page `chatOptions` is the
open chat's own options (what it saves, its folder, its past, leaving it behind a second yes): a sheet drawn over the
chat rather than among the settings, which the core closes once the chat is left. `settings_onChanged` says
when to ask again (changes in a row told once, 100 ms after the first); after its own action a window asks at once.
What each kind's fields mean is in `api/SettingsPages.Kind`: a `TEXT` line with its tone, `KEYS`, an `AVATAR`'s
initials and colour, a `TOGGLE`'s "true" or "false", a `CHOICE`'s option id, a `SLIDER`'s number within its range, the
text of a `FIELD` or an `AREA`, a `SECRET` (a secret typed goes to the core and its text never comes back, not to that window nor to any other:
its `value` is `"•"` (`SettingsPages.HELD`) while the core holds what was typed, and the window keeps what it shows,
and `""` once it holds nothing, when the window empties it), a `BUTTON` or a `MENU`'s option, a `LINK` (an `https` address the
window opens in the browser), a `PROGRESS` fraction (`""` while unknown), a `CODE` and a `FOLDER` (the folder as shown;
a window on this disk that can choose one sends its absolute path, which the core takes only when it is an existing directory, and
one that can't presses it with `browse` for the core's own picker). The core refuses a value of the wrong shape (not
an option, out of range, too long), an item no longer on the page and a disabled one, with a sentence to show. A row
that only matters to the desktop window (closing to the tray, the Dock) says so in its help and is set from any window.
A recovery code (`CODE`) is the one item a window acts on alone: it copies the code, saves its `detail` as a text file
(the `save` option's `a11y` is the file's name) or prints it, and tells the core nothing. Once no `CODE` item is shown,
the window takes the code off the clipboard if the clipboard still holds it, and never touches anything copied since; one
that can't read the clipboard (a browser without the leave) leaves it as it is, and the copied line asks the person to
clear it. A web window's saved file is a browser download, with the browser's permissions, not owner-only. A `FOLDER`
named by its path is taken only from a window on this disk (the Java window: the owner's token with paths); any other
presses `browse`, and a page's session never speaks as a window on this disk (403).

How a window looks is the core's too (`look` role, per window): `look_look` gives the theme, accent, text size,
contrast and motion (each `SYSTEM`, `ON` or `OFF`, with what the computer says), focus, spacing, font, list density, the
AI's buttons and the language in use; `look_onChanged` tells each new look, a choice in any window or one from another
computer through the cloud. A window whose language differs draws itself again in the new one.

The composer is the core's (`messageBox` role, per window). `messageBox_view(chatId)` gives the box as it shows now: its
placeholder, the reply or edit banner, whether Send or the microphone is offered (what each key does in it is the `keys`
role's, zone `COMPOSER`: `SEND`, `NEW_LINE`, `EDIT_LAST`, `CANCEL_MODE`, `BOLD`…), the clip's ways (each with its label, icon, picker title and extensions, and whether it takes many), the
network's formats with their keys, whether a voice note is being recorded and the status lines under the box. A window
tells `typed` (typing is told once, and stopped 4 s after the last key or on leaving the chat), `send`, `reply`, `edit`,
`cancelMode`, `opened(chatId)` when it shows another chat (a voice note of the one before is discarded), `attach(chatId,
way, files)` with files it was given (handles for a web window: an upload's), `paste(files, text, image)` for what was
copied (answered `files`, `image` or `text`: which to take), `pasteImage(chatId, png)`, `format(chatId, format, text,
from, to)` (answered the new text and selection; the text unchanged where the chat doesn't show the format),
`protectSheet`/`protect` for protected photos, and `record`/`voice`/`sendVoice`/`discardVoice` for a voice note (`voice`
is polled while recording for the time and level; a note under 700 ms is dropped and pure silence given up, each said).
What fails is a toast to the window that asked. The queue of messages being corrected before they go and the fixing of a
sent one are the `writing` role: `writing_view(chatId)` gives the queued rows, `cancelQueued`, `sendQueuedNow` and
`fixMessage` act on them. The AI around the box is the same role: `writing_view` also gives the AI buttons (`draft`, `fix`: each
with its icon, its label and whether it works now, none with the AI off) and the lines under the box while one works. A
window tells `pressAi(chatId, button, text)` with what the box holds (pressed again while working, it cancels),
`replyWithAi(chatId, messageId, text)` and `hearAhead(chatId)` when a chat's notes arrive; `writing_onText` gives the text
the core puts in the box of the chat shown (a draft or a correction, with the selection after it), as an edit the person can
undo. A draft for a chat left becomes that chat's draft, said in a toast.
Forwarding, deleting and capturing are the `forwards` role: `forwardSheet` (its texts and what the copies can say),
`targets(query)` (the writable chats found), `preview`, `forward`, the task bar's `going` with `stopGoing` and
`closeGoing` (it goes 5 s after all went), `deleteFirst`/`deleteSure` (asked twice) then `delete`, and a capture's
`captureFiles`/`sendCapture` (its pictures as PNG bytes; anything else is refused, and the files go only into the
core's own folder for sending: `saveCapture` into a folder the person chose isn't served to a page). A forward goes only
to the chats `targets` offers (never a bridge's bot chat).
Emoji, stickers and GIFs are the `picks` role: the emoji groups and search, quick reactions, favourites and recents, the
sticker sets (`sets`, `openSet`, retried a minute after one failed), `findStickers` (60 at most, with a notice past that),
`suggestions(chatId, text)` (12 at most for one emoji alone, none while editing), `takes(chatId, kind)` and the sends,
refused with a toast where the chat doesn't take them, and the GIF tab (`searchGifs`, searched 450 ms after the last key
and its results kept 10 min, then `gifs`, whose `providers` says whether the tab is only its notice). A GIF sent from a
provider is one `gifs` found or the library keeps; the library keeps only stickers on the server, GIFs there or at a
provider, one emoji as a reaction and 200 favourites of a kind. The sticker, GIF and favourites tabs are the core's
(`stickerTab`, `gifTab`, `favoritesTab`: notices, then sections in order, each tile with what a screen reader says and
the `picture` it loads, as a chat's media; the Stickers tab's sets last, open or closed in this window by `openSet`/
`closeSet`; the suggestions' `tiles` too), and `media` is an item as a chat's media, to see big and save. A link's
sound or video is `chat_linkMessage`, and the names files are offered to be saved under `chat_saveName`/`chat_pictureName`. `picks_onChanged` says when to ask again. Every date a window shows is said by the core in
its clock's zone (the core's computer's): a row's `look.time`, the day rows, `saving_versions`, `forwards_captureFooter`.

Every keyboard shortcut is the core's (`keys` role, the same for every window): a window names the key pressed and
says where its keyboard is, looks up the action in the core's bindings (`NONE` for nothing), and does it, handing the
core's own to `commands_run`. A window asks `keys_bindings()` once and keeps them: no key pressed costs a call. It
gives `keys_addChangeListener` a callback (`keys_removeChangeListener` takes it away) and asks again when told they
changed (Enter's setting, settings from another computer). The bindings are a list tried in order, the first that
fits winning: each has its `keys` (the first is the one shown; `*` is any key pressed without Shortcut, Ctrl or Meta),
its `action`, the `zones` it works in, the flags it `needs` and those it `refuses`; it fits a key when the key is one
of its keys, the state's zone one of its zones, every flag it needs set and none it refuses. The modifiers are exact:
`Shortcut+Shift+K` is not `Shortcut+K` (so AltGr+E on Windows, which is Ctrl+Alt+E, archives nothing).
`keys_action(key, state)` answers the same for one key, for a window that keeps nothing. A key's name is `[Shortcut+][Ctrl+][Meta+][Alt+][Shift+]<key>`:
`Shortcut` is ⌘ on a Mac and Ctrl elsewhere (`Ctrl` and `Meta` then name the other ones, a Mac's Ctrl and the Windows
key); `<key>` is a letter `A`–`Z`, a digit (the numpad's too), one of `Esc Enter Space Tab Up Down Left Right Home End
PageUp PageDown Backspace Delete Menu F1`…`F12`, `+`, `-`, `=`, `,`, the backquote, `<`, or else the one character the key typed (`º`, `!`), or
else the key's own name; a key whose name does nothing is asked again by the sign or digit it typed, Shift left out (`=` for a Spanish Shift+0, `>` for a US Shift+., `-` for a French 6 and `1` for its Shift+1), never with the shortcut, Ctrl or the Windows key held but for Windows' AltGr (Ctrl+Alt: `@` for a Spanish AltGr+2), never for a letter. The `state` is the zone with the focus (`RAIL`, `LIST`, `TIMELINE`, `COMPOSER`, `PANEL`,
`SEARCH`: a search box, `TEXT`: any other box, `OTHER`, and the parts with keys of their own: `CHOICE`: one of many to
choose, a chat to forward to, a picture, an emoji; `SHEET`: the forward sheet; `VOICE`: the voice note's bar; `VIEWER`: a
picture's viewer; `VIDEO`: a video's player) and what is true there (`CHAT_OPEN`, `OVERLAY_OPEN`: a sheet or
the command bar over the window, `HAS_TEXT`: the focused box has text, `REPLYING`: the message box replies or edits, `TYPES`: the key types a character,
`PICKING`: the timeline picks several messages, `ZOOMED`: the viewer's picture is bigger than its place, `ON_BUTTON` and
`ON_SLIDER`: the player's focus is on a button or a slider, which keep Space and the arrows, `LISTS_ALL`: a search that lists everything with nothing written, where Enter takes the first shown). A window asks for every key
of every part this way, and never reads a key itself.
A key that types a character with no box to take it, with a chat open, answers `TYPE_INTO_COMPOSER`: the message box takes the
focus and the character. `keys_keysOf(action)` writes an action's key as this computer does (`⌘K`, `Ctrl+K`; "" for
none), for hints and menus, and `keys_allKeysOf(action)` all its keys, in the person's language (`Enter o Espacio o Menú`); `keys_zoomKeys` and `keys_sendsWithoutEnter` write the zoom keys and what sends
while Enter starts a line, for the settings pages' help; `keys_table` is every shortcut as a person reads it (Ajustes →
Atajos draws it). A window with no keyboard only shows the table.

The command bar is the core's (`commands` role, per window): `commands_find(query)` offers the chats that match first
(6 with nothing typed, at most 30, archived ones and bridge bots too, never a server; each with the chat, all a row
needs to draw it, and its network, or "Archived · X") and then the commands whose label holds the query (each with its action and its keys),
"Load older chats" among them for the place's network while it can run. A chat chosen opens (`chatList_openChat`); a
command, like a key's action, goes to `commands_run(action)` when it is the core's (`KeyAction.core`: a list, new chat,
archiving or reading the chat open, the text size with its toast, the older chats' sheet), which does it and answers
true; for any other it answers false, and the window does it (Settings, accounts, adding one, logging out, the folders,
moving the focus).

## Signing in

`welcome` and `texts` are served always. Signed in, the core serves the session's roles (`chat`, `session`, …) and
tells every window (`{"event": "roles"}`, `welcome.onSignedIn`). Signing out withdraws them, and the core waits for
the next sign-in.

Adding an account is each window's `signIns` role, run by the core. `signIns_start(network)` (null: the networks to
pick from) moves the window's sheet to `addAccount`; leaving that sheet ends the sign-in, and a window that goes away
finds it where it was if it is back within ten minutes (after that, its kept sheet starts a new one). `signIns_view()` gives the screen to draw: its title, back button, heading, step, lines, what is
shown to scan or type (a QR as modules), the fields with their kind (`TEXT`, `PASSWORD`, `PHONE`, `CODE`, `EMAIL`,
`CHOICE`, `LONG_TEXT`), the choices with their look, a status, a problem and the field it is about, and Telegram's own
keys as a settings group. `signIns_onChanged` tells each change. The window tells what the person did: `choose`,
`submit` (the fields by id), `back`, `useCookieFile` (an uploaded file's handle), and `set`/`press` for the keys'
items. A window that can sign in to a site inside itself says so with `canEmbedSites(true)` before a sign-in starts;
the view's `embed` then names the site, and the window hands what it got to `captured` (cookies by name, or what the
pages send, or Discord's token as `token`). A window that says nothing is never asked to. Every check and every text
is the core's; what a bot or a bridge wrote is text, never markup, and no cookie, token or key ever reaches a window.

Closing a window ends only that window: the core goes on as the whole Unichat. `welcome.quit()` ("Salir") ends the
core, and with it every window (their events end).

## Errors

- 403: a code used, late or unknown, a missing or wrong token, or another site.
- 404: no such page or file.
- 413: an upload too big, or without its length.
- 426: another contract major (`error.type` is `contract`).
- `{"ok": false, "error": {"type", "message"}}`: the role failed. `type` is the exception's class, or `contract` when an
  argument or answer doesn't match the contract.

## Waiting for the core

A window never waits on the core while it draws a row, a cell or a header: what those show comes with the rows and
views (`Timeline.Look.hover` and `reactions`, `Forwards.Target.picture`) or with the look (`look.look`, told again on
each change: the chat list's compactness, the badges, the contrast), and anything else is asked off the drawing and
drawn when it answers, with only the latest answer drawn. Give every plain call a deadline: the Java window waits 10 s
on its UI thread for a read (a method form with `"reads": true` in `contract.json`, `@Reads` in Java: asking it
changes nothing) and asks it once more if its connection was dead, 20 s for a write the person made, and never asks a
write twice (the core may have done it). Once a call of its UI thread went unanswered, it asks nothing more there for
10 s unless the core answers something meanwhile, so a redraw's calls never add up. The core logs each call slower
than a second with its role, method, window and milliseconds.

## Starting a new window

1. Read `contract.json` (or `GET /roles`) and generate calls from it, as `Contract.javascript` does for the web.
2. Find the core (`core-link.json`, or a one-time code), trade the code at `/session`, and send the headers above.
3. Open `/events` with your window id, then register your callbacks.
4. Ask `welcome.signedIn()`: show the sign-in or the chats, and follow `onSignedIn` and `onSignedOut`.
5. Take every text from `texts.text(key)`, every list and its names from the roles, and keep nothing of your own:
   if a window needs something only another window has, it belongs in the core first.

`WireOtherLanguageTest` is a window in Python with the standard library only. The web window
(`src/main/resources/app/unichat/wire/web`) is one in JavaScript.
