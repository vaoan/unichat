# No Window At All (phase 1b) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Closing every window ends its process, and the core alone goes on as the whole Unichat. It notifies, counts, speaks and keeps the tray. Opening a window again finds the same chat, draft and place.

**Architecture:**
- Notices, the unread count and speech move from `ui/SessionAlerts` to a core class `service/Notices`. Notices reach the system through a port (`api/SystemNotices`), or a window that can show them through its `WindowState`.
- The tray, the macOS menu-bar helper, the Dock badge and speech move from `ui/desktop` to a new package `desk`. This package has no JavaFX and lives in the core's process.
- The core opens windows: if the Java window is there, it brings it forward; if not, it starts a `--window` process.
- The Java window names itself `java` and keeps its place, drafts and scroll in `WindowStates`. Closing it ends its process.
- The default launch is a core process plus a window process.

**Tech Stack:** Java 25, JavaFX 27 (window only), AWT `SystemTray`/`Taskbar` (core, `desk`), the Swift menu-bar helper (unchanged), Preact (web window).

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md`, sections 8 and 10, and Order item 1b.

## Global Constraints
- Every window is only a window. What a closed window used to do never lives in a window (spec §10).
- Only `ui` touches JavaFX (`ArchitectureTest`). `desk` uses AWT, and all AWT calls go through `EventQueue.invokeLater` (lesson in `ui/desktop/CLAUDE.md`).
- One notice per message, never two. It goes to the window that had the focus last if that window can show notices; otherwise it goes to the system (spec §8, with the Java window's notifier replaced by the core's).
- A notice is left out when a focused window shows that chat. Reading a chat clears its notices everywhere. Every window shows the same count.
- Nothing runs on the person's screen in tests: `desk` is never started in tests (`unichat.desk=false`, set by surefire), and the system side is a fake.
- Tests never wait on time (`src/test/CLAUDE.md`). Files stay under 800 lines and methods under 100.
- It must work on Windows: a child process is started with a `ProcessBuilder` argument list, never through a shell.
- Every bug fixed leaves a test, a Lessons line, and a `lessons.tsv` check where a pattern can catch it.

## Review Focus
1. **Two tray clicks in a row while no window runs.** One window process starts; the second click finds it starting or connected and only brings it forward. Test: `WindowOpenerTest.twoOpensInARowStartOneWindow`.
2. **A Java window that died without saying so (killed).** Its events end, the core counts it gone, and the next open starts a new one. Test: `WindowOpenerTest.aWindowWhoseEventsEndedIsStartedAgain`.
3. **The core ends while a window is open.** The window ends its process instead of hanging. Test: `WindowLifeUiTest.theCoreGoingEndsTheWindow`.
4. **A message for a chat open in a window that is not focused** (minimised, or another app in front). It is notified. Test: `NoticesTest.aChatOpenInAWindowWithoutTheFocusIsNotified`.
5. **A path with spaces** (`C:\Program Files\Unichat\Unichat.exe`) reaches the child process as one argument. Test: `SelfCommandTest.aPathWithSpacesStaysOneArgument`.

---

### Task 1: The core's notices (`service/Notices`)

**Files:**
- Create: `api/SystemNotices.java`, `api/Notice.java`, `service/Notices.java`, `service/NoticeTexts.java`
- Move to the core: `ui/chats/ChatFilter.inboxUnread` → `service/UnreadCount.inboxUnread(Chat)` (`ChatFilter` calls it). `ui/desktop/NotificationPolicy` → `service/NotificationPolicy`. The spoken and shown texts of `ui/A11yText.spoken` and of `Notifier.notify`/`reminder` → `service/NoticeTexts`.
- Modify: `api/WindowState.java` (`onNotice`, `onCount`, `focus` keeps who has the focus now), `service/WindowStates.java`
- Test: `src/test/java/app/unichat/service/NoticesTest.java`, `NoticeTextsTest.java`

**Interfaces:**
- Produces:
  - `record Notice(Kind kind, String chatId, String title, String body)`, with `enum Kind { MESSAGE, REMINDER, CLEAR }`.
  - `interface SystemNotices { void show(Notice n); void count(int unread); void say(String text); }`
  - `Notices(ChatService svc, WindowStates windows, SystemNotices system)`, with `start()` and `stop()`.
  - `WindowState.onNotice(@Nullable Consumer<Notice>)` and `WindowState.onCount(@Nullable Consumer<Integer>)`.
  - `WindowStates.focusedNow(): Set<String>`, `WindowStates.tellNotice(String window, Notice n): boolean` (false: nobody listens), `WindowStates.tellCount(int)`.

- [ ] **Step 1: Write `NoticesTest`.** It uses a `MockChatService`, a `WindowStates` on a temp file and a recording `SystemNotices`:
  - `aMessageWithNoWindowReachesTheSystem`: an incoming message gives `system.shown` one `MESSAGE` notice, title = chat title.
  - `aFocusedWindowShowingTheChatLeavesItOut`: window `w` focused with `open(chatId)`; nothing is shown.
  - `aChatOpenInAWindowWithoutTheFocusIsNotified` (Review Focus 4): `open(chatId)` then `focus(false)`; it is shown.
  - `theLastFocusedWindowThatCanNotifyGetsItAlone`: `w.canNotify(true)`, `focus(true)`, then `focus(false)`; `w`'s `onNotice` gets it, and the system gets nothing.
  - `anArchivedChatIsLeftOutUnlessAsked`.
  - `theCountReachesTheSystemAndEveryWindow`: two unread inbox chats → `system.count == 2` and every `onCount` listener got 2.
  - `readingAChatClearsItsNotices`: the chat's unread goes to 0 → a `CLEAR` notice reaches the system and every listening window.
  - `speechFollowsTheSetting`: with `speakMessages` on, `system.said` has `NoticeTexts.spoken(...)`; with it off, nothing.
  - `aReminderIsShownAndSpoken`.
  - `aLoggedOutSessionIsSignedOut`: `connectionChanged(LOGGED_OUT)` runs the `loggedOut` hook given to `start(Runnable loggedOut)`.

  Each test waits on the recorder (a `CompletableFuture` or `Waits`, never sleep). The count goes through `support` throttling with a gap the test sets to 0.
- [ ] **Step 2: Run it and watch it fail.** Run `./mvnw -o -q test -Dcheckstyle.skip -Djacoco.skip=true -Dtest=NoticesTest -Dsurefire.failIfNoSpecifiedTests=false`. Expected: compilation fails, because `Notices` doesn't exist.
- [ ] **Step 3: Implement it.**
  - The rules come from `SessionAlerts`, with `viewing` = some window in `focusedNow()` whose `place().chatId()` is the chat.
  - The target comes from `focusedLast` + `canNotify` → `tellNotice`. Otherwise it goes to `system.show`.
  - `focus(false)` removes the window from `focusedNow`, and `gone` removes it too.
  - Moved code keeps its tests: `ChatFilterTest` and `NotificationPolicyTest` follow the classes.
- [ ] **Step 4: Run it until it passes,** together with `ChatFilterTest,NotificationPolicyTest,WindowStatesTest`.
- [ ] **Step 5: Commit** `feat(core): notices, the count and speech are the core's`.

