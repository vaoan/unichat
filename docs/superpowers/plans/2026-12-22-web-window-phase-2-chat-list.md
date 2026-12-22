# Web window, phase 2: the chat list (implementation plan)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every decision the Java window still takes about the chat list moves into the core behind roles, and both
windows draw the list from them. That covers the list's place, its rows, views, filters, servers and folders, its
menus, the rail, the bars above it, new chat and "Load older chats". The web window then does everything the 30
phase-2 rows of `docs/WEB-PARITY.md` list.

**Architecture:**
- The window's whole list place lives in `WindowState.Place`: network, account, folder, server and the sheet shown.
  Every list rule moves from `ui/chats` to `service`.
- Three new per-window roles in `api`, built per session by `service/WindowViews` and served by `wire/CoreRoles`
  (`perWindow`, like `window`):
  - `chatList`: the list as drawn rows, the rail, menus, choices and opening.
  - `bars`: the banner, account alerts, update, task lines and toasts.
  - `newChat`.

  A fourth, `loadOlder`, serves the older-chats sheet.
- The Java window gets them in one `api/WindowRoles` record and draws what they answer. Its own copies of the rules
  are deleted.
- The web window draws them with one Preact view per area.

**Tech Stack:** Java 25, JavaFX 27 (Java window only), Preact 10 + htm 3 (vendored, no build), headless Chrome over
DevTools for the web tests, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md` (Order item 2; sections 1.3 "Chat list", 1b, 1c).
Inventory: `docs/superpowers/specs/2026-12-21-web-window-inventory.md`, Part 1 "Window frame", "Rail", "Chat list",
"New chat", "Load older chats", and Part 2 "Chat list". Scope: the 30 rows of `docs/WEB-PARITY.md` whose Phase is `2`.

Paths are under `src/main/java/app/unichat/` unless they start otherwise. `web/` is
`src/main/resources/app/unichat/wire/web/`. Tests are under `src/test/java/app/unichat/`.

## Global Constraints
- Every window is only a window. No rule, list, filter, wording, validation or meaningful timer goes in `web/` or stays
  in `ui/`. A decision copied into the core while the Java window keeps its own is not done: the Java window calls the
  core's (spec "Anti-goals").
- Phase 1b is merged: the Java window has no tray, `ui` never reaches `desk`, and `service/Notices` and
  `api/WindowState` (with `onNotice`, `onCount`, `onTitle`, `onBring`, `scrolledTo`) exist.
- What strangers write (chat and server names, previews, folder names, contact names) reaches the page only as text,
  never through `innerHTML`.
- The core's timers go through `support/Later`, and tests run them by hand (`ManualLater`). No test waits on time
  (`src/test/CLAUDE.md`). The timers and their values:
  - list redraws coalesced at 250 ms
  - a pending open waits 20 s
  - a joined channel 30 s
  - new chat's search pause 300 ms, and 30 s for its room
  - offers re-checked every 15 s
  - "up to date" for 4 s
  - an older-chats result for 6 s
  - a toast for 3 s, or 5 s with reduced motion
- Each change to a role is followed, in the same task, by:
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract`, with both
    generated files committed (`ContractTest`)
  - `./mvnw -o -q test -Dtest=WebUsageTest -Dunichat.writeUses=true`, with `docs/protocol/uses-web.txt` and
    `uses-java.txt` committed

  A commit with a breaking change raises `Contract.CURRENT`'s major over `HEAD`'s (Task 1: 4.0; Task 9: 5.0).
- Texts go through `I18n`. Every new key is in `messages.properties` and `messages_es.properties`, and the web gets
  every text from `texts_text` or a role's answer (`WebNoLogicTest`).
- Accessibility: every web control can be reached by keyboard and has an accessible name from the core. It is fine
  at 160 % text and in high contrast.
- Java files stay under 800 lines and methods under 100. There is no copied code (CPD, 100 tokens). `ArchitectureTest`
  holds: `api` only uses `model`/`support`, and `ui` talks to `service`.
- UI tests run headless only (`-Pheadless-ui`). Nothing runs on the person's screen.
- "Run `<args>`" in a step means
  `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o -q test -Dcheckstyle.skip -Djacoco.skip=true <args> -Dsurefire.failIfNoSpecifiedTests=false`.
  JaCoCo's floors are for the whole run, so they are skipped with `-Dtest`.
- Every fix found along the way gets the repo's lesson triple (a test, a Lessons line, a `lessons.tsv` check where a
  pattern can catch it).

## Review Focus
1. **A chat opened from outside that never syncs** (a notice's click, a new chat's room). After 20 s the window says
   it is slow, and it never opens later by surprise. Test: Task 4 `ChatOpeningTest.aChatThatNeverArrivesIsSaidSlowAndNeverOpensLater`.
2. **Two windows, one on Archived and one on the inbox.** Archived Discord chats stay awake while any connected window
   shows the archive. They rest once none does, including when that window's process ended. Test: Task 4
   `ArchiveOpenTest.theArchiveStaysAwakeWhileAnyWindowShowsIt`.
3. **A menu drawn, then the chat changed before the click** (favorited elsewhere, the folder deleted, the chat left).
   The core works the menu out again and refuses an item it no longer offers, so nothing toggles back by mistake. Test:
   Task 5 `ChatMenusTest.anItemNoLongerOfferedIsRefused`.
4. **New chat: typing on while the bridge answers an older search late.** The late answer is dropped, and the rows
   are always those of the latest text. Test: Task 7 `NewChatsTest.aLateAnswerToAnOlderSearchIsDropped`.
5. **Hostile names** (`<img src=x onerror=…>`, 300 characters, right-to-left, `a_b`) in a chat title, a preview, a
   server, a folder, a contact or a toast. They show as text everywhere, and a menu shortens a name to 40 characters.
   Test: Task 3 `WebChatListUiTest.aStrangersNamesAreTextEverywhere`; Task 5 asserts it for folder names in menus.

---

### Task 1: The list's rules and its whole place are the core's

**Files:**
- Move with `git mv`, and their tests with them (from `src/test/java/app/unichat/ui/chats` to
  `src/test/java/app/unichat/service`):
  - `ui/chats/{ChatFilter,InboxRows,SpaceTree,FolderRows,Accounts,AccountAlerts}.java` → `service/`
  - `ui/Formats.java` → `support/Formats.java` (and `FormatsTest`)
  - `Avatar.colorFor(String)` → `support/Formats.color(String seed)`; `Avatar` calls it
- Modify: `api/WindowState.java`, `service/WindowStates.java`, `ui/chats/ChatListPane.java`, `ui/KeptPlace.java`,
  and every importer of the moved classes
- Delete: `ui/chats/KeptView.java`, `KeptViewTest.java`. The Java list's filter is the core's place.
- Create: `support/Later.java`, `src/test/java/app/unichat/support/ManualLater.java`
- Test: `service/WindowStatesTest.java`, `service/ChatFilterTest.java`, `support/ManualLaterTest.java`

