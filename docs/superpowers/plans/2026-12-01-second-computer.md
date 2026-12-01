# A Second Computer Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A second computer signs in to the same cloud, opens the vault, and has Unichat back as on the first: settings and kept texts applied live, cookie/token networks signed in by themselves from a sealed `sessions` part, a list of what's still missing here (device networks, Google Messages elsewhere), and older kept texts above a chat.

**Architecture:** Each computer keeps its own server and bridges. `server` reads each cookie/token bridge's login values from its SQLite database (fields mapped in `bridge/SessionFields`, the spike's table); `cloud` seals them as one more vault part (`SessionsPart`, a merged `SyncedPart` with tombstones) and writes one sealed file per computer (`Computers`); the root hands what the vault carries to `matrix/SharedSignIn`, which submits it through the bridge's normal login. Kept texts move from room-id keys to a portable key (`protocol:channel[/receiver]`), so the second computer finds the first's texts for the same chat and shows the older ones as rows of their own above the timeline.

**Tech Stack:** Java 25, JavaFX 27, Jackson, sqlite-jdbc (read-only, as `server/AccountCheck`), JUnit 5, `FakeDav`/`VaultFixture`, `-Pheadless-ui`.

**Spec:** `docs/superpowers/specs/2026-12-01-second-computer-design.md`