### Task 2: The desktop presence in the core (`desk`)

**Files:**
- Create: package `app.unichat.desk` with `package-info.java` and `CLAUDE.md`. The `ui/desktop` Lessons about AWT, the helper and macOS activation move there, and the `ui/desktop` notes point to it.
- Move to `desk`:
  - `ui/desktop/Notifier` → `desk/Tray`, without JavaFX and without `DesktopToast`. It implements `SystemNotices`.
  - `NativeBar` → `desk/NativeBar`.
  - `ui/Speaker` → `desk/Speech`.
  - `MacScreen`, `WindowsScreen*` and `ScreenMessages` → `desk`. They are screen-away facts of the core.
- Modify:
  - `Notifier.notificationsChanged` / `TRAY_PROGRESS` / `NOTIFY_DONE` callers in `ui/settings` call `desk.Tray`'s static keys through `service`. Settings keys move to `api/Preferences` if they are not there.
  - The download progress, cloud and shared-sign-in callers send their events from where the core already has them (`service`/`cloud`/`SignInTold`). Step 1 lists each caller with `grep -rn "notifier\.[a-zA-Z]*(" src/main/java`. Any caller whose source is only in `ui` moves behind a role first.
  - `ArchitectureTest`: `desk` must not depend on `ui` or on `javafx`, and `ui` must not depend on `desk`.