**Interfaces:**
- Produces:
  - `record Place(View view, String search, @Nullable String chatId, String sideTab, @Nullable Network network, @Nullable String accountId, @Nullable String folderId, @Nullable String spaceId, Sheet sheet)`.
    It has `START` and one `with…` per field: `withView`, `withSearch`, `withChat`, `withSideTab`, `withNetwork(n, accountId)`,
    `withFolder`, `withSpace`, `withSheet`.
  - `record Sheet(Kind kind, @Nullable Network network, String page)`, with `enum Kind { NONE, NEW_CHAT, OLDER_CHATS, SETTINGS }`
    and `static final Sheet NONE`.
  - New `WindowState` methods:
    - `void showNetwork(@Nullable Network n, @Nullable String accountId)`: leaves the archive and the folders (as
      `ChatFilter.switchTo` did).
    - `void openFolder(@Nullable String folderId)`.
    - `void openSpace(@Nullable String spaceId)`.
    - `void showSheet(Sheet s)`.
    - `void closeSheet()`.
    - `show(View)` clears the server and folder open (as `ChatListPane.goTo` did).
  - `static ChatFilter ChatFilter.of(Place p)`: FOLDERS reads as an unfiltered inbox, and UNREAD as the inbox with
    `unreadOnly`.
  - Internal to the core: `WindowStates.addPlaceListener(BiConsumer<String, Place>)`,
    `addFocusListener(BiConsumer<String, Boolean>)` and `present(): Set<String>`. A window counts as present from
    when it first tells anything until `gone`.
  - `interface Later { Runnable after(long ms, Runnable r); Later REAL; }`: it gives back the job's cancel.
    `ManualLater` implements it with `runDue(long elapsedMs)`, `runAll()` and `pending()`.

- [ ] **Step 1: Write the failing tests.**
  - `WindowStatesTest.theListsWholePlaceIsKept`: `showNetwork(TELEGRAM, "a2")`, `openSpace("s")`, then
    `showSheet(new Sheet(OLDER_CHATS, TELEGRAM, ""))`. A new `WindowStates` on the same file reads them back equal.
  - `WindowStatesTest.aFileFromBeforeReadsWithTheListAtItsStart`: a phase-1b `windows.json` (view, search, chatId,
    sideTab only) reads with network, account, folder and space null, and `Sheet.NONE`.
  - `WindowStatesTest.navigationLeavesTheServerAndTheArchive`:
    - `openSpace("s")` then `show(INBOX)` gives `spaceId == null`.
    - from `show(ARCHIVED)`, `showNetwork(DISCORD, null)` gives view INBOX.
    - `showNetwork` from FOLDERS gives INBOX and `folderId == null`.
  - `WindowStatesTest.everyPresentWindowsPlaceIsHeard`: a place listener hears `("w", place)` on each move, and
    `present()` loses `w` after `gone("w")`.
  - `ChatFilterTest.aPlaceIsItsFilter`: UNREAD with TELEGRAM/"a2" gives
    `new ChatFilter(INBOX, TELEGRAM, "a2", true, q)`, and ARCHIVED gives the ARCHIVE view.
  - `ManualLaterTest.aJobRunsWhenItsTimeHasComeAndACancelledOneNever`.
- [ ] **Step 2: Run them and watch them fail.** Run
  `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o -q test -Dcheckstyle.skip -Djacoco.skip=true -Dtest='WindowStatesTest,ChatFilterTest,ManualLaterTest' -Dsurefire.failIfNoSpecifiedTests=false`.
  Expected: compilation fails, because `Sheet`, `showNetwork` and `Later` are missing.
- [ ] **Step 3: Move the classes and extend the place.**
  - `ChatListPane` reads `ChatFilter.of(state.place())` when it is built and on each change it tells. It tells
    `showNetwork`, `openFolder` and `openSpace` instead of holding them.
  - `KeptPlace.list` gives way to those calls.
  - `WindowStates` writes the new fields. A field missing on read takes its `START` value.
- [ ] **Step 4: Run the tests until they pass, with the moved ones.** Run `-Dtest='WindowStatesTest,ChatFilterTest,InboxRowsTest,SpaceTreeTest,FolderRowsTest,AccountAlertsTest,FormatsTest,ManualLaterTest'`.
  Then run the Java list's UI tests: `-Pheadless-ui -Dtest='KeptPlaceUiTest,FilterUiTest,FilterBarUiTest,FoldersUiTest,GroupsUiTest,ChatClickUiTest,RailCloudUiTest,SearchKeysUiTest'`.
  Expected: PASS.
- [ ] **Step 5: Regenerate the contract, with major 4.0, and the uses lists.** `ContractTest` passes.
- [ ] **Step 6: Commit** `feat(core): the chat list's rules and its whole place are the core's`.

### Task 2: The bars and toasts come from the core (`bars`)

Rows: connection banner, update bar, account alerts, toast, preferences warning.

**Files:**
- Create:
  - `api/Bars.java` (role and records)
  - `api/WindowRoles.java`
  - `service/WindowViews.java`: the session's per-window roles, grown by later tasks
  - `service/WindowBars.java`: implements `Bars` for one window
  - `service/Toasts.java`
- Modify:
  - `wire/CoreRoles.java` (role `bars`, `perWindow`) and `wire/RemoteCore.java` (`windowRoles()`)
  - `service/WindowSide.java` (`roles`), and `src/test/java/app/unichat/OverTheWire.java`, which swaps in the remote
    roles
  - `ui/MainView.java`: banner, alerts, update and toasts come from `Bars`, and it no longer calls `onSaveFailure` or
    `preferencesWarning`
  - `ui/chats/AccountAlertBar.java`, `ui/UpdateBar.java`
  - `UnichatApp.java` builds `WindowViews.of(svc).roles(JavaWindowOpener.ID)`
  - `web/ui.js`, plus new `web/views/bars.js`
- Test:
  - `service/BarsTest.java`, `service/ToastsTest.java`
  - `web/WebSteps.java`: `page`, `ready`, `settled`, `until` and `quoted`, taken out of `WebShellUiTest`, which then
    uses it
  - `web/WebBarsUiTest.java`

**Interfaces:**
- Consumes: `AccountAlerts`, `support/Formats`, `Later` (Task 1); `support.Storage.SHARED`; `Core.updates()`.
- Produces:
  - `interface Bars`, with these methods:
    - `@Nullable Banner banner()`
    - `List<AccountAlert> alerts()`
    - `@Nullable UpdateLine update()`
    - `void dismissUpdate()`
    - `void fixAlert(Network n)`: the window's sheet becomes `Sheet(SETTINGS, n, "addAccount")`
    - `void onChanged(@Nullable Runnable l)`
    - `void onToast(@Nullable Consumer<Toast> l)`
  - Its records:
    - `record Banner(String text, boolean error)`
    - `record AccountAlert(Network network, String line, String detail, String fix, String fixA11y)`
    - `record UpdateLine(String text, String download, String downloadA11y, String dismiss, String address)`
    - `record Toast(String text, long millis, long reducedMotionMillis)`, always 3000 and 5000
  - `record WindowRoles(WindowState place, Bars bars)`. Later tasks add `ChatList list`, `NewChat newChat` and
    `LoadOlderChats older`.
  - `WindowViews`:
    - `static WindowViews of(ChatService svc)`, which uses `WindowStates.shared()` and `Later.REAL`
    - `static WindowViews start(ChatService svc, WindowStates states, Later later, Clock clock)`, for tests, called
      before anything asks `of` (`of` uses `Later.REAL` and `Clock.systemDefaultZone()`)
    - `WindowRoles roles(String window)`, `Bars bars(String window)`, `Toasts toasts()`
    - `void useCloud(@Nullable CloudSync c)`, `static void forget(ChatService svc)`
  - `Toasts`: `tell(String window, String text)` and `tellAll(String text)`.
    - A new `onToast` listener hears `svc.preferencesWarning()` first, if there is one.
    - The core's `onSaveFailure` goes to `tellAll`.
  - `MainView(ChatService, Stage, WindowRoles, Runnable onLogout, Consumer<String> openLink)`. The test constructor
    gives each view its own window id (`"test-" + UUID`), as the in-memory state did.
  - `WindowSide.roles(ChatService svc, String window): WindowRoles`.

