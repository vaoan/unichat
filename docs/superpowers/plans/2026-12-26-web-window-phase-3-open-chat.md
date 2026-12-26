# Web window, phase 3: the open chat and message content, core side (implementation plan)

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans. Steps use checkbox (`- [ ]`) syntax.

**Goal:** Every decision the Java window still takes about the open chat moves into the core behind one per-window
role, `api/Timeline` (served as `timeline`), and the Java window draws what it answers. The web window draws the same
role later: this phase writes nothing in `web/`, and its `docs/WEB-PARITY.md` rows name the core's tests with the web
side marked "not drawn yet".

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md` (sections 1.3 "Open chat" and "Message content",
1b, 1c, 6; Order item 3). Inventory: `docs/superpowers/specs/2026-12-21-web-window-inventory.md`, Part 1 "Open chat",
"Viewers", "Side panel" (shared media), and Part 2 "Timeline". Phase 2's plan is the model
(`2026-12-22-web-window-phase-2-chat-list.md`).

**Architecture:**
- `api/Timeline`: one window's open chat as the core draws it. Its records carry the decisions already taken: the rows
  (day separators with their words, grouping), each message's content as a tree of allowed nodes (never an HTML
  string), its menu (which items, in which order, their labels), the pinned bar, the older-history bar, the shared
  media and which messages a viewer steps through.
- `service/Timelines` implements it for one window, made by `service/WindowViews.timeline(window)`; `wire/CoreRoles`
  serves it `perWindow`; `api/WindowRoles` gets a `timeline` component (added last); `wire/RemoteCore.windowRoles`
  asks for it.
- The pure rules move from `ui/timeline` to `service` with `git mv`, their tests with them: `MessageActions`,
  `ThreadRows`; `HtmlView`'s and `RichText`'s decisions become `service/MessageTrees`; `ProfileMedia.Contents` becomes
  `service/SharedMedia`; `Gallery`'s choice of messages joins it.
- What stays the window's (spec 1b): drawing, layout, focus, scroll, its clipboard, its file chooser, its sheets
  (forward, delete, capture, saved text: other agents' files), and the composer's reply and edit banners.
- Left to phase 4 (`MediaLibrary` as a role): the person's most-used reactions and favourites. Until then the window
  passes what its library says (`Timeline.Library`) and the core decides with it.

**Files I own** (brief): `ui/timeline/{HtmlView,RichText,MessageRowView,MessageLine,MessageActions,MessageActionsUi,
PinnedBar,OlderBar,ThreadPane,ThreadRows,ThreadTitle,TimelineScroll,LinkPreviewCard,KeptRowView,MessageSelection,
MessageRange,RangeMarkers,LineSelection,FollowIndicator,ConversationShot,ShotPieces}`, all of `ui/media/`, new core
classes. Others' files touched only by a mechanical hook, each named in the report: `Composer` (one import),
`KeptTexts` (the row types' new home).

## Global constraints
- Each change to the role is followed in the same task by
  `./mvnw -o -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract` and
  `./mvnw -o -q test -Dtest=WebUsageTest -Dunichat.writeUses=true`, with the generated files committed; a breaking
  change raises `Contract.CURRENT`'s major once on this branch.
- Every Maven run goes through `one-suite.sh` (the brief). TDD: each test watched failing first.
- Texts through `I18n` in both languages; Java files under 800 lines, methods under 100; `ArchitectureTest` holds
  (`api` uses only `model`/`support`).
- What strangers wrote (names, bodies, HTML, links) reaches a window only as text nodes in the tree: links only
  http(s), pictures only `mxc://`, colours only `#rrggbb`, depth at most 64.

## Tasks

