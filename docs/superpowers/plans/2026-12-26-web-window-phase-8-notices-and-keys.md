# Phase 8, core side: notices and keys — implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.
> Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** every keyboard shortcut (its key, its text, when it works), the command bar and the last text of a notice
are the core's, behind roles any window reads; the Java window only turns a key event into the core's key name and
runs what the core names.

**Architecture:** a stateless core role `api/Keys` (`Core.keys()`, served as `keys`, made by `service/KeyMap`) answers
what a key does in a window's state, how an action's keys are written and the shortcuts' table. A per-window role
`api/Commands` (`WindowRoles.commands`, served as `commands`, made by `service/WindowCommands`) answers the command
bar's offers and does what is the core's of an action (views, new chat, archive, read, zoom, older chats), toasting
through `Toasts`. Ajustes → Atajos draws `KeyMap`'s table, so the table and the keys can't drift.

**Tech stack:** Java 25, JUnit 5, JavaFX headless UI tests, the wire's contract generator.

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md` (sections 1.3 "Notices", 1b "Keys and menus come
from the core too", 10; phase 8), inventory `2026-12-21-web-window-inventory.md` ("Command bar ⌘K", "Notices, tray,
desktop", "Keys", Part 2 "Notices").

## What phase 1b left (checked first)
- A message's notice and voice, reminders, the count, a chat read, a session ended elsewhere: the core's already
  (`service/Notices`, `NoticeTexts`, `NotificationPolicy`, `desk/Tray`, `tellsSharedSignIn`). Speech: nothing left in
  a window (`Notices.incoming/reminder` say through `SystemNotices.say`; `TaskBar.speak` only sets an accessible text).
- Left in the Java window: the line a notice the computer couldn't show is drawn with (`WindowLife.draw`,
  `notice.inWindow`), every key (`WindowShortcuts`, `AppWindows.isCycleKey`), the key hints (`Shortcuts.key` in
  `MainView`, `ChatListPane`) and the command bar's commands and chat search (`MainView.showCommandBar`,
  `chats/CommandBar.chatsFor`).
- Ajustes → Atajos (`service/pages/ShortcutsPage`) is the core's but written apart from the keys: it lists
  "1 … 6 in messages: quick reactions", which no key does.

## Global constraints
- No file in `web/`. Texts through `I18n`, English and Spanish. Files < 800 lines, methods < 100.
- `ui/timeline`, `ui/media`, `ui/emoji` are other agents': their keys go in the map, their files are not changed
  (their handlers adopt `Keys.action` in their phases; said in the report).
- `MainView`, `ChatListPane`, `WindowRoles`, `WindowViews`, `CoreRoles`, `Core`, `CoreWiring`, docs: additive edits.
- Every Maven run through `one-suite.sh`, `-o`.

## Key names (the protocol's)
`[Shortcut+][Ctrl+][Meta+][Alt+][Shift+]<key>`: `Shortcut` is ⌘ on a Mac and Ctrl elsewhere (then `Ctrl`/`Meta` are
the other ones); `<key>` is a letter `A`–`Z`, a digit (numpad too), one of `Esc Enter Space Tab Up Down Left Right
Home End PageUp PageDown Backspace Delete Menu F1…F12`, `+ - = , \` <`, else the one character typed, else the key's
own name.

## Review focus
1. A typed character outside a box (with Shift or Alt, `!`, `ñ`) still lands in the composer; a timeline letter
   (R/T/E/P) never does — `KeyMapTest.typingGoesToTheComposerOnlyOutsideABox`.
2. Esc's order: clear a search with text, then close an overlay, then the timeline's/composer's own —
   `KeyMapTest.escClearsThenClosesThenGoesBack`.