- [ ] **Step 1: Write the failing core tests.**
  - `BarsTest`:
    - `theBannerSaysTheConnectionAndTheDiskOverIt`:
      - CONNECTING gives `main.connecting`, not an error.
      - OFFLINE gives an error.
      - `Storage` low on ONLINE gives `main.diskLow`, an error.
      - LOGGED_OUT with a low disk says `main.loggedOut`.
      - ONLINE with nothing gives null.
    - `aNetworkReconnectingIsTheBannersAndAClosedSessionTheFoots`:
      - a CONNECTING Telegram account gives the banner `main.syncingNetworks.one` and no alert.
      - a NEEDS_LOGIN WhatsApp account with chats gives one alert, whose `fix` is `alerts.link`.
      - NEEDS_LOGIN without chats gives nothing.
    - `anUpdateIsSaidUntilDismissed`: a fake `AppUpdates` with a pending `Release` gives `update.available` with
      `r.shown()`. After `dismissUpdate()`, `update()` is null.
    - `fixingAnAlertOpensItsAccountSheet`.
    - `eachChangeIsToldToEveryWindow`: a storage change or `accountsChanged` runs each window's `onChanged`.
  - `ToastsTest`:
    - `aToastGoesToItsWindowOnly`.
    - `thePreferencesWarningComesFirstToEachNewListener`.
    - `aSaveFailureReachesEveryWindow`.
    - `aToastLastsThreeSecondsOrFiveWithReducedMotion`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='BarsTest,ToastsTest'`. Expected: compilation fails, because `Bars` and `Toasts` are missing.
- [ ] **Step 3: Implement it.**
  - The wording moves from `MainView.showConnection`/`showAccountAlerts` and `UpdateBar` into `WindowBars`.
  - `MainView` draws `bars.banner()` and the others on `onChanged`, and shows `onToast`'s text. Its own `toast(text)`
    stays for what the Java window still says itself, until those phases.
  - Serve `bars` in `CoreRoles.full` with `WindowViews.of(svc)::bars` as `perWindow`, and regenerate the contract and
    the uses lists.
- [ ] **Step 4: Write the failing web tests** in `WebBarsUiTest`, on `CoreAlone` with
  `WindowViews.start(svc, WindowStates.shared(), manual, Clock.systemDefaultZone())`:
  - `theBannerSaysWhatTheCoreSays`: `#banner` text equals `bars.banner().text()`. After the service's
    `connectionChanged(ONLINE)`, the banner is gone.
  - `anUpdateCanBeDownloadedOrDismissed`: `#update` shows the text, and its download link's `href` is the address.
    Clicking dismiss calls the fake's `dismiss`, and the bar goes.
  - `aClosedSessionIsSaidAtTheFootWithItsFix`: `.alerts .alert` shows `line`. Its fix button has `fixA11y` as its
    name, and clicking it makes `window.place().sheet().kind()` SETTINGS.
  - `aToastShowsForTheTimeTheCoreSays`: `Toasts.tell(windowId, "hola")` shows `#toast[role=status]` "hola", with
    `data-millis` "3000". With `WebPage.reducedMotion(true)` (new: DevTools `Emulation.setEmulatedMedia`,
    `prefers-reduced-motion: reduce`) the next toast says "5000". No test waits for it to go.
  - `aPreferencesWarningIsShownAsAToast`: a service whose `preferencesWarning()` is "x" shows "x" when the page opens.
- [ ] **Step 5: Implement `views/bars.js`.** The banner, update and alerts go above the list, and the toast is
  `role=status` above the composer. `ui.js` registers `bars_onChanged`/`bars_onToast` once.
- [ ] **Step 6: Run the tests until they pass.** Run `-Dtest='BarsTest,ToastsTest'`, then
  `-Pheadless-ui -Dtest='WebBarsUiTest,WebShellUiTest,WebNoLogicTest,DiskBannerUiTest,UpdateBarUiTest,SaveFailureToastUiTest,ToastPlacementUiTest,KeptPlaceUiTest'`.
  Run the Java ones with `-Pover-the-wire` too. Expected: PASS.
- [ ] **Step 7: Commit** `feat: the banner, alerts, update and toasts are the core's, in both windows`.

### Task 3: The chat list as the core draws it (`chatList`)

Rows: new chat, accounts and search; filters; views with titles and empty states; favorites row; each row; empty
inbox offers recover.

**Files:**
- Create:
  - `api/ChatList.java` (role and records)
  - `service/ChatLists.java`: per window; coalesces with `Later`
  - `service/ChatRows.java`: `ChatRowCell.drawChat/drawServer/drawOffer/drawUnjoined` and `FolderView`'s row,
    without drawing
  - `service/RowTexts.java`: `A11yText.chat/offer/server/unjoined`, moved; `ui/A11yText` calls it
  - `service/SpaceOffers.java`: `Spaces`' offers, names, re-check and "adding", without the joins
- Modify:
  - `ui/chats/{ChatListPane,ChatRowCell,SpaceChannelsView,FolderView,FavoritesRow,Spaces}.java`: they draw
    `ChatListView`
  - `ui/MainView.java`: it follows `place.sheet`, opening and closing `NewChatPane`, `OlderChatsLauncher` and
    `SettingsWindow` (page) as the core says, and closing them calls `closeSheet()`
  - `api/WindowRoles.java` (`list`), `wire/CoreRoles.java` (role `chatList`), `wire/RemoteCore.java`
  - `web/client.js`: `fileAddress(handle)`, the `/file/<id>?window=…&token=…` address of a handle
  - `web/views/chats.js`, plus new `web/views/row.js`, `web/views/sheet.js` and `web/views/settings.js`
  - `web/ui.js`
- Test: `service/ChatListsTest.java`, `service/ChatRowsTest.java`, `web/WebChatListUiTest.java`

**Interfaces:**
- Consumes: `Place`, `ChatFilter.of`, `InboxRows`, `FolderRows`, `Accounts`, `Formats` (Task 1); `WindowViews`,
  `Toasts` (Task 2).
- Produces:
  - `interface ChatList`, served as `chatList`, `perWindow`:
    - `ChatListView view()`
    - `void choose(String choiceId)`
    - `void onChanged(@Nullable Runnable l)`: told at most once per 250 ms, and on the window's place changes
  - Its records:
    - `record ChatListView(String title, boolean offersNewChat, List<Choice> filters, List<Choice> accounts, List<Tile> favorites, @Nullable Header header, List<Row> rows, String empty, boolean offersRecover)`
    - `record Choice(String id, String label, boolean on, String a11y)`
    - `record Header(String title, String back, List<MenuItem> actions)`: `actions` is empty until Task 5
    - `record Row(String id, Kind kind, String title, Picture picture, @Nullable AccountTag account, String stamp, String preview, boolean typing, boolean unread, Marks marks, @Nullable Badge badge, boolean current, String a11y)`,
      with `enum Kind { CHAT, SERVER, OFFER, UNJOINED, FOLDER }`
    - `record Picture(String initials, String color, @Nullable String url, @Nullable Network network)`: `network`
      is null when network badges are off
    - `record AccountTag(String shortName, String name, String color)`
    - `record Marks(boolean reminder, boolean muted, boolean pinned)`
    - `record Badge(String text, boolean dot, boolean muted)`
    - `record Tile(String rowId, Kind kind, String name, String whole, Picture picture, boolean unread, boolean current, String a11y, String moreA11y)`.
      `moreA11y` is the "+N" button's name if the row is cut before this tile, from
      `I18n.n("chatList.favoritesMoreA11y", size - index)`.
  - `record MenuItem(String id, String label, boolean enabled, Check check, boolean danger, boolean separatorBefore, @Nullable Ask ask, List<MenuItem> items)`,
    with `enum Check { NONE, ON, OFF }`, and
    `record Ask(String question, @Nullable String field, String initial, String confirm, String cancel, boolean danger)`.
    They are declared here for `Header`; Task 5 fills them.
  - Choice ids:
    - `view:<View>` for the filter chips
    - `account:<id>`, and `account:` for all
    - `newChat`: `Sheet(NEW_CHAT, place.network, "")`
    - `recover`: `Sheet(SETTINGS, null, "recover")`
    - `back`: leaves the server or folder
  - Row ids are the chat id, `offer:<id>` and `folder:<id>`.