- Test: the old `NotifierUiTest` becomes `desk/TrayTest` (headless: it checks the AWT thread and the texts, never a tray). `ArchitectureTest`.

**Interfaces:**
- Consumes: `SystemNotices` and `Notice` (Task 1).
- Produces:
  - `desk.Desk` with `static @Nullable Desk start(WindowOpener opener, Runnable quit)`. It returns null when headless or when `unichat.desk=false`.
  - `Desk.notices(): SystemNotices`.
  - `Desk.windowShown(boolean)` (the Dock policy, fed from `WindowStates` events).
  - `Desk.close()`.
  - `WindowOpener` comes from Task 3. Here it is the interface `api/WindowOpener { void open(@Nullable String chatId); }`.

- [ ] **Step 1: Write `ArchitectureTest.deskHasNoWindowInIt`** (`desk` → no `javafx..`, no `app.unichat.ui..`) and `TrayTest` from `NotifierUiTest`'s cases, against `desk.Tray`. Run them and watch them fail (no package).
- [ ] **Step 2: Move the classes** with `git mv`. Cut the JavaFX parts. The macOS fallback card (`DesktopToast`) is not moved: in the core, a Mac without the helper shows notices only through a window that can show them. Ruling: such a Mac with no window shows no notices, and the log says so once.
- [ ] **Step 3: Run `ArchitectureTest,TrayTest`, then the static checks** `./mvnw -o verify -DskipTests -Djacoco.skip=true`. Expected: PASS and BUILD SUCCESS.
- [ ] **Step 4: Commit** `refactor: the tray, the menu-bar helper and speech are the core's (desk)`.

### Task 3: The core opens windows (`desk/WindowOpener`, `SelfCommand`)

**Files:**
- Create: `support/SelfCommand.java`, `service/JavaWindowOpener.java` (implements `api/WindowOpener`)
- Modify: `CoreMain` creates `Desk` and `Notices` with the session, and opens a window on start unless `--no-window`. `OneInstance.whenAsked` opens a window.
- Test: `support/SelfCommandTest`, `service/WindowOpenerTest`

**Interfaces:**
- Produces:
  - `SelfCommand.of(ProcessHandle.Info info, List<String> appArgs): List<String>`. For a `java` binary it keeps every argument before the main class (or before `-jar x.jar`) and the main class (or the jar), then `appArgs`. For an app launcher (`Unichat`, `Unichat.exe`) it is the launcher, then `appArgs`.
  - `JavaWindowOpener(WindowStates states, Predicate<String> listening, Supplier<Process> start)`, with `open(@Nullable String chatId)`.
  - `WindowState.onBring(@Nullable Consumer<String>)`: a connected window is brought forward, with "" for no chat.
  - `JavaWindow.ID = "java"`.

- [ ] **Step 1: Write the tests.**
  - `SelfCommandTest`:
    - `aJavaRunKeepsItsJvmArguments`: `[-Xmx1g, -cp, a.jar, app.unichat.Launcher, --core]` with app args `[--window]` gives `[java, -Xmx1g, -cp, a.jar, app.unichat.Launcher, --window]`.
    - `aJarRunKeepsTheJar`.
    - `anAppLauncherTakesOnlyTheAppArguments`.
    - `aPathWithSpacesStaysOneArgument` (Review Focus 5).
  - `WindowOpenerTest`:
    - `withNoWindowAProcessStartsAndTheChatIsItsPlace`: `states.of("java").place().chatId()` is the chat, and `start` was called once.
    - `aConnectedWindowIsBroughtForwardWithTheChat`: `onBring` gets the id, and nothing starts.
    - `twoOpensInARowStartOneWindow` (Review Focus 1): a process started and still alive counts as connected until it ends.
    - `aWindowWhoseEventsEndedIsStartedAgain` (Review Focus 2).
