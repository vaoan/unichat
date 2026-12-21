# Web window, phase 1: foundations (implementation plan)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:**
- Give any window everything it needs to connect, besides the screens:
  - a typed contract, kept in sync, checked at the handshake and validated on both sides
  - files as handles, and uploads
  - safe roles for any window, and each window's state in the core
  - the core alone signing in without a session
  - a headless-Chrome test harness
- Build a Preact web shell that lists, opens, writes and sends, keeps its place across a reload, and runs on
  `--core --web-front` with no JavaFX at all.

**Architecture:**
- Everything new lives in `app.unichat.wire` (the protocol) and the core's roles. The web window lives in
  `src/main/resources/app/unichat/wire/web/` and only calls the generated `contract.js`.
- The contract is generated from the Java role interfaces, which stay the single source of truth.

**Tech Stack:**
- Java 25, JDK `HttpServer`, Jackson (already in the repo).
- Preact 10 and htm 3, vendored as ES modules with no build.
- Headless Chrome driven over the DevTools protocol with the JDK's `HttpClient` and `WebSocket` (as
  `login/ChromeLogin` does).

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md` (phase 1 of "Order"; sections 1, 1b, 1c, 2, 3, 6 to
9). Inventory: `docs/superpowers/specs/2026-12-21-web-window-inventory.md`.

## Global Constraints
- Every window is only a window. No rule, list, filter, wording, validation or meaningful timer goes in
  `web/*.js`, and only layout, focus, scroll and animation are left to it (root `CLAUDE.md`, spec "Anti-goals").
- No npm and no Node. Third-party code is only `web/vendor/preact.module.js` and `web/vendor/htm.module.js`, pinned
  by SHA-256.
- What a stranger writes never reaches `innerHTML`, or Preact's `dangerouslySetInnerHTML`, in the page.
- The token stays in the page's memory only, never in `localStorage`, `sessionStorage`, a cookie or an address.
- The server answers on the loopback address only; another site's Host or Origin is refused; the CSP has no inline
  script and no `eval`.
- No window gets a generic method over the wire:
  - `Preferences.set/getString/clear` by key
  - a raw `Path` argument
  - a program chosen by the window

  Only the in-process Java window keeps them, until phase 6 moves it off (spec section 6).
- The repo's rules:
  - tests for everything, each seen failing first
  - Java files under 800 lines and methods under 100
  - English in code; texts through `I18n`, with the same keys in `messages.properties` and `messages_es.properties`
  - `ArchitectureTest`'s package rules
  - `./mvnw verify -Pheadless-ui` green before each push
- It builds and runs on Windows: no shell-only steps in the build, and paths joined with `Path`.

## Review Focus
1. **A page reloaded or opened twice.** Two tabs on one core each keep their own place and draft; a reload goes back
   to where that tab was. Test: Task 8 `twoWindowsKeepTheirOwnPlace`, Task 12 `aReloadComesBackWhereItWas`.
2. **A handle asked for by another window, after it expired, or invented.** All are refused with 404 and never
   reveal a path. Test: Task 5 `aHandleIsOnlyItsWindows`, `anExpiredHandleIsGone`, `aMadeUpHandleIsNotFound`.
3. **An upload with a hostile name or past the limit.** A name like `../../x`, `con.txt`, a control character, or
   one of 300 characters is stored under `cache/uploads` with a clean name. A body past the limit is refused before
   it is read. Test: Task 6 `anUploadsNameCanNeverLeaveItsFolder`, `anUploadPastTheLimitIsRefusedUnread`.
4. **A window built for another major version.** It is refused at the first call with a clear error, before
   anything runs. Test: Task 3 `aWindowOfAnotherMajorIsRefusedFirst`.
5. **The core alone signing out while the web window is open.** The page goes back to the sign-in screen, the core
   stays up, and a second sign-in works. Test: Task 10 `signingOutLeavesTheCoreWaitingForTheNext`, Task 12
   `theWebWindowSignsInSignsOutAndInAgain`.

---

### Task 1: Static files from subfolders, and Preact and htm vendored

**Files:**
- Modify: `src/main/java/app/unichat/wire/StaticFiles.java` (the path check)
- Create: `src/main/resources/app/unichat/wire/web/vendor/preact.module.js`
- Create: `src/main/resources/app/unichat/wire/web/vendor/htm.module.js`
- Create: `src/main/resources/app/unichat/wire/web/vendor/VENDORED.md` (versions, source URLs, SHA-256)
- Test: `src/test/java/app/unichat/wire/StaticFilesTest.java`, `src/test/java/app/unichat/wire/VendoredFilesTest.java`

**Interfaces:**
- Produces: pages may load `vendor/preact.module.js` and `vendor/htm.module.js`, and modules from one level of
  subfolders.

- [ ] **Step 1:** Write the failing tests.
  - `StaticFilesTest.aFileInASubfolderIsServed`: `GET /vendor/htm.module.js` answers 200 with
    `text/javascript; charset=utf-8`.
  - `StaticFilesTest.nothingOutsideThePagesFolderIsEverServed`: each of `/../x.js`, `/vendor/../../x.js`,
    `/%2e%2e/x.js`, `/a/b/c.js` (two levels) and `/vendor/` answers 404.
- [ ] **Step 2:** Run them. Expected: FAIL (the subfolder answers 404 today).
- [ ] **Step 3:** Allow paths matching `([a-z0-9-]+/)?[a-z0-9-]+(\.[a-z0-9-]+)*\.[a-z]+`. Keep the CSP and the
  headers as they are, and add `mjs`.
- [ ] **Step 4:** Download the two files into the scratchpad first, read them, and only then copy them in:
  - `https://unpkg.com/preact@10.25.4/dist/preact.module.js`
  - `https://unpkg.com/htm@3.1.1/dist/htm.module.js`

  `htm` binds to Preact in our own module (Task 12), not in theirs. Write `VENDORED.md` with each version, URL,
  license (MIT) and SHA-256.
- [ ] **Step 5:** Write the failing test `VendoredFilesTest.eachVendoredFileIsTheOnePinned`. It reads `VENDORED.md`'s
  table, hashes each file, and fails on a mismatch, a file not listed, or a listed file missing. Watch it fail by
  changing one byte of a copy in the twin, then pass.
- [ ] **Step 6:** Add both files to `THIRD-PARTY.md`, the way the others are listed there.
- [ ] **Step 7:** Run `./mvnw -q test -Dtest='StaticFilesTest,VendoredFilesTest'`. Expected: PASS.
- [ ] **Step 8:** Commit: `feat(wire): pages load modules from a subfolder; Preact and htm vendored and pinned`.

### Task 2: The contract, generated from the roles

**Files:**
- Create: `src/main/java/app/unichat/wire/Contract.java` (reads the roles and writes the schema and `contract.js`)
- Create: `src/main/java/app/unichat/wire/ContractSchemas.java` (Java type to JSON Schema)
- Create: `protocol/contract.json` (generated, committed)
- Create: `src/main/resources/app/unichat/wire/web/contract.js` (generated, committed)
- Test: `src/test/java/app/unichat/wire/ContractTest.java`

**Interfaces:**
- Consumes: `CoreRoles.window(...)` from Task 7. Until Task 7 lands, use `CoreRoles.full(svc, null)`, then switch to
  it there.
- Produces:
  - `record Contract.Version(int major, int minor)`, with `static final Contract.Version CURRENT` read from
    `protocol/contract.json`
  - `static ObjectNode Contract.of(Map<String, WireServer.Role> roles)`: the whole document
  - `static String Contract.javascript(ObjectNode contract)`: the text of `contract.js`
  - `static List<String> Contract.breaking(ObjectNode before, ObjectNode after)`: one line per breaking change, empty
    when none
- The document's shape:
  - `{"version":"M.m", "roles":{name:{methods:{name:{params:[schema…], result:schema, callbacks:[…]}}}}`
  - `"$defs"`: one per record, enum and event, by its simple name, and the full name in `"x-java"`
  - `"examples"`: per record, from `MockChatService`

- [ ] **Step 1:** Write the failing tests:
  - `everyRecordIsClosedAndSaysWhatMayBeNull`: `Message`'s def has `"additionalProperties": false`; a `@Nullable`
    component's type is `[T, "null"]`; the others are listed in `required`.
  - `aFamilyCarriesItsKind`: a sealed interface's def is a `oneOf` of its kinds, each with `"@type"` constant.
  - `datesDurationsAndPathsAreText`: `Instant` becomes `{"type":"string","format":"date-time"}`, and the same for
    `Duration` and `Path`. `Path` gets `"x-handle": true`, which Task 5 uses.
  - `aCallbackParameterIsACallbackIdAndItsMethodsAreListed`.
  - `theCommittedContractIsTheCodes`: it regenerates and compares with `protocol/contract.json`, and with
    `web/contract.js`. On a difference it fails with: "The roles changed: run `./mvnw -q exec:java@contract` and commit
    protocol/contract.json and web/contract.js".
  - `aBreakingChangeNeedsANewMajor`: from a fixture pair of contracts, `breaking` reports each of:
    - a method removed
    - a parameter added
    - a field removed
    - a field type changed
    - a field newly required

    Adding a method or an optional field is not reported. The committed contract may differ from the one at
    `git show HEAD:protocol/contract.json` with breaking changes only if its major is greater.
  - `everyRecordHasAnExample`, made from `MockChatService`, that validates against its own def (with Task 4's
    validator once it exists; until then, it only checks that the example is present).
- [ ] **Step 2:** Run `./mvnw -q test -Dtest=ContractTest`. Expected: FAIL (`Contract` doesn't exist).
- [ ] **Step 3:** Implement `ContractSchemas`. Read the generic types (`ParameterizedType`), the components of
  records and enums, the model classes' fields as `WireJson` sends them (the same rules), and
  `CompletableFuture<T>` as `T` (marked `"x-job": true`).
- [ ] **Step 4:** Implement `Contract.of`, `javascript` and `breaking`.
  - `contract.js` exports one async function per method, named `role_method` (for example `chat_sendText`).
  - Each function forwards to `call(role, method, args)` from `client.js` (Task 12).
  - It carries JSDoc `@typedef`s for every def, and `export const CONTRACT = {...}` for runtime checks.
- [ ] **Step 5:** Add a `contract` execution to the pom (`exec-maven-plugin`, `java` goal) that writes both files.
  Run it, and commit the output.
- [ ] **Step 6:** Run `./mvnw -q test -Dtest=ContractTest`. Expected: PASS.
- [ ] **Step 7:** Commit: `feat(wire): the contract, generated from the roles and kept in sync`.

### Task 3: The handshake

**Files:**
- Modify: `WireServer.java` (check before `rpc`, `events`, `file`, `upload`)
- Modify: `WireClient.java` (send its version)
- Modify: `src/main/resources/app/unichat/wire/web/app.js`, until Task 12 replaces it
- Test: `src/test/java/app/unichat/wire/WireGuardTest.java`

**Interfaces:**
- Produces:
  - `static final String WireServer.CONTRACT = "X-Unichat-Contract"`, whose value is `"M.m"`
  - a missing or other major gets status 426, `{"ok":false,"error":{"type":"contract","message":"This window was built
    for contract M; the core speaks N"}}`
  - `GET /roles` answers `Contract.of(served roles)` to a holder of the token, with no version header needed (a
    window reads it to find out the core's version)
  - `static final String WireServer.PLAYS = "X-Unichat-Plays"`: what the window can show, such as
    `webm,ogg,webp-animated,lottie`. It is kept per window (`WindowCallbacks`) and read by
    `static Set<String> WireServer.plays(String window)`. Phase 3 uses it to convert media; phase 1 only keeps it,
    with `theWindowSaysWhatItCanPlayAndTheCoreKeepsIt`.

- [ ] **Step 1:** Write the failing tests:
  - `aWindowOfAnotherMajorIsRefusedFirst`: with a role spying on calls, a call with header `99.0` gets 426, and the
    spy saw nothing.
  - `aWindowOfAnOlderMinorIsServed`.
  - `aWindowThatSaysNothingIsRefused`.
  - `theRolesAreReadableWithTheToken`, and they are refused without it.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. `WireClient` sends `Contract.CURRENT`. The Python client in `WireOtherLanguageTest`
  sends the header read from `protocol/contract.json`.
- [ ] **Step 4:** Run `./mvnw -q test -Dtest='WireGuardTest,WireRoundTripTest,WireOtherLanguageTest'`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(wire): a window says which contract it was built for, and another major is refused`.

### Task 4: Validation on both sides

**Files:**
- Create: `src/main/java/app/unichat/wire/ContractCheck.java` (a validator for the subset `ContractSchemas` writes)
- Modify: `WireServer.java` (checks the arguments always, and the answers when strict)
- Modify: `WireClient.java` (checks the answers when strict)
- Modify: `pom.xml` (surefire sets `-Dunichat.contractChecks=strict`)
- Test: `src/test/java/app/unichat/wire/ContractCheckTest.java`, plus additions to `WireRoundTripTest`

**Interfaces:**
- Produces:
  - `static List<String> ContractCheck.problems(JsonNode value, JsonNode schema, JsonNode defs)`: a path and a
    reason per problem, such as `$.args[0].body: expected string, got number`.
  - `static boolean ContractCheck.strict()`: true when `-Dunichat.contractChecks=strict`.
- Covers: `type` (including arrays with `"null"`), `properties`, `required`, `additionalProperties:false`, `enum`,
  `const`, `items`, `oneOf` by `@type`, and `$ref`.

- [ ] **Step 1:** Write the failing tests.
  - `ContractCheckTest`, one test for each keyword above with a good value and a bad one.
  - `WireRoundTripTest.anArgumentThatBreaksTheContractIsRefusedBeforeTheCore`: a `sendText` with a number for the text
    gets `{"type":"contract"}`, and the role never ran.
  - `WireRoundTripTest.inTestsAnAnswerThatBreaksTheContractFailsLoudly`: a fake role returns a record with a null
    non-null component, and the call fails naming the path.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. Arguments are checked always, because what a window sends is a stranger's input.
  Answers are checked when strict; otherwise a mismatch is logged once per method, by its name and path, never its
  value.
- [ ] **Step 4:** Run the whole wire package, then `./mvnw -q test -Pover-the-wire -Dtest='*UiTest'`, because every
  Java-window call now crosses the checks. Expected: PASS. A failure here is a real mismatch: fix the type, never
  the check.
- [ ] **Step 5:** Turn `ContractTest.everyRecordHasAnExample` into validating each example.
- [ ] **Step 6:** Commit: `feat(wire): what crosses the wire is checked against the contract, both ways`.

### Task 5: Files as handles

**Files:**
- Create: `src/main/java/app/unichat/wire/FileHandles.java` (per window: id to path, a limit, expiry)
- Modify: `WireServer.java` (`GET /file/<id>` with Range; a `Path` result becomes a handle for a window that asks
  for handles)
- Modify: `WireClient.java` (says `paths`; nothing else changes for the Java window)
- Test: `src/test/java/app/unichat/wire/FileHandlesTest.java`, `WireGuardTest`

**Interfaces:**
- Produces:
  - `static final String WireServer.FILES = "X-Unichat-Files"`, with value `handles` or `paths`; the web window
    sends `handles`, and the default is `handles`
  - `record FileHandles.Handle(String file, String type, long size)`, sent as
    `{"file":"<id>","type":"<mime>","size":n}`
  - `Limits` gains `int files` (default 4096 per window) and `Duration fileLife` (default 1 hour since last use)
  - the contract marks every `Path` result and parameter with `"x-handle": true` (Task 2), so a non-Java window's
    types read "handle"

- [ ] **Step 1:** Write the failing tests:
  - `aPathTheCoreAnswersIsAHandleToAWebWindowAndThePathNeverCrosses`: the answer's JSON doesn't contain the
    absolute path.
  - `aHandleServesItsBytesWithItsTypeAndRanges`:
    - `Range: bytes=2-5` answers 206 with the four bytes, `Content-Range` and `Accept-Ranges: bytes`
    - no Range answers 200 with the whole file
  - `aHandleIsOnlyItsWindows`: another window id answers 404.
  - `anExpiredHandleIsGone` (a fake clock).
  - `aMadeUpHandleIsNotFound`: 404, with the same body as an unknown one.
  - `aWindowThatGoesTakesItsHandlesWithIt` (`WindowCallbacks.gone`).
  - `pastTheLimitTheOldestHandleGoes`.
  - `theJavaWindowStillGetsPaths`: `WireClient` with `paths`, and the existing `WireRoundTripTest` keeps passing.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement.
  - Ids are 128-bit random, URL-safe.
  - The type comes from `Files.probeContentType`, falling back to the extension, then `application/octet-stream`.
  - Every file answer carries the same safety headers as `StaticFiles`, plus `Content-Disposition: inline`.
  - A file is streamed, never read whole.
- [ ] **Step 4:** Run `./mvnw -q test -Dtest='FileHandlesTest,WireGuardTest,WireRoundTripTest'`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(wire): files reach a window as handles it can fetch, never as paths`.

### Task 6: Uploads

**Files:**
- Create: `src/main/java/app/unichat/wire/Uploads.java` (stores the body, cleans the name, answers a handle)
- Modify: `WireServer.java` (`POST /upload`; a `Path` parameter takes `{"file": id}` from a `handles` window, and a
  bare string path is refused there)
- Test: `src/test/java/app/unichat/wire/UploadsTest.java`

**Interfaces:**
- Consumes: `FileHandles` (Task 5).
- Produces:
  - `POST /upload` with the header `X-Unichat-Name: <percent-encoded name>` and the bytes as the body answers a
    `Handle`
  - `Limits` gains `long uploadBytes` (default 2 GiB, larger than any network takes)
  - a file goes to `<data>/cache/uploads/<random>/<clean name>`; uploads older than a day are deleted when the
    server starts

- [ ] **Step 1:** Write the failing tests:
  - `anUploadComesBackAsAHandleTheCoreCanSend`: upload, then `chat.sendFile(chatId, {"file":id}, …)` on
    `MockChatService`, which receives a `Path` under `cache/uploads` with the same bytes.
  - `anUploadsNameCanNeverLeaveItsFolder`, for `../../x`, `a/b`, `con.txt`, `\u0007bell`, a 300-character name and an
    empty name. Each stays inside its folder, cleaned, at most 120 characters, and never empty.
  - `anUploadPastTheLimitIsRefusedUnread`: a `Content-Length` past the limit gets 413, and nothing is written.
  - `aWebWindowCantNameAPathOfItsOwn`: `sendFile` with the string `"/etc/hosts"` gets a contract error.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement, streaming to disk.
- [ ] **Step 4:** Run `./mvnw -q test -Dtest='UploadsTest,FileHandlesTest,WireGuardTest'`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(wire): a window uploads files and hands them to the core as handles`.

### Task 7: Roles any window may have

**Files:**
- Modify: `src/main/java/app/unichat/wire/CoreRoles.java` (adds `window(...)`; `web` goes)
- Create: `src/main/java/app/unichat/wire/NeverServed.java` (the list of generic methods, each with its reason)
- Modify: `WireServer.java` (a role's method in `NeverServed` gets 404 `"No method"` for a `handles` window)
- Modify: `src/main/java/app/unichat/WebFront.java` (serves `window`)
- Modify: `src/main/java/app/unichat/wire/CLAUDE.md` (the first rule, as the spec's section 6 words it)
- Test: `src/test/java/app/unichat/wire/CoreRolesTest.java`

**Interfaces:**
- Produces:
  - `static Map<String, WireServer.Role> CoreRoles.window(ChatService svc, @Nullable Session session)`: the same
    roles as `full`
  - `NeverServed.to(Class<?> role, Method m)`: true for the methods below
  - the `contract.json` window roles leave out the `NeverServed` methods, so a non-Java window never even sees them
- `NeverServed` lists:
  - `Preferences`: `getString` (both), `set`, `clear`, `dir`, `cacheDir`, and every default getter and setter taking a
    key `String`. The typed ones (`language`, `setLanguage`, `theme`…) stay.
  - `BrowserSignIn`: any method whose parameters include a `Path` to a program.
  - `AppLogs`: any method answering a path.
  - Any method of any role whose parameter is a raw `Path` that isn't marked as a handle. Today every `Path` parameter
    is one a window chose, so all of them take handles (Task 6).

- [ ] **Step 1:** Write the failing tests:
  - `noWindowIsEverServedAGenericMethod`: for every name in `NeverServed`, a call through a `handles` window gets
    `No method`.
  - `aWindowGetsEveryOtherRole`: the set of role names in `window(...)` equals `full(...)`'s.
  - `theContractNeverListsWhatIsNeverServed`.
  - Remove `CoreRolesTest`'s web-only assertions; keep `everyCallbackTheWindowHandsOverIsLetGoSomeday`.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. Regenerate the contract (Task 2's execution), and update `WebFront` and the wire
  `CLAUDE.md` rule.
- [ ] **Step 4:** Run `./mvnw -q test -Dtest='CoreRolesTest,ContractTest,WireGuardTest,WebFrontTest'`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(wire): every window gets every role, and none gets a generic one`.

### Task 8: Each window's state, in the core

**Files:**
- Create: `src/main/java/app/unichat/api/WindowState.java` (the role)
- Create: `src/main/java/app/unichat/service/WindowStates.java` (keeps every window's state and saves drafts)
- Modify: `CoreRoles.java` (serves `"window"` bound to the caller's window id)
- Test: `src/test/java/app/unichat/service/WindowStatesTest.java`, `src/test/java/app/unichat/wire/WireRoundTripTest.java`

**Interfaces:**
- Produces, in `api`:
  - `enum View { INBOX, UNREAD, FAVORITES, LOW_PRIORITY, ARCHIVED, FOLDERS }`
  - `record Place(View view, String search, @Nullable String chatId, String sideTab)`
  - `interface WindowState`:
    - `Place place()`
    - `void show(View view)`, `void search(String text)`, `void open(@Nullable String chatId)`,
      `void sideTab(String tab)`
    - `String draft(String chatId)`, `void setDraft(String chatId, String text)`
    - `void focus(boolean focused)`, `void canNotify(boolean can)`
    - `void onPlace(@Nullable Consumer<Place> l)`
- The window id comes from `X-Unichat-Window`. `WireServer` gives each window its own `WindowState` instance from
  `WindowStates.of(window)`, which the role's `impl` resolves per call (`Role` gains an optional
  `Function<String, Object> perWindow`).
- A place is kept per window id, and saved under `<data>/windows.json` (owner-only, through `SafeFile`). Drafts are
  kept by chat, shared by every window (they belong to the chat, not the window), saved there too, and written at most
  once a second (`BackgroundWriter`).
- For now, the window that had the focus last, and whether it can notify, are only recorded; phase 8 routes notices
  by them.

- [ ] **Step 1:** Write the failing tests:
  - `twoWindowsKeepTheirOwnPlace`: window A opens chat 1, window B chat 2, and each reads its own.
  - `aPlaceOutlivesTheWindowsReconnect`: the same id after `gone` and back keeps its place.
  - `aDraftIsTheChatsInEveryWindow`.
  - `draftsAndPlacesSurviveACoreRestart`: a new `WindowStates` on the same folder reads them.
  - `aPlaceChangeIsHeardOnlyByItsWindow`.
  - `anUnknownChatIdIsKeptAsIsAndEmptiedWhenTheChatIsGone`.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. Regenerate the contract.
- [ ] **Step 4:** Run `./mvnw -q test -Dtest='WindowStatesTest,WireRoundTripTest,ContractTest'`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat: each window's place and every chat's draft live in the core`.

### Task 9: The roles a core serves change while it runs

**Files:**
- Modify: `WireServer.java` (`serve(String name, Role role)`, `withdraw(String name)`, and an event
  `{"roles":"changed"}` to every window)
- Test: `WireRoundTripTest`

**Interfaces:**
- Produces:
  - `void WireServer.serve(String name, Role role)` and `void WireServer.withdraw(String name)`, thread-safe
  - a withdrawn role's handed-out handles and callbacks go
  - every window hears `{"event":"roles"}` on `/events` and reads `/roles` again

- [ ] **Step 1:** Write the failing tests: `aRoleServedLaterCanBeCalled`, `aRoleWithdrawnIsGoneAndItsCallbacksToo`,
  `everyWindowHearsTheRolesChange`.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement: the roles map becomes concurrent, and `/roles` is computed per request.
- [ ] **Step 4:** Run `./mvnw -q test -Dtest=WireRoundTripTest`. Expected: PASS.
- [ ] **Step 5:** Commit: `feat(wire): a core serves and withdraws roles while it runs`.

### Task 10: The core alone without a session

**Files:**
- Create: `src/main/java/app/unichat/api/Welcome.java` (the role before a session)
- Create: `src/main/java/app/unichat/CoreWelcome.java` (implements it with `SignInFlow`'s core parts and `SessionCore`)
- Modify: `src/main/java/app/unichat/CoreMain.java` (no `NO_SESSION` end; serves `welcome` until signed in; stays up
  after signing out)
- Modify: `src/main/java/app/unichat/CoreWindow.java` and `ui/login/LoginView` (a window alone signs in through
  `welcome`)
- Test: `src/test/java/app/unichat/CoreMainTest.java`, `src/test/java/app/unichat/CoreProcessTest.java`,
  `src/test/java/app/unichat/ui/TwoProgramsUiTest.java`

**Interfaces:**
- Produces, in `api`:
  - `record Started(boolean signedIn)`
  - `interface Welcome`:
    - `boolean signedIn()`
    - `boolean localAvailable()`
    - `CompletableFuture<Started> login(String server, String user, String password)`
    - `CompletableFuture<Started> useLocal(Consumer<String> progress)`
    - `CompletableFuture<Started> demo()`
    - `void onSignedIn(@Nullable Runnable l)`, `void onSignedOut(@Nullable Runnable l)`
- The core always serves `welcome` and `texts`. When signed in, it serves `CoreRoles.window(svc, session)` through
  `serve` (Task 9), and withdraws them when signed out. The `session` role's `logout` keeps working.
- `CoreMain.NO_SESSION` goes. `READY` is said as soon as the core serves, signed in or not.

- [ ] **Step 1:** Write the failing tests:
  - `CoreMainTest.withNoSessionTheCoreWaitsForASignIn`: `welcome.signedIn()` is false and `chat` isn't served.
  - `CoreMainTest.aSignInServesTheSessionsRoles`: through `demo()`, then `chat.chats()` answers.
  - `CoreMainTest.signingOutLeavesTheCoreWaitingForTheNext`: `session.logout`, then `chat` is withdrawn, the
    process is still up, and `demo()` again serves `chat`.
  - `CoreProcessTest.theCoreAloneStartsWithNoSessionAndSaysItIsReady`, with a real process.
  - `TwoProgramsUiTest.aWindowAloneSignsInToACoreWithNoSession`.
- [ ] **Step 2:** Run them. Expected: FAIL.
- [ ] **Step 3:** Implement. Move the non-drawing half of `SignInFlow` (creating the service, `SessionCore.start`)
  into `CoreWelcome`. `UnichatApp` uses `CoreWelcome` in one program too, so there is one way to sign in.
- [ ] **Step 4:** Run `./mvnw -q test -Pheadless-ui -Dtest='CoreMainTest,CoreProcessTest,TwoProgramsUiTest,LoginView*'`
  and the same with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 5:** Update the root notes (`src/main/java/app/unichat/CLAUDE.md`): the core alone without a session,
  and ruling 22 of the split lifted. Update `docs/ARCHITECTURE.md` ("Two programs").
- [ ] **Step 6:** Commit: `feat: the core alone signs in, and waits for the next sign-in after signing out`.

### Task 11: Headless Chrome for the web window's tests

**Files:**
- Create: `src/test/java/app/unichat/web/HeadlessChrome.java`:
  - finds Chrome with `ChromeLogin.findChrome()`
  - starts it with `--headless=new`, a temporary profile, a free debugging port and `--no-first-run`
  - talks the DevTools protocol, with a deadline on every call
- Create: `src/test/java/app/unichat/web/WebPage.java`, the test's view of one tab:
  - `open(URI)`, `eval(String js)`, `text(String selector)`, `click(String selector)`
  - `type(String selector, String text)`, `key(String key)`, `waitFor(String jsCondition)`
  - `grant(String permission)`, `dropFiles(String selector, List<Path>)`, `setFiles(String selector, List<Path>)`
- Create: `src/test/java/app/unichat/web/package-info.java` (`@NullMarked`)
- Modify: `.github/workflows/*.yml`, where the UI tests run: make sure Chrome is there
  (`browser-actions/setup-chrome`, pinned by SHA, as the workflows pin actions)
- Test: `src/test/java/app/unichat/web/HeadlessChromeTest.java`

**Interfaces:**
- Produces:
  - `static HeadlessChrome HeadlessChrome.start()`, which skips the test through `Present.orSkip` when there is no
    Chrome
  - `WebPage HeadlessChrome.page()`
  - `void close()`, which ends the process and its children and deletes the profile
- Every wait goes through a deadline (`src/test/CLAUDE.md`).
- A test class using it carries `@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")`, like the
  other UI tests, so plain `verify` stays fast.

- [ ] **Step 1:** Write the failing tests:
  - `itLoadsAPageAndReadsIt`, from a tiny `HttpServer` page.
  - `modulesLoad`: an `import` from a second file runs.
  - `notificationsCanBeGranted`: `Notification.permission === "granted"` after `grant("notifications")`.
  - `filesCanBeDroppedAndChosen`.
  - `itEndsWithNothingLeftRunning`: the pid and its children are gone.
- [ ] **Step 2:** Run `./mvnw -q test -Pheadless-ui -Dtest=HeadlessChromeTest`. Expected: FAIL (no class).
- [ ] **Step 3:** Implement, reusing `ChromeLogin`'s DevTools pieces. If sharing them means moving them, move
  `DevTools` into `support` with its tests. Don't copy it (the copied-code check fails the build).
- [ ] **Step 4:** Run it. Expected: PASS on this Mac.
- [ ] **Step 5:** Commit: `test: headless Chrome drives the web window's tests`.

### Task 12: The web shell on Preact

**Files:**
- Replace: `src/main/resources/app/unichat/wire/web/index.html`, `app.js`, `style.css`
- Create: `web/client.js`:
  - trades the one-time code
  - `call(role, method, args)`: adds the token, the window id (random per tab, kept in `sessionStorage`, since it is
    not a secret), and the contract and files headers
  - `events()`, and `upload(file)`
  - validates answers against `CONTRACT` when the page is served with `?check` (the tests)
- Create: `web/ui.js`: `html` bound to Preact, and the `App` root
- Create: `web/views/signin.js`, `web/views/rail.js`, `web/views/chats.js`, `web/views/chat.js`,
  `web/views/composer.js`
- Modify: `src/main/java/app/unichat/WebFront.java` and `CoreMain.java` (`--core --web-front` opens the page once the
  core serves)
- Test:
  - `src/test/java/app/unichat/web/WebShellUiTest.java`, on `MockChatService` and `HeadlessChrome`
  - `src/test/java/app/unichat/web/WebNoLogicTest.java`
  - `src/test/java/app/unichat/web/WebUsageTest.java`
- Delete: `src/test/java/app/unichat/ui/WebFrontUiTest.java` (its three tests move to `WebShellUiTest`)

**Interfaces:**
- Consumes:
  - `contract.js` (Task 2), the headers (Tasks 3 and 5), `/upload` (Task 6)
  - `window` (Task 8), `welcome` (Task 10), the `roles` event (Task 9)
  - `chat` (`ChatService`), `texts` (`Texts`)
- What the shell shows:
  - the sign-in screen (server, user, password, "use this computer" with its progress, demo) while
    `welcome.signedIn()` is false
  - the rail's views
  - the chat list for the place's view and search (until phase 2, from `chat.chats()` in the core's order, with no
    filtering of its own: the view shows all, and phase 2 brings the core's filters)
  - the open chat's messages as text
  - a composer with the draft from `window.draft`, saved on each change, and send on Enter
  - every text from `texts`, and the page's title from `texts`

- [ ] **Step 1:** Write the failing tests in `WebShellUiTest`:
  - `itListsTheCoresChats`
  - `aChatOpensAndWhatsSentReachesTheCoreAndComesBack`
  - `whatAStrangerWritesIsShownAsTextNeverAsMarkup`
  - `aReloadComesBackWhereItWas`: open chat 2, type "hola", reload, and the chat and the draft are back
  - `twoTabsKeepTheirOwnPlace`
  - `theWebWindowSignsInSignsOutAndInAgain`, on a core with no session (`CoreWelcome` with demo)
  - `itSpeaksThePersonsLanguage`: with `I18n.use("es")`, the page shows the Spanish texts
  - `itIsUsableByKeyboardAlone`: Tab reaches the rail, the list, the composer and send; each has an accessible name
- [ ] **Step 2:** Write the failing `WebNoLogicTest`:
  - `theWebWindowHoldsNoTextOfItsOwn`: no string literal in `web/**/*.js` (outside `vendor/` and `contract.js`) is a
    sentence. That means two or more words, or a letter outside ASCII. Keys, CSS classes and selectors pass.
  - `theWebWindowCallsOnlyTheContract`: no `fetch(` outside `client.js`, and no `innerHTML` or
    `dangerouslySetInnerHTML` anywhere.
  - `theTokenIsNeverStored`: no `localStorage`; `sessionStorage` only for the window id, and only in `client.js`.
- [ ] **Step 3:** Write the failing `WebUsageTest`:
  - `everyMethodTheWebWindowCallsIsInTheContract`: it collects the `role_method` names imported from
    `contract.js`.
  - `theJavaWindowsUseIsInTheContract`: the role methods named by `ui/**` bytecode, read as `ArchitectureTest` does,
    all exist in `contract.json`, unless `NeverServed`.
  - Each list is written to `protocol/uses-web.txt` and `protocol/uses-java.txt`, and compared, as `ContractTest`
    does.
- [ ] **Step 4:** Run `./mvnw -q test -Pheadless-ui -Dtest='Web*Test,WebShellUiTest'`. Expected: FAIL.
- [ ] **Step 5:** Implement the shell and `--core --web-front`.
- [ ] **Step 6:** Run them again. Expected: PASS.
- [ ] **Step 7:** Look at it with the `snapshot` skill's approach: a headless Chrome screenshot of the shell, written
  as a PNG. Never on the person's screen.
- [ ] **Step 8:** Commit: `feat(web): the web shell on Preact, on the contract, from the core alone`.

### Task 13: The protocol document and the parity list

**Files:**
- Create: `docs/PROTOCOL.md`:
  - the endpoints (`/session`, `/rpc`, `/events`, `/roles`, `/file`, `/upload`) and the headers
  - the contract and its versions, handles, callbacks and their release, the window's state, and the errors
  - how to start a new window from `contract.json` and its examples
- Create: `docs/WEB-PARITY.md`: one row per feature of the inventory's Part 1, with the columns area, feature, web
  test, phase. A row without a test says `—` with its phase.
- Modify: `docs/ARCHITECTURE.md` ("The boundary": the contract, the handshake, handles, many windows),
  `src/main/java/app/unichat/wire/CLAUDE.md`, and `README.md` / `README.es.md` (the web window, one paragraph each)
- Test: `src/test/java/app/unichat/web/ParityListTest.java`

**Interfaces:**
- Produces: `ParityListTest.everyTestTheListNamesExists`, which matches `Class.method` against the compiled tests,
  and `theListCoversTheInventory`, which matches each Part 1 bullet against a row.

- [ ] **Step 1:** Write the failing `ParityListTest`.
- [ ] **Step 2:** Run it. Expected: FAIL (no list).
- [ ] **Step 3:** Write both documents, filling the phase 1 rows with Task 12's tests.
- [ ] **Step 4:** Run it. Expected: PASS.
- [ ] **Step 5:** Run the whole thing: `./mvnw verify -Pheadless-ui`, then `./mvnw test -Pover-the-wire`. Expected:
  BUILD SUCCESS, both.
- [ ] **Step 6:** Commit, then push `main`: `docs: the protocol for any window, and the web window's parity list`.

## After phase 1
Phases 2 to 9 each get their own plan, written when phase 1 is done. Each moves a family of the inventory's Part 2
into the core and builds its web screens (spec "Order"). Each plan starts from `docs/WEB-PARITY.md`'s rows for its
phase.
