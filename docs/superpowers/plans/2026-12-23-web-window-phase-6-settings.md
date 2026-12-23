# Web window, phase 6: settings, the vault and the cloud included (implementation plan)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every settings page is drawn from the core, in both windows: the core describes each page as a form (groups
of typed items with their allowed values), works it out again for each window, and applies what the window sends.
The vault's and the cloud's flows become steps of those pages, kept per window in the core. The web window then does
everything the 14 phase-6 rows of `docs/WEB-PARITY.md` list.

**Architecture:**
- One role for every page, not one role per page: `api/SettingsPages` (served as `settings`, per window like `bars`)
  answers the page list, the page a window shows as a tree of `Group`s and `Item`s, and takes `set(item, value)` and
  `press(item, option)`. The window draws a generic form and knows no page.
- The pages live in a new package `service.pages`, one class per page, each drawing a `Form` that pairs every item
  with what applies it. A window's `set` or `press` is checked against the page drawn again, so a value outside an
  item's choices, an item no longer shown or a kind that takes no value is refused (as phase 2's menus do).
- Multi-screen flows (asking twice, the vault's steps, a recovery code, the web's folder picker, renaming an account) are
  per-window `Step`s in the core. A reload or another window kind comes back to the same step.
- The look the person chose (theme, accent, text size, contrast, motion, focus, spacing, compact list, language) is a
  second per-window role, `api/Appearance` (served as `look`). Both windows apply it, and `ui/settings/SyncedSettings`
  goes away: a setting arriving from the cloud reaches every window through the same `look.onChanged`.
- The Java window: `SettingsWindow` draws the core's nav and pages through one generic `PageView`, and the page
  classes in `ui/settings` and the accounts list in `ui/login` are deleted. The web window: `views/settings/frame.js`
  and `items.js`.

**Tech Stack:** Java 25, JavaFX 27 (Java window only), Preact 10 + htm 3 (vendored, no build), headless Chrome over
DevTools for the web tests, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md` (Order item 6; sections 1.3 "Settings", 1.4, 1b,
1c, 4, 6). Inventory: `docs/superpowers/specs/2026-12-21-web-window-inventory.md`, Part 1 "Settings", Part 2
"Settings" and "The core reached outside the roles". Scope: the 14 rows of `docs/WEB-PARITY.md` whose Phase is `6`.

Paths are under `src/main/java/app/unichat/` unless they start otherwise. `web/` is
`src/main/resources/app/unichat/wire/web/`. Tests are under `src/test/java/app/unichat/`.

## Shared files (phases 2 and 7 run in parallel)

Everything else this plan touches is new or lives in `ui/settings`, `ui/login` (the accounts list only), `service/pages`
or `web/views/settings`. These shared files change, and only as said:

| File | The change | At merge |
|---|---|---|
| `api/WindowRoles.java` | two components, `SettingsPages settings` and `Appearance look`, after `bars` | keep both sides' components |
| `service/WindowViews.java` | `settings(window)`, `look(window)`, `useSession(@Nullable Session)` and package-private `session()`, `steps()` | phase 2 Task 3 adds `useCloud(CloudSync)`: keep `useSession`, delete `useCloud` and read the cloud as `session().cloud()` (one way in, not two) |
| `wire/CoreRoles.java` | constants `SETTINGS = "settings"`, `LOOK = "look"`; both `perWindow` in `full` | keep both sides' lines |
| `wire/RemoteCore.java` | `windowRoles` builds the two new components | as above |
| `SessionCore.java` | `WindowViews.of(svc).useSession(this)` when the session starts; a synced setting calls `Core.updates().settingChanged()` in the core | small, separate lines |
| `UnichatApp.java` | the `settingsSynced` listener goes (the look carries it) | delete on both sides |
| `ui/MainView.java` | (a) `showSettings()` calls `SettingsWindow.show(stage, roles, this::openChatId)`; (b) the `accountsChanged` refresh of `SettingsWindow.accountsPage()` goes; (c) `showAccounts()` selects `"addAccount"`; (d) `useCloud` loses `CloudPage.use(cloud)`, and `setOnRecover` shows `Sheet(SETTINGS, null, "recover")`; (e) `settingsSynced()` goes and `LookFollower.follow(roles.look(), this::appearanceChanged)` is added in the constructor | phase 2 Task 3 rewrites (d)'s `setOnRecover` as the core's `recover` choice: keep phase 2's |
| `ui/Browser.java`, `ui/Theme.java`, `ui/Shortcuts.java` | each delegates one part to a new `support` class (`Opening`, `SystemLook`, `KeyNames`) | none expected |
| `ui/login/AccountsPane.java` | the accounts list goes (`showList`, `accountRow`, `showDisconnect`, `showRename`, `showDiscordServers`, `showRecover`, `refresh`, the missing-here and cloud-following parts). `showPicker`, `startLogin`, `startBridgeLogin`, `startBotLogin` and the wizard's `navigation` stay for phase 7 | phase 7 rewrites what stays: take phase 7's version of those methods and this plan's deletions |
| `web/ui.js` | imports `views/settings/frame.js` and `look.js`; draws the settings sheet when `place.sheet.kind === 'SETTINGS'`; follows `look_onChanged` and `settings_onChanged` | phase 2 Task 3's `views/sheet.js` and `views/settings.js` host the frame: `settings.js` renders `<SettingsFrame>` inside its sheet |
| `web/index.html` | one `<link rel="stylesheet" href="settings.css">` | none expected |
| `messages.properties`, `messages_es.properties` | new keys in one block at the end, headed `# Settings drawn by the core (phase 6)` | keep both blocks |
| Generated: `contract.json`, `web/contract.js`, `docs/protocol/uses-web.txt`, `uses-java.txt` | regenerated in each task | never merged by hand: regenerate after the merge |
| Docs: `docs/WEB-PARITY.md` (the 14 rows), `docs/PROTOCOL.md` (a section "Settings"), `docs/ARCHITECTURE.md` (`service.pages`), the spec's Order item 6 | Task 12 | keep both sides' rows and sections |

## Rulings since the plan was written
- The coordinator overruled the core-only folder picker: the Java window keeps its native folder dialog (choosing a
  folder is drawing). A `FOLDER` item takes a path from any window and the core validates it; the web window, which
  has no folder dialog, uses the core's `FolderStep` (`press(id, "browse")`).

## Global Constraints
- Every window is only a window. No page, item, rule, list, wording, validation or meaningful timer goes in `web/` or
  stays in `ui/settings`. A decision copied into the core while the Java window keeps its own is not done: the Java
  window draws the core's page (spec "Anti-goals").
- Phase 2 Tasks 1–2 are done on this branch: `WindowState.Place` with `Sheet(Kind.SETTINGS, network, page)`,
  `WindowViews`, `Toasts`, `Later`/`ManualLater`, `web/WebSteps`, `WebPage.reducedMotion`. Nothing here depends on
  phase 2's later tasks. Web tests open Settings through the core (`roles.place().showSheet(...)`), which is what the
  rail's gear does after phase 2.
- What strangers write (computers' names from the cloud account, account and Discord server names, bridges' words)
  reaches a page only as text, never through `innerHTML`. A computer's name goes through `CloudTexts.computer`
  (`VaultView.label`: one line, 64 characters).
- **Secrets never go to a window.** A `SECRET` item's `value` is always `""`. `help` says whether one is saved, and a
  saved one is removed with its own button. This covers a GIF key, Telegram's hash, the cloud's password, the vault's
  password, the recovery code typed and a PIN. Values a window sends are never logged (`Redactor`), and secrets typed
  into a step are kept as `char[]` and wiped when the step ends.
- A value a window sends is checked by the item's kind:
  - `TOGGLE`: `true` or `false`
  - `CHOICE`: one of its options' ids
  - `SLIDER`: a number within its `Range`, rounded to its step
  - `FOLDER`: an absolute path to an existing directory, taken as its real path
  - `FIELD` and `SECRET`: at most 1024 characters
  - `AREA`: at most 32768 characters
  - `TEXT`, `KEYS`, `AVATAR`, `LINK`, `PROGRESS`, `BUTTON`, `MENU`, `CODE`: take no value

  Anything else fails with `IllegalArgumentException(I18n.t("settings.refused"))` and writes nothing.
- The core's timers go through `support/Later`, and tests run them by hand (`ManualLater`). No test waits on time.
  The timers: a window's page changes coalesced at 100 ms (`onChanged`); none other is new.
