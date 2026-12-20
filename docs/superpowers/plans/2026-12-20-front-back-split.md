# Front/back split: implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Unichat's core (Matrix, chats, media files, cloud, AI, logins, the local server) and its window become two programs in one package, speaking a documented local protocol, so the window can be rewritten in another toolkit (Qt/QML is the leading candidate) and the JavaFX one can be kept or brought back at any time.

**Architecture:** Done in phases, each shippable on its own and each leaving Unichat working. Phase 1 closes the boundary inside today's program: the UI reaches the core only through `service` (interfaces and immutable records), checked by `ArchitectureTest`. Phase 2 makes everything that crosses it a snapshot (no live `Message`/`Chat` the sync thread changes). Phase 3 puts the boundary on a wire (JSON-RPC over a local WebSocket) and runs the whole UI test suite through it in one process. Phase 4 splits the processes. Phase 5 is a one-screen spike of another UI against the protocol, measured against JavaFX, and a go/no-go.

**Tech Stack:** Java 25, JavaFX 27, ArchUnit (already used by `ArchitectureTest`), Jackson (already used), the JDK's `java.net.http.WebSocket` client and a small WebSocket server (Phase 3 picks one; Jetty or the JDK `HttpServer` with an upgrade handler).

**Spec:** this document; the stack research of 2026-12-20 (summarised in Decisions).

## Decisions (recommended; confirm before Phase 3)