3. Enter follows "Enter sends" both ways — `KeyMapTest.enterFollowsTheSetting`.
4. The Mac-only keys (⇧⌘↑/↓, ⌃⌥U) only on a Mac — `KeyMapTest.macOnlyKeysOnlyOnAMac`.
5. Every table row's keys are the map's (no row without a binding but the mouse's) —
   `KeyMapTest.everyRowOfTheTableIsAKeyTheMapHas`.

---

### Task 1: `api/Keys` and `service/KeyMap`
**Files:** create `api/Keys.java`, `api/KeyAction.java`, `api/KeyState.java`, `service/KeyMap.java`,
`support/KeyNames.shown`; test `service/KeyMapTest.java`.

**Produces:**
- `enum KeyAction { NONE, COMMAND_BAR, NEW_CHAT, SETTINGS, FOCUS_COMPOSER, FOCUS_SEARCH, CLEAR_SEARCH, CLOSE,
  PREVIOUS_CHAT, NEXT_CHAT, PREVIOUS_UNREAD, NEXT_UNREAD, ARCHIVE, TOGGLE_READ, INFO, AI_DRAFT, AI_FIX, NEXT_ZONE,
  PREVIOUS_ZONE, ZOOM_IN, ZOOM_OUT, ZOOM_RESET, VIEW_INBOX, VIEW_UNREAD, VIEW_FAVORITES, VIEW_LOW_PRIORITY, VIEW_ARCHIVED,
  FOLDERS, ACCOUNTS, ADD_ACCOUNT, LOG_OUT, LOAD_OLDER, PASTE_INTO_CHAT, TYPE_INTO_COMPOSER, REPLY, TRANSCRIBE, EDIT,
  PLAY, COPY, MESSAGE_MENU, TO_COMPOSER, SEND, NEW_LINE, SELECT_LINE_UP, SELECT_LINE_DOWN, SELECT_TO_START,
  SELECT_TO_END, CANCEL_MODE, EDIT_LAST, BOLD, UNDERLINE, STRIKE, NEXT_WINDOW, PREVIOUS_WINDOW, BRING_FRONT }`
- `record KeyState(Zone zone, Set<Flag> flags)`; `enum Zone { RAIL, LIST, TIMELINE, COMPOSER, PANEL, SEARCH, TEXT,
  OTHER }`; `enum Flag { CHAT_OPEN, OVERLAY_OPEN, HAS_TEXT, REPLYING, MESSAGE }`; `static KeyState of(Zone, Flag...)`.
- `interface Keys { KeyAction action(String key, KeyState state); String keysOf(KeyAction a); List<Row> table();
  record Row(String keys, String what) {} Keys NONE; }`
- `KeyMap implements Keys`, `KeyMap.ROLE`; an ordered list of bindings (key names, action, the zones it works in or
  any, the flags it needs and refuses); first match wins; `TYPE_INTO_COMPOSER` is the rule after the bindings.

- [ ] Write `KeyMapTest`: `theWindowsKeysAreItsActions` (⌘K, ⌘N, ⌘, ⌘L with a chat, ⌘F, Alt±Shift+↑/↓, ⌘E/⌘⇧U/⌘⇧I
  only with a chat, F6/⇧F6, zoom keys incl. numpad and Shift, ⌘1–4), the five Review-focus tests,
  `theTimelinesKeysNeedAMessage`, `theComposersKeys`, `windowCyclingKeys` (⌘\`, ⌘<, ⌘º, with Shift backwards),
  `keysOfSaysHowThisComputerWritesThem` ("⌘K"/"Ctrl+K", NONE → ""), `everyActionButTheRulesHasAKey`.
- [ ] Run, see it fail (no classes). Implement. Run green. Commit.

### Task 2: Ajustes → Atajos is the map's table
**Files:** `service/pages/ShortcutsPage.java`, `ShortcutsPageTest`, i18n (new rows: new chat, search, transcribe ·
play · copy, Enter, formats, windows; the reactions row goes).
- [ ] `ShortcutsPageTest.theTableIsTheKeysAndWhatTheyDo` expects `KeyMap.ROLE.table()` row for row; fails; page draws
  `Core.keys().table()`; green. Lesson line in `service/CLAUDE.md`. Commit.

### Task 3: `api/Commands`, the command bar and what an action does in the core
**Files:** create `api/Commands.java`, `service/WindowCommands.java`; modify `api/WindowRoles` (+`commands`),
`WindowViews.roles/commands`, `RemoteCore.roles`, `CoreRoles` (`COMMANDS`); test `service/WindowCommandsTest.java`.

**Produces:** `interface Commands { List<Offer> find(String query); boolean run(KeyAction a);
record Offer(String id, String label, String hint, @Nullable String chatId, KeyAction action) {} }` — chats first (6
with no query, 30 with one, never a space, `ChatFilter.writable`, hint the network or "Archived · X"), then the commands
whose label holds the query (views, folders, new chat, accounts, add account, settings, log out, "Load older chats"
for the place's network while offered and enabled), each hint `keysOf`. `run` does the views, NEW_CHAT, ARCHIVE,
TOGGLE_READ (the place's chat), ZOOM_* (font scale ±0.1, toast "Text size: n %"), LOAD_OLDER (the place's sheet) and
answers true; anything else false (the window's).
- [ ] Tests: `noQueryOffersSixChatsThenEveryCommand`, `aQueryFindsUpToThirtyChatsAndTheCommandsThatSayIt`,
  `anArchivedChatSaysSo`, `loadOlderIsOfferedOnlyWhileTheCoreOffersIt`, `theViewsMoveThePlace`,
  `archiveAndReadActOnTheOpenChatAndSaySo`, `zoomSetsTheTextSizeAndSaysIt`, `theWindowsOwnAreLeftToIt`. Fail, implement,
  green; `RemoteCoreTest`, `CoreRolesTest` too. Regenerate the contract (minor up). Commit.

### Task 4: the Java window asks the core
**Files:** `ui/Shortcuts.java` (`name(KeyEvent)`, `keysOf(KeyAction)`), `ui/WindowShortcuts.java`, `ui/SearchFields`,
`ui/desktop/AppWindows.java`, `ui/chats/CommandBar.java`, `MainView.showCommandBar`, `ChatListPane` hints,
`WindowLife.draw` with `NoticeTexts.inWindow`; tests `ui/ShortcutsTest` (key names), existing `KeyboardUiTest`,
`SearchKeysUiTest`, `AccountsShortcutUiTest`, `NewChatUiTest`, `OlderChatsMenuUiTest`, `AiShortcutUiTest`,
`AppWindowsTest`, plus `ui/CommandBarUiTest` (offers drawn and run).
- [ ] `ShortcutsTest.aKeyEventIsNamedAsTheCoreNamesIt` fails first; implement; then switch each handler; the UI tests
  above stay green headless and over the wire. Commit.

### Task 5: docs and parity
- [ ] `docs/WEB-PARITY.md`: the Command bar and Keys rows name their core tests, the web side said not drawn yet in the
  intro. `docs/PROTOCOL.md`: the key names, `keys`, `commands`. `docs/ARCHITECTURE.md`, `ui/CLAUDE.md`,
  `service/CLAUDE.md` lines. `uses-java.txt` regenerated. Commit.

### Task 6: full runs, review, fixes, full runs again (the brief's "Finishing").