### Task 1: the role, and a message's menu is the core's
- Create `api/Timeline` with `menu(chatId, messageId, Library)` → `List<MessageItem>` and
  `act(chatId, messageId, itemId)` → `CompletableFuture<Void>`, `hover(chatId, messageId, Library)` → `Hover`.
  - `record MessageItem(MenuItem item, Act act, String value)`: the item as drawn (its label, a line before it, danger),
    what it does and its value (a link, an emoji, the replied message's id, a sticker set, a transcript).
  - `enum Act`: the core does `SAVE_LINK, PIN, UNPIN, REACT`; the window does the rest (view, enlarge, go to replied,
    open link, reply, reply with AI, copy, forward, open file, save as, transcribe, copy transcript, favourite, see set,
    edit, fix, saved text, capture, delete for all, delete several).
  - `record Library(List<String> mostReacted, boolean favorite)`; `record Hover(boolean react, boolean reply,
    List<String> quick, boolean more)`.
- `git mv ui/timeline/MessageActions.java service/` (and its test); `service/MessageMenus` builds the menu in its
  order (ways, then `MENU_ORDER`, then the reactions, then delete), up to 5 links, reply with AI only with the AI on,
  fix not while fixing (`fixing` asked of the window's fixer: a parameter of `Library`), the transcript's state.
- `MessageActionsUi` draws `menu`'s items and hover's buttons; the keys R/T/E and the selection modes ask whether
  the menu offers the act (`Timelines.offers`).
- Tests: `service/MessageMenusTest` (order, links cut at 5, AI items, deleted message, reactions, pin/unpin label,
  delete set apart, an act not offered is refused), `service/TimelinesTest.pinAndReactAreTheCores`,
  `MessageActionsTest` moved, the UI tests that open a message's menu still pass (`MessageMenuUiTest`…).

### Task 2: the pinned bar is the core's
- `Timeline.pins(chatId)` → `@Nullable PinsView(title, count, preview, goA11y, unpinA11y, index, total)`,
  `nextPin(chatId)`, `unpin(chatId)` (the one shown), `goToPin(chatId)` → `CompletableFuture<@Nullable String>` (the
  message's id, loading history page by page until it's found or there's no more), `onChanged(listener)`.
- The index shown is the window's in the core (per window, per chat), so a reload keeps it.
- `PinnedBar` draws it; no `PinnedMessages.get()` left in `ui`.
- Tests: `TimelinePinsTest` (1 of 3, the next, unpin the one shown, found after two pages, never found ends, heard on a
  change), `PinnedMessagesUiTest` still passes.

### Task 3: older history is the core's
- `Timeline.older(chatId)` → `OlderView(shown, loading, label)`; `opened(chatId)` loads by itself under 20 messages;
  `loadOlder(chatId)` → `CompletableFuture<Boolean>` (one load at a time per chat; a second press does nothing).
- `OlderBar`/`ThreadPane` draw it.
- Tests: `TimelineOlderTest` (shown while there is more, "Loading…" while loading, under 20 loads by itself, one at a
  time), `OlderMessagesButtonUiTest` still passes.

### Task 4: the rows are the core's
- `git mv ui/timeline/ThreadRows.java service/` (and its tests); its row types move into `api/Timeline` (`DayRow` gains
  its `label`, in the person's words).
- `Timeline.rows(chatId, kept)` → `List<Row>`: the chat's messages grouped, days separated, the kept texts (given by
  the window's `KeptTexts`, which decides which to trust: other agent's) above the start once there's nothing older.
- `ThreadPane` draws `rows`; `MessageRowView.dayRow` draws the label.
- Tests: `ThreadRowsTest`, `ThreadRowsUpdateTest` moved; `TimelinesTest.rowsSayTheirDays`.

### Task 5: a message's content is a tree from the core
- `service/MessageTrees`: a message's body or HTML as `Timeline.Node` (sealed: `Text(text, Style)`, `Link(label, url,
  a11y)`, `Block(kind, children)`, `ListBlock(numbered, items)`, `Table(rows)`, `Picture(mxc, inline, height, ratio,
  alt)`, `Spoiler(veil, children)`, `Rule`), and `jumbo` for 1–3 emoji. HtmlView's rules (skipped tags, http(s) only,
  mxc only, `#rrggbb`, depth 64, spoilers) and RichText's spans live there.
- `MessageRow` carries its `Content(jumbo, nodes)`; `HtmlView` and `RichText.nodes` draw nodes only.
- Tests: `MessageTreesTest` (every rule `HtmlViewTest`/`RichTextTest` checked, moved), hostile HTML (script,
  `javascript:` link, a picture from a site, 100 levels deep, `onerror`) gives only text.

### Task 6: shared media and the viewers' choice are the core's
- `git mv` `ProfileMedia.Contents` to `service/SharedMedia`; `Timeline.shared(chatId)` → `SharedView(shelves)` with
  each shelf's title, count and items (message id, kind, url, label, day), empty when hidden.
- `Timeline.gallery(chatId, messageId)` → the message ids a photo viewer steps through (`Gallery`'s rule).
- `ProfileMedia` and `Gallery` draw them.
- Tests: `SharedMediaTest` (by kind, newest first, 60 each, hidden), `TimelinesTest.theGalleryStepsThroughPictures`.

### Task 7: docs, parity rows, finishing
- `docs/PROTOCOL.md` (the `timeline` role), `docs/WEB-PARITY.md` (phase-3 rows name the core's tests, "web: not drawn
  yet"), `docs/ARCHITECTURE.md` if a dependency changes, the folders' notes and their Lessons.
- Both full runs, a fresh `reviewer` and `security-reviewer`, every finding fixed with its test, both runs again.