- [ ] **Step 2: Run the tests and watch them fail** (the classes are missing).
- [ ] **Step 3: Implement it.**
  - `listening` is `WireServer.listens(window)`, true while the window's events are open. Add `WireServer.listens(String)`.
  - The process is started with `ProcessBuilder(SelfCommand.of(ProcessHandle.current().info(), List.of("--window"))).inheritIO()` and is not waited on. The child's output goes to its own log (`AppLog`).
- [ ] **Step 4: Run the tests until they pass.**
- [ ] **Step 5: Commit** `feat(core): the core opens its window, or brings it forward`.

### Task 4: The Java window keeps its place in the core

**Files:**
- Modify:
  - `wire/WireClient` takes its window id from its creator: `RemoteCore.use(WireClient)` with `JavaWindow.ID` for `--window`, and a random id otherwise.
  - `ui/MainView`, `ui/chats/*` (the view and the search), `ui/timeline/Composer` (drafts), `ui/timeline/ThreadPane` (scroll).
  - `api/WindowState` gains `scrolledTo(String chatId, String messageId)` and `scrolled(String chatId): String` ("" for the bottom), kept in `windows.json`.
  - The one-program mode gives `MainView` `WindowStates.shared().of(JavaWindow.ID)`. A window alone gives the core's `window` role.
- Delete: `ui/timeline/Drafts.java`.
- Test: `src/test/java/app/unichat/ui/KeptPlaceUiTest.java`, and `WindowStatesTest.theScrollIsKept`.

**Interfaces:**
- Consumes: `WindowState` (phase 1, plus Task 1's and Task 3's listeners).
- Produces: `MainView(ChatService, Stage, WindowState, Runnable onLogout, Consumer<String> openLink)`. The `Notifier` parameter goes, and focus and `canNotify(false)` go through `WindowState`.

- [ ] **Step 1: Write `KeptPlaceUiTest`** (headless):
  - `aNewWindowOpensWhereTheLastOneWas`: view FAVORITES, chat X open, draft "hola" and scroll at message M in view one. Dispose the view, build a new `MainView` on the same `WindowState`, and the list is FAVORITES, X is open, the box says "hola" and M is shown.
  - `theWindowTellsTheCoreItsFocus`.
  - `WindowStatesTest.theScrollIsKept` reads it back from the file.
