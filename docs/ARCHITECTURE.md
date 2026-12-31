# Architecture

Unichat is a desktop app (Java 25 + JavaFX 27). The UI only knows `ChatService`; behind it is Matrix with the
mautrix bridges, or demo mode.

## Layers

Each package may only depend on the ones below it. `ArchitectureTest` checks this on every `./mvnw test`.

| Package | What it does | May use |
|---|---|---|
| root (`app.unichat`) | Startup: creates and wires everything. Nothing depends on it | everything |
| `ui` | JavaFX screens. The only package (besides the root) that uses JavaFX | what's below, except `matrix` |
| `matrix` | `ChatService` over Matrix | `service`, `bridge`, `codec` (stickers converted to send, favourites' previews), `gif`, `links`, `login`, `model`, `settings`, `support`, `video` (converting a photo before sending it) |
| `api` | The boundary: the roles the window uses from the core and the records they carry (`Core` holds them) | `model`, `support` |
| `service` | The API the UI uses (`ChatService`, `BridgeAccess`), the windows' state and settings' pages (`service.pages`) and demo mode | `api`, `codec` (the converter's page), `login`, `model`, `settings`, `support` |
| `server` | Local server: installs, starts and watches tuwunel and the bridges | `bridge`, `settings`, `support` |
| `desk` | The computer's side of notices, owned by the core with or without a window: the tray (`Tray`, implements `api.SystemNotices`), the macOS menu-bar helper (`NativeBar`), the Dock/taskbar badge, and the screen-away sources (`MacScreen`, `WindowsScreen`). AWT and JNA, no JavaFX (`ArchitectureTest.deskHasNoWindowInIt`); no window reaches it (`theUiNeverReachesTheComputersSide`) | `api`, `service`, `model`, `support` |
| `stt` | Speech to text | `settings`, `support`, `video` |
| `assist` | Reply drafts with the person's AI CLI | `model`, `settings`, `support` |
| `codec` | Media codecs both sides use: a file's frames (GIF, WebP, WebM, Lottie) or a smaller, playable file, with the bundled ffmpeg, libwebp and rlottie (`Ffmpeg`, `AnimatedWebp`, `VideoFrames`, `GifFrames`…). Stateless tools, not the core: a window in another toolkit brings its own | `settings`, `support` |
| `video` | Conversions for sending and saving (`VideoTranscoder`, `GifVideos`, `SendablePhotos`), yt-dlp and gallery-dl | `settings`, `support` |
| `voice` | Recording voice notes, cleaning them up and encoding them | `model`, `settings`, `support`, `video` |
| `autosave` | Saving everything others send in a chat that has it on (media, and the video behind links with yt-dlp) | `service`, `model`, `settings`, `support`, `video` |
| `cloud` | The person's own storage account over WebDAV (pCloud, Icedrive, Nextcloud…): settings and what the AI learned kept the same on every computer, applied live; what chats save goes up; `SessionsPart` (the cookie/token networks' sessions, sealed in the vault, merged per account with removals) and `Computers` (a sealed file per computer: its name, what's signed in there, when it was last seen) | `settings`, `support` |
| `cloak` | Protecting a picture from AI training before sending it (Mist's textural attack, in `cloak.py`, run with a Python it installs) | `settings`, `support` |
| `links` | Opens the links in messages to find out whether they have video or audio, never reaching this machine or its network | `model`, `support` |
| `gif` | GIF search providers and frame reading | `model`, `settings`, `support` |
| `login` | Logging in to the bridges and browser cookies | `model`, `support` |
| `update` | Asks GitHub whether there is a new version of Unichat (`UpdateChecker`; the rules without network in `UpdatePolicy`) | `settings`, `support` |
| `settings` | Preferences (implements `api.Preferences`) | `support`, `api`, `bridge` (`ChatLimits`' keys, which travel) |
| `wire` | The boundary on HTTP for a window in another process or language: `WireServer` (the core's side), `WireClient` (a window's), `CoreRoles` (what is served), `WireJson` (the encoding; `@type` only names the app's classes) | `api`, `service`, `model`, `support` |
| `model`, `support`, `bridge` | Domain data; utilities (`Os`, `Hashes`, `Redactor`, `BundledTools`, `Urls`, `Errors`, `Folders`, `Processes`, `Threads`, `Speech`: the computer's voice, `Formats`: what every window shows the same way (dates, sizes, a count on a badge), `Randoms`: every secret made here, from one `SecureRandom`, `PinnedTool`: a program downloaded on first use, pinned by its checksum, `ConvertedFiles`, `AppVersion`, `ErrorReport`, `PathParts`, `BoundedMap`, `HttpClients`: every HTTP client, one shared per kind, `SameOriginRedirects`: a signed request's redirects, within its origin, `LighterPictures`: a server thumbnail kept as the lightest file, `SharedSession`: one network's login as the vault carries it to another computer, `DiscordTokens`: the shape of a Discord user token); what `matrix` and `server` share about the bridges (`BridgeStates`, `BridgePorts`, `LoginsCache`, `ChatLimits`: how many chats each bridge was asked for, `BridgeTags`: the room tags bridges put and Unichat reads, `SessionFields`: which login values each cookie/token bridge keeps and which step field each fills) | nothing in the project (`bridge`: `support` only) |

Signing in creates the service, so the first screen gets a `service.SignIn` (the root's `SignInFlow`, the one place
that names Matrix and the local server together) and never names `matrix`.

What exists only with bridges goes in `BridgeAccess`, which the demo doesn't implement. The UI asks
`svc instanceof BridgeAccess` instead of naming `MatrixChatService`.

## `service`: small interfaces

The settings' pages are `service.pages` (each page a `PageMaker` drawing a `Form`, a window's step a `Step`), served to
every window by `service.WindowSettings` through the `settings` role: what each page shows, offers and refuses is
decided there, never in a window.

Each window's own roles come from `service.WindowViews` (one per service), served per window by `wire/CoreRoles`
(`perWindow`) and held by the Java window through `WindowSide.roles` (`api.WindowRoles`): its place, the bars and
toasts (`bars`: `WindowBars`, `BarChanges`, `Toasts`, the task bars' `Tasks` and `TaskLines`), the chat list
(`chatList`: `ChatLists` with `ChatRows` and `RowTexts`, `ChatMenus`, `ChatInfos` (a chat's panel), `ChatOpening`, `SpaceOffers`, `SpaceJoins`,
`Reading`, `ArchiveOpen`, `OpenChatGone`, all following through `ListChanges`), new chat (`newChat`: `NewChats`,
`ContactMatching`), loading older chats (`loadOlder`: `OlderChatsAsks`), the command bar and what a key's action does in the core (`commands`: `WindowCommands`), the rail, the settings, the look and the
sign-ins. Every key is the core's `keys` role (`KeyMap`, the same for every window), and Ajustes → Atajos is its table. A window draws what these give and tells them what the person did; every rule of when something shows,
goes or waits is there.

Adding an account is the `signIns` role (`api.SignIns`), served per window by `service.SignInWindows`: it follows each
window's place and runs a `WindowSignIns` while the sheet is `addAccount`. The picker is `PickerView`; each network's
way in is `SignInPlans`, run by a `SignInRun` (`BridgeFlowRun` for a bridge's own sign-in, `BotChatRun` and
`BotWaysRun` with `CookieWays` or `DiscordWays` for a bot's chat, `TelegramKeysRun` for Telegram's keys first), its
screens written by `ViewText`, and its rules in `SignInTexts`, `SignInCopy`, `SignInFields`, `QrCodes` and
`BotCommands`.

`ChatService` brings together interfaces by role: `ChatSession`, `ChatReader`, `MediaSource`, `ChatMessaging`, `ChatPreferences`,
`NetworkAccounts`, `ContactDirectory`, `GroupDirectory`, `ChatFolders` (folders), `ArchiveWaking` (what rests while the archive is closed; nothing in the demo) and `OlderChats` ("Load older chats"; only with bridges, and in the demo only for snapshots). A new class asks only for the role it needs: `ImageCache`
receives `MediaSource`, not the whole service.

## The boundary

The UI reaches the core only through the boundary's roles (`api`), `service`, `model`, the media codecs (`codec`) and
`support`, so another window (another toolkit) can drive the same core over a local protocol
(`docs/superpowers/plans/2026-12-20-front-back-split.md`). `ArchitectureTest.theUiReachesTheCoreOnlyThroughItsRoles`
fails the build on any other class of the core the UI names (read from the bytecode).

On a wire: `wire` serves those roles over HTTP on this computer (`WireServer`: `POST /rpc` calls one, `GET /events`
tells callbacks, a token and the loopback address only, another site's Host or Origin refused) and calls them from a
window as if they were here (`WireClient`). Any window speaks the same JSON: the web page `--web-front` opens
(`src/main/resources/app/unichat/wire/web`), a Python client in the tests (`WireOtherLanguageTest`). `wire` knows only
`api`, `service`, `model` and `support` (`ArchitectureTest.theWireKnowsOnlyTheBoundary`).

Two programs: the core alone (`--core`, `CoreMain`: no JavaFX) always serves `welcome` (`api.Welcome`, signing in:
`CoreWelcome`, the one way for every window and for the app in one program) and the texts; with a session (the one
saved, or the next signed in to) it runs it through `SessionCore` (the local server's bridges, what the chats save, the
cloud, the service; the same class the app uses in one program) and serves `CoreRoles.window` with the session as a role
(`service.Session`), withdrawn when it signs out (`WireServer.serve`/`withdraw`, every window told). It leaves its address
and token in `<data>/core-link.json`, the owner's only (`wire/CoreLink`). The window alone (`--window`, `CoreWindow`)
reads that link, sets every role to the core's (`RemoteCore`) and keeps its own settings and log in `<data>/window`; it
shows the sign-in or the chats as the core's `welcome` says, and follows it signing in and out. Ending it leaves the
core running; signing out leaves the core waiting for the next sign-in. The whole UI suite runs this
way with `-Pover-the-wire`; `CoreProcessTest` and `TwoProgramsUiTest` start the real processes.

Opened the plain way, Unichat is these two programs (`CoreStart`): the launcher starts the core, waits for its link,
and goes on as its window. The core alone is the whole Unichat: it receives, notices (`service/Notices`, to the system
through `desk` or to the window that had the focus last), counts, speaks, keeps the tray and opens the window when asked
(`service/JavaWindowOpener`). Closing the window ends its program; each window's place, drafts and scroll are the
core's (`service/WindowStates`), so the next window finds them (`NoWindowAtAllTest`). Snapshots and tests run one
program (`-Dunichat.oneProgram=true`).

Many windows, one contract: `docs/PROTOCOL.md` is what any window needs (the endpoints, the handshake: a one-time code
traded at `/session`, the contract's major in every request, each window's id; files as handles; callbacks and their
release; each window's place and every draft kept in the core). `contract.json` and `web/contract.js` are generated
from the roles (`wire/Contract`), what each window calls is held to it (`docs/protocol/uses-*.txt`, `WebUsageTest`), and
what the web window still lacks is `docs/WEB-PARITY.md`.

A new need of the window: `api` declares a small role and the plain records it needs (`AppUpdates`, `Release`), the
core's class implements it (`UpdateChecker implements AppUpdates`), the app sets it at startup (`Core.use(…)`, before
any window; each role is a harmless `NONE` until then, as in tests), and the UI calls `Core.updates()`. `api` uses only
`model` and `support` (`ArchitectureTest.theBoundarysRolesKnowOnlyTheModelAndTheUtilities`), so every core package may
implement its roles; it is what the protocol's schema is written from.

## `matrix`

`MatrixChatService` is the facade: it keeps the sync loop and hands the rest to its parts.

| Class | Responsibility |
|---|---|
| `MatrixChatService` | Lifecycle, sync and queries |
| `MatrixCore` | What the parts share: connection, rooms, threads and listeners |
| `MatrixLogin` | Logging in and restoring a saved session |
| `SyncCache`, `SyncFile`, `SyncParts` | The last sync on disk, without the content of chats with bots; a whole sync streamed, read a room at a time |
| `SyncProcessor`, `RoomFields`, `SystemMessages`, `SyncEvents` | `/sync` → model (logic without network) |
| `MessageSender` | What goes out in a chat |
| `ChatActions` | What you change about a chat |
| `BridgeAccounts` | Bridges and accounts |
| `SharedSignIn` | Signing in by itself on a second computer: the cookie/token logins the vault carries go through each bridge's own login, one at a time; X waits for the person's Chat PIN (never kept); Google Messages and device networks are never touched |
| `BotChat`, `BridgeProtocol` | The chat with each bridge's bot; commands and replies |
| `OlderChatSteps`, `OlderChatLoader`, `RoomArrivals`, `LoadsOlderChats` | "Load older chats", only on demand: what each network's next step is (pure), running them one network at a time, counting the rooms that arrive, and the `service/OlderChats` role |
| `ArchiveRest`, `ArchivedServers`, `SyncFilter` | Archived Discord servers and channels left out of the sync while the archive is closed, and woken (filter, catch-up) while it's open; what each server brings at the bridge (an archived one opened in the archive comes back until leaving); the sync's filter, posted once and named by id |
| `DiscordServers`, `ContactActions`, `MediaDownloader` | Discord servers (a pause the bridge refused is retried with `Retry`, like mute rules), contacts, downloads |
| `Profiles`, `Invites`, `FetchedMessages` | Names and pictures the sync left out (a few at a time); joining invites; messages fetched on their own (a reply's original) |
| `RoomPreferences`, `Retry` | What the server says versus `PreferencesFile`, which decides; the mute rule that goes back to the server; when a failed write is tried again |
| `MatrixClient` | HTTP |

## `ui`

One subpackage per area, each with its own `CLAUDE.md`. `ui` itself holds the window and what every area shares;
the areas use it, and `MainView` puts them together. A member is `public` only when another package uses it.
`ArchitectureTest` treats `ui` and all its subpackages as the UI layer.

| Package | What it holds |
|---|---|
| `ui` | `MainView` (the window and its layers), `WindowShortcuts` (where the keyboard is, and doing what the core's keys name; F6), `Shortcuts` (a key event named as the core names keys), `Throttle`, `Redraws`, `FxCoalescer`; shared bits: `Nodes`, `Icons`, `Labels`, `Chips`, `Theme`, `A11yText` (what the screen reader and the voice say), `ListRows`, `SearchFields`, `WorkingLine`, `Browser` |
| `ui.chats` | The chat column (`ChatListPane`, `ChatRowCell`, `SpaceChannelsView`), rail, folders, favorites, new chat, older chats, avatars, each drawing the core's views (`chatList`, `newChat`, `loadOlder`) and telling it what the person chose; the info and side panels |
| `ui.timeline` | The open chat (`ThreadPane`, `TimelineScroll`, `MessageRowView`, `MessageLine`), message HTML, the composer and its parts, message actions |
| `ui.media` | Photos, video, audio and animations: viewers, players, caches, tiles, the profile's media |
| `ui.emoji` | Emoji picker, search and inline pictures, reactions, sticker and GIF grids, the media library |
| `ui.settings` | `SettingsWindow`, `PageView` (with `SettingsForm`, `SettingsRow` and `ItemControls`) drawing the core's pages (`service.pages`), `CodeActions` (a recovery code copied, saved or printed), `LookFollower` applying the core's look |
| `ui.desktop` | Dock, window switching, menus, quitting (the tray and notices are `desk`) |
| `ui.login` | The Matrix sign-in (`LoginView`); adding an account as the core's `signIns` role draws it (`SignInPane`, `SignInParts`), and the window's own site sign-in (`LoginWebView`, `SignInEmbeds`) |

## `server`

`LocalServer` starts and watches the processes. `BridgeInstaller` leaves a bridge ready (download, configuration and setup commands) and `ServerSecrets` holds the secrets file. `BridgeSessions` reads each cookie/token bridge's working login values (read-only, only for logins that are `CONNECTED`) so the vault can carry them to another computer.

## Saving preferences

`PreferencesFile` and `Settings` don't write on the thread of whoever changes something: each copies its state under its lock and writes on a daemon thread, once for many changes in a row (`support/BackgroundWriter`). `ChatSession.stop()` waits for the preferences' write, and `stop()` is reached on quitting (`UnichatApp.quit`, also from `MacQuit`), on logging out and from a shutdown hook. `Settings.flush()` is the last thing `Shutdown.stopThenEnd` does before the end, and the shutdown hook calls it too. Every file is put in place by `support/SafeFile` (temp beside it, fsync, rename; the temp removed on failure).

## Code limits

There's no official number: Checkstyle defaults to 2,000 lines per file and 150 per method. Unichat is stricter
and checks it on every build:

| Rule | Limit | Tool |
|---|---|---|
| Lines per Java file | 800 | Checkstyle (`checkstyle.xml`) |
| Lines per method | 100 (goal: 60) | Checkstyle |
| Naming, imports, `equals`/`hashCode`, `switch`, modifiers, hidden fields | no finding | Checkstyle (no layout rule) |
| Copied code | 100 tokens | PMD CPD (`./mvnw verify`) |

The limit isn't the goal. A file is split by responsibility, not to get under a number.

## Languages

What Unichat stores, sends, logs or tells a program is English (file and folder names, cloud paths, ids, log lines,
AI prompts). The person reads their own language only through `support/I18n` and `messages_<lang>.properties`, from
any package. `EnglishFirstTest` fails on a Spanish string literal under `src/main/java`, except for `support/I18n`,
comments and its explicit allow list, each entry with its reason (`.claude/rules/i18n.md`).

## Principles

- **KISS:** the simplest solution that works; no layers "just in case".
- **DRY:** what repeats three times gets extracted; twice, if it's the same rule and not a coincidence.
- **SOLID:** one responsibility per class; depend on interfaces (`ChatService`, `BridgeAccess`, `BridgeProvisioner`);
  small interfaces. When SOLID and KISS clash, KISS wins: no interface is created with a single implementation unless
  there's a dependency to invert.

## Known debt

Left alone because fixing it changes behaviour or needs tests that don't exist. In order of usefulness:

1. **Methods of 60 to 100 lines** (see `./mvnw checkstyle:check` with a lower limit): mostly UI constructors.
   **`Network`** is queried with `switch` in several places: a new network touches several files.
2. **Logs:** written with `System.err`, without levels. An uncaught error is logged by `Recovery`'s handler (and
   restarts Unichat when it's fatal), but one inside an executor's task still ends in its `Future`. Migrating to `System.Logger` changes the log format, and `AppLog` and `Redactor`
   must keep filtering.
3. **`catch` blocks that ignore errors:** they have to be reviewed one by one; some are intentional.
4. **Global state:** `Settings.get()`, `LocalServer.get()` and the static `provisioner` of `BridgeAccounts` force
   the tests to share state.