## Global Constraints
- Everything has tests: each fix a test that fails without it (watched failing first, mutations only in a throwaway worktree, `src/test/CLAUDE.md`); each feature a test per thing it does, each screen and each way to reach it headless (`-Pheadless-ui`); cloud and network parts through fakes (`FakeDav`, `VaultFixture`, a fake provisioning `HttpServer` as `login/BridgeLoginTest`, `matrix/RestServer`). Tests never wait on time (`FxWait`, futures' `get()`, the code's own flush).
- Every user-facing text through `support/I18n`, in `messages.properties` (English) and `messages_es.properties` (Spanish) (`.claude/rules/i18n.md`); code, logs, file and cloud names in English.
- Accessibility: every control reachable by keyboard with an accessible text; fine at 160 % text, light, dark and high contrast (`src/main/java/app/unichat/ui/CLAUDE.md`, `.claude/rules/css-icons.md`).
- Java files < 800 lines, methods < 100 (Checkstyle). Already near the limit: `cloud/Cloud.java` (787), `ui/timeline/ThreadPane.java` (786), `matrix/MatrixChatService.java` (742): what a task adds there is a delegation of a few lines; a task that would cross 800 first moves a responsibility out (named in the task).
- Package rules (`docs/ARCHITECTURE.md`, `ArchitectureTest`): `cloud` knows only `settings`, `support`; `server` never `model`, `service`, `matrix`, `login`; `bridge`, `support`, `model` nothing above them. Types crossing server → cloud → matrix live in `support` (`SharedSession`); the field mapping both `server` and `matrix` use lives in `bridge` (`SessionFields`).
- Never log a secret: a session value is never in a log line, an exception message, a `toString` or a notice (`support/Redactor` rules; `MetaSessions` logs the class name only).
- Values from the cloud never reach a shell, a path or a tool option, and reach a bridge only as the login field of their own network (spec anti-goal).
- `sessions` exists only sealed: never plain, never moved in from plain, deleted with the vault; `NONE`/`LOCKED`/`DECLINED`/`REMOVED`/`UNRECOGNIZED`/`MISSING` send and apply nothing of it.
- Google Messages is never in `sessions` and never signed in by itself.
- Must work on Windows (paths through `Path`, no shell, `Locale.ROOT` for anything a program reads).
- Each commit ends with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`. Full check before the last commit: `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw verify -Pheadless-ui`.
- One test class alone: `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw test -Dtest=<Class> -Dsurefire.failIfNoSpecifiedTests=false -Djacoco.skip=true` (add `-Pheadless-ui` for `*UiTest`); written below as **RUN `<Class>`**.

## Review Focus
1. A value from the vault with a newline, a space or a control character (a Discord "token" `abc\n!discord logout`, a cookie with `;`) must never reach the bot chat or a step field it doesn't belong to: refused, shown as "sign in again", nothing sent. → Task 6 `aTokenThatIsntOneNeverReachesTheBot`, `aValueWithALineBreakIsRefusedAndNothingIsSubmitted`.
2. A plain `Unichat/Settings/unichat-sessions.json` planted in the account while the vault has none must never be moved into the vault nor signed in. → Task 5 `aPlainSessionsFilePlantedInTheAccountIsNeverMovedIn` (in `VaultMoveTest`).
3. A bridge database that can't be read (not installed yet, locked, mid-upgrade, the data folder moved) must never become a removal. → Task 4 `aDatabaseThatCantBeReadSaysNothing`, Task 5 `aBridgeThatCantBeReadNeverBuriesItsAccounts`.
4. An account removed on computer A while B is still signed in: B never sends it back, even after its bridge renews the cookies (Meta does). → Task 5 `aRemovalOnOneComputerIsNeverUndoneByAnotherStillSignedIn`.
5. A computer removed from the vault (no `COMPUTER` slot), or whose file doesn't open, must not appear in "what's missing" nor be named as where Google Messages is; a name from the account is one plain line. → Task 3 `aComputerRemovedFromTheVaultIsNotListed`, `aFileThatDoesntOpenIsSkippedAndNamed`.

---

### Task 1: Spike — which login values each cookie/token bridge keeps (notes only)

No product code. Order kept first: Tasks 4 and 6 code against its table.

**Files:**
- Modify: `src/main/java/app/unichat/server/CLAUDE.md` (a section "Shared sessions (second computer)")

**Interfaces:**
- Produces: the table Tasks 4 and 6 implement in `bridge/SessionFields`: per bridge id (`discord`, `twitter`, `instagram`, `facebook`, `linkedin`, `slack`): where the values are (`user_login.metadata` JSON path, or legacy Discord's `"user".discord_token`), the login flow id (`/v3/login/flows`), the step type (`cookies` / `user_input`), each step field id ← metadata path, and "replayable" or "link again".

- [ ] **Step 1: Get the pinned sources, read-only, outside the repo.** For each line of `src/main/resources/app/unichat/server/versions.env` among those six (Instagram is `mautrix/meta@v0.2607.0`, Messenger `mautrix/meta@v0.2610.0`, X the commit `8d47b077…`, Discord `v0.7.7` plus `native/patches/discord/`), `git clone --depth 1 --branch <tag>` (X: fetch the commit) into `<scratchpad>/bridges/<name>`, each in its own empty folder; nothing is built or run.
- [ ] **Step 2: Read, per bridge:** the `UserLoginMetadata` struct (bridgev2: `pkg/connector/*metadata*.go` / `dbmeta.go`), the login process (`pkg/connector/login*.go`: `GetLoginFlows`, `Start`, `SubmitCookies` / `SubmitUserInput` and which field ids it reads), and whether the stored values are the same ones submitted (Meta keeps a whole cookie jar; X `auth_token`/`ct0`; Slack a token plus the `d` cookie; LinkedIn captured headers). Discord v0.7.7 is the legacy bridge: no `user_login`; its token is `"user".discord_token` and the manual path is the bot command `login-token user <token>` (`ui/login/LoginChoosers`, `login/DiscordToken`). Never open the person's own databases (live secrets).
- [ ] **Step 3: Write the table** in `server/CLAUDE.md` with one row per bridge (columns above), and one line each for `gmessages` (excluded by name: one web session, spec), `whatsapp`/`telegram`/`signal` (device networks: never shared). A bridge whose submitted values aren't what it stores, or that needs a step only a person can do (LinkedIn's live headers if the spike finds the stored ones don't replay), is marked **link again**.
- [ ] **Step 4: Commit**

```bash
git add src/main/java/app/unichat/server/CLAUDE.md
git commit -m "docs(server): which login values each cookie bridge keeps, for shared sessions

Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

---

### Task 2: A portable key for kept texts, and moving the old files to it

Choice (spec left it open): **move once**, not a sealed map. Only the computer that wrote a file may rewrite it (each computer is the only writer of `texts/here`, `cloud/TextSync`), and that computer knows both keys (room id and the portable one), so it renames its own files the first time it sees each chat; `TextSync` then sends them under the new names and every other computer reads them. A map would need a second sealed part, read by every reader forever, and would still not cover a computer whose room ids no one else knows. Cost, accepted: the old names stay in the cloud as files no reader asks for (nothing in the cloud is ever deleted), and a chat the first computer no longer has keeps its old key.

The portable id: `protocol:channel`, plus `/receiver` when the bridge says which login a portal belongs to (`m.bridge` → `channel.fi.mau.receiver`, mautrix-go `event.BridgeInfoSection.Receiver`): bridgev2 sets it exactly where one network's two accounts would otherwise share a key (a DM with the same person). The spec's "account when one network has two" can't use `Chat.accountId()`: Matrix chats never set it (`ui/chats/ChatListPane.refreshAccountRow`). A chat with no bridge keeps its room id, so its key and files don't change.

**Files:**
- Modify: `src/main/java/app/unichat/service/ChatKeys.java` (`texts`), `src/main/java/app/unichat/model/Chat.java` (`textKey`), `src/main/java/app/unichat/matrix/MatrixRoom.java` (`bridgeReceiver`), `src/main/java/app/unichat/matrix/SyncProcessor.java` (~line 266: read `channel.fi.mau.receiver`), `src/main/java/app/unichat/matrix/RoomPreferences.java` (`keyOf` also sets the text key), `src/main/java/app/unichat/service/DemoChats.java`
- Modify: `src/main/java/app/unichat/autosave/TextLog.java` (keys by text key, `rekey`), `TextKeeping.java` (text key; moves a chat's files once), `TextCopy.java` (name by text key, old copy removed), `AutoSave.java` (`said`)
- Notes: `autosave/CLAUDE.md` ("key: 12 hex of the chat's portable id…"), `service/CLAUDE.md` (`ChatKeys.texts`)
- Test: `src/test/java/app/unichat/service/ChatKeysTest.java` (new), `matrix/SyncProcessorTest.java`, `autosave/TextLogTest.java`, `autosave/TextKeepingTest.java`, `autosave/TextCopyTest.java`

**Interfaces:**
- Produces: `public static String ChatKeys.texts(@Nullable String protocol, @Nullable String channelId, @Nullable String receiver, String roomId)` → `"<protocol>:<channel>"`, `"<protocol>:<channel>/<receiver>"`, or `roomId` when not bridged.
- Produces: `Chat.textKey()` / `setTextKey(@Nullable String)` (null until known: callers use `chat.id()` then).
- Produces: `static String TextLog.key(String textId)` (same hash, now over the portable id); `boolean TextLog.rekey(String oldId, String newId) throws IOException` (moves this computer's own files only; whether any moved).
- Produces (Task 9 uses it): `List<SavedText> TextLog.merged(String textId)` keyed by the portable id.

- [ ] **Step 1: Write the failing tests**
  - `ChatKeysTest.aBridgedChatIsItsProtocolAndChannel`: `texts("discord","123",null,"!r:a") == "discord:123"`.
  - `ChatKeysTest.aSplitPortalAddsItsReceiver`: `texts("whatsapp","573001@s.whatsapp.net","573009","!r:a") == "whatsapp:573001@s.whatsapp.net/573009"`.
  - `ChatKeysTest.aChatWithNoBridgeKeepsItsRoomId`: `texts(null,null,null,"!r:a") == "!r:a"`, and blank protocol or channel too.
  - `ChatKeysTest.theSameChatOnTwoServersHasOneKey`: rooms `!a:one` and `!b:two` with the same protocol/channel/receiver → equal.
  - `SyncProcessorTest.theBridgesReceiverIsKeptForTheChatsTextKey`: an `m.bridge` with `channel: {id, "fi.mau.receiver": "573009"}` → `chat.textKey() == "whatsapp:<id>/573009"`; without it → `"whatsapp:<id>"`; `prefKey()` unchanged (`"whatsapp:<id>"`: preferences keep their key).
  - `TextLogTest.filesUnderTheRoomsKeyMoveToThePortableOne`: files `here/<key("!r:a")> 2026-10.jsonl` and `… 2026-11.jsonl` → `rekey("!r:a","discord:123")` true; `merged("discord:123")` has every entry; no file under the old key remains in `here`.
  - `TextLogTest.aMoveIntoAMonthAlreadyThereAppendsAndLosesNothing`: both keys have `2026-11` → after `rekey`, `merged` has the union, each version once.
  - `TextLogTest.anotherComputersFilesAreNeverMoved`: `texts/<machine>/<oldkey> …` stays byte for byte after `rekey`.
  - `TextLogTest.aSecondMoveDoesNothing`: `rekey` again → false, files unchanged.
  - Replace `theKeyIsTheSameOnEveryComputerAndSaysNothingOfTheChat` with `theKeyIsTheSameOnEveryServerAndSaysNothingOfTheChat`: `key("discord:123")` is 12 hex, equal for the same portable id, contains neither "discord" nor "123".
  - `TextKeepingTest.aChatsOldFilesMoveTheFirstTimeItsPortableKeyIsKnown`: a chat with `textKey` null keeps under its room id; once `setTextKey("discord:123")` and `changed(id)`, the old files are under the new key and new texts append there (`afterTexts` waited).
  - `TextKeepingTest.textsFromAnotherServersRoomOfTheSameChatAreRead`: `texts/<machine>/<key("discord:123")> …` written with another room id inside → `AutoSave.said(m)` for this computer's room finds them.
  - `TextKeepingTest.arrivedMatchesThePortableKey`: `arrived(Set.of(key("discord:123")))` makes the chat's copy again.
  - `TextCopyTest.theReadableCopyTakesThePortableKeyAndTheOldOneGoes`: an old `Chat (Discord) <oldkey>.txt` in the folder → after a copy, only `Chat (Discord) <newkey>.txt`; `AutoSave.isTextCopy` true for both names.
- [ ] **Step 2: RUN** `ChatKeysTest`, `SyncProcessorTest`, `TextLogTest`, `TextKeepingTest`, `TextCopyTest` → fail (no `texts`, no `textKey`, no `rekey`).
- [ ] **Step 3: Implement.** `RoomPreferences.keyOf` sets `chat.setTextKey(ChatKeys.texts(room.bridgeProtocol, room.bridgeChannelId, room.bridgeReceiver, room.id))`; `DemoChats` sets it to the pref key's id. `TextKeeping` resolves a chat id to `textKey` (falls back to the id), keeps a `Set<String>` of chats already moved (in memory: the move is idempotent), and calls `log.rekey(chat.id(), textKey)` on the texts thread before the chat's first `record` or `merged`. `rekey`: for each `here/<old> <month>.jsonl`, append its lines to `here/<new> <month>.jsonl` (`endsALine` rule kept), then delete the old; clear `written` for both keys.
- [ ] **Step 4: RUN** the same → PASS. Then `bash .claude/hooks/java.sh Lessons <changed files>`.
- [ ] **Step 5: Commit** (`feat(autosave): kept texts keyed by the chat's portable id, old files moved once`, with the Co-Authored-By line).

---

### Task 3: This computer's name and its sealed file in the vault

**Files:**
- Create: `src/main/java/app/unichat/cloud/Computers.java` (this computer's file written, the others' read), `src/main/java/app/unichat/cloud/Computer.java` (public records)
- Modify: `cloud/VaultActions.java` (`computerName` reads `cloud.computerName` first; `renameHere`), `cloud/Vault.java` (`rewrap` with a label), `cloud/CloudVault.java` (`renameHere`), `cloud/VaultParts.java` (round: `Computers.sync` while `OPEN`), `cloud/Cloud.java` (`computers()`, `Personal` gains `signedHere`: if `Cloud.java` would pass 800 lines, first move `Texts` and `Personal` into `cloud/CloudInputs.java`, re-exported names kept for `UnichatApp`)
- Modify: `src/main/java/app/unichat/ui/settings/VaultPage.java` (open state: "Este equipo: <name> · Cambiar nombre"), `src/main/java/app/unichat/UnichatApp.java` (what's signed in here, from `svc.accounts()`)
- Notes: `cloud/CLAUDE.md` (vault section, one bullet), `ui/settings/CLAUDE.md`
- Test: `src/test/java/app/unichat/cloud/ComputersTest.java` (new, over `VaultFixture`), `cloud/VaultActionsTest.java`, `ui/settings/VaultPageUiTest.java`, `ui/SyncedSettingsUiTest.java` if it asks for the new key

**Interfaces:**
- Produces: `public record Computer.Signed(String network, String account, boolean working)` (network = protocol id, e.g. `gmessages`; account = its label, never a secret); `public record Computer(String machine, String name, Instant seen, List<Signed> signed)`.
- Produces: `Computers(Supplier<List<Computer.Signed>> here)`; `void sync(Storage sealed, Storage plain, Instant now) throws IOException`; `List<Computer> others()`; `static final String DIR = CloudAccount.ROOT + "/Computers"`; `static final Duration SEEN_EVERY = Duration.ofHours(1)`.
- Produces: `public List<Computer> Cloud.computers()` (the last open round's others; empty unless `OPEN`); `public CompletableFuture<@Nullable Void> CloudVault.renameHere(String name)`; setting `cloud.computerName` (machine-only by its `cloud.` prefix).

- [ ] **Step 1: Write the failing tests**
  - `ComputersTest.thisComputerWritesItsOwnFileSealedWithItsNetworksAndNoSecrets`: an open round with `here` = [whatsapp "Personal", gmessages "+57…"] → `Unichat/Computers/<HERE>.json` exists only under `Vault.ROOT` (the plain path has nothing), opens to name, `seen`, the two `Signed`; its bytes contain no field but `machine,name,seen,signed,network,account,working`.
  - `ComputersTest.unchangedItIsWrittenAgainOnlyOnceAnHour`: two rounds 10 min apart with the same `here` → one `put`; a round `SEEN_EVERY` later → a second; a change of `here` → at once.
  - `ComputersTest.othersAreReadWithTheirNames`: `VaultFixture.anotherComputer(OTHER, "Portátil")` writes its file → `others()` has one `Computer(OTHER, "Portátil", …)`.
  - `ComputersTest.aComputerRemovedFromTheVaultIsNotListed`: OTHER's file there, its slot removed → `others()` empty.
  - `ComputersTest.aFileThatDoesntOpenIsSkippedAndNamed`: OTHER's file damaged → `others()` without it; the round's `Notice` names OTHER (as `textsDamaged` does), the round goes on.
  - `ComputersTest.aNameFromTheAccountIsOnePlainLine`: OTHER's name `"A‮b\nc"` + 100 chars → `others().get(0).name()` equals `VaultView.label` of it (one line, no format marks, 64 chars).
  - `ComputersTest.onlyNamesOfOursBecomeFiles`: a file `../x.json` or `notauuid.json` under `Computers` → never read, never a path here.
  - `ComputersTest.notOpenNothingIsWrittenOrRead`: `LOCKED` and `NONE` rounds → no `put` under `Computers`, `others()` empty.
  - `VaultActionsTest.aNameChosenHereIsTheComputersLabel`: `cloud.computerName = "Oficina"` → a new vault's own slot label "Oficina"; unset → the hostname rule as today.
  - `VaultActionsTest.renamingRewritesThisComputersSlotLabel`: `renameHere("Casa")` → `Vault.computers(plain).get(HERE) == "Casa"`; the vault still opens with this computer's key.
  - `VaultPageUiTest.thisComputersNameCanBeChangedByKeyboard`: open vault page shows "Este equipo: <name>"; Tab to "Cambiar nombre", Enter, type, Enter → the line shows the new name, `renameHere` called once; Esc leaves it as it was; the field has an accessible text.
- [ ] **Step 2: RUN** `ComputersTest`, `VaultActionsTest`, `VaultPageUiTest` → fail.
- [ ] **Step 3: Implement.** `Computers.sync` runs in `VaultParts`' open round over `SealedStorage` after the vault's own parts; it lists `DIR` on the sealed storage, keeps names matching `Ids.ours` + `.json`, and filters by `Vault.computers(plain).keySet()`. JSON through Jackson, each string through `VaultView.label` on read. `renameHere` is a vault job (`Cloud.onWorker(job, true)`) that sets the setting and rewrites the own `COMPUTER` slot with the new label (`Vault.rewrap(..., String label)`). The root passes `here` as `svc.accounts()` mapped to `Signed(a.network().protocolId(), ui.chats.Accounts.name(a), a.status() == AccountStatus.CONNECTED)`.
- [ ] **Step 4: RUN** the same → PASS.
- [ ] **Step 5: Commit** (`feat(cloud): each computer's name and a sealed file of what's signed in on it`).

---

### Task 4: Reading each bridge's shared session

Split from Task 5: reading the bridges is `server`'s, sealing is `cloud`'s, and a reviewer can accept one without the other.

**Files:**
- Create: `src/main/java/app/unichat/support/SharedSession.java`, `src/main/java/app/unichat/bridge/SessionFields.java`, `src/main/java/app/unichat/server/BridgeSessions.java`
- Modify: `src/main/java/app/unichat/server/LocalServer.java` (`sharedSessions()`), `docs/ARCHITECTURE.md` (support and bridge rows), `bridge/CLAUDE.md`
- Test: `src/test/java/app/unichat/support/SharedSessionTest.java`, `bridge/SessionFieldsTest.java`, `server/BridgeSessionsTest.java` (SQLite files made in `@TempDir` with the bridgev2 `user_login` schema of mautrix-go `00-latest.sql` and legacy Discord's `"user"` table)

**Interfaces:**
- Produces: `public record SharedSession(String bridge, String account, Instant at, boolean gone, Map<String, String> fields)` with `key()` = `bridge + "/" + account`, `String valuesHash()` (SHA-256 of the sorted fields), `toString()` naming bridge, account, `at`, `gone` and the field **names** only; `static SharedSession gone(String bridge, String account, Instant at)`.
- Produces: `bridge/SessionFields`: `public static boolean shared(String bridge)` (exactly the spike's replayable bridges; never `gmessages`, `whatsapp`, `telegram`, `signal`); `public static Optional<Map<String, String>> fromMetadata(String bridge, String metadataJson)`; `public static Optional<Map<String, String>> fromLegacyDiscordToken(String token)`; `public static Optional<String> flow(String bridge)` (the flow id; empty for Discord: bot command); `public static boolean valid(String bridge, String fieldId, String value)` (one line, no control characters, ≤ 8 KiB, and for Discord `login/DiscordToken`'s pattern copied as a `bridge` constant since `bridge` can't use `login`).
- Produces: `server/BridgeSessions(Path dir, BridgeStates states)`; `Map<String, List<SharedSession>> read(Instant now)`: a bridge appears only when its database was read; each present login is one entry, `fields` empty when its state isn't `CONNECTED` or its values don't map (Meta's erased cookies). Re-reads a database only when its `.db` or `-wal` size or mtime changed since the last read.
- Produces: `public Map<String, List<SharedSession>> LocalServer.sharedSessions()`.

- [ ] **Step 1: Write the failing tests**
  - `SharedSessionTest.itNeverPrintsAValue`: `toString()` of one with `fields={"cookies":"sessionid=SECRET"}` doesn't contain "SECRET", contains "cookies".
  - `SharedSessionTest.theHashIgnoresOrder`: same fields in another insertion order → same `valuesHash()`.
  - `SessionFieldsTest.<bridge>MapsTheSpikesFields` (one per replayable bridge in the spike's table): its metadata sample (shape from the spike, made-up values) → exactly the table's field ids and values.
  - `SessionFieldsTest.googleMessagesAndDeviceNetworksAreNeverShared`: `shared("gmessages")`, `"whatsapp"`, `"telegram"`, `"signal"` false; `fromMetadata` of each empty.
  - `SessionFieldsTest.metadataWithoutTheValuesMapsToNothing`: `{"cookies":{}}` for instagram → empty.
  - `SessionFieldsTest.aValueWithALineBreakOrControlCharacterIsNotValid`: `valid("twitter","auth_token","a\nb")`, `"a\u0000b"`, a 9 KiB string → false; `valid("discord","token","x y")` false; a token of the real shape → true.
  - `BridgeSessionsTest.aWorkingLoginsValuesAreRead`: `twitter.db` with one `user_login` row, `BridgeStates` CONNECTED for it → one entry, the mapped fields, account = the row's `id`.
  - `BridgeSessionsTest.aLoginNotReportedWorkingIsPresentWithoutValues`: state `BAD_CREDENTIALS` → one entry, `fields` empty.
  - `BridgeSessionsTest.metasErasedCookiesArePresentWithoutValues`: instagram row with `"cookies":{}` and CONNECTED → `fields` empty.
  - `BridgeSessionsTest.legacyDiscordsTokenIsRead`: `discord.db` with `"user"(mxid, discord_id, discord_token)` → one entry, field `token`, account = `discord_id`.
  - `BridgeSessionsTest.aDatabaseThatCantBeReadSaysNothing`: a missing `slack.db`, a file that isn't SQLite, a database without `user_login` → `slack` absent from the map (never an empty list).
  - `BridgeSessionsTest.googleMessagesIsNeverRead`: a `gmessages.db` with a login → absent.
  - `BridgeSessionsTest.anUnchangedDatabaseIsNotReadAgain`: second `read` with the same size and mtime → same map, the database not opened (a counting `Connection` opener passed by the test constructor).
  - `BridgeSessionsTest.itOpensTheDatabaseReadOnly`: after `read`, the file's bytes and mtime are unchanged and a write through the same connection settings fails.
- [ ] **Step 2: RUN** `SharedSessionTest`, `SessionFieldsTest`, `BridgeSessionsTest` → fail.
- [ ] **Step 3: Implement** as the interfaces say; read-only `SQLiteConfig` as `AccountCheck`; the database path from `BridgeConfig.database`; a failure logs the bridge and `e.getClass().getSimpleName()` only.
- [ ] **Step 4: RUN** the same → PASS; `ArchitectureTest` → PASS.
- [ ] **Step 5: Commit** (`feat(server): read each cookie bridge's working login values for the vault`).

---

### Task 5: The `sessions` part of the vault

**Files:**
- Create: `src/main/java/app/unichat/cloud/SessionsPart.java`
- Modify: `cloud/Cloud.java` (`Part.SESSIONS("unichat-sessions.json")`, `Part.plain()`; `Personal` gains `sessions` and `sessionsArrived`), `cloud/VaultParts.java` (the part joins `parts`; `gone()` forgets it), `cloud/VaultMove.java` (`find`: only `Part.plain()` files are taken in), `cloud/CloudVault.java` (`forgetHere` forgets it), `UnichatApp.java` (wiring: `LocalServer.get()::sharedSessions`)
- Notes: `cloud/CLAUDE.md` (vault section: what travels sealed gains "sessions"; the move's rule), `docs/PRIVACY.md` and `docs/PRIVACIDAD.md` (the vault now carries the sign-in values of cookie networks)
- Test: `src/test/java/app/unichat/cloud/SessionsPartTest.java` (new, `VaultFixture`), `cloud/VaultMoveTest.java`, `cloud/VaultOutTest.java`, `cloud/CloudVaultTest.java`

**Interfaces:**
- Consumes: `SharedSession` (Task 4); `Cloud.Personal`.
- Produces: `SessionsPart(Path stored, Supplier<Map<String, List<SharedSession>>> read, Consumer<List<SharedSession>> arrived)`; `SyncedPart part()`; `static Map<String, SharedSession> merge(Map<String, SharedSession> mine, Map<String, SharedSession> theirs)` (pure); `void forget()`. `stored` = `<data>/cloud-sessions.json`, written owner-only through `SafeFile.replace(…, true)`.
- Produces: `arrived` receives the vault's live (not `gone`) entries after each open round in which they changed, and once after the first open round of a session (Task 6 consumes it).
- Machine keys: `cloud.sessions.here` (keys this computer's bridges held at its last read), `cloud.sessions.buried` (keys a removal elsewhere buried here).

Rules `local(now)` applies, in this order (the algorithm the tests pin):
1. A bridge missing from `read` (unreadable): its keys stay as stored, never buried.
2. A present key in `buried`: skipped while present; dropped from `buried` once absent (signed out here).
3. A present key with values whose `valuesHash` differs from the stored one: stored with `at = now`.
4. A present key without values (not working, Meta erased): the stored values stay (last that worked).
5. A key in `here` absent now, its bridge read: `SharedSession.gone(…, now)`.
Adopting (`merge`): per key, the later `at` wins; a `gone` adopted for a key present here adds it to `buried`.

- [ ] **Step 1: Write the failing tests**
  - `SessionsPartTest.aWorkingSessionGoesUpSealedOnly`: an open round with one X entry → `Vault.ROOT/Settings/unichat-sessions.json` exists and opens to it; the plain path doesn't exist; `cloud-sessions.json` is owner-only (POSIX where supported).
  - `SessionsPartTest.anotherComputersSessionArrives`: OTHER's sealed part with an Instagram entry → `arrived` gets it once; a second unchanged round → not again.
  - `SessionsPartTest.renewedValuesReplaceTheOldOnes` / `notWorkingValuesNeverReplaceTheLastThatWorked` (rule 3, rule 4).
  - `SessionsPartTest.signingOutHereSendsARemoval`: present then absent (bridge read) → the vault's entry is `gone`, `arrived` lacks it.
  - `SessionsPartTest.aBridgeThatCantBeReadNeverBuriesItsAccounts` (rule 1).
  - `SessionsPartTest.aRemovalOnOneComputerIsNeverUndoneByAnotherStillSignedIn`: OTHER sends `gone` for K; here K is present with old values → after adopting, the vault keeps `gone`; here's bridge renews K's values → still `gone`; K absent here then present again with new values → a live entry, `at` after the `gone`.
  - `SessionsPartTest.aNewSignInAfterARemovalWins`: here `gone` at t1; K appears here at t2 → live entry at t2 in the vault.
  - `SessionsPartTest.mergeTakesTheLaterOfEachKey` (pure: entry vs entry, entry vs `gone`, both sides' other keys kept).
  - `SessionsPartTest.googleMessagesNeverGoesUpEvenIfReadByMistake`: `read` returning a `gmessages` entry → not in the sealed part.
  - `SessionsPartTest.nothingIsSentOrAppliedUnlessOpen`: `NONE`, `LOCKED`, `DECLINED`, `REMOVED`, `UNRECOGNIZED`, `MISSING` (each through `VaultFixture`) → no `put` of the part, `arrived` never called.
  - `VaultMoveTest.aPlainSessionsFilePlantedInTheAccountIsNeverMovedIn`: a plain `Settings/unichat-sessions.json`, the vault without one → after the move the vault still has none, `arrived` never called, the plain file is named as a stray (`Status.moving().strays()`), never deleted.
  - `VaultMoveTest.onlySettingsAndTheAisFilesAreTakenIn`: plain `unichat-secrets.json`, `-pinned`, `-transcripts` planted → not taken in (the same rule closes the gap for the vault's own parts).
  - `VaultOutTest.turningTheVaultOffDeletesTheSessionsAndNeverPutsThemBackPlain`: after `turnOffVault` no `unichat-sessions.json` anywhere in the account, `cloud-sessions.json` gone here.
  - `CloudVaultTest.forgettingTheVaultHereForgetsTheSessionsKeptHere`: `forgetHere` → `cloud-sessions.json`, `cloud.sessions.here`, `cloud.sessions.buried` gone.
- [ ] **Step 2: RUN** `SessionsPartTest`, `VaultMoveTest`, `VaultOutTest`, `CloudVaultTest` → fail.
- [ ] **Step 3: Implement.** The part is `SyncedPart.merged(Part.SESSIONS.path(), "sessions", local, adopt)` (a `Bundle` whose settings map is key → entry JSON), added to `VaultParts.parts` so it rides the vault's own round, `SealedStorage`, `VaultReseal` and `VaultOut`'s "never plain" as secrets and pins do. `adopt` returns whether this computer holds keys the account lacks. `Part.plain()` is true for `SETTINGS` and `AI` only, and `VaultMove.find` takes only those (`CloudNames`' plain renames are left as they are).
- [ ] **Step 4: RUN** the same plus `SealedStorageTest`, `VaultRotateTest`, `CloudNamesTest` → PASS.
- [ ] **Step 5: Commit** (`feat(cloud): sessions of cookie networks travel sealed in the vault, with removals`).

---

### Task 6: Signing in by itself from the vault

**Files:**
- Create: `src/main/java/app/unichat/matrix/SharedSignIn.java`, `src/main/java/app/unichat/service/SignInOutcome.java`
- Modify: `service/BridgeAccess.java` (two methods), `matrix/MatrixChatService.java` (delegation only), `matrix/BridgeAccounts.java` (hands `SharedSignIn` its accounts), `UnichatApp.java` (`Personal.sessionsArrived` → `BridgeAccess.signInShared`; each finished outcome a toast through the window and a desktop notification through `notifier`)
- Create: `src/main/java/app/unichat/ui/login/SharedSignInLines.java` (each outcome as a line: network, account, state, why; "Iniciar sesión de nuevo" on a failure → `AccountsPane.startLogin(n)`)
- Modify: `ui/login/AccountsPane.java` (`showList` shows `SharedSignInLines` above the accounts while any exist)
- Notes: `matrix/CLAUDE.md`, `ui/login/CLAUDE.md`
- Test: `src/test/java/app/unichat/matrix/SharedSignInTest.java` (fake provisioning `HttpServer` as `BridgeLoginTest`, `RestServer` for the bot chat), `src/test/java/app/unichat/SessionsWiringTest.java`, `src/test/java/app/unichat/ui/login/SharedSignInLinesUiTest.java`

**Interfaces:**
- Consumes: `SharedSession`, `SessionFields.flow/valid` (Task 4); `BridgeLogin.flows/start/submit/accounts/cancel`; `BotChat.query(Network, String)`.
- Produces: `public record SignInOutcome(Network network, String account, State state, @Nullable String why)` with `enum State { SIGNING_IN, SIGNED_IN, FAILED }`.
- Produces: `CompletableFuture<List<SignInOutcome>> BridgeAccess.signInShared(List<SharedSession> sessions)`; `List<SignInOutcome> BridgeAccess.sharedSignIns()` (latest per account; `accountsChanged` told on each change).
- Produces: `SharedSignIn(Function<Network, @Nullable BridgeLogin> logins, Preparer prepare, BotQuery bot, Duration wait)` with `interface Preparer { void prepare(Network n) throws Exception; }`, `interface BotQuery { String query(Network n, String command) throws IOException, InterruptedException; }`; one sign-in at a time on its own thread; `wait` bounds a Discord reply (tests: `Duration.ZERO` for the timeout path).
- Produces (root, for the test): `static Consumer<List<SharedSession>> UnichatApp.signInFrom(ChatService svc)`.

- [ ] **Step 1: Write the failing tests**
  - `SharedSignInTest.anAccountMissingHereIsSignedInThroughTheBridgesOwnSteps`: fake bridge with flow `cookies` whose step asks for the spike's field ids, whoami empty → one `POST /v3/login/start/cookies`, one `submit` with exactly those fields, step `complete` → outcome `SIGNED_IN`, `loginFinished(n)` called.
  - `SharedSignInTest.anAccountAlreadyHereIsLeftAlone`: whoami lists K's id → no start, no outcome.
  - `SharedSignInTest.onlyTheFieldsTheStepAsksForAreSent`: the entry carries an extra field → not in the request body.
  - `SharedSignInTest.expiredValuesFailAndSaySignInAgain`: the bridge answers `M_FORBIDDEN` → `FAILED`, `why` the bridge's message (no value in it), the step cancelled.
  - `SharedSignInTest.aStepOnlyAPersonCanDoFailsWithoutWaiting`: after submit the bridge asks `display_and_wait` or a `2fa_code` → cancelled, `FAILED`.
  - `SharedSignInTest.theSameFailedValuesAreNotTriedAgain`: the same entry arrives in the next round → no request; new values for it → tried.
  - `SharedSignInTest.discordGoesThroughTheBotsLoginToken`: legacy Discord entry → `bot.query(DISCORD, "login-token user <token>")` once; reply saying it worked → `SIGNED_IN`; no reply within `wait = ZERO` → `FAILED`.
  - `SharedSignInTest.aTokenThatIsntOneNeverReachesTheBot`: token `"abc\n!discord logout"` → no query, `FAILED`.
  - `SharedSignInTest.aValueWithALineBreakIsRefusedAndNothingIsSubmitted`: a cookie field with `\n` → no request to the bridge, `FAILED`.
  - `SharedSignInTest.googleMessagesAndDeviceNetworksAreNeverSignedIn`: entries for `gmessages`, `whatsapp` → no request, no outcome.
  - `SharedSignInTest.aBridgeThatWontPrepareFailsThatOneAndTheOthersGoOn`: `prepare` throws for X → X `FAILED`, Instagram `SIGNED_IN`.
  - `SharedSignInTest.eachOutcomeIsToldAsItHappens`: listener sees `SIGNING_IN` then `SIGNED_IN` for each, in order.
  - `SharedSignInTest.noValueIsEverLogged`: capture `System.err` through the run with failures → contains neither the token nor any cookie value.
  - `SessionsWiringTest.whatTheVaultCarriesGoesToABridgeServiceOnly`: `signInFrom(mock)` with a `MockChatService` → nothing; with a fake `BridgeAccess` → `signInShared` called with the entries.
  - `SharedSignInLinesUiTest.eachSignInAndEachFailureIsShownWithAWayBack`: a fake service with outcomes (one `SIGNED_IN`, one `FAILED`) → two lines with network and account; the failed one's "Iniciar sesión de nuevo" reachable by Tab, has an accessible text naming the network, and Enter starts that network's login; at 160 % text nothing is cut (`SettingsLayoutUiTest`'s measure).
- [ ] **Step 2: RUN** `SharedSignInTest`, `SessionsWiringTest`, `SharedSignInLinesUiTest` (`-Pheadless-ui`) → fail.
- [ ] **Step 3: Implement.** Per entry: `SessionFields.shared` and every value `valid`, else `FAILED` with no request; `prepare(n)`; skip when `logins.apply(n).accounts()` has the account; Discord: `bot.query`; else `flows()` must hold `SessionFields.flow(bridge)` → `start` → the step's type must be `cookies` or `user_input`, its field ids ⊆ the entry's → `submit` → `complete` or cancel and `FAILED`. Remember the `valuesHash` of each failure in memory. Texts: `sharedSignIn.signingIn`, `.signedIn`, `.failed`, `.again` in both languages.
- [ ] **Step 4: RUN** the same → PASS; `ArchitectureTest` → PASS.
- [ ] **Step 5: Commit** (`feat(matrix): cookie networks in the vault sign in by themselves; each one shown`).

---

### Task 7: "Recuperar desde la nube" on a fresh Unichat

Where: the local server and the cloud only exist once `LoginView` started the server (`UnichatApp.showMain` creates `Cloud`), so the first screen that can offer it is the empty main window: the chat list's "no network yet" state and Ajustes → Cuentas with no account, next to "Agregar cuenta" (the person's "next to signing in to a network").

**Files:**
- Create: `src/main/java/app/unichat/ui/settings/CloudConnectForm.java` (moved out of `CloudPage.connectForm`/`signInForm`/`davForm` unchanged, plus an `onConnected` hook), `src/main/java/app/unichat/ui/settings/RecoverPane.java`
- Modify: `ui/settings/CloudPage.java` (uses `CloudConnectForm`; `static @Nullable Cloud current()`), `ui/login/AccountsPane.java` (`showRecover()`; the empty list's button), `ui/chats/ChatListPane.java` (the `noNetwork` empty state's button, given a `Runnable` by `MainView`), `ui/MainView.java` (`showRecover()`)
- Notes: `ui/settings/CLAUDE.md`, `ui/login/CLAUDE.md`
- Test: `src/test/java/app/unichat/ui/settings/RecoverPaneUiTest.java` (new, extends `VaultPageTestBase`), `ui/settings/CloudSignInUiTest.java` (still passes on the moved form), `src/test/java/app/unichat/ui/chats/EmptyInboxRecoverUiTest.java`

**Interfaces:**
- Consumes: `Cloud.status().vault()`, `CloudVault.vaultView/openVault`, `VaultOpenForm`, `Cloud.syncNow`, `BridgeAccess.sharedSignIns` (Task 6), `MissingHere` (Task 8 adds it to the pane's last step).
- Produces: `public RecoverPane(Cloud cloud, ChatService svc, Consumer<String> toast)` (a `VBox`); its steps: connect (skipped when `CloudAccount.saved()` exists) → first round → by state: `OPEN` "applied" + sign-in lines; `LOCKED`/`DECLINED`/`REMOVED` `VaultOpenForm`; `NONE` "applied" + the note that sessions need the vault, with how to make one on the computer that has them (Ajustes → Nube → Bóveda → "Crear bóveda").
- Produces: `public void AccountsPane.showRecover()`; `public void MainView.showRecover()`.

- [ ] **Step 1: Write the failing tests**
  - `RecoverPaneUiTest.aFreshComputerConnectsOpensTheVaultAndGetsEverything`: `FakeDav` holding OTHER's open vault (settings with a theme, `preferences.json` with a favourite, a kept text, a pin) → connect through the form, type the password in `VaultOpenForm`, Enter → waits for the state `OPEN` then: the theme setting applied, the favourite in `adoptPreferences`, the pin in `PinnedMessages`, the text under `texts/<OTHER>/`; the pane says each part came.
  - `RecoverPaneUiTest.withoutAVaultThePlainPartsComeAndItSaysSessionsNeedOne`: plain account, no vault → settings applied; the line `recover.noVault` shown with the way to create it; no `VaultOpenForm`.
  - `RecoverPaneUiTest.aCloudAlreadyConnectedSkipsToTheVault`: `CloudAccount.saved()` set → no connect form, the open form first.
  - `RecoverPaneUiTest.aWrongPasswordSaysSoAndLetsTryAgain`: `cloud.error.vaultWrongSecret` shown, focus back in the field.
  - `RecoverPaneUiTest.aFailedConnectionSaysWhyAndStays`: FakeDav refusing → `settings.cloud.failed` with the reason, the form still there.
  - `RecoverPaneUiTest.everyStepByKeyboardWithAccessibleTexts`: each control reached by Tab, `getAccessibleText()` non-blank; layout fine at 160 % text and in high contrast (`SettingsLayoutUiTest`'s helper).
  - `EmptyInboxRecoverUiTest.theEmptyInboxOffersRecoveringFromTheCloud`: a bridge service with no account → the empty list shows "Recuperar desde la nube"; Enter opens Ajustes → Cuentas on `RecoverPane`; with an account → the button isn't there; the demo → not there.
  - `EmptyInboxRecoverUiTest.theEmptyAccountsListOffersItToo`: Ajustes → Cuentas with no account → the button beside "Agregar cuenta" opens `RecoverPane`.
- [ ] **Step 2: RUN** `RecoverPaneUiTest`, `EmptyInboxRecoverUiTest`, `CloudSignInUiTest`, `CloudPageUiTest` (`-Pheadless-ui`) → the new ones fail.
- [ ] **Step 3: Implement.** Move the connect form verbatim first (its tests green), then the pane: it listens through `Showing.whileShowing` (`ui/settings/CLAUDE.md` lesson) and draws from the status it reads in its `runLater`, never one passed from another thread; a step under way is never redrawn by a round (`VaultPage`'s `inStep` rule).
- [ ] **Step 4: RUN** the same → PASS; `snapshot` skill on Ajustes → Cuentas → Recuperar (light, dark, high contrast).
- [ ] **Step 5: Commit** (`feat(ui): recover from the cloud on a fresh Unichat`).

---

### Task 8: What's missing here

**Files:**
- Create: `src/main/java/app/unichat/ui/login/MissingHere.java` (pure: what to list), `src/main/java/app/unichat/ui/login/MissingHereList.java` (the rows)
- Modify: `ui/login/AccountsPane.java` (`showList`: the list under the accounts while non-empty), `ui/settings/RecoverPane.java` (its last step), `ui/login/LoginTexts.java` (ways in by network, if not already there)
- Test: `src/test/java/app/unichat/ui/login/MissingHereTest.java`, `src/test/java/app/unichat/ui/login/MissingHereListUiTest.java`

**Interfaces:**
- Consumes: `Cloud.computers()` (Task 3), `svc.accounts()`, `BridgeAccess.sharedSignIns()` (Task 6).
- Produces: `record MissingHere.Item(Network network, String account, Kind kind, @Nullable String computer, @Nullable Instant seen)` with `enum Kind { LINK_HERE /* QR or code */, SIGN_IN_AGAIN /* shared one that failed */, SIGNING_IN, GOOGLE_MESSAGES_ELSEWHERE }`; `static List<Item> MissingHere.of(List<Computer> others, List<Account> here, List<SignInOutcome> outcomes)`.

- [ ] **Step 1: Write the failing tests**
  - `MissingHereTest.aDeviceNetworkOnAnotherComputerIsToLinkHere`: other has whatsapp "Personal", here none → one `LINK_HERE`.
  - `MissingHereTest.whatsAlsoHereIsNotListed`: here has a whatsapp account → none (matched by network and label).
  - `MissingHereTest.aSharedSessionBeingSignedInOrFailedSaysSo`: an X outcome `SIGNING_IN` → `SIGNING_IN`; `FAILED` → `SIGN_IN_AGAIN`.
  - `MissingHereTest.googleMessagesElsewhereSaysWhereAndWhen`: other "Portátil" with gmessages working, seen t → `GOOGLE_MESSAGES_ELSEWHERE`, computer "Portátil", seen t; working here → nothing; not working there → `LINK_HERE`.
  - `MissingHereTest.twoComputersWithTheSameNetworkListItOnce`.
  - `MissingHereListUiTest.eachItemHasItsWayInByKeyboard`: `LINK_HERE` Enter → that network's login (`AccountsPane.startLogin`); `SIGN_IN_AGAIN` → the same; each row's accessible text says network, account and what to do.
  - `MissingHereListUiTest.bringingGoogleMessagesHereWarnsFirst`: "Traer aquí" → a warning naming the other computer ("…dejará de funcionar en Portátil"), Cancelar focused; Cancelar → nothing; "Traer aquí" again → Google Messages' login starts; never without the warning.
  - `MissingHereListUiTest.seenIsSaidInWords`: "en Portátil, visto hace 2 horas" through `Formats` (both languages).
  - `MissingHereListUiTest.fineAt160PercentAndHighContrast`.
- [ ] **Step 2: RUN** `MissingHereTest`, `MissingHereListUiTest` → fail.
- [ ] **Step 3: Implement** (`MissingHere.of` pure; rows built with `Labels`, the computer name only as a `Label`'s text, never markup).
- [ ] **Step 4: RUN** → PASS; `snapshot` of Ajustes → Cuentas with the list.
- [ ] **Step 5: Commit** (`feat(ui): what's missing on this computer, with its way in`).