| # | Decision | Recommended | Why |
|---|---|---|---|
| D1 | Where the boundary lives | Two processes, one package: `unichat-core` (headless Java, today's core packages) and the window | Any toolkit can talk to a process; going back to Java is running the JavaFX window again |
| D2 | Protocol | JSON-RPC 2.0 over a WebSocket on `127.0.0.1`, a random port and a random token in `<data>/core.json` (owner-only permissions) | Every toolkit has JSON and WebSocket (Qt, Flutter, Rust, .NET); one connection carries calls and the core's events |
| D3 | The contract | `protocol/unichat.schema.json` (JSON Schema) is the source of truth; Java records are checked against it by a test; other languages generate their types from it | The contract belongs to no language |
| D4 | Data model across the boundary | Pull with events: the core says *what* changed (`messagesChanged(chatId)`), the window asks again and gets immutable snapshots | It's how the UI already works (`svc.messages(chatId)` after an event); no shared mutable objects |
| D5 | Media | The core gives local file paths (same machine); the window decodes and draws | Decoding is rendering: each toolkit does it its own way; no bytes over the socket |
| D6 | What stays in the window | Drawing, animations and their caches (`ui/media`), the tray, notifications, keyboard and accessibility, appearance settings | These are what a new toolkit replaces |
| D7 | What moves to the core | Everything else, including microphone recording and speech-to-text (they are processes and files, language-neutral) | The window stays thin |

## Global Constraints

- Every phase ships: `./mvnw verify -Pheadless-ui` green, installed app working, before the next starts.
- No behaviour change in Phases 1–2: they only move code; existing tests keep passing unchanged except for how they get their objects.
- Files under 800 lines, methods under 100; English in code; texts through `support/I18n` (CLAUDE.md).
- The core never trusts the window's input more than today's code trusts its callers; the socket is local-only and token-guarded (security review in Phase 4).
- Windows is the main target: every phase is checked on CI's Windows job.

## Review Focus

- A UI class that reaches a core package through a fully qualified name (`app.unichat.cloud.Cloud.get()`), not an import: the ratchet must read dependencies from bytecode (ArchUnit), not imports.
- A core singleton the UI reads statically (`UpdateChecker.get()`, `Cloud.get()`, `Settings.get()`): replaced by a role from `service`, never wrapped twice.
- Listener events delivered on a core thread: the UI still hops to the FX thread itself (`Platform.runLater`), as today; Phase 3's client must too.
- A role's fake for tests: each new `service` role gets a no-op `NONE` so the ~80 tests that build a `MainView` don't change.
- Snapshots that grow stale: in Phase 2 a test proves the UI redraws from a new snapshot after an event, never from the old object.

---

## Phase 1: the UI reaches the core only through `service`

Today `ui` (209 files) imports 13 core packages directly besides `service`: `cloud` (Cloud ×11, VaultView, CloudAccount…), `assist` (AiSettings, WritingStyle, ReplyWriter…), `login` (SessionCookies, CookieLogin, BridgeLogin…), `autosave` (AutoSave, SavedText, SaveFolders…), `stt` (Transcripts…), `voice` (VoiceRecorder…), `gif` (GifProviders, GifSearch…), `update` (UpdateChecker, Release), `server` (TelegramKeys, LocalServer, LogFiles), `video` (WebmStickers, VideoTranscoder, Ffmpeg, GifVideos), `cloak` (CloakJob…), `matrix` (MatrixLogin, in `LoginView`), `bridge` (SessionFields), plus `settings.Settings` in 33 files.

The pattern, the same for each package: `service` declares a small role interface and the records it needs (no core types in its signatures); an adapter in the root package (`app.unichat`, which may use everything) implements it over the core class; `service/Core` holds the roles the root set at startup (`Core.roles()`), with a `NONE` for each one so tests don't change; the UI calls the role. The core packages stay unaware of `service` (their `ArchitectureTest` rules already forbid it).

`gif`'s `GifFrames` and `video`'s `GifVideos`/`WebmStickers` are frame decoding: they move under `ui/media` instead (D5/D6) when their task comes.

### Task 1: the ratchet

**Files:**
- Modify: `src/test/java/app/unichat/ArchitectureTest.java`
- Create: `src/test/resources/app/unichat/ui-reaches.txt`

**Interfaces:**
- Produces: `ui-reaches.txt`, one line per reach, `<ui class> -> <core class>` (top-level classes, sorted), today's reaches frozen. Core classes are those outside `ui`, `service`, `model`, `support` and the root.

- [ ] **Step 1: Write the test** `ArchitectureTest.theUiReachesTheCoreOnlyThroughTheServiceOrItsListedDebt`: with ArchUnit, collect every dependency from a class in `..ui..` to a class in a core package (bytecode, so fully qualified names count), map both ends to their top-level class, and assert the set equals the file's lines. On a difference, fail listing the new reaches ("a new reach of the UI into the core: go through a service role") and the stale ones ("gone: take it off ui-reaches.txt").
- [ ] **Step 2: Run it with an empty file:** `./mvnw -q test -Dtest=ArchitectureTest` fails listing today's reaches.
- [ ] **Step 3: Fill `ui-reaches.txt` with that list** and run again: passes.
- [ ] **Step 4: Prove both directions:** add a fake line → fails as stale; remove a real one → fails as new. Restore.
- [ ] **Step 5: Document** the ratchet and the role pattern in `docs/ARCHITECTURE.md` ("The boundary") and commit: `test(architecture): the UI's reaches into the core are listed and can only shrink`.

### Task 2: the first role, updates (the pattern end to end)

**Files:**
- Create: `src/main/java/app/unichat/service/AppUpdates.java`, `src/main/java/app/unichat/service/Core.java`, `src/main/java/app/unichat/UpdatesAdapter.java`
- Modify: `src/main/java/app/unichat/ui/UpdateBar.java`, `ui/MainView.java:151`, `ui/settings/AboutPage.java:59-65`, `ui/settings/PrivacyPage.java:40`, `ui/settings/SyncedSettings.java:26`, `UnichatApp.java:179`, `SnapshotRun.java` (sets the roles too), `src/test/resources/app/unichat/ui-reaches.txt`
- Test: `src/test/java/app/unichat/UpdatesAdapterTest.java`, `src/test/java/app/unichat/ui/UpdateBarUiTest.java`

**Interfaces:**
- Produces, in `service`:
  - `public interface AppUpdates` with `@Nullable AppRelease pending()`, `void dismiss(AppRelease r)`, `CompletableFuture<UpdateCheck> checkNow()`, `void settingChanged()`, `void addListener(Consumer<@Nullable AppRelease> l)`, `void removeListener(Consumer<@Nullable AppRelease> l)`, and `AppUpdates NONE` (nothing pending, `checkNow` gives `UP_TO_DATE`).
  - `public record AppRelease(String version, String url)` with `String shown()` as `update.Release.shown()` has it; `public record UpdateCheck(Outcome outcome, @Nullable AppRelease release)` with `enum Outcome { UP_TO_DATE, NEWER, FAILED }`.
  - `public final class Core` with `static CoreRoles roles()`, `static void use(CoreRoles r)`; `public record CoreRoles(AppUpdates updates)` with `static CoreRoles none()`. Later tasks add one component each.
- Produces, in the root: `final class UpdatesAdapter implements AppUpdates` over `UpdateChecker`, converting `Release` ↔ `AppRelease` (same listener object added once: keep a map from the UI's listener to the wrapped one so `removeListener` works).

- [ ] **Step 1: Failing test** `UpdatesAdapterTest.aReleaseTheCheckerFindsReachesTheUiAsAnAppRelease`: an `UpdateChecker` test double with a pending `Release("1.5.0", "https://…")` → `adapter.pending()` equals `new AppRelease("1.5.0", "https://…")`; a listener added then removed is never called after removal; `dismiss` passes the same version through.
- [ ] **Step 2: Run, see it fail** (`./mvnw -q test -Dtest=UpdatesAdapterTest`: class missing).
- [ ] **Step 3: Write the role, the records, `Core`, `CoreRoles` and the adapter.** If `UpdateChecker` has no seam for a test double, add a package-visible constructor taking what it fetches (as its existing tests do).
- [ ] **Step 4: Failing UI test** `UpdateBarUiTest.aPendingReleaseFromTheRoleShowsAndDismissingItAsksTheRole`: `Core.use(new CoreRoles(fake))` with a fake `AppUpdates` holding a pending release; `MainView` shows the update bar with `shown()`; pressing its dismiss calls `fake.dismiss`. `@AfterEach` sets `CoreRoles.none()`.
- [ ] **Step 5: Move the UI onto the role:** `UpdateBar(AppUpdates, Consumer<String>)`, `MainView` builds it with `Core.roles().updates()`, the settings pages call the same; `UnichatApp`/`SnapshotRun` call `Core.use(new CoreRoles(new UpdatesAdapter(UpdateChecker.get())))` before building any view, and `UnichatApp` calls `start()` on the checker as before.
- [ ] **Step 6: Remove the update lines from `ui-reaches.txt`;** `./mvnw -q test -Dtest='ArchitectureTest,UpdatesAdapterTest,UpdateCheckerUnseenTest'` and `./mvnw -q test -Pheadless-ui -Dtest=UpdateBarUiTest -Dsurefire.failIfNoSpecifiedTests=false` pass.
- [ ] **Step 7: Full check and commit:** `./mvnw verify -Pheadless-ui` green; `refactor(ui): the update check reaches the UI through service.AppUpdates`.

### Tasks 3–14: one role per package, same pattern

Each gets its own short plan (signatures read from the UI's real calls) before it starts, in this order (smallest and least coupled first, so the pattern settles before the big ones). Each ends with its lines gone from `ui-reaches.txt` and `verify -Pheadless-ui` green.

| Task | Package → role | UI files that change |
|---|---|---|
| 3 | `cloak` → `ImageProtection` | `timeline/CloakBar`, `CloakSend` |
| 4 | `server` → `LocalServerControl` (logs, Telegram keys, restart) | `settings/NetworksPage`, `PrivacyPage`, `login/AccountsPane`, `TelegramKeysForm`, `LoginView` |
| 5 | `gif` search → `GifSearch` role; `GifFrames`/`GifFiles` move to `ui/media` | `emoji/GifGrid`, `settings/SettingsWindow`, `media/AnimatedImage` |
| 6 | `video` → conversions role (`VideoConversions`); `GifVideos`/`WebmStickers` decoding moves to `ui/media` | `settings/ConverterSettings`, `media/VideoViewer` |
| 7 | `stt` → `Transcription` | `settings/SpeechPage`, `timeline/ThreadPane`, `MessageActionsUi`, `MessageRowView`, `ComposerAi`, `media/AudioPlayback`, `MessageMedia` |
| 8 | `voice` → `VoiceNotes` (record, stop, cancel; the core holds the microphone) | `timeline/Composer`, `VoiceBar`, `VoiceRecording`, `settings/NetworksPage` |
| 9 | `autosave` → `Saving` | `chats/ChatOptions`, `ExploreBar`, `timeline/ThreadRows`, `MessageActions(Ui)`, `SavedTextSheet`, `KeptTexts`, `KeptRowView`, `media/MediaSaver` |
| 10 | `assist` → `Assistant` | `settings/AiReplyPage`, `LastLearnedBox`, `SyncedSettings`, `timeline/Correction`, `SendQueue`, `ComposerAi`, `AiReplyButton`, `MessageFixer` |
| 11 | `login` + `bridge` → `Logins` | `login/*` |
| 12 | `matrix` in `LoginView` → `SignIn` (signing in creates the service) | `login/LoginView` |
| 13 | `cloud` → `CloudSync` (+ `Vault`) | `CloudShown`, `settings/Cloud*`, `Vault*`, `RecoverPane`, `KeyChangeFlow`, `RecoveryCodeSheet` |
| 14 | `settings.Settings` → `Preferences` role for core settings; appearance settings stay a window-side store | 33 files |

**Phase 1 exit:** `ui-reaches.txt` is empty and deleted; the ratchet becomes the rule "the UI depends only on `service`, `model`, `support` and itself".

## Phase 2: snapshots across the boundary (outline; planned in detail at Phase 1's end)

`Chat` and `Message` are mutable and changed by the sync thread while the UI holds them. Exit: everything `service` returns is a record or an immutable copy; the UI keeps ids and asks again after an event; `model` objects the core mutates are never handed out. Measured first: how often the UI relies on a live object updating under it (each such place gets a test before it changes).

## Phase 3: the boundary on a wire, one process (outline)

`protocol/unichat.schema.json` written from the `service` roles; a Java codec; `CoreServer` (the core side, serving every role) and `RemoteRoles` (the window side, implementing every role over the socket); a test profile `-Pover-the-wire` that runs the whole headless UI suite with the window talking to the core through the loopback socket in one JVM. Exit: that profile green on CI's three systems; a schema test proving the Java records and the schema agree.

## Phase 4: two processes, one package (outline)

`unichat-core` main (headless) and the window main; the window starts the core, or connects to the running one (`OneInstance` already guards the data folder); `Recovery` and the tray stay with the window, `Supervisor` with the core; jpackage ships both launchers in one installer; security review of the socket (local only, token, owner-only file). Exit: the installed app runs as two processes on Windows and macOS; memory of each measured.

## Phase 5: a second window, measured (outline)

One screen (chat list + a 2 000-message timeline with 20 animated stickers and one inline video) in Qt/QML against the protocol, and the same in JavaFX, on Windows 11: private working set cold, idle 10 min and after scrolling; startup; p95/p99 frame time while scrolling; Narrator and NVDA; package size. Go only on a clear win (≥ 40 % less memory, smoother, equal accessibility). Either way JavaFX remains a working client of the same protocol: going back is running it.