- [ ] **Step 2: Run the tests and watch them fail.**
- [ ] **Step 3: Implement it.** Every place change is told to `WindowState`, and the new view reads `place()`, `draft()` and `scrolled()` when it is built. `Drafts` is gone.
- [ ] **Step 4: Run `KeptPlaceUiTest,WindowStatesTest` and the UI tests of `chats` and `timeline`** with `-Pheadless-ui`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): the Java window keeps its place, drafts and scroll in the core`.

### Task 5: The app is a core plus a window process, and closing the window ends it

**Files:**
- Modify:
  - `Launcher`: with no `--core`/`--window`, and not a snapshot or test, it starts the core if none runs. It runs `SelfCommand` with `--core` as a process of its own, and then waits for `CoreWindow.coreRuns(dir)`. The deadline is 60 s, after which it says why and ends. Then it runs as `--window`.
  - `UnichatApp`:
    - Closing the window ends the window process: save the geometry, close the `RemoteCore`, then `Platform.exit()`.
    - In the one-program mode (snapshots, `-Dunichat.oneProgram=true`), the in-process core and `Desk` go on as before.
    - "Salir" in the window asks the core to quit (`api/Welcome.quit()`, served always).
    - `onBring` brings the stage forward and opens the chat. `RemoteCore.onLost` ends the window.
  - `CoreMain`: `Welcome.quit()` ends the core (`System.exit(0)` from a thread of its own, after the shutdown hooks).
- Delete: `ui/AwayRelease.java`, `ui/SessionAlerts.java`, `TrayReopen`, and their tests (`AwayReleaseUiTest`, `HiddenWindowUiTest`). Keep the cases that still apply as `WindowLifeUiTest` cases.
- Test: `src/test/java/app/unichat/ui/WindowLifeUiTest.java`, `LauncherTest`.

- [ ] **Step 1: Write the tests.**
  - `WindowLifeUiTest`:
    - `closingTheWindowEndsItsProgram`: a fake `exit` hook is called once, and the core's `WindowStates` still has the place.
    - `theCoreGoingEndsTheWindow` (Review Focus 3).
    - `aBringOpensTheChat`.
    - `quittingFromTheWindowQuitsTheCore`: the core's quit hook runs.
  - `LauncherTest`:
    - `aPlainStartStartsTheCoreThenTheWindow`: through injected `start`/`runs`.
    - `aCoreAlreadyRunningIsUsed`.
    - `aCoreThatNeverComesUpIsSaidAndEnds`: it uses a fake clock, never a real wait.
- [ ] **Step 2: Run the tests and watch them fail.**
- [ ] **Step 3: Implement it.** Remove the hide-to-tray paths, then fix every UI test that relied on `AwayRelease`.
- [ ] **Step 4: Run the full `./mvnw -o verify -Pheadless-ui`.** Expected: BUILD SUCCESS.
- [ ] **Step 5: Commit** `feat: closing the window ends it; the core alone is Unichat`.

### Task 6: The web window shows the core's notices and count

**Files:**
- Modify:
  - `web/client.js` and `web/ui.js`: the page registers `onNotice`, `onCount` and `onBring`. With a granted permission it shows `new Notification(title, {body, tag: chatId})`, and a click opens the chat. A `CLEAR` closes that tag. The count goes in the page title as the core says it.
  - `canNotify` follows `Notification.permission === "granted"`, and the page asks for permission only from a click on the core's "Show notices" text.
  - `docs/protocol/web-usage.json`.
- Test: `WebShellUiTest.aNoticeFromTheCoreIsShown`, `WebShellUiTest.theTitleCarriesTheCoresCount`.
  - Chrome is given `Browser.grantPermissions` for notifications.
  - A `window.Notification` wrapper installed in the test records the notices.

- [ ] **Step 1: Write both tests and watch them fail.**
- [ ] **Step 2: Implement it.** Run `WebShellUiTest,WebNoLogicTest,WebUsageTest` with `-Pheadless-ui`. Expected: PASS.
- [ ] **Step 3: Commit** `feat(web): the core's notices and count in the web window`.

### Task 7: The proof, the docs and the parity rows

**Files:**
- Create: `src/test/java/app/unichat/NoWindowAtAllTest.java`
- Modify:
  - `docs/ARCHITECTURE.md` (processes: the core with `desk`, and windows as processes).
  - `src/main/java/app/unichat/CLAUDE.md`, `ui/desktop/CLAUDE.md`, `desk/CLAUDE.md`.
  - `README.md` and `README.es.md` (how Unichat runs now).
  - `docs/WEB-PARITY.md`: the Notices rows of phase 1b get their tests.
  - The spec's §10: built.

- [ ] **Step 1: Write `NoWindowAtAllTest.theCoreAloneIsUnichat`.**
  - Start `CoreMain.Running` on the demo with a recording `SystemNotices`, and no window.
  - The demo delivers a message (`MockChatService.receive`): one `MESSAGE` notice and a count of at least 1 reach the system.
  - Set `of("java")` with a draft and an open chat through a `WireClient` named `java`, and close it.
  - A second `WireClient` named `java` finds the same `place().chatId()`, `draft()` and `scrolled()`.
- [ ] **Step 2: Watch it fail** (on a mutation: comment out `Notices.start`), then watch it pass.
- [ ] **Step 3: Update the docs.** `ParityListTest` must pass.
- [ ] **Step 4: Run the full `./mvnw -o verify -Pheadless-ui` and `-Pover-the-wire`.** Expected: BUILD SUCCESS on both.
- [ ] **Step 5: Commit** `test: the core alone is the whole Unichat; docs`.