- [ ] **Step 1: Write the failing core tests.**
  - `ChatListsTest`:
    - `theInboxIsTheCoresOrderWithAServerAsOneRow`: rows' ids equal `InboxRows.build(...)`'s. A server row has kind
      SERVER, its preview is "<newest channel>: <its preview>", and its badge is its unread total.
    - `eachViewHasItsTitleAndEmptyText`: ARCHIVED gives `chatList.empty.noArchived`, UNREAD gives `allRead`, a search
      for "zz" gives `noResults` with «zz», no connected account gives `noNetwork`, and FOLDERS is titled `Folders`.
      A network shown titles the list with its name.
    - `theFiltersAndAccountsAreChoices`:
      - four filter choices, the one on matching the place.
      - account choices only for a network with two accounts or more, every chat of it attributed, and no search.
    - `favoritesOnlyInTheInboxUnsearched`, and favorite folders only with no network.
    - `recoverIsOfferedOnlyWithNoAccountAndACloud`: bridge access, `useCloud(cloud)` and no account at all.
    - `anOfferIsAServerToAddAndAChannelNotJoinedIsToJoin`: an offer row comes last in the inbox. Inside a server, an
      unjoined channel has kind UNJOINED, preview `chatRow.tapToJoin`, and no badge.
    - `manyChangesInARowTellEachWindowOnce`: ten `chatsChanged` give one `onChanged` after `later.runDue(250)`.
    - `aChoiceMovesThePlace`: `choose("view:UNREAD")` and `choose("account:a2")` set the place, and
      `choose("newChat")` sets `Sheet(NEW_CHAT, place.network, "")`.
  - `ChatRowsTest`:
    - `aRowSaysYouOrTheSendersFirstName`.
    - `theBadgeIsAMentionACountOrADot`: a mention gives "@", 120 gives `Formats.badge(120)`, and a chat marked unread
      gives a dot.
    - `theAccountTagOnlyWithTwoAccountsOrMoreAndNoAccountChosen`.
    - `typingShowsWhoIsTyping`.
    - `aFolderRowSaysItsNewestAndItsCounts`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='ChatListsTest,ChatRowsTest'`. Expected: compilation fails, because `ChatList` is missing.
- [ ] **Step 3: Implement `ChatLists`, `ChatRows`, `RowTexts` and `SpaceOffers`.**
  - The Java list draws `view()`. `ChatRowCell` sets its labels from a `Row`, `FavoritesRow` from `Tile`s, and
    `SpaceChannelsView`/`FolderView` from `header` and `rows`.
  - `Spaces` keeps only what Task 4 moves.
  - Serve `chatList`, then regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing web tests** in `WebChatListUiTest`:
  - `aRowShowsWhatTheCoreDrew`: for each row of `chatList.view()`, these match the row's fields:
    - `.row[data-id]` title, stamp, preview and badge text
    - `aria-label` = `a11y`
    - `.mark.muted` etc.
    - `img` once `picture.url`'s file is loaded, and the initials before it
  - `theFiltersShowTheCoresLists`: clicking the Unread chip gives `place.view == UNREAD`, and the rows equal the
    core's.
  - `eachViewHasItsTitleAndEmptyState`: on a service with no archived chat, `#list-title` and `.empty` show the
    core's texts.
  - `favoritesShowAsTilesWithMoreForTheRest`: at a 260 px list, "+N" shows with the `moreA11y` of the first tile cut.
  - `theSearchFindsAndClears`:
    - typing gives `place.search`, and the rows are the core's.
    - the clear button empties it.
    - the new chat button opens a sheet (`place.sheet.kind == NEW_CHAT`).
  - `anEmptyInboxOffersRecoverFromTheCloud`: on an empty service with a cloud, `#recover` opens
    `Sheet(SETTINGS, null, "recover")`.
  - `aStrangersNamesAreTextEverywhere` (Review Focus 5): a chat titled `<img src=x onerror="window.bad=1">` with a
    300-character preview shows both as text. `window.bad` is undefined, and no `img` comes from them.
- [ ] **Step 5: Implement the web views.**
  - `chats.js` draws the header, search, chips, accounts, favorites and rows. "+N" is layout: how many tiles fit.
  - `row.js` draws one row as a `button`, its picture asked with `chat_media(url, 88, 88)` once visible.
  - `sheet.js` is the overlay for any place sheet, with the core's sheet drawn inside and a close button
    (`common.close`).
  - `settings.js` is the Settings sheet's frame with `settings.title`. Its pages come in phase 6.
  - One `chatList_onChanged` per page, held by `ui.js`.
- [ ] **Step 6: Run the tests until they pass.** Run `-Dtest='ChatListsTest,ChatRowsTest'`, then
  `-Pheadless-ui -Dtest='WebChatListUiTest,WebShellUiTest,FilterUiTest,FilterBarUiTest,FavoritesRowUiTest,ListRepaintUiTest,EmptyInboxRecoverUiTest,AvatarTierUiTest,GroupsUiTest,FoldersUiTest,A11yTextTest,NewChatUiTest'`.
  Run the Java ones with `-Pover-the-wire` too. Expected: PASS.
- [ ] **Step 7: Commit** `feat: the chat list is the core's drawing, in both windows`.

### Task 4: Opening from the list, and reading, are the core's

Rows: marked read on focus, pending open for 20 s, Discord servers, archive open.

**Files:**
- Create:
  - `service/ChatOpening.java`: `ChatListPane.open`, `MainView.openChat/openChatId` and the pending open, without
    drawing
  - `service/SpaceJoins.java`: `Spaces.join/add` and their waits
  - `service/Reading.java`
  - `service/ArchiveOpen.java`
- Modify:
  - `api/ChatList.java`: `open`, `openChat`
  - `ui/MainView.java`: no `pendingOpenId`, no `markRead` and no `focusChanged` marking
  - `ui/chats/{ChatListPane,Spaces,RestBar}.java`: `RestBar` stops telling `setArchiveOpen`/`chatOpened`;
    `Spaces.java` is deleted
  - `UnichatApp`: a bring or a notice opens through `list.openChat`
  - `web/ui.js`: a notice's click calls `chatList_openChat`
  - `web/views/row.js`
- Test: `service/ChatOpeningTest.java`, `service/ReadingTest.java`, `service/ArchiveOpenTest.java`, plus
  `WebChatListUiTest` additions