- Each change to a role is followed, in the same task, by:
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract`,
    with both generated files committed (`ContractTest`)
  - `./mvnw -o -q test -Dtest=WebUsageTest -Dunichat.writeUses=true`, with `docs/protocol/uses-web.txt` and
    `uses-java.txt` committed

  Every change here is additive, so `Contract.CURRENT` keeps its major. The generic roles the settings window stops
  calling (`preferences`, `ai`, `speech`, `cloudAccounts`, …) stay served. They leave the wire in phase 9, once
  `uses-java.txt` shows no window calls them (spec section 6).
- Texts go through `I18n`. Every new key is in `messages.properties` and `messages_es.properties`, and the web gets
  every text from `texts_text` or a role's answer (`WebNoLogicTest`).
- Accessibility: every control in both windows can be reached by keyboard and has the item's `a11y` (or `label`) as
  its name. Pages are fine at 160 % text and in high contrast (`SettingsLayoutUiTest` for the Java window, every page
  of the nav).
- Java files stay under 800 lines and methods under 100. There is no copied code (CPD, 100 tokens). `ArchitectureTest`
  holds. `service.pages` uses `api`, `service`, `settings`, `model`, `support` and `codec` (the converter's tool,
  `Ffmpeg`), never `ui`, `cloud` or `matrix`: the cloud is reached only through `api.CloudSync`, `CloudAccounts`,
  `VaultControl`.
- UI tests run headless only (`-Pheadless-ui`). Nothing runs on the person's screen.
- "Run `<args>`" in a step means
  `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o -q test -Dcheckstyle.skip -Djacoco.skip=true <args> -Dsurefire.failIfNoSpecifiedTests=false`.
- Every fix found along the way gets the repo's lesson triple: a test, a Lessons line, and a `lessons.tsv` check where
  a pattern can catch it. The lessons now in `ui/settings/CLAUDE.md` move with their code to `service/CLAUDE.md`'s new
  "Settings pages" section, reworded for the core (Task 12). Each one's test moves along as well.

## Review Focus
1. **Two windows on the vault, one mid-step.** One window shows a new recovery code (or the second "are you sure")
   while the other turns the vault off. A round never redraws the first window's step. Its next press on a step that no
   longer holds is refused with `settings.vault.changed`, and the page is read again. Test: Task 9
   `VaultPagesTest.aStepInOneWindowOutlivesARoundAndAStalePressIsRefused`.
2. **A late vault read.** A `vaultView()` answer that lands after the person began a step never draws over that
   step. Only the last read asked draws. This is the lesson of `VaultPageUiTest.aLateReloadNeverDrawsOverAStepBegunSince`,
   moved to the core. Test: Task 9 `VaultPagesTest.aLateReadNeverDrawsOverAStepBegunSince`.
3. **A saved secret asked for by a window.** Every page is drawn with a GIF key, Telegram's hash and a cloud password
   saved. None of those strings appears anywhere in any page's JSON as the wire encodes it. Test: Task 4
   `SecretsNeverLeaveTest.noPageCarriesASavedSecret`, extended in Tasks 5 and 8.
4. **A window sending what the page doesn't offer**: a choice not in the options, a text size of 9, an unknown item,
   a value for a button, a folder outside the home (`../../etc`, a link out of it). Each is refused and nothing is
   written. Tests: Task 1 `FormTest.aValueOutsideWhatTheItemTakesIsRefused`, Task 5
   `FolderStepTest.nothingOutsideTheHomeIsListedOrChosen`.
5. **Hostile names**: a computer named `<img src=x onerror="window.bad=1">`, 300 characters long, right to left, and
   a Discord server or account name the same. They show as text in both windows, and the web page runs nothing.
   Tests: Task 10 `WebVaultUiTest.aComputersNameIsTextEverywhere`, Task 7
   `WebAccountsUiTest.aStrangersNamesAreText`.

---

### Task 1: The settings role and its form, in the core (`settings`)

No row yet: the role, the form, the first two pages (Notifications and Shortcuts) and their core tests.

**Files:**
- Create:
  - `api/SettingsPages.java` (role and records)
  - `service/WindowSettings.java`: implements `SettingsPages` for one window, holding its `Step`s
  - `service/pages/package-info.java`, `Book.java` (the pages in order, by id), `PageMaker.java`, `Form.java`,
    `Drawn.java`, `Context.java`, `Step.java`, `Steps.java`
  - `service/pages/NotificationsPage.java`, `service/pages/ShortcutsPage.java`
  - `support/KeyNames.java`: `ui/Shortcuts.key/zoomKeys`, moved (the keys' names on this computer: ⌘ or Ctrl)
- Modify:
  - `ui/Shortcuts.java` delegates to `KeyNames`
  - `api/WindowRoles.java`, `service/WindowViews.java`, `wire/CoreRoles.java`, `wire/RemoteCore.java` (role `settings`,
    `perWindow`)
- Test: `service/pages/FormTest.java`, `service/WindowSettingsTest.java`, `service/pages/NotificationsPageTest.java`,
  `support/KeyNamesTest.java` (`ui/ShortcutsTest`, moved, with `onlyAMacHasACommandKey`)

**Interfaces:**
- Consumes: `WindowViews`, `WindowStates`, `Toasts`, `Later` (phase 2 Tasks 1–2); `WindowState.Sheet`.
- Produces:
  - `interface SettingsPages`, served as `settings`, per window:
    - `List<Nav> nav()`: the 13 listed pages in the Java window's order (accounts, profile, appearance,
      accessibility, notifications, privacy, networks, cloud, speech, ai, gifs, shortcuts, about). The one shown is
      `current`.
    - `Page page()`: the page this window shows. It is `place.sheet.page`, or the first one for `""` or an id no
      `PageMaker` has.
    - `void show(String pageId)`: sets the window's place to `Sheet(SETTINGS, null, pageId)` and ends any step. Ids:
      the nav's, plus `recover` (Task 11) and `addAccount` (phase 7's, shown as accounts until then).
    - `void back()`: leaves the step shown (its `Step.back()`), or does nothing on a page.
    - `void set(String itemId, String value)`: applies at once, or keeps it in the step. Refused as Global
      Constraints say.
    - `CompletableFuture<String> press(String itemId, String option)`: runs a `BUTTON` (option `""`) or a `MENU`'s
      option. It answers text for the window's clipboard, `""` for none. An item not on the page drawn again, or
      disabled, fails with `settings.gone`.
    - `void onChanged(@Nullable Runnable l)`: told when this window's page would draw differently. That covers a
      value set from any window or from the cloud, a step moving on, and a job's progress. Changes are coalesced at
      100 ms through `Later`.
  - Its records:
    - `record Nav(String id, String title, boolean current)`
    - `record Page(String id, String title, String back, List<Group> groups)`: `back` is the back button's text
      (`common.back`) while a step shows, else `""`
    - `record Group(String title, String help, boolean section, List<Item> items)`: `section` is a heading over the
      groups after it (Networks' "for every network" and "per network")
    - `record Item(String id, Kind kind, String label, String help, String value, String detail, List<Option> options, Range range, boolean enabled, Tone tone, String a11y)`
    - `record Option(String id, String label, String a11y, String color)`: `color` is a `#RRGGBB` swatch, or `""`
    - `record Range(double min, double max, double step)`, with `static final Range NONE = new Range(0, 0, 0)`
    - `enum Kind { TEXT, KEYS, AVATAR, TOGGLE, CHOICE, SLIDER, FIELD, SECRET, AREA, BUTTON, MENU, LINK, PROGRESS, CODE, FOLDER }`
    - `enum Tone { PLAIN, HELP, OK, WARNING, ERROR, PRIMARY, DANGER }`
  - What each kind's fields mean (written in the role's Javadoc and in `docs/PROTOCOL.md`):
    - `TEXT`: `label` is the line, with `tone`.
    - `KEYS`: `label` is what the keys do, and `value` the keys.
    - `AVATAR`: `value` is the initials, and `detail` the colour.
    - `TOGGLE`, `CHOICE`, `SLIDER`: `value` is the current value.
    - `FIELD`, `SECRET`, `AREA`: `value` is the current text (`""` for `SECRET`), and `detail` the placeholder.
    - `LINK`: `detail` is an `https` address the window opens in the browser.
    - `PROGRESS`: `value` is a fraction from `0` to `1`, or `""` while unknown.
    - `FOLDER`: `value` is the folder chosen as it is shown, `""` for none. A window chooses a folder its own way
      and sends the path with `set`: the Java window with its native dialog, the web window through the core's
      picker (`press(id, "browse")`, a `FolderStep` that ends in the same setter). The core takes only an absolute
      path to an existing directory (its real path), whoever sends it.
    - `CODE`: `value` is a recovery code, `detail` the file name to save it as, and `options` the ids `copy`, `save` and
      `print` with their labels.
  - `interface PageMaker { String id(); String titleKey(); boolean listed(); Drawn draw(Context c); }`
  - `record Context(ChatService svc, String window, boolean desktop, WindowState place, Toasts toasts, @Nullable Session session, Later later, Clock clock, Steps steps, Runnable changed)`:
    - `desktop` is `window.equals(JavaWindowOpener.ID)`.
    - `Steps` is the window's `@Nullable Step step(String pageId)`, `void begin(String pageId, Step s)` and
      `void end(String pageId)`.
  - `interface Step { Drawn draw(Context c); default void back(Steps s, String pageId) { s.end(pageId); } default void wipe() {} }`:
    `wipe` clears the secrets it holds, when it ends.
  - `Form` is the builder every page uses. Each method adds the item and what applies it:
    - `Form(String pageId, String title)`, `group(String titleKey)`, `section(String titleKey)`
    - `toggle(String id, String label, String help, boolean on, Consumer<Boolean> apply)`
    - `choice(String id, String label, String help, List<Option> options, String chosen, Consumer<String> apply)`
    - `slider(String id, String label, String help, Range r, double now, DoubleConsumer apply)`
    - `field`, `secret`, `area`: `(String id, String label, String help, String now, String placeholder, Consumer<String> apply)`
    - `button(String id, String label, Tone tone, Supplier<CompletableFuture<String>> run)`
    - `menu(String id, String label, List<Option> options, Function<String, CompletableFuture<String>> run)`
    - `text(String label, Tone tone)`, `keys(String keys, String does)`, `link(String id, String label, String address)`,
      `progress(String id, String label, @Nullable Double fraction)`, `avatar(String initials, String color)`,
      `code(String id, String code, String fileName)`
    - `desktopOnly()`: the last item is shown off for a window that isn't the desktop one, with
      `help = I18n.t("settings.desktopOnly")` (spec section 4)
    - `Drawn done()`
  - `record Drawn(Page page, Map<String, Consumer<String>> setters, Map<String, Function<String, CompletableFuture<String>>> pressers)`
  - New I18n keys: `settings.refused`, `settings.gone`, `settings.desktopOnly` ("Only in the desktop window" / "Solo
    en la ventana de escritorio").

- [ ] **Step 1: Write the failing core tests.**
  - `FormTest`:
    - `eachKindTakesOnlyItsValues`: `set` on a toggle with `"yes"`, on a choice with an id not offered, on a slider
      with `9` (range 0.85–1.6), on a button with anything, and a field with 1025 characters each fail with
      `settings.refused`, and no setter runs.
    - `aValueOutsideWhatTheItemTakesIsRefused` (Review Focus 4): an unknown id fails with `settings.gone`.
    - `aSliderIsRoundedToItsStep`: `1.234` with step 0.05 applies `1.25`.
    - `aDesktopOnlyItemIsOffForAnotherWindow`: in a `Context` with `desktop=false` the item is disabled, its help is
      `settings.desktopOnly`, and its setter refuses.
  - `WindowSettingsTest`:
    - `theNavIsTheThirteenPagesInOrderWithTheOneShown`.
    - `showingAPageIsTheWindowsPlace`: `show("privacy")` gives `place.sheet == Sheet(SETTINGS, null, "privacy")`. A new
      `WindowSettings` for the same window draws privacy, and an unknown id draws accounts.
    - `aSetIsHeardByEveryWindowOnce`: two windows listening, `set("notifications.preview", "false")` from one,
      then `later.runDue(100)`, and each hears `onChanged` once.
    - `aPressOnAnItemNoLongerShownIsRefused`: a page drawn, then the item's condition changes, and `press` fails with
      `settings.gone`.
    - `showingAnotherPageEndsTheStepAndWipesIt`.
  - `NotificationsPageTest`:
    - `theRowsAreTheJavaWindows`: on, preview, sound, archived, close to tray, the Dock and global shortcut (Mac only,
      `Os.MAC`), downloads ring and done, with the same keys as `SettingsWindow.notificationsPage`.
    - `eachRowWritesItsPreference`: `set("notifications.ring", "false")` makes `TRAY_PROGRESS` false.
    - `trayDockAndShortcutAreTheDesktopWindowsOnly`.
  - `KeyNamesTest.onlyAMacHasACommandKey` (moved) and `KeyNamesTest.theZoomKeysAreNamedAsThisComputerNamesThem`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='FormTest,WindowSettingsTest,NotificationsPageTest,KeyNamesTest'`.
  Expected: compilation fails, because `SettingsPages` is missing.
- [ ] **Step 3: Implement it.**
  - Write `Form`, `Book`, `WindowSettings`, `NotificationsPage` and `ShortcutsPage` (the table of
    `SettingsWindow.shortcutsPage`, as `keys` items, with ⌃⌥U on a Mac).
  - Serve `settings` in `CoreRoles.full` with `WindowViews.of(svc)::settings` as `perWindow`. `RemoteCore.windowRoles`
    adds it.
  - Regenerate the contract and the uses lists.
- [ ] **Step 4: Run the tests until they pass.** Run the four tests, then `-Dtest='ContractTest,WebUsageTest,ArchitectureTest,RemoteCoreTest'`.
  Expected: PASS.
- [ ] **Step 5: Commit** `feat(core): settings pages are the core's form, served per window`.

### Task 2: Both windows draw the core's pages

Rows: Notifications, Shortcuts.

**Files:**
- Create:
  - `ui/settings/PageView.java`: draws a `Page` with `SettingsForm`'s `page`/`group`/`row`, its back button, and
    redraws on `onChanged` only while showing (`Showing.whileShowing`, the lesson in `ui/settings/CLAUDE.md`)
  - `ui/settings/ItemControls.java`: one JavaFX control per `Kind`, named by `a11y` or `label`, with Enter and Space
    on buttons
  - `web/views/settings/frame.js`: the nav (`nav.settings-nav`, buttons with `data-page` and `aria-current`), the page
    (`#settings[data-page]`), the back button (`#settings-back`), and one queue per page that sends each `set` in
    order before any `press`
  - `web/views/settings/items.js`: one component per kind, each `[data-item=<id>]`:
    - `TEXT` is a `p`. `ERROR` has `role=alert`, and `OK`/`WARNING` have `role=status`.
    - `TOGGLE` is `input[type=checkbox][role=switch]`.
    - `CHOICE` is a `role=radiogroup` of `button[data-option][aria-pressed]`, with a swatch where `color` is set.
    - `SLIDER` is `input[type=range]`, set on `change`.
    - `FIELD`, `SECRET` (`type=password`, `autocomplete=off`) and `AREA` are set on `input`.
    - `BUTTON` is `button`. `MENU` is `button[aria-haspopup=menu]` with a `role=menu` of `[data-option]`.
    - `LINK` is `a[target=_blank][rel="noopener noreferrer"]`, `PROGRESS` is `progress`, and `KEYS` is `kbd`.
    - `CODE` is Task 10's.
  - `web/settings.css`
  - `web/WebSettingsSteps.java` (test helper): `open(WebPage, CoreAlone, WindowViews, String page)`,
    `item(String id)` (its selector), `windowId(WebPage)`
- Modify:
  - `ui/settings/SettingsWindow.java`:
    - its nav is `settings.nav()`, and its centre `PageView` for pages already in the core. Not-yet-moved pages keep
      their builders until their task deletes them.
    - `select(page)` is `settings.show(page)`, and `currentPage()` is `settings.page().id()`.
    - `show(Window owner, WindowRoles roles, Consumer<String> openChatId)`
  - `ui/MainView.java` (a)
  - `web/ui.js`, `web/index.html`
- Test: `ui/settings/PageViewUiTest.java`, `web/WebSettingsUiTest.java`; `SettingsLayoutUiTest` reads its pages from
  `nav()`

**Interfaces:**
- Consumes: `SettingsPages` and its records (Task 1).
- Produces:
  - `PageView(SettingsPages settings)`: a `Node` (`.settings-page`). `ItemControls.of(Item, SettingsPages): Node`.
  - `SettingsFrame` (exported by `frame.js`), with props `{t, settings}`, where `settings` is the page drawn. Its
    `onChanged` is registered once by `ui.js`, which asks `settings_page()` and `settings_nav()` again.
  - Copying to the clipboard: a `press` answering non-empty text is copied by the window (Java: `Clipboards.copy`; web:
    `navigator.clipboard.writeText`).

- [ ] **Step 1: Write the failing Java tests.**
  - `PageViewUiTest` (headless):
    - `eachKindIsItsControlWithItsName`: a `Page` made in the test with one item of each kind (but `CODE`). Each control
      is focusable where it takes input, and its accessible text is the item's `a11y`.
    - `aToggleSetsAndAButtonPresses`: through a fake `SettingsPages` that records calls.
    - `whatAPressAnswersIsCopied`: the clipboard holds it.
    - `theBackButtonShowsOnlyInAStep`.
  - `SettingsLayoutUiTest`: every page of `nav()` at 100 % and 160 %, as now.
- [ ] **Step 2: Run them and watch them fail.** Run `-Pheadless-ui -Dtest='PageViewUiTest,SettingsLayoutUiTest'`.
  Expected: compilation fails, because `PageView` is missing.
- [ ] **Step 3: Implement `PageView`, `ItemControls` and the new `SettingsWindow`.** Delete `notificationsPage`,
  `dockRow`, `shortcutRow` and `shortcutsPage` from `SettingsWindow`. A Dock change applies through the look (Task 3).
  Until then `NotificationsPage`'s Dock setter calls nothing in `ui`, and Task 3's `LookFollower` calls `DockIcon`.
- [ ] **Step 4: Write the failing `WebSettingsUiTest`.**
  - `notificationsAreSetAndDesktopOnlyRowsSaySo`:
    - opened with `place.showSheet(Sheet(SETTINGS, null, "notifications"))`.
    - unticking "preview" makes `Core.preferences().notificationPreview()` false.
    - "close to tray" (desktop-only on every system, so CI on Linux sees it too) is disabled, and its help is
      `settings.desktopOnly`.
    - each switch is reached with Tab, and its name is the core's.
  - `theShortcutsAreTheCoresTable`: the `kbd` texts in order equal the page's items' values.
  - `theNavShowsEveryPageAndKeepsThePlace`: clicking "Privacy" gives `place.sheet.page == "privacy"`, and a reload
    shows privacy again.
- [ ] **Step 5: Implement `frame.js`, `items.js` and `settings.css`.** In `ui.js`, the sheet is drawn over the shell
  while `place.sheet.kind === 'SETTINGS'`. Its close button calls `window_closeSheet`.
- [ ] **Step 6: Run the tests until they pass.** Run `-Pheadless-ui -Dtest='PageViewUiTest,SettingsLayoutUiTest,WebSettingsUiTest,WebShellUiTest,WebNoLogicTest'`,
  and the Java ones with `-Pover-the-wire` too. Expected: PASS.
- [ ] **Step 7: Commit** `feat: both windows draw the core's settings pages`.

### Task 3: Appearance, Accessibility and the look (`look`)

Rows: Appearance, Accessibility.

**Files:**
- Create:
  - `api/Appearance.java` (role and `Look`)
  - `service/WindowLook.java`: implements it per window, and follows `Preferences.addListener`
  - `service/pages/AppearancePage.java`, `service/pages/AccessibilityPage.java`
  - `support/SystemLook.java`: `Theme.systemHighContrast/systemReducedMotion`'s probes (`reg`, `defaults`,
    `gsettings`), moved
  - `ui/settings/LookFollower.java`
  - `web/look.js`