---

### Task 9: Older kept texts above a chat

Where: a block at the top of the chat's list, only once the chat here has no older history to load (`ChatReader.hasOlder` false: Signal at once, WhatsApp after its months), so "Cargar mensajes anteriores" always goes first and nothing kept is shown twice. Only texts sent before the oldest message loaded here. As rows of their own in `ThreadRows` (never `Message`s), so menus, replies, forwarding, capture, unread counts and reactions, all built on `MessageRow`, never see them.

**Files:**
- Modify: `src/main/java/app/unichat/autosave/AutoSave.java` (`olderThan`), `autosave/TextKeeping.java`, `autosave/TextLog.java` (which machine each entry came from)
- Create: `src/main/java/app/unichat/autosave/KeptLine.java`, `src/main/java/app/unichat/ui/timeline/KeptTexts.java` (asks `AutoSave`, gives rows), `src/main/java/app/unichat/ui/timeline/KeptRowView.java`
- Modify: `ui/timeline/ThreadRows.java` (`Row` permits `KeptHeaderRow`, `KeptRow`), `ui/timeline/ThreadPane.java` (≤ 10 lines: hand the rows to `KeptTexts` and draw its rows; anything more goes in `KeptTexts`), `src/main/resources/app/unichat/css/*.css` (the kept rows' look, by tokens: `.claude/rules/css-icons.md`)
- Notes: `ui/timeline/CLAUDE.md`, `autosave/CLAUDE.md`
- Test: `autosave/TextKeepingTest.java`, `ui/timeline/ThreadRowsTest.java`, `src/test/java/app/unichat/ui/KeptTextsUiTest.java` (over `TimelineWindow`)

**Interfaces:**
- Consumes: `TextLog.merged(textId)` (Task 2); `Cloud.computers()` names (Task 3) through a `Function<String, String>` machine → name the root gives the window.
- Produces: `public record KeptLine(SavedText text, @Nullable String machine)` (`machine` null for this computer's own); `public CompletableFuture<List<KeptLine>> AutoSave.olderThan(Chat chat, Instant before)` (each message's latest version, oldest first).
- Produces: `public record ThreadRows.KeptHeaderRow(int count, @Nullable String computer) implements Row`, `public record ThreadRows.KeptRow(KeptLine line, boolean first, boolean last) implements Row`; `public static List<Row> ThreadRows.build(List<Message> messages, List<KeptLine> kept, boolean hasOlder, ZoneId zone)` (the old `build(messages, zone)` stays as `build(messages, List.of(), true, zone)`).

- [ ] **Step 1: Write the failing tests**
  - `TextKeepingTest.olderThanGivesWhatWasSaidBeforeAndWhereItCameFrom`: texts at t1 (OTHER), t2 (here), t3 → `olderThan(chat, t3)` = [t1 OTHER, t2 null]; an edited message once, its last version.
  - `ThreadRowsTest.keptRowsGoAboveOnlyAtTheChatsStart`: `hasOlder` true → no kept rows; false → header then rows, before the first `DayRow`.
  - `ThreadRowsTest.keptRowsAreNeverMessageRows`: `ThreadRows.build(messages, kept, false, zone)` → every `MessageRow`'s message is one of `messages`; the kept ones appear only as `KeptRow`s.
  - `KeptTextsUiTest.olderTextsShowAboveMarkedFromTheOtherComputer`: `TimelineWindow` with a chat at its start and two kept texts of OTHER "Portátil" → the header says "Textos guardados en Portátil" and the rows show sender, time and text above the first message.
  - `KeptTextsUiTest.theyCantBeRepliedForwardedReactedOrCaptured`: right click, Enter, the "⋯", a double click and a digit on a kept row → no menu, no reaction, the box empty; "Reenviar…" picking and "Capturar…" ranges never take one.
  - `KeptTextsUiTest.theyNeverCountAsUnread`: the chat's unread count unchanged and "Al día" still followed.
  - `KeptTextsUiTest.aStrangersHtmlShowsAsPlainText`: a kept text `<b>x</b><img src=…>` → drawn as those characters, no picture fetched.
  - `KeptTextsUiTest.theScreenReaderSaysTheyAreKeptCopies`: each row's accessible text "Copia guardada en Portátil, <sender>, <time>: <text>"; reachable by the timeline's arrow keys (`KeyboardUiTest`'s way).
  - `KeptTextsUiTest.readingTheChatStaysPutWhenTheyAppear`: `TimelineWindow.watch` while the kept rows arrive: the message read never moves (the scroll rules of `ui/timeline/CLAUDE.md`).
  - `KeptTextsUiTest.fineAt160PercentInLightDarkAndHighContrast`.
- [ ] **Step 2: RUN** `TextKeepingTest`, `ThreadRowsTest`, `KeptTextsUiTest` (`-Pheadless-ui`) → fail.
- [ ] **Step 3: Implement.** `KeptTexts` asks `olderThan` off the FX thread when the open chat's `hasOlder` turns false or its oldest message changes, and draws through `ThreadPane`'s coalescer; texts in `KeptRowView` are plain `Label`s (never `HtmlView`).
- [ ] **Step 4: RUN** the same plus `TimelineReadingUiTest`, `OlderMessagesButtonUiTest`, `KeyboardUiTest` → PASS; `snapshot` of a chat with kept rows (light, dark, high contrast, 160 %).
- [ ] **Step 5: Commit** (`feat(ui): older kept texts above a chat, marked, text only`).

---

### Task 10 (controller): notes, review, full check

- [ ] **Step 1:** `docs/ARCHITECTURE.md` rows (support: `SharedSession`; bridge: `SessionFields`), each package's notes as the tasks named, `docs/PRIVACY.md` ↔ `docs/PRIVACIDAD.md` in step.
- [ ] **Step 2:** Dispatch the `security-reviewer` agent on the branch's diff (values from the cloud into a bridge, the bot chat and the local file; nothing logged), then the `reviewer` agent; fix what they find, each fix with its test.
- [ ] **Step 3:** `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw verify -Pheadless-ui` → `BUILD SUCCESS`.
- [ ] **Step 4: Commit** (`docs: a second computer`, with the Co-Authored-By line).