**Interfaces:**
- Consumes: `ChatLists`, `Toasts`, `Later`, `WindowStates.addPlaceListener/addFocusListener/present` (Tasks 1–3).
- Produces:
  - `ChatList.open(String rowId)`, for a click in the list:
    - CHAT opens it. An archived chat outside a search and outside the folders switches the view to ARCHIVED. It is
      marked read, and the core calls `archivedChatOpened` and `setOpenChat`.
    - SERVER sets `place.spaceId`, and asks `loadAllChannels` and `spaceNames` once.
    - OFFER adds it, with the toasts `spaces.adding`, then `alreadyIn` or `addFailed`.
    - UNJOINED joins it and opens it when the bridge has it. After 30 s it only says `spaces.joined`.
    - FOLDER sets `place.folderId`.
  - `ChatList.openChat(String chatId)`, from outside (a notice, a bring, a new chat's room):
    - a channel opens inside its server, with no switch to the archive.
    - an unknown id says `main.openingChat` and waits 20 s, then says `main.chatSlow` and drops it.
  - `Reading`: a window's focus gained with a chat open, a chat opened, or a message in a chat a focused window shows
    calls `svc.markRead`.
  - `ArchiveOpen`: `svc.setArchiveOpen(true)` while some present window's view is ARCHIVED, and false otherwise.

- [ ] **Step 1: Write the failing tests.**
  - `ChatOpeningTest`:
    - `aChatOpensAndIsRead`.
    - `anArchivedChatOpensInTheArchive`.
    - `inAFolderAnArchivedChatOpensWhereItIs`.
    - `aChannelFromOutsideOpensInsideItsServer`.
    - `aChatNotSyncedYetOpensWhenItArrives`.
    - `aChatThatNeverArrivesIsSaidSlowAndNeverOpensLater` (Review Focus 1): after `later.runDue(20_000)`, the toast is
      `main.chatSlow`. A `chatsChanged` bringing it afterwards leaves `place.chatId` as it was.
    - `aServerRowOpensItsChannelsAndAsksThemOnce`.
    - `aChannelToJoinOpensOnceTheBridgeHasIt`.
    - `aChannelThatTakesLongerThanThirtySecondsIsOnlySaid`.
    - `anOfferIsAddedWithItsToasts`.
    - `aFolderRowOpensTheFolder`.
  - `ReadingTest`:
    - `theChatOpenIsReadWhenItsWindowGetsTheFocus`.
    - `whatArrivesInAChatAFocusedWindowShowsIsRead`.
    - `aWindowWithoutTheFocusLeavesItUnread`.
  - `ArchiveOpenTest`:
    - `theArchiveStaysAwakeWhileAnyWindowShowsIt` (Review Focus 2): windows `a` and `b` both show ARCHIVED, then
      `a` goes to INBOX and it stays true. Then `b` is `gone`, and it is false.
    - `openingAnArchivedChatTellsTheService`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='ChatOpeningTest,ReadingTest,ArchiveOpenTest'`. Expected: compilation fails, because `ChatList.open` is missing.
- [ ] **Step 3: Implement it.**
  - The Java list calls `list.open(row.id())`, and `MainView.openChatId` calls `list.openChat`.
  - The open chat follows the place (`onPlace`), as phase 1b's window does.
  - `GroupsUiTest` stops setting `Spaces.joinWaitMs` and runs the `WindowViews`' `ManualLater`.
- [ ] **Step 4: Write the failing web tests** in `WebChatListUiTest`:
  - `theChatOpenIsReadWhenTheWindowGetsTheFocus`: with a chat open and unread, dispatching `focus` makes the core's
    `isUnread()` false.
  - `aChatNotSyncedYetOpensWhenItArrivesOrIsSaidSlow`: `chatList_openChat("new")` shows the toast
    `main.openingChat`. Adding the chat to the service opens it, and a second unknown id after `runDue(20_000)` toasts
    `main.chatSlow`.
  - `aServerOpensOnItsChannelsAndOffersJoinAndAdd`:
    - clicking a SERVER row shows `.header` with its title and back.
    - an UNJOINED row joins (`joinChat` called) and opens it once it arrives.
    - an OFFER row calls `addGroup`.
    - back returns to the inbox.
  - `theArchiveWakesWhileShownAndAnArchivedChatOpensThere`: Archived gives `setArchiveOpen(true)` on a recording
    service, and opening an archived chat found by search gives view ARCHIVED.
- [ ] **Step 5: Implement it in the web** (rows call `chatList_open`).
- [ ] **Step 6: Run the tests until they pass.** Run `-Dtest='ChatOpeningTest,ReadingTest,ArchiveOpenTest'`, then
  `-Pheadless-ui -Dtest='WebChatListUiTest,WebShellUiTest,ArchiveOpenUiTest,RestBarUiTest,NotificationOpenUiTest,GroupsUiTest,ChatClickUiTest,WindowFollowsTheCoreUiTest,TimelineReadingUiTest,KeptPlaceUiTest'`.
  Run the Java ones with `-Pover-the-wire` too. Expected: PASS.
- [ ] **Step 7: Commit** `feat: opening a chat, a server or a folder, and reading it, are the core's`.

### Task 5: Menus and the questions they ask come from the core

Rows: sheets closed by Esc or a click outside; a chat's menu; a server's menu; folders.

**Files:**
- Create: `service/ChatMenus.java` (from `ui/chats/ChatMenus` and `FolderView.offerRemoval`/its folder-row menu,
  without drawing), `service/FolderAsks.java`
- Modify:
  - `api/ChatList.java`: `menu`, `act`, and `Header.actions` filled
  - `ui/chats/ChatMenus.java`: now only `ContextMenu of(List<MenuItem>, Consumer<MenuItem> chosen)` and the `Ask`
    dialog
  - `ui/chats/{FolderDialogs,FolderView,SpaceChannelsView}.java`
  - `ui/timeline/ThreadPane.java`: the header's "⋯" is the chat's menu from the core
  - `web/views/menu.js` (new) and `web/views/row.js`
- Test: `service/ChatMenusTest.java`, `web/WebMenusUiTest.java`

**Interfaces:**
- Consumes: `ChatList`, `MenuItem`, `Ask`, `ChatOpening` (Tasks 3–4); the `Clock` given to `WindowViews.start`.
- Produces:
  - `ChatList.menu(String rowId): List<MenuItem>`. The `rowId` is a row's id, `"header"`, or (Task 9)
    `network:<N>`.
  - `CompletableFuture<Void> ChatList.act(String rowId, String itemId, String text)`:
    - It works out the menu again and fails with `IllegalStateException(I18n.t("menu.gone"))` for an item no longer
      offered or disabled.
    - A blank folder name fails with `folders.dialog.nameNeeded`.
  - Item ids (the core's, opaque to a window):
    - `read`, `unread`, `favorite`, `pin`, `mute`, `lowPriority`, `archive`, `leave`
    - `remind:1h`, `remind:3h`, `remind:tomorrow`, `remind:monday`, `remind:clear`
    - `folder:<id>`, `newFolder`, `removeFromFolder`
    - for a folder row: `rename`, `folderFavorite`, `delete`
    - for the header: `newFolder` among the folders, `markAllRead` in a server
  - New I18n keys, in both files: `menu.gone`, `folders.dialog.nameNeeded`, `web.rowMenu` ("Options for {0}" /
    "Opciones de {0}").

- [ ] **Step 1: Write the failing `ChatMenusTest`.**
  - `aChatsMenuIsInItsOrder`: the labels in order are mark read, favorite, pin, mute, remind ▸, | low priority,
    archive, folders ▸, | leave group, with `danger` on the last. A direct chat says `chatMenu.deleteChat`.
  - `theReminderTimesAreTheCoresClock`: with a fixed clock at Tue 2026-12-22 15:00 in Europe/Madrid:
    - `remind:1h` gives 16:00.
    - `remind:tomorrow` gives 23 Dec 09:00.
    - `remind:monday` gives 28 Dec 09:00.
    - `remind:clear` is there only when a reminder is set, labelled with `Formats.listStamp`.
  - `aServersMenuHasNoReadNorLeave`.
  - `aFolderTickPutsTheChatInAndOut`, and a bridge bot has no folders item (`FolderRows.canHold`).
  - `newFolderAsksItsNameAndABlankNameSaysWhy`.
  - `insideAFolderARowCanLeaveIt`.
  - `aFolderRowRenamesFavoritesAndDeletesAfterAsking`: `delete`'s `ask` has the question
    `folders.dialog.confirmDelete` and `danger`.
  - `anItemNoLongerOfferedIsRefused` (Review Focus 3): the menu drawn with `favorite`. The chat is favorited elsewhere,
    and `act(id, "favorite", "")` then fails with `menu.gone` and `setFavorite` is not called.
  - `markAllReadReadsEveryChannelOfTheServer`.
  - `aLongFolderNameIsShortenedInTheMenu`: 41 characters give 40 + "…".
- [ ] **Step 2: Run it and watch it fail.** Run `-Dtest=ChatMenusTest`. Expected: compilation fails, because `ChatList.menu` is missing.
- [ ] **Step 3: Implement it.**
  - The Java menus are built from `menu(...)`, and an item with an `ask` opens `FolderDialogs`' dialog from the
    `Ask`. The disable-while-blank binding goes, and the core's refusal shows as the dialog's error.
  - Regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing `WebMenusUiTest`.**
  - `aChatsMenuDoesWhatItSays`:
    - opened by right-click, and by the row's "⋯" button (name `web.rowMenu`).
    - its items are the core's labels in order.
    - "Favorite" calls `setFavorite(id, true)`.
    - the arrow keys and Enter choose an item.
  - `aServersMenuDoesWhatItSays`.
  - `foldersAreMadeFilledRenamedAndDeleted`:
    - New folder asks a name, and a blank one shows `folders.dialog.nameNeeded`.
    - ticking the chat into it.
    - inside the folder, "remove from this folder".
    - rename, then delete asked twice. A hostile folder name shows as text (Review Focus 5).
  - `aSheetClosesOnEscOrAClickOutside`: the NEW_CHAT sheet, a menu and an Ask each close on Esc and on a click outside.
    A place sheet calls `window_closeSheet` (`place.sheet.kind == NONE`).
- [ ] **Step 5: Implement `menu.js`.** It is a `role=menu` popup drawn from items, with submenus and checks, the Ask
  in `sheet.js`, and focus returned to the row.
- [ ] **Step 6: Run the tests until they pass.** Run `-Dtest=ChatMenusTest`, then
  `-Pheadless-ui -Dtest='WebMenusUiTest,RowMenuUiTest,FoldersUiTest,GroupsUiTest,InfoActionsUiTest,KeyboardUiTest'`,
  and the Java ones with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 7: Commit** `feat: menus and their questions come from the core, in both windows`.

### Task 6: The task bars come from the core

Row: task bars, one above the other.

**Files:**
- Create:
  - `service/TaskLines.java`: the wording of `UploadBar`, `ExploreBar`, `RestBar`, `CloakBar`, `OlderChatsBar` and
    `TaskBar.eta`, pure
  - `service/Tasks.java`: listens to each source, ticks each second while a countdown shows, and keeps a result for
    its time
- Modify:
  - `api/Bars.java`: `tasks`, `actOnTask`, `record TaskLine`
  - `service/UploadQueue.java`: `of(ChatService svc)` chooses its file, as `MainView` did
  - `ui/TaskBar.java` and the five bars: each draws its `TaskLine`
  - `ui/MainView.java`
  - `web/views/tasks.js` (new)
- Test: `service/TaskLinesTest.java`, `service/TasksTest.java`, `WebBarsUiTest` addition

**Interfaces:**
- Consumes: `Bars`, `WindowViews`, `Later`, `MenuItem` (Tasks 2, 5).
- Produces:
  - `record TaskLine(String id, String what, String detail, String count, @Nullable String chatId, String where, double done, String a11y, List<MenuItem> actions)`:
    - `id` is one of `uploads`, `exploring`, `waking`, `protection`, `olderChats`.
    - `done` is from 0 to 1, or -1 when it isn't known.
    - `actions` hold `cancel` and `close` where the bar had them.
  - `List<TaskLine> Bars.tasks()`, in the bars' order. `CompletableFuture<Void> Bars.actOnTask(String taskId, String itemId)`.
    `chatId` opens through `ChatList.openChat`.
  - Forwards (phase 3, with the forward sheet) and audio (phase 5, with `AudioPlayback`) join `tasks()` in those
    phases; until then the Java window draws them itself.

- [ ] **Step 1: Write the failing tests.**
  - `TaskLinesTest`:
    - `anUploadSaysWhereHowFarAndWhen`: each `Phase`, failed counts, the ETA in minutes and hours, and "attempt n".
    - `exploringSaysWhatItLookedAt`.
    - `wakingTheArchiveSaysNOfM`.
    - `protectionSaysItsStage`.
    - `olderChatsSayEachNetworksAnswer`.

    Each is the same text the bar showed, with the `uploadBar.*`, `exploreBar.*`, `olderChats.bar.*` and `rest.*` keys.
  - `TasksTest`:
    - `theLinesComeInTheBarsOrder`.
    - `anOlderChatsResultShowsSixSecondsThenGoes`: after `runDue(6000)` the line is gone.
    - `theArchiveSaysUpToDateForFourSeconds`.
    - `aRetryCountsDownEachSecond`: `runDue(1000)` changes `detail` and tells `onChanged`.
    - `cancelAndCloseDoWhatTheySay`: on the upload queue, `cancel` and `dismiss` are called.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='TaskLinesTest,TasksTest'`. Expected: compilation fails, because `TaskLines` is missing.
- [ ] **Step 3: Implement it.** Each Java bar keeps its look and its tests, and sets its labels from the line.
- [ ] **Step 4: Write the failing `WebBarsUiTest.theCoresTasksShowOneAboveTheOther`.**
  - With an upload queued and the archive waking, `.tasks .task` gives two items in order, each with its `what`.
  - A `progress` has `value` = `done`.
  - `cancel` calls the queue's cancel.
  - "Go to chat" opens the chat.
- [ ] **Step 5: Implement `tasks.js`.** Run `-Dtest='TaskLinesTest,TasksTest,UploadQueueTest'`, then
  `-Pheadless-ui -Dtest='WebBarsUiTest,ExploreBarUiTest,RestBarUiTest,OlderChatsBarUiTest,ArchiveOpenUiTest'`, and the
  Java ones with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: the task bars are the core's, in both windows`.

### Task 7: New chat is the core's (`newChat`)

Rows: choose a network and account, then a contact; local matches, then the bridge's search; a typed number or
username.

**Files:**
- Create:
  - `api/NewChat.java`
  - `service/NewChats.java`: one per window, reset each time the sheet opens
  - `service/ContactMatching.java`: `NewChatPane.matching/merged/normalizeIdentifier/looksLikeIdentifier`, moved with
    `NewChatSearchTest` and `NewChatIdentifierTest` as `ContactMatchingTest`
- Modify:
  - `api/WindowRoles.java` (`newChat`), `wire/CoreRoles.java` (role `newChat`, `perWindow`), `wire/RemoteCore.java`
  - `ui/chats/NewChatPane.java`: it draws `NewChatView`, with no timers and no service calls
  - `web/views/newchat.js` (new)
- Test: `service/NewChatsTest.java`, `service/ContactMatchingTest.java`, `web/WebNewChatUiTest.java`

**Interfaces:**
- Consumes: `Place.sheet` NEW_CHAT and its network, `ChatOpening.openChat`, `Toasts`, `Later` (Tasks 1–4).
- Produces:
  - `interface NewChat`:
    - `NewChatView view()`
    - `void choose(String choiceId)`: `network:<N>` or `account:<id>`
    - `void search(String text)`
    - `void pick(String rowId)`
    - `void onChanged(@Nullable Runnable l)`
  - Its records:
    - `record NewChatView(List<Choice> networks, List<Choice> accounts, boolean searchable, String searchA11y, List<ContactRow> rows, @Nullable String status, boolean busy)`
    - `record ContactRow(String id, String name, String detail, Picture picture)`. The typed identifier's row has id
      `typed:` and name `newChat.writeTo`.
  - The rules, from `NewChatPane`:
    - networks are those with a CONNECTED account and not MATRIX, the list's network first.
    - accounts are chosen when the network has two or more.
    - the search waits 300 ms before asking the bridge.
    - when an open waits, the room gets 30 s, then the core says `newChat.creatingToast` and closes the sheet.
    - once the room arrives, it opens and the sheet closes.

- [ ] **Step 1: Write the failing `NewChatsTest`.**
  - `onlyConnectedNetworksAndTheirAccountsAreOffered`.
  - `localMatchesShowAtOnceAndTheBridgesFollowAfterThePause`: right after `search("an")`, the rows are the local
    matches and `searchContacts` hasn't been called. After `runDue(300)` it is called once, and its new contacts come
    after the local ones, once each.
  - `aLateAnswerToAnOlderSearchIsDropped` (Review Focus 4): "an" is answered after "ana" was searched, and the rows
    stay "ana"'s.
  - `aTypedNumberIsOfferedLookedUpAndOpened`: "+34 600 11 22 33" gives a `typed:` row, `pick` calls
    `resolveContact(…, "+34600112233")`, then `openDm`. The room arriving sets `place.chatId` and `Sheet.NONE`.
  - `aRoomThatTakesLongerThanThirtySecondsIsOnlySaid`.
  - `aContactNotFoundIsSaid` (`newChat.notFound`).
  - `aNetworkWithoutSearchSaysSo`: Discord gives `newChat.discordHint`.
  - `noConnectedNetworkSaysConnectFirst`.
- [ ] **Step 2: Run it and watch it fail.** Run `-Dtest=NewChatsTest`. Expected: compilation fails, because `NewChat` is missing.
- [ ] **Step 3: Implement it.** Then regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing `WebNewChatUiTest`.**
  - `aNetworkAndAccountAreChosenThenAContact`: the network chips are the core's, an account chip shows with two
    accounts, and clicking a contact opens its chat.
  - `localMatchesShowAtOnceAndTheBridgesFollow`, using `ManualLater`.
  - `aTypedNumberIsLookedUpAndOpened`.

  Each checks that the search box's accessible name is `searchA11y` and that `status` is in a `role=status`.
- [ ] **Step 5: Implement `newchat.js`.** Run `-Dtest='NewChatsTest,ContactMatchingTest'`, then
  `-Pheadless-ui -Dtest='WebNewChatUiTest,NewChatUiTest'`, and `NewChatUiTest` with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: new chat is the core's, in both windows`.

### Task 8: "Load older chats" asks through the core (`loadOlder`)

Rows: a sheet per network says what will happen; it runs, and each result shows for 6 s.

**Files:**
- Create: `api/LoadOlderChats.java`, `service/OlderChatsAsks.java` (`OlderChatsSheet.lines/running` and
  `ChatListPane.olderChatsNetworks`, moved)
- Modify:
  - `api/WindowRoles.java` (`older`), `wire/CoreRoles.java` (role `loadOlder`, `perWindow`), `wire/RemoteCore.java`
  - `ui/chats/{OlderChatsSheet,OlderChatsLauncher}.java`: the sheet draws `OlderChatsView`, and the launcher only
    opens the place's sheet
  - `web/views/olderchats.js` (new)
- Test: `service/OlderChatsAsksTest.java`, `web/WebOlderChatsUiTest.java`

**Interfaces:**
- Consumes: `Place.sheet` OLDER_CHATS (its network, or null for all), `Tasks`' older-chats line (Task 6).
- Produces:
  - `interface LoadOlderChats`:
    - `OlderChatsView view(List<Network> ticked)`
    - `CompletableFuture<Void> load(List<Network> ticked)`: it runs the plans that run and closes the sheet
  - Its records:
    - `record OlderChatsView(String title, List<OlderChatsPlan> plans, String traffic, String load, String cancel, boolean loadable)`
    - `record OlderChatsPlan(Network network, String name, List<String> lines, @Nullable String tick, @Nullable String risk, String a11y)`
  - A null network asks every bridged network with an account and a step, as ⌘K did.

- [ ] **Step 1: Write the failing `OlderChatsAsksTest`.**
  - `eachPlanSaysWhatWillHappen`: the lines for WhatsApp (`everyGroup`, its pairing note), Discord (`privateChats`,
    `restarts`, `reconnectsServers`) and a wait (`olderChats.wait` in minutes).
  - `instagramRunsOnlyTicked`: Instagram alone is not `loadable` until it is in `ticked`, and its `risk` is
    `olderChats.sheet.instagramRisk`.
  - `aNetworkInItsPauseIsNotRun`.
  - `loadRunsThePlansThatRunAndClosesTheSheet`: `OlderChats.load` gets only those, and the place's sheet is NONE.
  - `withNoNetworkEveryBridgedOneWithAStepIsAsked`.
- [ ] **Step 2: Run it and watch it fail.** Run `-Dtest=OlderChatsAsksTest`. Expected: compilation fails, because `LoadOlderChats` is missing.
- [ ] **Step 3: Implement it.** Then regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing `WebOlderChatsUiTest`.**
  - `theSheetSaysWhatWillHappenPerNetwork`:
    - each plan's lines and its `a11y`.
    - Cancel has the focus.
    - Load is disabled until Instagram is ticked when it is the only one (from `view(ticked)` asked again on each
      tick).
  - `loadingRunsAndEachResultShowsForItsTime`: Load calls `load` with the ticked networks, and the task line shows
    the answer. After `runDue(6000)` it is gone.

  Both run on `DemoOlderChats`.
- [ ] **Step 5: Implement `olderchats.js`.** Run `-Dtest=OlderChatsAsksTest`, then
  `-Pheadless-ui -Dtest='WebOlderChatsUiTest,OlderChatsSheetUiTest,OlderChatsMenuUiTest,OlderChatsBarUiTest'`, and the
  Java ones with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: loading older chats asks through the core, in both windows`.

### Task 9: The rail is the core's

Rows: rail buttons, the inbox badge, network buttons, a network's menu, the gear.

**Files:**
- Create: `service/RailViews.java` (`Rail.refresh`'s rules, `setUnreadBadge`'s text, the network menu)
- Modify:
  - `api/ChatList.java`: `rail()`, `record RailView`, `record RailButton`
  - `api/WindowState.java`: `views()` and `Named` are removed, since the rail names the lists now. This breaks the
    contract: the major goes to 5.0.
  - `service/WindowStates.java`
  - `ui/chats/Rail.java`: it draws `RailView`, its menu from `menu("network:<N>")`
  - `ui/MainView.java`: the gear and add account call `choose`
  - `web/views/rail.js`, `web/ui.js` (no `window_views`)
- Test: `service/RailViewsTest.java`, `web/WebRailUiTest.java`

**Interfaces:**
- Consumes: `ChatList.choose/menu/act`, `MenuItem`, `OlderChatsAsks` (Tasks 3, 5, 8); `CloudTexts.ring/menuLines`;
  `WindowViews.useCloud`.
- Produces:
  - `record RailView(List<RailButton> places, List<RailButton> networks, RailButton addAccount, RailButton settings)`.
  - `record RailButton(String id, String label, @Nullable Network network, boolean active, long unread, String a11y, Mark mark, double ring)`:
    - `enum Mark { NONE, BROKEN, RECOVERING }`
    - `ring` is the cloud's fraction on the gear, -1 for none
    - `label` is the tooltip: name, accounts and status
  - Choice ids:
    - `rail:inbox`: `showNetwork(null, null)`
    - `view:ARCHIVED`, `view:FOLDERS`
    - `network:<N>`
    - `addAccount`: `Sheet(SETTINGS, null, "accounts")`
    - `settings`: `Sheet(SETTINGS, null, "cloud")` while files go up, else `Sheet(SETTINGS, null, "")`
  - The network menu's items:
    - `all`
    - `account:<id>` for each account, only with two or more
    - `older`: sheet OLDER_CHATS for the network, present only with a step. It is disabled and labelled
      `olderChats.menu.loading` while a run is under way.
    - `addAnother`: `Sheet(SETTINGS, n, "addAccount")`

- [ ] **Step 1: Write the failing `RailViewsTest`.**
  - `onlyNetworksInUseShowAndAClosedSessionStaysMarked`: MATRIX shows only with its own chats, a network with no
    account and no chats is absent, and a NEEDS_LOGIN network with chats is BROKEN.
  - `theWorstAccountSpeaksForTheNetwork`: NEEDS_LOGIN over ERROR over CONNECTING. The label is name + `rail.accounts`
    + status.
  - `eachNetworkCountsItsUnreadAndTheInboxAll`: the unread counts equal `UnreadCount.inboxUnread` per network, and
    `a11y` adds `rail.unread`.
  - `theActivePlaceIsMarked`: inbox, archive, folders and a network.
  - `aNetworksMenuOffersItsAccountsOlderChatsAndAnother`: with `DemoOlderChats` running, `older` is disabled with
    the loading label.
  - `theGearOpensCloudWhileFilesGoUp`.
- [ ] **Step 2: Run it and watch it fail.** Run `-Dtest=RailViewsTest`. Expected: compilation fails, because `ChatList.rail` is missing.
- [ ] **Step 3: Implement it.** Remove `views()`, raise the major to 5.0, and regenerate the contract and the uses
  lists.
- [ ] **Step 4: Write the failing `WebRailUiTest`.**
  - `theRailsPlacesShowTheirLists`: inbox, archived and folders set the place. Add account opens SETTINGS "accounts",
    and each button's name is the core's `a11y`.
  - `theInboxBadgeCountsUnreadChats`: the badge text is `Formats.badge(n)`, and a message received raises it.
  - `eachNetworkInUseHasItsButtonMarkAndCount`.
  - `aNetworksMenuOffersItsAccountsOlderChatsAndAnother`: right-click or the menu key opens it. "Load older chats…"
    opens the sheet with that network.
  - `theGearOpensSettingsOnCloudWhileFilesGoUp`: with a fake cloud uploading, the gear gives page "cloud" and its
    ring shows. Otherwise it gives "".
- [ ] **Step 5: Implement `rail.js`.** Run `-Dtest=RailViewsTest`, then
  `-Pheadless-ui -Dtest='WebRailUiTest,WebShellUiTest,RailCloudUiTest,RailBadgeTest,OlderChatsMenuUiTest,AccountsShortcutUiTest,KeyboardUiTest'`,
  and the Java ones with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: the rail is the core's, in both windows`.

### Task 10: The parity rows, the notes and the whole run

**Files:**
- Modify:
  - `docs/WEB-PARITY.md`: each of the 30 phase-2 rows gets its tests (below). The intro says that forwards and audio
    join the task bars in phases 3 and 5.
  - `docs/PROTOCOL.md`: the per-window roles `chatList`, `bars`, `newChat` and `loadOlder`; the place's new fields
    and sheets; menus and `act`.
  - `docs/ARCHITECTURE.md`:
    - `service`'s list: `WindowViews` and its parts.
    - `ui.chats` draws the core's views.
  - `src/main/java/app/unichat/ui/chats/CLAUDE.md`: what moved, and where its notes now live.
  - `service/CLAUDE.md`: a section for the list's roles with the timers above.
  - `wire/CLAUDE.md`: per-window roles beyond `window`.
  - The spec's Order item 2: built.
- Test: `ParityListTest`, plus the whole suite.

The 30 rows' tests:

| Row | Tests |
|---|---|
| Connection banner | `WebBarsUiTest.theBannerSaysWhatTheCoreSays` |
| Task bars | `WebBarsUiTest.theCoresTasksShowOneAboveTheOther` |
| Update bar | `WebBarsUiTest.anUpdateCanBeDownloadedOrDismissed` |
| Account alerts | `WebBarsUiTest.aClosedSessionIsSaidAtTheFootWithItsFix` |
| Toast | `WebBarsUiTest.aToastShowsForTheTimeTheCoreSays` |
| Preferences warning | `WebBarsUiTest.aPreferencesWarningIsShownAsAToast` |
| Marked read on focus | `WebChatListUiTest.theChatOpenIsReadWhenTheWindowGetsTheFocus` |
| Opened from a notice before it synced | `WebChatListUiTest.aChatNotSyncedYetOpensWhenItArrivesOrIsSaidSlow` |
| Sheets | `WebMenusUiTest.aSheetClosesOnEscOrAClickOutside` |
| Rail buttons | `WebRailUiTest.theRailsPlacesShowTheirLists` |
| Inbox badge | `WebRailUiTest.theInboxBadgeCountsUnreadChats` |
| One button per network | `WebRailUiTest.eachNetworkInUseHasItsButtonMarkAndCount` |
| A network's menu | `WebRailUiTest.aNetworksMenuOffersItsAccountsOlderChatsAndAnother` |
| The gear | `WebRailUiTest.theGearOpensSettingsOnCloudWhileFilesGoUp` |
| New chat, accounts, search | `WebChatListUiTest.theSearchFindsAndClears` |
| Filters | `WebChatListUiTest.theFiltersShowTheCoresLists` |
| Views | `WebChatListUiTest.eachViewHasItsTitleAndEmptyState` |
| Favorites row | `WebChatListUiTest.favoritesShowAsTilesWithMoreForTheRest` |
| Each row shows | `WebChatListUiTest.aRowShowsWhatTheCoreDrew`, `WebChatListUiTest.aStrangersNamesAreTextEverywhere` |
| Discord servers | `WebChatListUiTest.aServerOpensOnItsChannelsAndOffersJoinAndAdd` |
| Recover from cloud | `WebChatListUiTest.anEmptyInboxOffersRecoverFromTheCloud` |
| Archive open | `WebChatListUiTest.theArchiveWakesWhileShownAndAnArchivedChatOpensThere` |
| A chat's menu | `WebMenusUiTest.aChatsMenuDoesWhatItSays` |
| A server's menu | `WebMenusUiTest.aServersMenuDoesWhatItSays` |
| Folders | `WebMenusUiTest.foldersAreMadeFilledRenamedAndDeleted` |
| New chat: network, account, contact | `WebNewChatUiTest.aNetworkAndAccountAreChosenThenAContact` |
| New chat: local then the bridge | `WebNewChatUiTest.localMatchesShowAtOnceAndTheBridgesFollow` |
| New chat: a typed number | `WebNewChatUiTest.aTypedNumberIsLookedUpAndOpened` |
| Older chats: the sheet | `WebOlderChatsUiTest.theSheetSaysWhatWillHappenPerNetwork` |
| Older chats: running, results | `WebOlderChatsUiTest.loadingRunsAndEachResultShowsForItsTime` |

- [ ] **Step 1: Fill the rows** and run `./mvnw -o -q test -Dtest=ParityListTest`. Expected: PASS. Every named
  test exists.
- [ ] **Step 2: Hunt what is left.** Run `grep -rn "I18n\.\|svc\.\(set\|mark\|leave\|join\|add\)" src/main/java/app/unichat/ui/chats`.
  Every hit is either a static label (not a decision) or a phase-3-or-later area (`InfoPane`, `ChatOptions`,
  `CommandBar`). Any decision of this phase's scope still there goes to the core now.
- [ ] **Step 3: Update the docs** listed above.
- [ ] **Step 4: Run the whole suite.**
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o verify -Pheadless-ui`
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o test -Pover-the-wire`

  Expected: BUILD SUCCESS on both.
- [ ] **Step 5: Commit** `docs: the chat list at parity in the web window`.