- Modify:
  - `ui/Theme.java` delegates the probes
  - `api/WindowRoles.java`, `service/WindowViews.java`, `wire/CoreRoles.java`, `wire/RemoteCore.java` (role `look`,
    `perWindow`)
  - `ui/MainView.java` (e), `UnichatApp.java`, and `SessionCore.java` (a synced setting calls
    `Core.updates().settingChanged()`)
  - `web/ui.js`, `web/style.css` (the look's data attributes; listed shared, a few rules at its end)
- Delete: `ui/settings/AppearancePages.java`, `ui/settings/SyncedSettings.java`
- Test: `service/WindowLookTest.java`, `service/pages/AppearancePagesTest.java`, `support/SystemLookTest.java`,
  `ui/settings/LookFollowerUiTest.java`, `web/WebLookUiTest.java`; `SyncedSettingsUiTest`'s proofs move to
  `WindowLookTest`, one per setting key, keeping its "a new key needs its proof" check

**Interfaces:**
- Consumes: `Form`, `Book` (Task 1); `support/Speech`.
- Produces:
  - `interface Appearance { Look look(); void onChanged(@Nullable Consumer<Look> l); }`, served as `look`, per window.
  - `record Look(String language, Preferences.Theme theme, String accent, double textScale, Preferences.Mode highContrast, boolean systemHighContrast, boolean readableFont, boolean wideSpacing, Preferences.Mode reduceMotion, boolean systemReducedMotion, boolean strongFocus, boolean compactList, boolean networkBadges, boolean alwaysShowActions, boolean aiButtons, boolean showInDock)`.
    `language` is the code in use (`I18n.language()`), never `auto`.
  - Appearance's items:
    - `appearance.language`: `I18n.AUTO` and `I18n.available()`, named by `I18n.nativeName`. Setting it calls
      `I18n.use` in the core.
    - `appearance.theme`, and `appearance.accent`: the nine colours with their names
      (`settings.appearance.accent.<name>`).
    - `appearance.textSize`: a slider over `Preferences.MIN_FONT_SCALE`–`MAX_FONT_SCALE`, step 0.05.
    - `appearance.compact`, `appearance.badges`, `appearance.enterSends`, `appearance.suggestStickers`,
      `appearance.forwardWho`, `appearance.forwardWhere` and `appearance.forwardWhen`.
  - Accessibility's items:
    - `a11y.textSize` (the same setter as `appearance.textSize`)
    - `a11y.contrast` and `a11y.motion`: SYSTEM, ON or OFF, with help that says the system's state from `SystemLook`
    - `a11y.readableFont`, `a11y.spacing`, `a11y.focus`, `a11y.actions`, `a11y.speak`
    - `a11y.testVoice`: a button that runs `Speech.say(I18n.t("settings.a11y.testVoiceSample"))` in the core
    - the screen-reader note as `TEXT`
  - `LookFollower.follow(Appearance look, Runnable redraw)`. On each `Look` it:
    - calls `Theme.applyAll()`
    - sets `AiReplyButton.SHOWN`
    - calls `DockIcon.settingChanged()` (Mac)
    - calls `I18n.use(look.language())` when the language differs, which rebuilds the window as today
    - runs `redraw`
  - `web/look.js` `apply(look)`:
    - sets `data-theme`, `data-contrast`, `data-motion`, `data-focus`, `data-spacing`, `data-font` and `data-compact`
      on `<html>`. SYSTEM leaves the browser's media query in charge.
    - sets `--accent` and `font-size: <textScale × 100>%`.
    - reloads the page when `language` isn't `document.documentElement.lang`. The place is the core's, so it comes
      back where it was.

- [ ] **Step 1: Write the failing core tests.**
  - `AppearancePagesTest`:
    - `appearanceHasTheJavaWindowsRowsAndChoices`: the nine accents, with their names as `a11y`.
    - `aLanguageChosenIsTheCoresAtOnce`: `set("appearance.language", "en")` makes `I18n.language()` "en", and the
      next page's title is English.
    - `accessibilitySaysTheSystemsState`: with `SystemLook` faked to contrast on, the help says
      `settings.option.systemOn`.
    - `testingTheVoiceSpeaksInTheCore`: a fake `Speech` hears `settings.a11y.testVoiceSample`.
  - `WindowLookTest`:
    - `theLookIsThePreferences`.
    - `aChangeReachesEveryWindowOnce`: one `set` and one cloud `adoptPreferences` each tell every window's
      `onChanged` once after `later.runDue(100)`.
    - one test per setting key that `SyncedSettingsUiTest` listed.
  - `SystemLookTest.aProbeThatFailsSaysOff`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='AppearancePagesTest,WindowLookTest,SystemLookTest'`.
  Expected: compilation fails, because `Appearance` is missing.
- [ ] **Step 3: Implement it.** Delete `AppearancePages` and `SyncedSettings`. `MainView.settingsSynced` and
  `UnichatApp`'s `settingsSynced` listener go. Regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing UI tests.**
  - `LookFollowerUiTest.aLookAppliesTheThemeTheButtonsAndTheLanguage`.
  - `WebLookUiTest`:
    - `appearanceChangesHowTheWindowLooks`: choosing Dark sets `data-theme="DARK"`. The red swatch sets `--accent` to
      `#E5484D`. Text size 1.25 makes the root's computed font size 1.25 × the default.
    - `accessibilityOptionsApplyAndTheVoiceIsTried`: contrast On sets `data-contrast="ON"`, and strong focus sets
      `data-focus`. "Test the voice" is heard by the fake `Speech`.
    - `aNewLanguageRedrawsEveryTextInIt`: choosing English reloads, and the nav's first title is
      `settings.nav.accounts` in English.
    - `aSettingFromTheCloudChangesTheLook`: `svc.adoptPreferences` with the theme LIGHT sets `data-theme="LIGHT"`
      with no click.
- [ ] **Step 5: Implement `LookFollower` and `look.js`.**
- [ ] **Step 6: Run the tests until they pass.** Run `-Dtest='AppearancePagesTest,WindowLookTest,SystemLookTest'`,
  then `-Pheadless-ui -Dtest='LookFollowerUiTest,WebLookUiTest,SettingsLayoutUiTest,ThemeTest,ThemeSceneUiTest'`,
  and the Java ones with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 7: Commit** `feat: appearance and accessibility are the core's, and both windows follow the look`.

### Task 4: Privacy, About, Speech and GIFs

Rows: Privacy, About, Speech, GIFs.

**Files:**
- Create:
  - `service/pages/PrivacyPage.java`, `AboutPage.java`, `SpeechPage.java`, `GifsPage.java`
  - `support/Opening.java`: `ui/Browser.openFile/openFolder`'s system opening, moved; `Browser` delegates
- Modify: `ui/Browser.java`; `ui/settings/SettingsWindow.java` (the four builders go)
- Delete: `ui/settings/PrivacyPage.java`, `AboutPage.java`, `SpeechPage.java`; `SettingsWindow.gifsPage`
- Test: `service/pages/PrivacyPageTest.java`, `AboutPageTest.java`, `SpeechPageTest.java`, `GifsPageTest.java`,
  `service/pages/SecretsNeverLeaveTest.java`, `support/OpeningTest.java`, `web/WebSettingsUiTest.java` additions

**Interfaces:**
- Consumes: `Form` (Task 1); `Core.updates()`, `Core.logs()`, `Core.speech()`, `Core.gifs().providers()`,
  `support/ErrorReport`.
- Produces:
  - Privacy:
    - `privacy.readReceipts`: ALWAYS, ON_REPLY or NEVER.
    - `privacy.typing`.
    - `privacy.dataFolder` as `TEXT`.
    - `privacy.media`: 500, 1024 or 5120 MB.
    - `privacy.stickerCount`: 200, 500, 1000 or 2000. `privacy.stickerMb`: 256, 1024, 2048 or 5120.
    - `privacy.logsAfter`: 1, 7 or 30 days. Choosing deletes the older logs in the core.
    - `privacy.clearLogs`: a button. While it runs, its label is `settings.privacy.clearing`, then
      `settings.privacy.cleared`.
    - `privacy.checkUpdates`: calls `Core.updates().settingChanged()`.
    - `privacy.linkPreviews`.
  - About:
    - the text.
    - `about.check`: runs `checkNow()`. The page shows `settings.about.checking`, then the outcome line. NEWER adds
      `about.download` as a `LINK` to `release.url()`.
    - `about.openLogs`: `Opening.folder(logs)` in the core. A failure turns the label into
      `settings.about.openLogsFailed`.
    - `about.copyReport`: `press` answers `ErrorReport.of(…)` for the window's clipboard, and the label becomes
      `settings.about.copied`.
    - the risk notice and the license.
  - Speech:
    - `speech.engine`.
    - `speech.model`, with its "downloaded" or "downloads first" line.
    - `speech.language`: auto, es, en or pt.
    - `speech.command`: a `FIELD`. It is the person's own command, set through Unichat as the Java window does
      today. The generic `preferences.set` stays out of the wire (`NeverServed`).
  - GIFs: per provider, `gifs.<id>.on`, `gifs.<id>.key` (`SECRET`, with help `settings.gifs.keySaved` when one is),
    `gifs.<id>.removeKey` (a button, only while one is saved) and `gifs.<id>.getKey` (`LINK` to `keyUrl()`).
  - `Opening.folder(Path, Runnable failed)`, `Opening.file(Path, Runnable failed)`.
  - New I18n keys: `settings.privacy.clearing`, `settings.gifs.keySaved`, `settings.gifs.removeKey`.

- [ ] **Step 1: Write the failing core tests.**
  - `PrivacyPageTest`:
    - `theChoicesAreTheJavaWindowsWithTheirNames`: the media sizes read "500 MB", "1 GB" and "5 GB".
    - `choosingFewerDaysDeletesOlderLogs`: a fake `AppLogs` hears `deleteOlderThan(P1D)`.
    - `clearingSaysItIsWorkingThenDone`: a `CompletableFuture`-held fake `clearAll`.
  - `AboutPageTest`:
    - `aCheckSaysEachOutcome`: UP_TO_DATE gives `settings.about.upToDate` with `AppVersion.current()`. FAILED gives
      `settings.about.checkFailed`. NEWER gives `update.available` and the download link.
    - `theReportGoesToTheClipboard`: `press("about.copyReport", "")` answers the report's text.
    - `openingTheLogsFolderThatFailsSaysSo`: with `Opening` faked to fail.
  - `SpeechPageTest.eachRowSetsTheEngineModelLanguageAndCommand`.
  - `GifsPageTest`:
    - `eachProviderIsOnOffWithItsKeyAndPage`.
    - `aKeyTypedIsSavedAndRemoved`.
  - `SecretsNeverLeaveTest.noPageCarriesASavedSecret` (Review Focus 3): with a GIF key `gif-secret-123` saved, every
    page of `Book`, as `WireJson` encodes it, has no `gif-secret-123`. Tasks 5 and 8 add Telegram's hash and the cloud
    password.
  - `OpeningTest.aFolderThatCannotOpenSaysSo`, with `BrowserTest`'s opening cases moved; `BrowserTest` keeps the address checks (`web`).
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='PrivacyPageTest,AboutPageTest,SpeechPageTest,GifsPageTest,SecretsNeverLeaveTest,OpeningTest'`.
  Expected: compilation fails.
- [ ] **Step 3: Implement the four pages and `Opening`.** Delete the Java builders. Regenerate the contract and the
  uses lists.
- [ ] **Step 4: Write the failing web tests** in `WebSettingsUiTest`:
  - `privacyChoicesLogsAndUpdates`: choosing "1 GB" gives `mediaCacheMb() == 1024`. "Clear now" goes through its
    two labels. Turning update checks off reaches the fake `AppUpdates.settingChanged`.
  - `aboutChecksForUpdatesOpensTheLogsAndCopiesTheReport`: with `WebPage.grant("clipboard-read")` and
    `clipboard-write`, the clipboard holds the fake report. "Open the logs" reaches the fake `Opening`. A NEWER check
    shows a link whose `href` is the release's address.
  - `speechIsSetFromTheWebWindow`: the engine, the model and the command typed reach `Core.speech()` and
    `sttCommand()`.
  - `gifProvidersAreTurnedOnWithTheirKeys`: the key typed reaches `gif.<id>.key`. The field stays empty afterwards,
    with help `settings.gifs.keySaved`, and its "get a key" link is `keyUrl()`.
- [ ] **Step 5: Run the tests until they pass.** Run the core tests, then
  `-Pheadless-ui -Dtest='WebSettingsUiTest,SettingsLayoutUiTest,SpeechCommandExampleUiTest,UpdateBarUiTest'`, and the
  Java ones with `-Pover-the-wire`. Expected: PASS. `SpeechCommandExampleUiTest` becomes a `SpeechPageTest` case if
  it only checks the placeholder.
- [ ] **Step 6: Commit** `feat: privacy, about, speech and GIF settings are the core's, in both windows`.

### Task 5: Networks, with the folder step and the converter

Row: Networks.

**Files:**
- Create:
  - `service/pages/NetworksPage.java`
  - `service/pages/FolderStep.java`: the core's folder picker for a window that has none (the web), a `Step` a
    `FOLDER` item's `browse` opens; the Java window keeps its native `DirectoryChooser` and sends the path
  - `service/pages/ConverterGroup.java`: `ConverterSettings.state`, its words, and installing with progress
  - `service/pages/TelegramKeysGroup.java`: saving the keys (`TelegramKeyFormat` checks), restarting the bridge, and
    `restartFailed`'s wording. Phase 7's "Telegram keys first" uses this same group.
- Modify: `ui/settings/SettingsWindow.java`
- Delete: `ui/settings/NetworksPage.java`, `ui/settings/ConverterSettings.java`
- Test: `service/pages/NetworksPageTest.java` (with `NetworksPageTest`'s and `ConverterSettingsTest`'s cases moved),
  `FolderStepTest.java`, `TelegramKeysGroupTest.java`, `web/WebNetworksUiTest.java`; `NetworkSettingsUiTest` becomes
  core cases or goes where `WebNetworksUiTest` covers it

**Interfaces:**
- Consumes: `Form`, `Step` (Task 1); `Savings.of(svc).baseFolder/baseChosen/setBase`, `FolderMoves`' wording
  (moved into the page as `toasts.tell`), `Core.voice()`, `Core.gifConversion()`, `Core.telegramKeys()`,
  `Core.localBridges()`, `codec.Ffmpeg`, `StickerMode`.
- Produces:
  - Networks' items:
    - for every network:
      - `networks.folder` as `FOLDER` (`set` a path, or `browse` for `FolderStep`), and `networks.folder.reset`
        (only while one is chosen)
      - `networks.enhance`
      - the converter group: `converter.state` `TEXT`, `converter.install` with the size, `converter.progress` while
        installing, `converter.auto`, `converter.gifs`, `converter.gifLongest`, `converter.gifMb` and
        `converter.gifSide`
    - per network:
      - Discord: `networks.discordDays` (7, 30, 90 or never)
      - Telegram, only with the local server: `telegram.id` `FIELD`, `telegram.hash` `SECRET`, `telegram.save`, and
        a result line
      - WhatsApp: `networks.sticker.WHATSAPP` (STICKER, GIF or VIDEO)
  - `FolderStep(Path start, Consumer<Path> chosen)`:
    - It shows the folder it is in (`Folders.shown`) and `folder.up`.
    - It shows one button per sub-folder, sorted, at most 200, without hidden ones, with `folder.more` when there are
      more.
    - `folder.choose` and the back button.
    - It never lists or takes a folder outside `user.home`: paths are resolved with `toRealPath`, so a link out of the
      home is left out.
  - `TelegramKeysGroup.add(Form f, Context c, String saveLabelKey)`.
  - New I18n keys: `folder.up`, `folder.choose`, `folder.more`, `folder.title`.

- [ ] **Step 1: Write the failing core tests.**
  - `NetworksPageTest`:
    - `everyNetworkFirstThenEachByName`: the groups' titles are in order, and a section heading comes before each part.
    - `theAutoSaveFolderIsChosenThroughTheStepAndReset`: `setBase` is called with the folder chosen. "Reset" calls
      `setBase(null)`. A move that fails says `FolderMoves`' text as a toast.
    - `theConverterSaysItsStateAndInstallsWithProgress`: the five states' lines, moved from `ConverterSettingsTest`.
      An install fed 0.5 shows `progress` 0.5. A failure says `settings.networks.installFailed`.
    - `telegramShowsOnlyWithTheLocalServer`.
    - `theStickerModeIsSetPerNetwork`.
  - `FolderStepTest`:
    - `itListsTheSubfoldersSortedAndGoesUp`.
    - `nothingOutsideTheHomeIsListedOrChosen` (Review Focus 4): `up` from the home stays there. A link to `/tmp` in
      the home isn't listed. `press` on an id made up from `../../etc` fails with `settings.gone`.
  - `NetworksPageTest.aFolderSentByAWindowMustBeAnExistingDirectory`: `set("networks.folder", …)` with a relative
    path, a missing one or a file fails with `settings.refused`; an existing directory (the Java dialog's answer) is
    taken as its real path.
  - `TelegramKeysGroupTest`:
    - `aWrongIdOrHashSaysWhy`.
    - `savedKeysRestartTheBridgeAndAFailureSaysWhy`: `BridgeRefused`'s message as it is, anything else
      `settings.networks.telegramRestartFailed`.
  - `SecretsNeverLeaveTest`: add Telegram's hash.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='NetworksPageTest,FolderStepTest,TelegramKeysGroupTest,SecretsNeverLeaveTest'`.
  Expected: compilation fails.
- [ ] **Step 3: Implement them.** Delete the Java page and `ConverterSettings`. Regenerate the contract and the uses
  lists.
- [ ] **Step 4: Write the failing `WebNetworksUiTest.everyNetworkSettingWorksFromTheWebWindow`:**
  - The folder is changed through the step into a `@TempDir` under a faked home, and `baseFolder()` is that folder.
  - The enhancer, Discord's days and WhatsApp's sticker mode are set.
  - Telegram's keys are saved (a fake `TelegramApiKeys` and `LocalBridges`), and the result line shows.
  - The converter's install shows a `progress` that moves (a fake installer fed by the test).
- [ ] **Step 5: Run the tests until they pass.** Run the core tests, then
  `-Pheadless-ui -Dtest='WebNetworksUiTest,SettingsLayoutUiTest,PageViewUiTest'`, and the Java ones with
  `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: network settings, the folder picker and the converter are the core's`.

### Task 6: The AI page and what it learned

Row: AI.

**Files:**
- Create: `service/pages/AiPage.java`, `service/pages/LearnedGroup.java` (`LastLearnedBox`'s diff and its wording,
  without drawing)
- Modify: `ui/settings/SettingsWindow.java`
- Delete: `ui/settings/AiReplyPage.java`, `ui/settings/LastLearnedBox.java`
- Test: `service/pages/AiPageTest.java`, `service/pages/LearnedGroupTest.java` (with `LastLearnedUiTest`'s and
  `AutoFixSettingUiTest`'s cases moved), `web/WebAiSettingsUiTest.java`

**Interfaces:**
- Consumes: `Form`, `FolderStep` (Task 5); `Core.ai()`, `Core.style()`.
- Produces:
  - AI's items:
    - `ai.show`
    - `ai.program`: `Core.ai().programs()`, named by `programLabel`, with an installed or not-installed line
    - `ai.folder` as `FOLDER` (`browse` starts from the folder, or the home), and `ai.folder.remove`
    - `ai.voiceNotes`, `ai.learnStyle`
    - `ai.fixMode`: FixMode's values
    - `ai.keepThread`
    - `ai.readySound`: ReadyTone's values; choosing plays it in the core
    - `ai.readyVolume`: a slider from 0 to 100, step 1
    - `ai.tryIt`: `playReady()`
    - `ai.instructions` as `AREA`
    - `ai.learned` as `AREA`: `style.save` on each set
    - `ai.forget`
    - the last-learned group: its lines (`settings.ai.lastLearned.*`), with `learned.remove` and `learned.undo` where
      `LastLearnedBox` offered them
  - `ai.show` no longer sets `AiReplyButton.SHOWN` from `ui`: `Look.aiButtons` carries it (Task 3).

- [ ] **Step 1: Write the failing core tests.**
  - `AiPageTest`:
    - `eachRowSetsTheAisPreference`.
    - `theProgramSaysWhetherItIsInstalled`.
    - `theFolderIsChosenThroughTheStepAndRemoved`.
    - `aToneChosenIsPlayedAndTryItPlaysIt`: a fake `AiPreferences` counts `playReady`.
  - `LearnedGroupTest`: `LastLearnedUiTest`'s cases on the group's items (what was added, removed, undone, forgotten).
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='AiPageTest,LearnedGroupTest'`. Expected: compilation fails.
- [ ] **Step 3: Implement them.** Delete the Java page and `LastLearnedBox`. Regenerate the contract and the uses
  lists.
- [ ] **Step 4: Write the failing `WebAiSettingsUiTest.everyAiSettingWorksFromTheWebWindow`:**
  - The program, fix mode and instructions are set.
  - The folder is chosen through the step.
  - The volume slider sets 40.
  - "Try it" plays.
  - Editing what was learned saves it, and "forget" empties it.
- [ ] **Step 5: Run the tests until they pass.** Run the core tests, then
  `-Pheadless-ui -Dtest='WebAiSettingsUiTest,SettingsLayoutUiTest,AiReplyUiTest'`, and the Java ones with
  `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: the AI settings and what it learned are the core's, in both windows`.

### Task 7: Profile and the accounts list

Rows: Profile, Accounts (status, Discord servers, Telegram sync, rename, add another, disconnect). The picker and
starting a sign-in are phase 7's: "add account" and "add another" only set `Sheet(SETTINGS, n, "addAccount")`.

**Files:**
- Create:
  - `service/pages/ProfilePage.java`
  - `service/pages/AccountsPage.java`
  - `service/pages/AccountSteps.java`: rename, disconnect (asked), and Discord servers, as `Step`s
- Modify:
  - `service/WindowViews.java` (`useSession`), `SessionCore.java` (calls it)
  - `ui/login/AccountsPane.java`: the list goes, as the shared-files table says
  - `ui/settings/SettingsWindow.java`: page `addAccount` shows `AccountsPane` (`showPicker`, or `startLogin(n)` with a
    network) until phase 7. `accountsPage()` returns that pane.
  - `ui/MainView.java` (b), (c)
- Delete: `ui/login/DiscordServersPage.java`; `SettingsWindow.accountPage`
- Test: `service/pages/ProfilePageTest.java`, `AccountsPageTest.java` (with `AccountsSyncUiTest`'s and
  `AccountsPaneBridgeUiTest`'s list cases moved), `service/FakeSession.java`, `web/WebAccountsUiTest.java`

**Interfaces:**
- Consumes: `Form`, `Step` (Task 1); `service.Session` (its `logout()`, `cloud()`); `Accounts.name`, `BridgeAccess`
  (`discordGuilds`, `setDiscordGuildBridged`, `syncChats`), `svc.disconnectAccount`,
  `Preferences.setAccountAlias`; `support/Formats.color`.
- Produces:
  - `WindowViews.useSession(@Nullable Session s)`. Package-private `@Nullable Session session()`. Each window's
    settings follow the session's `cloudChanged`.
  - Profile's items: `profile.avatar` (initials, `Formats.color(userId)`), the name, the id, the server or demo line,
    and `profile.logout` (`DANGER`), which calls `session.logout()`. The windows follow `welcome.onSignedOut`, as they do
    today.
  - Accounts' items, per account not NEEDS_LOGIN:
    - `account.<id>.status` as `TEXT`, with tone OK, WARNING or ERROR
    - `account.<id>.servers` (Discord, with bridge access): opens the Discord servers step, one `TOGGLE` per guild
      (`setDiscordGuildBridged`)
    - `account.<id>.sync` (Telegram): toasts `accounts.syncing`, then `synced` or `syncFailed`
    - `account.<id>.menu`: a `MENU` with `rename`, `addAnother` and `disconnect`. Rename opens a step with
      `rename.name` and `rename.save`. Disconnect opens a step with the question, `disconnect.yes` (`DANGER`) and
      back, and toasts `accounts.disconnected` or `accounts.disconnectFailed`.
  - Then `accounts.empty` when there are none, and `accounts.add`, which sets `Sheet(SETTINGS, null, "addAccount")`.
  - Task 11 adds shared sign-ins above the list, missing-here below it, and recover beside "add".

- [ ] **Step 1: Write the failing core tests.**
  - `ProfilePageTest`:
    - `itSaysWhoAndWhere`: the demo gives `settings.profile.demo`, and a server gives `settings.profile.server` with it.
    - `loggingOutEndsTheSession`: a `FakeSession` counts `logout`.
  - `AccountsPageTest`:
    - `eachAccountHasItsStatusAndItsActions`: Discord has servers and Telegram has sync. Status words are as
      `statusPill`'s.
    - `renamingKeepsTheAliasAndABlankOneClearsIt`.
    - `disconnectingIsAskedThenToldEitherWay`.
    - `discordServersAreBridgedOrNot`.
    - `addingSetsTheSignInSheet`: `press("accounts.add", "")` gives `Sheet(SETTINGS, null, "addAccount")`, and
      `addAnother` gives that network.
    - `anAccountChangeRedrawsTheListInEveryWindow`: `accountsChanged` tells `onChanged`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='ProfilePageTest,AccountsPageTest'`. Expected: compilation fails.
- [ ] **Step 3: Implement them.** Trim `AccountsPane` and delete `DiscordServersPage`. Regenerate the contract and the
  uses lists.
- [ ] **Step 4: Write the failing web tests.**
  - `WebSettingsUiTest.theProfileSaysWhoAndLogsOut`: the avatar's initials and the name show. "Log out" brings the
    sign-in screen.
  - `WebAccountsUiTest`:
    - `eachAccountShowsItsStateAndActions`: rename through the step, Telegram's sync toast, Discord's servers
      toggled, and disconnect asked then done (a `ToldService` that records them).
    - `addingAnAccountOpensTheSignInSheet`: `place.sheet` is `Sheet(SETTINGS, null, "addAccount")`.
    - `aStrangersNamesAreText` (Review Focus 5): an account named with markup and a Discord server named
      `<img src=x onerror="window.bad=1">` show as text, and `window.bad` is undefined.
- [ ] **Step 5: Run the tests until they pass.** Run the core tests, then
  `-Pheadless-ui -Dtest='WebAccountsUiTest,WebSettingsUiTest,SettingsLayoutUiTest,AccountsShortcutUiTest,BridgeLoginUiTest,LoginCaptureUiTest'`.
  The last three keep the sign-in flows working. Run the Java ones with `-Pover-the-wire` too. Expected: PASS.
- [ ] **Step 6: Commit** `feat: the profile and the accounts list are the core's, in both windows`.

### Task 8: The cloud page

Row: Cloud.

**Files:**
- Create: `service/pages/CloudPage.java`, `service/pages/CloudConnect.java` (connecting, as a `Step` of the cloud
  page, and Task 11's first step too)
- Modify: `ui/settings/SettingsWindow.java`; `ui/MainView.java` (d)
- Delete: `ui/settings/CloudPage.java`, `ui/settings/CloudConnectForm.java`
- Test: `service/pages/CloudPageTest.java` (with `CloudPageUiTest`'s, `CloudSignInUiTest`'s and `CloudAppKeyUiTest`'s
  cases moved), `web/WebCloudUiTest.java`

**Interfaces:**
- Consumes: `Context.session().cloud()`, `Core.cloudAccounts()`, `service/CloudTexts` (`status`, `vaultLines`),
  `support/Opening.web(URI)` (new in this task, next to `folder`/`file`).
- Produces:
  - With no cloud in the session (the demo): `settings.cloud.unavailable`.
  - Not connected, `CloudConnect`'s items:
    - `cloud.service`: the `CloudService` values.
    - For pCloud and Dropbox:
      - `cloud.appKey`: a `FIELD`, shown when Unichat has no key of its own or the person gave one
      - `cloud.signIn`: the core opens the address with `Opening.web` and says `settings.cloud.inBrowser`, then
        `trying`
      - `cloud.keyPage`: a `LINK` to `keyPage(service)`, where the help says to make an app
      - a busy port says `settings.cloud.portBusy`
    - For WebDAV: `cloud.url`, `cloud.user`, `cloud.secret` (`SECRET`) and `cloud.connect`. A missing field says
      `settings.cloud.missing`, and a failure says `settings.cloud.failed`.
    - Connected: a toast `settings.cloud.connected`.
  - Connected:
    - `cloud.as` as `TEXT`, and `cloud.status` with `CloudTexts.status(s, clock.instant())`
    - `cloud.progress` while uploading
    - `cloud.syncNow` and `cloud.verifyNow`, off while a round runs
    - `cloud.disconnect` (`forget`)
    - `cloud.settings` and `cloud.media`
    - then the vault group (Tasks 9–10)
  - The core hears the cloud (`addListener`) only while some window shows `cloud` or `recover`, and stops when none
    does or the session ends. This is the `Showing.whileShowing` lesson, now the core's.

- [ ] **Step 1: Write the failing `CloudPageTest`** (a `VaultFixture` cloud and a fake `CloudAccounts`):
  - `withoutACloudItSaysSo`.
  - `connectingTriesFirstAndKeepsOnlyWhatAnswers`: a failure keeps the form and says why. Success shows the
    connected group and toasts.
  - `aBrowserSignInOpensTheAddressAndSaysItIsWaiting`: a fake `Opening.web` hears the URI. A busy port says
    `portBusy`.
  - `withoutTheAppsKeyThePersonsKeyIsAskedAndItsPageLinked`.
  - `theStatusIsTheCloudsInWords`: a round's `Activity` shows a progress fraction, and the status line equals
    `CloudTexts.status`.
  - `syncAndVerifyRunAndAreOffMeanwhile`.
  - `theCloudIsHeardOnlyWhileAWindowShowsIt`: `show("privacy")` from the last window on the cloud page removes the
    listener, and `show("cloud")` adds it again.
  - `SecretsNeverLeaveTest`: add the WebDAV password typed into the step, and the app key.
- [ ] **Step 2: Run it and watch it fail.** Run `-Dtest='CloudPageTest,SecretsNeverLeaveTest'`. Expected: compilation fails.
- [ ] **Step 3: Implement it.** Delete the Java page and form. `MainView.useCloud` no longer calls `CloudPage.use`.
  Regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing `WebCloudUiTest`.**
  - `theCloudIsConnectedFromTheWebWindow`: WebDAV with a `VaultFixture` account. The connected group shows, and the
    password field is empty.
  - `whatSyncsIsChosenAndARoundIsRun`: the toggles reach `CloudAccounts`. "Sync now" turns off while the round runs,
    and the status line follows the round.
  - `disconnectingLeavesTheAccount`.
- [ ] **Step 5: Run the tests until they pass.** Run the core tests, then
  `-Pheadless-ui -Dtest='WebCloudUiTest,SettingsLayoutUiTest,RailCloudUiTest'`, and the Java ones with
  `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: the cloud page is the core's, in both windows`.

### Task 9: The vault's states, as the core's steps

Row: Vault (create, open, decline, delete when locked, leave when missing; forget here, turn off, rename this
computer, passkey probe).

**Files:**
- Create:
  - `service/pages/VaultGroup.java`: the vault's group in the cloud page, drawn from the last `VaultView` read
  - `service/pages/VaultReads.java`: reads `vaultView()`. Only the last read asked draws, and never over a step begun
    since: a generation number, per session.
  - `service/pages/VaultSteps.java`: the open form (way and secret), ask-twice, working, failed-with-retry, rename
    this computer
- Modify: `ui/settings/SettingsWindow.java`
- Delete: `ui/settings/VaultPage.java`, `VaultOpenForm.java`, `ComputerNameRow.java`, `PasskeyProbeRow.java`
- Test: `service/pages/VaultPagesTest.java` (every case of `VaultPageUiTest` and `VaultStatesUiTest` on states,
  steps, failures and reloads, moved, on `VaultFixture`), `service/pages/VaultReadsTest.java`

**Interfaces:**
- Consumes: `CloudPage` (Task 8); `VaultControl` (`cloud.vault()`), `CloudSync.syncNow`, `Core.passkeyProbe()`,
  `CloudTexts.computer`.
- Produces, by `VaultView.state`, each as `ui/settings/CLAUDE.md` says today:
  - NONE: `vault.create`. It runs, then shows the new code (Task 10's `CodeStep`).
  - LOCKED, REMOVED, UNRECOGNIZED:
    - the why line
    - `vault.open.way` (a `CHOICE` of the ways it has), `vault.open.secret` (`SECRET`) and `vault.open.go`
    - only for LOCKED: `vault.decline`, and `vault.deleteLocked` (asked twice)
  - DECLINED: the line and `vault.openIt`, which opens the open form step.
  - MISSING: `vault.leaveMissing`, asked twice.
  - OPEN:
    - the open line, and "code not kept" when it is so
    - the ways in, with `vault.addPassword`
    - the computers, Task 10's
    - `vault.here` "This computer: <name>" with `vault.rename`, a step with `rename.name` and `rename.save`
    - `vault.changeKey`, Task 10's
    - `vault.forget`: a step with its warning when it is the only computer and the code isn't confirmed
    - `vault.turnOff`: asked twice, then a working line. A failure reads the vault again and says why, with retry and
      cancel.
  - `vault.passkey`: the probe row, where `Core.passkeyProbe()` offers it.
  - A step under way (a code on screen, a confirmation) is never redrawn by a round. A press on a step whose state no
    longer holds fails with `settings.vault.changed`, and the page reads the vault again.
  - New I18n key: `settings.vault.changed`.

- [ ] **Step 1: Move the cases into `VaultPagesTest`** as core tests on `press`/`page()`. Every case of the two UI
  tests about states, steps and reads keeps its name. These include `aLateReloadNeverDrawsOverAStepBegunSince`,
  renamed `aLateReadNeverDrawsOverAStepBegunSince` (Review Focus 2), and
  `forgettingTheOnlyComputer…`. Add:
  - `aStepInOneWindowOutlivesARoundAndAStalePressIsRefused` (Review Focus 1): two windows. "w1" opens "turn off"'s
    second question. "w2" turns the vault off. `w1`'s page still shows its question, and its "yes" fails with
    `settings.vault.changed`.
  - `aComputersNameIsOneLineOf64`: through `CloudTexts.computer`.
  - `VaultReadsTest.onlyTheLastReadAskedDraws`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='VaultPagesTest,VaultReadsTest'`. Expected: compilation fails.
- [ ] **Step 3: Implement `VaultGroup`, `VaultReads` and `VaultSteps`.** Delete the four Java classes. Regenerate the
  contract and the uses lists.
- [ ] **Step 4: Run the tests until they pass.** Run the core tests, then
  `-Pheadless-ui -Dtest='SettingsLayoutUiTest,PageViewUiTest'`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(core): the vault's states and steps are the core's`.

### Task 10: The vault's keys and codes, and the vault in both windows

Row: Vault (add a password; a new recovery code: copy, save .txt, print, check two groups; rotate the key, remove
a computer, accept a changed key).

**Files:**
- Create:
  - `service/pages/CodeStep.java`: shows a code once as `CODE`, then asks two groups back, chosen at random by the
    core (`RecoveryCheck`'s rule, through `VaultControl.codeGroups/codeMatches`), then `codeKept()`
  - `service/pages/KeyChange.java`: `KeyChangeFlow`'s steps without drawing (the computers read again, who gets the
    key, flags, accept once more, then the code and what went)
  - `service/pages/PasswordStep.java`
  - `ui/settings/CodeActions.java`: the Java window's copy, save as .txt and print, with `RecoveryCodeSheet`'s test
    hooks (`saveTo`, `printer`, `clipboard`) moved here
  - `web/views/settings/code.js`: the web's `CODE`. Copy is the clipboard. Save is an `a[download]` of a `Blob`.
    Print is `window.print()` with a print style that shows only the code.
- Modify: `ui/settings/ItemControls.java` (`CODE`), `web/views/settings/items.js`
- Delete: `ui/settings/RecoveryCodeSheet.java`, `KeyChangeFlow.java`, `VaultPasswordForm.java`
- Test: `service/pages/VaultKeysTest.java` (the code-sheet, key-change and password cases of `VaultPageUiTest`, moved),
  `ui/settings/CodeActionsUiTest.java`, `web/WebVaultUiTest.java`

**Interfaces:**
- Consumes: `VaultSteps`, `VaultReads` (Task 9).
- Produces:
  - `CodeStep(String code, String before, Random random)`:
    - first `vault.code` (`CODE`, `detail` `I18n.t("settings.vault.code.file")`) and `vault.code.next`
    - then `vault.code.group.<n>` `FIELD`s for two groups and `vault.code.check`; a mismatch says
      `settings.vault.code.wrong`
    - stopping before leaves the vault made and says the code must be kept
  - `KeyChange`:
    - `vault.computer.<machine>.remove` and `vault.changeKey` read the computers again
    - the list of who gets the key: one `TOGGLE` each, with flags `settings.vault.change.new`, `unseen` and
      `keyChanged`
    - `vault.computer.<machine>.accept`: asked once more, only before the change
    - `vault.change.go`: `rotateKey(confirmed)` or `removeAndChangeKey`, then the new code (`CodeStep`), the ways that
      went (with `vault.addAgain`) and who was refused
  - The clipboard: a window takes a code it copied off the clipboard once no `CODE` item is shown, if the clipboard
    still holds it (both windows; written in `docs/PROTOCOL.md`).

- [ ] **Step 1: Write the failing core tests.** Move the code, key-change and password cases into `VaultKeysTest`,
  keeping their names. Add `theGroupsAskedAreTheCoresAndTwoDifferent`, with a seeded `Random` giving groups 2 and 5.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest=VaultKeysTest`. Expected: compilation fails.
- [ ] **Step 3: Implement `CodeStep`, `KeyChange` and `PasswordStep`.** Delete the Java classes. Regenerate the
  contract and the uses lists.
- [ ] **Step 4: Write the failing UI tests.**
  - `CodeActionsUiTest.aCodeIsCopiedSavedPrintedAndTakenOffTheClipboardAfter`.
  - `WebVaultUiTest` (on `VaultFixture`):
    - `aVaultIsMadeItsCodeKeptAndChecked`: create, then the code shows. Copy puts it on the clipboard. Save
      downloads a file with the code (`Browser.setDownloadBehavior` into a `@TempDir`). The two groups asked are
      typed, and `codeUnconfirmed` is false. The clipboard no longer holds the code.
    - `aLockedVaultIsOpenedWithItsPasswordOrDeclined`.
    - `theKeyIsChangedWithTheComputersChosen`: a second computer is unticked and isn't offered the key.
      `rotateKey`'s `confirmed` is the ticked set.
    - `turningOffIsAskedTwice`.
    - `aComputersNameIsTextEverywhere` (Review Focus 5): a second computer named
      `<img src=x onerror="window.bad=1">`, plus 300 characters and right-to-left marks, shows as one line of at most
      64 characters, and `window.bad` is undefined.
- [ ] **Step 5: Implement `code.js` and the Java `CODE` control.**
- [ ] **Step 6: Run the tests until they pass.** Run `-Dtest='VaultKeysTest,VaultPagesTest'`, then
  `-Pheadless-ui -Dtest='WebVaultUiTest,CodeActionsUiTest,SettingsLayoutUiTest'`, and the Java ones with
  `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 7: Commit** `feat: the vault's keys and codes are the core's, and the vault works in both windows`.

### Task 11: Recover from the cloud, shared sign-ins and what's missing here

Rows: Accounts (shared sign-ins with a PIN; missing on this computer; recover from cloud).

**Files:**
- Create:
  - `service/pages/RecoverPage.java`: `RecoverPane`'s states (connect, a round, then by state), as a page, with
    `RecoverPane.offered` as `static boolean offered(ChatService svc, @Nullable Session s)`
  - `service/pages/SharedSignInsGroup.java`: `SharedSignInLines`' lines, its "sign in again" (`Sheet(SETTINGS, n,
    "addAccount")`) and X's 4-digit PIN (`pin.<network>` `SECRET`, `pin.<network>.send`)
  - `service/pages/MissingHere.java`: moved from `ui/login/MissingHere.java`, with its test; and its rows
- Modify:
  - `service/pages/AccountsPage.java`: shared sign-ins above, missing-here below, and `accounts.recover` beside "add"
    while `offered`
  - `ui/MainView.java` (d): `setOnRecover` shows `Sheet(SETTINGS, null, "recover")` and opens Settings
  - `ui/settings/SettingsWindow.java`
- Delete: `ui/settings/RecoverPane.java`, `ui/login/MissingHereList.java`, `ui/login/SharedSignInLines.java`
- Test: `service/pages/RecoverPageTest.java` (`RecoverPaneUiTest`'s cases, moved), `SharedSignInsGroupTest.java`
  (`SharedSignInLinesUiTest`'s), `MissingHereTest.java` (moved, plus `MissingHereListUiTest`'s cases),
  `web/WebAccountsUiTest.java` additions; `EmptyInboxRecoverUiTest` keeps the Java window's way in

**Interfaces:**
- Consumes: `CloudConnect`, `VaultSteps`' open form (Tasks 8–9); `CloudTexts.came/cameLine`,
  `BridgeAccess.sharedSignIns`, `Cloud.computers` (via `CloudSync.computers()`).
- Produces:
  - `recover` shows:
    - the connect step, skipped when an account is saved
    - a round, with `progress` while it runs, and why plus `recover.retry` when it fails
    - then, by the state the status says:
      - OPEN: what came by part. A part the round's `vaultNotice` says didn't open is
        `settings.recover.unopened` with tone ERROR, never ticked (the lesson). Then the shared sign-ins and the
        missing-here rows.
      - LOCKED, DECLINED, REMOVED, UNRECOGNIZED: the open form, then another round.
      - NONE: what came plain, by `cloud.settings` and `cloud.media`, and never claimed with its switch off. Then the
        sentence about sessions needing a vault, and `recover.again`.
  - It listens only while a window shows it (Task 8's rule), and never redraws over a connect step or a round it waits
    for.
  - The PIN: exactly 4 digits, or `sharedSignIn.pinWrong`, checked in the core. It is sent to the bridge and never
    kept.

- [ ] **Step 1: Write the failing core tests.** Move the cases, keeping their names, including
  `aPartOfTheVaultThatDidntOpenIsMarkedNeverTicked` and `MissingHereTest.aCookieNetworkNothingSignsInHereIsToLinkHere`.
  Add `SharedSignInsGroupTest.thePinIsFourDigitsCheckedInTheCore`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='RecoverPageTest,SharedSignInsGroupTest,MissingHereTest'`. Expected: compilation fails.
- [ ] **Step 3: Implement them.** Delete the Java classes. Regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing web tests** in `WebAccountsUiTest`:
  - `sharedSignInsSayHowTheyWentAndAskXsPin`: a failed one opens the sign-in sheet. The PIN "12a4" says
    `sharedSignIn.pinWrong`, and "1234" reaches the fake bridge.
  - `whatIsMissingHereIsListedUnderTheAccounts`.
  - `recoveringFromTheCloudConnectsRunsAndSaysWhatCame`: on `VaultFixture` with an open vault, connect, then a round.
    Every part that came is ticked, and a damaged one says it didn't open.
- [ ] **Step 5: Run the tests until they pass.** Run the core tests, then
  `-Pheadless-ui -Dtest='WebAccountsUiTest,EmptyInboxRecoverUiTest,SettingsLayoutUiTest'`, and the Java ones with
  `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: recovering from the cloud, shared sign-ins and what's missing here are the core's`.

### Task 12: The parity rows, the notes and the whole run

**Files:**
- Modify:
  - `docs/WEB-PARITY.md`: each of the 14 phase-6 rows gets its tests (below). The Accounts row says that the picker's
    test joins it in phase 7.
  - `docs/PROTOCOL.md`: a "Settings" section covering:
    - the `settings` and `look` roles
    - the item kinds and what each field means
    - `set` and `press`, and what is refused
    - secrets never sent
    - the clipboard rule for codes
    - desktop-only items
  - `docs/ARCHITECTURE.md`: `service.pages` in the table (and `codec` among what `service` may use), and `ui.settings`
    draws the core's pages.
  - `src/main/java/app/unichat/service/CLAUDE.md`: a "Settings pages" section with what moved, the rules above, and
    the `ui/settings` lessons reworded for the core.
  - `ui/settings/CLAUDE.md`: now only `SettingsWindow`, `PageView`, `ItemControls`, `CodeActions`, `LookFollower` and
    `SettingsForm`, with a pointer to the core's notes.
  - `ui/login/CLAUDE.md`: what moved, and what waits for phase 7.
  - `settings/CLAUDE.md`: a new key's proof is in `WindowLookTest`.
  - The spec's Order item 6: built.
- Test: `ParityListTest`, plus the whole suite.

The 14 rows' tests:

| Row | Tests |
|---|---|
| Accounts | `WebAccountsUiTest.eachAccountShowsItsStateAndActions`, `WebAccountsUiTest.sharedSignInsSayHowTheyWentAndAskXsPin`, `WebAccountsUiTest.whatIsMissingHereIsListedUnderTheAccounts`, `WebAccountsUiTest.recoveringFromTheCloudConnectsRunsAndSaysWhatCame` |
| Profile | `WebSettingsUiTest.theProfileSaysWhoAndLogsOut` |
| Appearance | `WebLookUiTest.appearanceChangesHowTheWindowLooks` |
| Accessibility | `WebLookUiTest.accessibilityOptionsApplyAndTheVoiceIsTried` |
| Notifications | `WebSettingsUiTest.notificationsAreSetAndDesktopOnlyRowsSaySo` |
| Privacy | `WebSettingsUiTest.privacyChoicesLogsAndUpdates` |
| Networks | `WebNetworksUiTest.everyNetworkSettingWorksFromTheWebWindow` |
| Cloud | `WebCloudUiTest.theCloudIsConnectedFromTheWebWindow`, `WebCloudUiTest.whatSyncsIsChosenAndARoundIsRun` |
| Vault | `WebVaultUiTest.aVaultIsMadeItsCodeKeptAndChecked`, `WebVaultUiTest.theKeyIsChangedWithTheComputersChosen` |
| Speech | `WebSettingsUiTest.speechIsSetFromTheWebWindow` |
| AI | `WebAiSettingsUiTest.everyAiSettingWorksFromTheWebWindow` |
| GIFs | `WebSettingsUiTest.gifProvidersAreTurnedOnWithTheirKeys` |
| Shortcuts | `WebSettingsUiTest.theShortcutsAreTheCoresTable` |
| About | `WebSettingsUiTest.aboutChecksForUpdatesOpensTheLogsAndCopiesTheReport` |

- [ ] **Step 1: Fill the rows** and run `./mvnw -o -q test -Dtest=ParityListTest`. Expected: PASS, and every named
  test exists.
- [ ] **Step 2: Hunt what is left.**
  - Run `grep -rn "Core\.\(preferences\|ai\|speech\|gifs\|cloudAccounts\|telegramKeys\|gifConversion\|voice\)()" src/main/java/app/unichat/ui/settings src/main/java/app/unichat/ui/login`.
    The only hits allowed are in `AccountsPane`'s sign-in flows, which are phase 7's.
  - Run `grep -rln "I18n" src/main/java/app/unichat/ui/settings`. Only static labels of the frame may remain (the
    window's title).
  - Any decision still there goes to the core now.
- [ ] **Step 3: Update the docs** listed above.
- [ ] **Step 4: Run the whole suite.**
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o verify -Pheadless-ui`
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o test -Pover-the-wire`

  Expected: BUILD SUCCESS on both.
- [ ] **Step 5: Review.** Run the `reviewer` and `security-reviewer` agents on the branch's diff. The security review
  covers secrets, the folder step, `Opening`, `LINK` addresses and `speech.command`. Fix every finding, each with its
  test (root `CLAUDE.md`).
- [ ] **Step 6: Commit** `docs: settings at parity in the web window`.
