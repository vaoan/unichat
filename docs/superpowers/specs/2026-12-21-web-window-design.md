# The web window, at full parity with the Java window (design)

Date: 2026-12-21. Inventory: `2026-12-21-web-window-inventory.md` (what the Java window does, and what it still
decides). Builds on the split (`docs/superpowers/plans/2026-12-20-front-back-split.md`, `docs/ARCHITECTURE.md`, "The
boundary").

## Intent

The split's proof is a window made of something else that does everything. Today the web page lists chats, opens
one and sends text: 154 lines against about 30,000 in the Java window. The person wants the web window to do
**every** thing the Java window does, with no exceptions.

The person's rule, now in the root `CLAUDE.md`, is that every window is only a window. Whatever Unichat does lives in
the core and reaches a window through the roles. Anything special a window needs is added to the core. If the web
window needs something only the Java window has, that thing isn't separated yet: it moves behind a role first, then
both windows use it. A window draws and asks; it never decides.

The person's aim is wider than one web window. Unichat will have many windows of many kinds, and the core must serve
all of them seamlessly, with every function in it, so that making a window is only drawing views and connecting.
Searches, stickers and their loading, the vault: literally everything is handled by the core. A window is as simple
as it can be and asks the core for everything. The web window is the first proof of that, and the measure of the work
is that the next window (Qt, mobile, a terminal) needs nothing beyond drawing.

So most of the work is not in the web window. It is moving what the Java window still decides (37 files, Part 2 of
the inventory) into the core. The Java window then gets thinner on the same roles the web window uses.

## Goals
- The web window does everything in Part 1 of the inventory. That covers:
  - the chat list, the open chat, the composer
  - the AI, voice notes and transcripts, the viewers
  - emoji, stickers and GIFs
  - every settings page, including the vault and the cloud
  - every sign-in flow, notices and the keys
  - except what the section "Not in a browser" below names.
- Every decision listed in Part 2 lives in the core behind a role. Both windows use that role, and neither keeps its
  own copy.
- The core alone (`--core`, no JavaFX at all) with the web window is a complete Unichat on this computer. The flag
  `--web-front` works with `--core` as well as with the app.
- Each feature of the web window has a test that runs headless under Maven, as the Java window's do.

## Non-goals
- Looking like the Java window: the person doesn't mind how it looks as long as it does everything. It stays usable
  and accessible all the same (keyboard, accessible texts, 160 % text, high contrast), because accessibility is a
  requirement of the repo.
- Reaching it from another device. It is this computer's browser only, for now. A version exposed through Cloudflare
  or a server is a later design.
- Replacing the Java window: both stay, on the same roles.

## Anti-goals (a failure even if it works)
- **Logic in the web window.** No rule, list, filter, wording, validation or meaningful timer in JavaScript. If the
  code review finds a decision in `web/`, the work isn't done.
- **Copying a decision.** A decision copied into the core while the Java window keeps its own is not done either. The
  Java window must use the core's version.
- **Third-party code beyond two small files.** No npm, no Node in the build.
- **Raw HTML from a chat in the page.** What strangers write never reaches `innerHTML`.

## Constraints
- Java 25, Maven only; it must build on Windows. The web window's files are static resources served by `WireServer`
  (`StaticFiles`), as today.
- Security: chat content is written by strangers. Its protections are:
  - the loopback address only
  - a one-time code in the address, traded once for the token
  - the token kept in memory only, never in storage or cookies
  - another site's Host or Origin refused
  - a Content Security Policy with no inline script and no `eval`
- Repo rules: tests for everything (seen failing first), files under 800 lines, accessibility, English in code,
  texts through `I18n`, and `ArchitectureTest`'s package rules.

## Approaches considered
- **A. Plain modern JavaScript with no dependencies** (native modules and components, no build). Safest and
  simplest, but a big app needs discipline.
- **B. TypeScript with Preact or Svelte, built by Vite.** Types and comfort, but Node becomes required to build
  Unichat (Mac, Windows, CI), and hundreds of npm packages arrive.
- **C. The core renders each screen's HTML.** Rejected: the window would live in the core and prove nothing.
- **Chosen by the person:** Preact. **My call on how:** Preact with `htm` (tagged templates instead of JSX), used as
  plain ES modules with no build and no Node. Two files (`preact.module.js`, `htm.module.js`, about 5 KB) are kept in
  the repo at a pinned version, with their SHA-256 checked by a test. That keeps B's components and A's safety.

## Decided

### 1. The core gives a window everything it needs to draw
1. **Media over HTTP.** `WireServer` serves files the core handed out.
   - A role that answers a `Path` (`media`, `sticker`, `gifs().download`, `linkVideos().of`) answers on the wire a
     handle: `{"file": id, "type": mime, "size": n}`.
   - The page fetches `GET /file/<id>` with the token, and ranges are served for video and audio.
   - A handle names only a file the core itself gave out. Handles are tied to the window, have limits, and expire
     like handed-out roles.
   - A Java window over the wire turns a handle back into a local `Path`. It is on the same computer and reads the
     file, as it does today.
2. **Uploads.** `POST /upload` takes a file as the body, with a size limit and the name as a header. The core stores
   it under `cache/uploads` (only there, with its name cleaned) and answers a handle. Every role that takes a `Path`
   accepts a handle on the wire. This serves sending a file, a GIF, a protected photo, cookies.txt, and pasting or
   dropping.
3. **What the window shows comes ready from the core.** Part 2 moves into core roles that answer "view models":
   plain records with the decisions already taken. Each is used by both windows. The families (the plan names each
   role) are:
   - **Chat list:** views, filters, order, search, unread rules, server and channel trees, folders, the rail's
     networks, account alerts, row previews and badges, empty states, the commands, new-chat matching.
   - **Open chat:** the header, timeline rows (day separators, grouping), each message's content and its menu
     (`MessageActions` and the menu's order and labels), pins, older history, kept texts, shared media, the gallery.
   - **Message content:** sanitized HTML is given as a tree of allowed nodes, never as an HTML string. Rich-text
     spans, links and a big emoji, as `HtmlView` and `RichText` decide today. The web window draws the tree with
     Preact elements and the Java window with JavaFX nodes.
   - **Composer and sending:**
     - drafts per chat, in the core, so a reload keeps them
     - typing notices and their timer
     - Enter, ↑ to edit, and the ways to attach
     - commands
     - the correct-before-send queue (`SendQueue`), fixing after sending (`MessageFixer`), and the AI draft as a
       job with progress (`ComposerAi`, `AiReplyButton`)
     - voice notes (700 ms, improve, send)
     - sticker suggestions, protecting a photo before sending
   - **Emoji, stickers, GIFs:**
     - the emoji list and its search per language, quick reactions, most used
     - `MediaLibrary` as a role
     - sticker sets, search and rebuilding
     - GIF sending rules
   - **Settings:** typed preferences with their allowed values (no key names in a window), GIF providers, Telegram
     keys saved and applied, cloud status in words, and each vault state as the screen it asks for (the steps of
     `VaultPage`, `KeyChangeFlow`, `RecoverPane` and the recovery-code check).
   - **Signing in:**
     - the plan per network (bridge API or bot chat, Telegram keys first)
     - the bot-chat wizard's state (`LoginWizard`, `LoginTexts`)
     - the bridge commands (`LoginChoosers`)
     - field validation (`BridgeLoginPane`, `LoginCopy`), the shared-sign-in PIN
   - **Notices:** whether a message notifies or is spoken, its title and body, the unread count and the window's
     title.
   - **Texts:** `Formats` and `A11yText` answer from the core, in the person's language.
4. **What is on the computer, done by the core.**
   - Opening a file or folder in its app.
   - Choosing a folder: a role that lists folders under the person's home, so the page can show its own picker.
   - Speaking a text, the theme's probes, and writing files (captures, pasted images).
   - The core does these on this computer for any window. They are fine because the window is on the same computer
     (later, a remote window would turn them off).
5. **Signing in to a site inside the app.** `LoginWebView` captures cookies, headers or a token from another site,
   which a page can't do across sites. For the web window the core opens its own Chrome (`BrowserSignIn.chrome`,
   which exists) and reports the result. The other ways (sessions found, cookies.txt, paste) work through roles.
6. **The roles describe themselves.** `GET /roles` answers every role, its methods, their parameters and results, and
   the records' fields, read from the interfaces. A test checks every call in `web/` (names and argument counts)
   against it, so the page fails the build, not at run time, when the core changes.
7. **Everything the core says arrives as events**, as callbacks do today: new messages, list changes, job progress,
   notices, preference changes and the session ending.

### 1b. A core any window can use (from the person's aim)
- **The protocol belongs to no language.** There are no Java types on the wire: plain JSON records, described by
  `/roles` (point 6 of section 1), and a written protocol document (`docs/PROTOCOL.md`) that someone writing a
  Qt or mobile window reads instead of Java.
- **Each window's state is in the core.** Each window's navigation lives in the core, keyed by its window id:
  - its view and filter, its search text, the chat it shows, the side panel's tab
  - the selection while picking messages
  - the draft per chat

  A window says "the person typed X in the search" or "opened chat Y" and draws what the core answers. A reload, or
  another kind of window, starts where the person was.
- **Searching is the core's.** It covers chats, contacts, emoji, stickers, GIFs and the command bar, with their
  pauses (debounce), limits and pages. A window sends the text and draws the results as they come.
- **Loading is the core's.** Sticker sets, GIF pages, older messages, avatars, previews and media:
  - the core decides what to load, when, in what order, and what to retry
  - it says each item's progress (the per-sticker progress bars too)
  - a window only says what is visible, so the core can load that first
- **Media in a form each window can show.** A window says at connect time what it can play (for example WebM, Ogg,
  animated WebP, Lottie). The core gives each file in a form that window takes, converting when it must (with the
  converters it already has), so no window decodes anything special.
- **Keys and menus come from the core too.**
  - The core answers each action with its label, its icon name, whether it is on, and its key (⌘K, R, Esc…).
  - A window maps the keys it receives to those actions.
  - A window with no keyboard just shows the menus.
- **Texts are the core's.** Every text a person reads arrives already in their language, numbers and dates
  included.
- **What is left to a window:** drawing, layout, focus, scroll, animation, and its own platform's equivalents of
  notices, the clipboard and choosing a file.

### 1c. Typed contracts, kept in sync and verified (from the person)
The core has types, and every window answers to those types. The contract is the one thing every window shares, so
it is written, versioned, generated and checked on both sides.

- **One source of truth: the core's Java types.** The roles (interfaces) and their records, enums and events are the
  contract. Nothing is typed by hand in a second place.
- **The contract as a file.** A generator reads those types and writes `protocol/contract.json`, committed in the
  repo. It is JSON Schema (2020-12) for every record, enum and event, plus every role's methods with their parameters,
  results and errors.
  - Records are closed: no field outside the contract.
  - A nullable field says so (from `@Nullable`).
  - Its version is `major.minor`.
  - Any language can make its types from it with standard tools (quicktype, jsonschema2pojo, Swift and Kotlin
    generators).
- **Kept in sync.** A test regenerates the contract and fails when it differs from the committed file, so a type
  change can't land without its contract.
  - The test compares the new contract with the last released one.
  - Removing or renaming a method or field, changing a type, or making a field required is **breaking**: it needs
    the major version raised, and the test says so.
  - Adding is minor.
- **The handshake.** A window says at connect time which contract version it was built against. The core refuses a
  different major version, with a clear error, before anything else happens. It serves an older minor as it is.
- **The web window's types are generated too.** The generator also writes `web/contract.js`:
  - one function per method
  - JSDoc types for every record
  - the schema, to check each answer

  The page calls only those functions, so a method that no longer exists fails when the page's modules load, in its
  tests.
- **Checked at run time.**
  - In tests, every request and every answer crossing the wire, in both directions, is validated against the
    contract, so a value that doesn't match fails the test that sent it.
  - In normal use, the core validates what a window sends (it is a stranger's input) and refuses what doesn't match.
    A window validates what it receives and reports a mismatch instead of drawing garbage.
- **Each window's usage is checked.** Each window lists the methods it calls, generated from its code. A test checks
  that list against the contract, so the core can't drop something a window still uses without that window's tests
  failing first. This is a consumer-driven check: the Java window, the web window, and any later window each have
  their list.
- **Example values.** The contract carries an example of each record, made from `MockChatService`. Any window can
  draw every screen from those examples with no core running, which is how a new window starts.

### 2. The web window
- Files in `src/main/resources/app/unichat/wire/web/`: an `index.html`, a vendored `vendor/preact.module.js` and
  `vendor/htm.module.js`, and one module per area, mirroring the inventory (chats, chat, composer, media, emoji,
  settings, login, notices).
- It talks only to `/rpc`, `/events`, `/file`, `/upload` and `/roles`, through one small client module.
- What it may keep for itself: layout, focus, scroll and animations; nothing else (section 1b).
- Notices use the browser's Notification API; the unread count goes in `document.title`. Theme, contrast and reduced
  motion come from the browser's media queries, with the person's settings from the core over them.
- Texts are the core's (`texts`), so there is no Spanish or English in the JavaScript.

### 3. How it is launched
- `--web-front` with the app opens the page beside the Java window (as now).
- `--core --web-front` runs the core alone and opens the page: Unichat with no JavaFX at all.

### 4. Not in a browser
These stay with the Java window and the macOS menu-bar helper. The web window shows the equivalent where one exists.
- The tray icon and its ring, the menu-bar helper, the Dock icon.
- The global shortcut, ⌘Q handling, always on top, minimise to the tray.
- Lock-screen detection: the core may own it later; it isn't a window's.
- Their settings pages show in the web window as "only in the desktop window", not hidden.

### 5. Tests
- **Core roles:** plain JUnit, as now, each moved decision with the test it had in `ui` moved along with it.
- **Java window:** its UI suite stays, and also runs over the wire (`-Pover-the-wire`). A moved decision changes the
  Java window to call the role; its tests prove nothing changed for the person.
- **Web window:** UI tests headless under Maven, in headless Chrome (section 9), against `MockChatService` and
  fakes. There is one test per feature in Part 1. A parity file, `docs/WEB-PARITY.md`, lists each feature of Part
  1 with its web test. A test fails when a row has no test, or names one that doesn't exist.
- **Architecture:** a test that `web/` holds no text in a human language and no call outside the client module; the
  `/roles` check; the vendored files' hashes.

### 6. Which roles a window gets (my call, after the builder check)
- Both windows get the same roles: the web window can do everything, so it needs what the Java window has.
- The dangerous generic methods are never served to any window over the wire:
  - `preferences.set/getString`, by key: they can set a command (`stt.command`) or read a secret
    (`matrix.accessToken`)
  - a raw `Path` argument, which could send any file
  - starting any program through `browserSignIn`
- They are replaced, for both windows, by narrow roles:
  - typed preferences with their allowed values. This was in Part 2 already: no key names in a window.
  - file arguments that are handles only: files the core handed out, or uploads.
  - sign-in programs the core chooses itself.
- `CoreRoles.full` keeps serving the old generic methods only until the Java window has moved off them. Then they
  leave the wire. `wire/CLAUDE.md`'s first rule changes from "the web window gets the least" to "no window gets a
  generic method", with its tests.

### 7. The core alone without a session (my call)
- `--core` with no saved session no longer ends. It serves a sign-in role: server and password, "use this computer",
  the demo. It starts the session (`SessionCore`) once signed in.
- After a sign-out it stays up, waiting for the next sign-in, instead of ending.
- The Java `--window` uses that same role, so signing in from a window alone becomes possible (ruling 22 of the split
  is lifted).
- This belongs to phase 1, since without it the core alone with the web window isn't complete.

### 8. Several windows open at once (my call)
- The core keeps, for each window (`X-Unichat-Window`): whether it has the focus, which chat it shows, and whether it
  can show notices.
- One notice per message, not two:
  - it goes to the window that had the focus last, if that window can show notices
  - otherwise it goes to the Java window's notifier, when one is running
- Speech follows the same window.
- Reading a chat in any window marks it read, and clears its notices everywhere.
- Each window shows the same unread count.

### 9. The test browser (my call)
- The web window's tests run in headless Chrome, driven from Maven through the DevTools protocol on the JDK's own
  HTTP client and WebSocket, as `BrowserSignIn.chrome` already does. That adds no new dependency.
- Chrome has what WebView lacks:
  - ES modules
  - the Notification API (a granted permission)
  - WebM and Ogg
  - ranges, file inputs and drag and drop (`DOM.setFileInputFiles`, `Input.dispatchDragEvent`)
  - the clipboard (a granted permission)
- A machine without Chrome skips those tests with a reason (`Present.orSkip`). CI installs Chrome on Linux and
  Windows (the runners have it), so CI never skips.
- `WebFrontUiTest` moves to Chrome too.

### 10. No window at all (the person's ask, 2026-12-21)
**Built** in phase 1b (`docs/superpowers/plans/2026-12-22-web-window-phase-1b-no-window.md`; proof:
`NoWindowAtAllTest.theCoreAloneIsUnichat`).
- Closing the last window can end its process entirely (the Java window included): the core alone goes on as the
  whole Unichat. It receives, notifies, counts unread, speaks, keeps the tray or menu bar icon, syncs and saves.
- Opening a window again (the tray, the Dock, a notification, launching the app) starts one that finds everything as
  it was: the chat that was open, drafts, where each chat was scrolled to, what was selected, settings, the queue.
- So nothing a closed window used to do lives in a window:
  - notices, the unread count and speech go from the core to the system (the native helper on macOS, Windows' own
    toasts); a window only says it is there and has the focus, so the core can leave a notice out
  - what a window shows is kept in the core per window kind (section 8's state, saved), never only in the window
- `ui/SessionAlerts` and `ui/AwayRelease` stop being needed: the first moves to the core, and the second gives way
  to ending the window's process.
- Its proof is a test that runs the core alone with no window, delivers a message (a notice and a count with no
  window), then opens a window and finds the same chat, draft and place.

## Order (phases; each ends with the whole suite green and is pushed)
1. **Foundations:**
   - `/file` and `/upload`, handles on the wire, `/roles`
   - narrow roles in place of the generic ones (section 6), and those roles served to the web window
   - the core alone signing in without a session (section 7), and per-window state (section 8)
   - headless Chrome for the tests (section 9), and the vendored Preact and htm
   - each window's state in the core, media in the forms a window can show, and `docs/PROTOCOL.md` (section 1b)
   - the contract: its generator, `protocol/contract.json`, the version check, the handshake, `web/contract.js`,
     validation in tests and at the boundary, each window's usage list (section 1c)
   - the web window's shell (rail, list, chat, composer for text) on Preact, with its tests and the parity file
   - `--core --web-front`
1b. **No window at all (section 10):** notices, count, speech and the tray in the core; each window's place kept in
   the core; the app starts as the core plus a window process, and closing the window ends that process.
2. **Chat list:** its Part 2 decisions to the core, and the web chat list complete. Built: the bars and toasts, the
   list, its rows, menus and questions, opening and reading, the task bars, new chat, older chats and the rail are the
   core's (`service.WindowViews` and its parts), both windows draw them, and `docs/WEB-PARITY.md` names each row's test;
   forwards' and audio's task bars stay phases 3's and 5's.
3. **Open chat and message content:** timeline rows, the message tree (HTML and rich text), actions and menus, pins,
   history, shared media, the viewers.
4. **Composer and sending:** drafts, typing, attaching and uploads, pasting and dropping, forwarding, deleting,
   capturing, voice notes, emoji, stickers and GIFs.
5. **AI and transcripts:** the send queue, fixing, the AI draft job, style learning, transcription.
6. **Settings:** every page, the vault and the cloud included. Built: every page is the core's (`service/pages`), the
   web window draws them all, and `docs/WEB-PARITY.md` names each row's test; adding an account stays phase 7's.
7. **Signing in:** first screen, bridge flows, the bot wizard, cookies, Discord, Telegram keys, shared sign-ins.
8. **Notices and keys:** alerts, count, speech, and every shortcut.
9. **Parity sweep:**
   - every row of `docs/WEB-PARITY.md` with its test
   - a fresh review hunting decisions left in `ui/` or `web/`
   - the final review

## Left to the builder
- Each role's name and exact records, within the families above.
- How the page is laid out and styled.
- Which Part 2 items share a role.
- How handles expire, within "tied to the window, limited, like handed-out roles".
- The size limits for uploads and files.
