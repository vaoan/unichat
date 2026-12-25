# Web window, phase 7: signing in (implementation plan)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every decision the Java window still takes about signing in moves into the core, behind one per-window role
(`signIns`), and both windows draw it. That covers:
- the first screen's checks and words
- the network picker
- a bridge's own sign-in, step by step
- the bot-chat wizard
- the cookie networks
- Discord
- Telegram's keys first

The web window then does what the 5 phase-7 rows of `docs/WEB-PARITY.md` list, and the picker joins phase 6's
Accounts row.

**Architecture:**
- A sign-in lives in the window's place, as phase 2 named it:
  - the sheet `Sheet(SETTINGS, null, "addAccount")` is the picker;
  - `Sheet(SETTINGS, n, "addAccount")` is network `n`'s way in;
  - `Sheet(SETTINGS, null, "accounts")` is the accounts page that "back" leads to.

  `WindowState` doesn't change. Whoever sets that sheet starts the sign-in: the rail, an alert's fix, phase 6's "add",
  "add another" and "sign in again".
- The flow runs in the core (`service/WindowSignIns`, one per window id, kept by `WindowViews`). It starts when the
  window's place enters an `addAccount` sheet for a network and is cancelled when the place leaves it. A window that
  closes or reloads keeps its place, so it finds its sign-in where it was.
- What the window draws is one record, `SignIns.View`: a `Screen`, its texts, a QR or code, the fields to fill, the
  choices to press, a problem, a status. The window answers with `choose(id)`, `submit(values)`, `useCookieFile(file)`,
  `captured(values)` and `back()`.
- The pure rules move out of `ui/login` into `service` (texts, copy, fields, QR modules, bot commands) and `api`
  (`LoginUrls`). The runs are split by responsibility:
  - `BridgeFlowRun`: a bridge's API
  - `BotChatRun`: the bot chat
  - `CookieSources`: sessions found, a cookies.txt, Chrome, the window's own embedded site
  - `PickerView`
- Telegram's keys first reuses phase 6's `service/pages/TelegramKeysGroup` (see "Boundary with phase 6").
- Signing in to a site inside the window (`LoginWebView`) stays a Java-window ability. A window says
  `canEmbedSites(true)`, and only then does the core offer "Sign in here", with an `Embed` the window opens and whose
  values it hands back. A window that can't embed is offered Chrome, run by the core (`ChromeLogin`), wherever Chrome
  is installed.
- The web window draws `signIns` in `views/signin/*.js`, as an overlay while its place's sheet is `addAccount`. The
  Java window draws it in a new `ui/login/SignInPane`, and the old screens go: `BridgeLoginPane`, `LoginWizard`,
  `LoginChoosers`, `CookieFileButton`, `TelegramKeysForm` and what phase 6 leaves of `AccountsPane`.

**Tech Stack:** Java 25, JavaFX 27 (Java window only), ZXing core (QR modules, now in the core), Preact 10 + htm 3
(vendored, no build), headless Chrome over DevTools for the web tests, JUnit 5.

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md` (Order item 7; sections 1.3 "Signing in", 1.5, 1b,
6 and 7). Inventory: `docs/superpowers/specs/2026-12-21-web-window-inventory.md`: Part 1 "Signing in", Part 2
"Signing in", and "What a browser can't do the same way" (signing in in-app). Scope: the 5 rows of
`docs/WEB-PARITY.md` whose Phase is `7`, the picker (phase 6's Accounts row), and the first screen's remaining
decisions.

Paths are under `src/main/java/app/unichat/` unless they start otherwise. `web/` is
`src/main/resources/app/unichat/wire/web/`. Tests are under `src/test/java/app/unichat/`.

## Boundary with phase 6

These follow phase 6's plan (`docs/superpowers/plans/2026-12-23-web-window-phase-6-settings.md` on `web/phase-6`).

- **Telegram's keys.** Phase 6 builds `service/pages/TelegramKeysGroup` (Networks page). Phase 7's "keys first" step
  reuses it and builds no other (Task 8).
- **Shared sign-ins and X's PIN.** Phase 6 draws them, in Accounts and Recover, and checks the PIN
  (`SharedSignInsGroup`). Its "sign in again" sets `Sheet(SETTINGS, n, "addAccount")`, and phase 7's sign-in starts
  from there. Phase 7 owns starting and running every sign-in, and nothing of the lines or the PIN.
- **The picker and starting a sign-in are phase 7's:** `LoginTexts`, `startLogin`, and the risk notice. Phase 6's "add"
  and "add another" only set the sheet. Phase 7 adds the picker's test to the Accounts parity row (Task 10).
- **`ui/login/AccountsPane`.** Phase 6 removes the accounts list from it. Phase 7 removes what stays (the picker and
  the flows) in Task 9.
- **Per-window session or cloud.** Phase 7 needs neither. Where Task 8's `Context` needs the session, it reads phase 6's
  `WindowViews.session()` (`useSession`). It adds nothing of its own.

Where phase 7 depends on phase 6 code, and so the merge order: **Tasks 1–7 depend on nothing of phase 6.** Before
Task 8, merge `web/phase-6` (finished) into `web/phase-7`. Tasks 8–10 use these phase 6 types:
- `api/SettingsPages` (`Group`, `Item`, `Kind`, `Tone`);
- `service/pages/{Form, Context, Drawn, Steps, TelegramKeysGroup}`;
- `ui/settings/ItemControls`, and `ui/settings/SettingsWindow.show(Window, WindowRoles, Consumer<String>)`;
- `web/views/settings/items.js`.

So phase 6 merges to `main` before phase 7. Phase 6's code that still names `LoginTexts` (its `MissingHere` and
accounts page) names `service/SignInTexts` after that merge (Task 2's move).

## Files shared with phases 2 and 6 (merge plan)

This phase adds new files wherever it can. These are the only shared files it edits, each kept to the smallest change:

| File | What this phase changes |
|---|---|
| `src/main/resources/app/unichat/wire/contract.json`, `web/contract.js` | Regenerated only (`wire.Contract`). At a merge, regenerate them; never hand-merge. |
| `docs/protocol/uses-web.txt`, `uses-java.txt` | Regenerated only (`-Dunichat.writeUses=true`). At a merge, regenerate them. |
| `wire/Contract.java` | `CURRENT`'s major, raised once, in Task 6 (see Global Constraints). |
| `api/WindowRoles.java` | One component appended after the others: `SignIns signIns`. |
| `service/WindowViews.java` | `signIns(window)`, the component in `roles(window)`, letting the sign-ins go in `forget`, and a `start` overload taking an `Executor`. |
| `service/WindowStates.java` | One method added: `removePlaceListener`. |
| `wire/CoreRoles.java` | One constant (`SIGN_INS = "signIns"`) and one `roles.put` line, `perWindow`. |
| `wire/RemoteCore.java` | One more argument in `windowRoles(client)`. |
| `wire/NeverServed.java` | Entries for `BrowserSignIn.findSessions`, `fromCookieTxt`, `chromeFor`, `installedChrome` and `TelegramApiKeys.apiHash`. |
| `wire/WireServer.java` | The default uploads folder comes from `support/UploadFolder.path()` (one line). |
| `ui/settings/SettingsWindow.java` | After phase 6: its `addAccount` page passes `roles.signIns()` to `AccountsPane` (Task 9). |
| `api/SettingsPages.java`, `ui/settings/ItemControls.java`, `web/views/settings/items.js` | After phase 6 (Task 8): the item controls call a two-method `api/ItemActions` instead of the whole `SettingsPages`, so the sign-in's Telegram group is drawn by the same controls. |
| `web/ui.js` | Imports, and mounting `SignInSheet` while the place's sheet page is `addAccount`; the first screen's help link. |
| `web/client.js` | `fileAddress(handle)`, the same function and text as phase 2 Task 3's. If phase 2 merged first, use theirs. |
| `web/index.html` | One `<link rel="stylesheet" href="views/signin/signin.css">`. |
| `messages.properties`, `messages_es.properties` | New keys only, in one block at the end headed `# Signing in, web window phase 7`. |
| `src/test/java/app/unichat/service/BridgeDemo.java` | `bridgeLogin` returns `BridgeSignIn`, settable (`signIn`). |
| `docs/WEB-PARITY.md` | The 5 phase-7 rows' test column, and the picker's test appended to the Accounts row. |
| `docs/PROTOCOL.md` | A "Signing in" section only. |
| `wire/CLAUDE.md`, `service/CLAUDE.md`, `docs/ARCHITECTURE.md` | One line each about `signIns`, `NeverServed` and the `ui.login` row. |

Rules at a merge with phase 2:
- **The sheet's frame.** Phase 2 Task 3 brings `web/views/sheet.js` and `settings.js`. Once it is in, `SignInSheet` is
  drawn inside that sheet's frame (its page `addAccount`, through phase 6's `SettingsFrame` routing), and this phase's
  own overlay frame in `views/signin/sheet.js` goes.
- **Opening a chat.** Phase 2 Task 4 makes the Java window follow the place's chat. Once it is in, `SignInPane` stops
  calling `openChat` for the `technicalChat` choice, because the core's place change opens it.
- **`WindowViews.start`.** Its overloads keep every side's parameters, and the `Executor` goes last.

## Rulings on the spec

1. **One role for every sign-in** (`signIns`, per window). The spec's family lists the plan per network, the wizard's
   state, the bridge commands and field validation. They share one screen and one back stack, so splitting them would
   make each window glue them back together. The shared sign-in PIN, also in that family, is phase 6's (its Accounts
   page draws it).
2. **Where a sign-in lives.** It lives in the place's sheet (spec 1b, 10). Leaving the sheet cancels the sign-in, as
   closing the Java sheet did. A window that goes away without leaving it keeps the sign-in running. Each wait has the
   deadline it already had: a bridge's own timeout, and Chrome's 5 minutes (`ChromeLogin.MAX_WAIT`).
3. **"Signing in to a site inside the app"** (spec 1.5). It is a window's platform ability, like choosing a file.
   `LoginWebView` stays in the Java window. Which embed to open (cookies, captured headers, a token), and what counts as
   signed in (`BridgeCookies`, `DiscordToken`, `CookieSpec`), stay in `api`. A window that can't embed gets the core's
   Chrome, for every cookie network and Discord. Only LinkedIn got Chrome before, because only there did the embedded
   window fail.
4. **Secrets never travel from the core to a window** (spec "Constraints", security review). What a window receives
   holds no cookie value, token, password, Telegram hash or cookies.txt content:
   - Sessions found are labels (`BrowserSession`'s cookies stay in the core).
   - The Telegram hash is phase 6's `SECRET` item, its value always "".
   - A refusal never repeats a value.

   Secrets travel from a window to the core only as the person's own input: fields, a pasted text, an uploaded
   cookies.txt, or what the Java window's embed captured. Each is checked, never logged, and never echoed back.

   Five getters leave the wire for every window that isn't on this disk (`NeverServed`), because each hands out a
   secret or a program's path:
   - `findSessions` and `fromCookieTxt` (cookie values);
   - `apiHash`;
   - `chromeFor` and `installedChrome` (Chrome's path, which would become a downloadable handle).

   A cookies.txt uploaded to the core is deleted the moment it is read, whether it was read well or not. A file the
   Java window names on its own disk is never deleted.
5. **The QR.**
   - A bridge's QR reaches the window as its modules (`SignIns.Qr`, rows of `0`/`1`), drawn by the window. It is a
     short-lived login secret, and it never goes to disk.
   - The bot's QR is already a picture in the chat. It comes as a `Path`, which the wire turns into a handle for the web.
6. **The first screen** (row done in phase 1). Its last decisions move to `Welcome`:
   - a blank field is refused by the core with `login.fillAll` (the web drops `required`);
   - a failure says the person's words (`Errors.shown`), the same in both windows;
   - the help link's address comes from the core.

## Global Constraints
- Every window is only a window. No rule, list, wording, validation or meaningful timer stays in `ui/login` or goes in
  `web/`. A decision copied into the core while the Java window keeps its own is not done. By the end of Task 9, the
  Java window calls the core's version (spec "Anti-goals").
- Phases 1, 1b and phase 2's Tasks 1–2 are in: `WindowState.Sheet`, `WindowStates.addPlaceListener`, `WindowViews`,
  `WindowRoles`, `Toasts`, `support/Later`, `ManualLater`, and `web/WebSteps` exist. Phase 6 is merged in before Task 8.
- What arrives from a bridge (flow names, instructions, the bot's replies, account names) and from a chat is written
  by others. It reaches the page only as text, never through `innerHTML`. It never reaches a shell or a command line:
  a value sent to a bot goes through `BotCommands`, which refuses line breaks and anything outside a value's shape.
- Values (cookies, tokens, passwords, the Telegram hash, a pasted text) never appear in a log line, an exception's
  message, a `toString`, a toast, a view, or an answer to any window. Tests capture `System.err` to show it.
- The core's blocking work (`prepareBridge`, `flows`, `start`, `submit`, `await`, Chrome) runs on an `Executor` that
  `WindowViews` gives (`Thread.ofVirtual()` per task in the app). Tests pass a direct or manual one. No test waits
  on time: the scripted bridge's `await` blocks on a latch the test releases (`src/test/CLAUDE.md`).
- Each change to a role is followed, in the same task, by:
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract`,
    with both generated files committed (`ContractTest`)
  - `./mvnw -o -q test -Dtest=WebUsageTest -Dunichat.writeUses=true`, with `docs/protocol/uses-web.txt` and
    `uses-java.txt` committed
- Contract versions:
  - Every task but Task 6 only adds, which is a minor change.
  - Task 6 removes methods from what windows are served, which is breaking. It sets `Contract.CURRENT`'s major to one
    above the highest of three: HEAD's, `git show web/phase-2:src/main/java/app/unichat/wire/Contract.java`'s and
    `web/phase-6`'s.
  - At a merge where both sides broke since their base, the merged major is one above both.
- Texts go through `I18n`. Reuse the existing keys (`login.*`, `accounts.*`, `settings.telegram.*`). These are the
  only new ones, in both properties files:
  - `common.close`
  - `login.help.address`: the BRIDGES.md link, kept as a text so the core owns it
  - `login.discord.badToken`
  - `login.wizard.tooLong`
  - `login.pane.signInChromeA11y`

  The web gets every text from `texts_text` or a view (`WebNoLogicTest`).
- Accessibility:
  - every web and Java control is reached by keyboard and has the accessible name the view gives;
  - a choice card is a `button`; the QR has the view's `a11y` as its `aria-label`;
  - the problem line is `role=alert`, and the status line `role=status`;
  - it is fine at 160 % text and in high contrast.
- Java files stay under 800 lines and methods under 100, with no copied code (CPD, 100 tokens). `ArchitectureTest`
  holds: `service` doesn't reach `ui`, `api` only `model`/`support`, and `ui` talks to `service`.
  - Between Tasks 3 and 9, the Java window keeps its old flows while the core grows its own. If CPD flags a pair in
    the meantime, the task that made it deletes the Java half (as Task 9 would), with its UI tests ported.
- UI tests run headless only (`-Pheadless-ui`). Chrome is never started by a test except `HeadlessChrome`. The core's
  Chrome sign-in is a fake in every test (`FakeBrowserSignIn`), and the real one runs only under
  `-Dunichat.chromeTests=true`.
- "Run `<args>`" in a step means
  `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o -q test -Dcheckstyle.skip -Djacoco.skip=true <args> -Dsurefire.failIfNoSpecifiedTests=false`.
  The machine is shared: run only the task's tests until the last task.
- Every fix found along the way gets the repo's lesson triple: a test, a Lessons line, and a `lessons.tsv` check where a
  pattern can catch it.

## Review Focus
1. **The person leaves while the core waits.** The Back or close comes while a QR waits on `await`, a submit is on its
   way, or Chrome is open. The bridge's login is cancelled and Chrome closes at once. A late answer from the bridge
   never redraws a screen the person left, and never starts a new one. Tests:
   - Task 4 `BridgeFlowRunTest.leavingCancelsTheLoginAndALateAnswerChangesNothing`;
   - Task 4 `CookieSourcesTest.leavingClosesChromeAtOnce`.
2. **The window goes and comes back mid-sign-in** (the Java window's process ends, the tab reloads). The sign-in goes
   on in the core and the window finds the same screen. Starting the same network again doesn't start a second login.
   Tests:
   - Task 3 `SignInsTest.aWindowThatComesBackFindsItsSignInWhereItWas` and `startingTheSameNetworkAgainKeepsTheRunning`;
   - Task 4 `WebBridgeSignInUiTest.aReloadFindsTheSameStep`.
3. **A secret crossing the wire.**
   - A cookie, token, password, Telegram hash or cookies.txt never shows in a view, a toast, an error's message, the
     contract served to the web, or `System.err`.
   - The uploaded cookies.txt is gone once read, even when it's unreadable.

   Tests: Task 4 `SignInSecretsTest.aRefusedValueIsNeverRepeated`, `CookieSourcesTest.anUploadedCookieFileIsDeletedOnceReadAndThePersonsOwnNever`;
   Task 6 `SignInSecretsTest.noSecretReachesAWindowOrTheLog`, `CoreRolesTest.secretGettersAreNeverServedToAPage`;
   Task 8 `TelegramFirstTest.theHashIsNeverInTheView`.
4. **A value that would become a second bot command or a bad request.**
   - A Discord "token" with a line break (`abc\n!discord logout`).
   - A pasted text over 64 KiB.
   - A phone `+57 (300) 123-4567`.
   - A bridge's field pattern Java can't compile (`(?<x`).

   Each is refused in the person's words, or cleaned as the Java window cleaned it, and nothing malformed is sent.
   Tests: Task 2 `BotCommandsTest.aTokenWithALineBreakIsRefusedNeverSent`, `SignInFieldsTest.aPatternJavaCantReadIsLeftToTheBridge`,
   `SignInFieldsTest.aPhoneIsCleanedThenNeedsItsCountryCode`; Task 5 `BotChatRunTest.aPasteTooLongIsRefused`; Task 7
   `DiscordSignInTest.aCapturedValueThatIsntATokenIsRefused`.
5. **What a bridge says is hostile or new.**
   - A flow named `<img src=x onerror=…>`, an instruction 3,000 characters long, or a step type Unichat doesn't know
     (`webauthn`).
   - A pressed Continue twice.

   Each shows as text, an unknown step offers the bot chat, and the double press sends once. Tests: Task 4
   `WebBridgeSignInUiTest.aBridgesWordsAreTextAndAnUnknownStepOffersTheBotChat`,
   `BridgeFlowRunTest.aSecondSubmitWhileTheFirstIsOnItsWayIsIgnored`.

---

### Task 1: The first screen in the core's words

**Files:**
- Modify: `api/Welcome.java` (`helpAddress()`), `CoreWelcome.java`, `ui/login/LoginView.java`, `web/views/signin.js`,
  `web/ui.js` (pass the help link)
- Create: `support/Said.java`: an exception whose message is the person's text (`implements Errors.Told`)
- Test: `CoreWelcomeTest.java` (create if absent), `ui/login/LoginViewUiTest.java`, `web/WebSignInUiTest.java` (new)

**Interfaces:**
- Produces:
  - `String Welcome.helpAddress()`: `I18n.t("login.help.address")`. `NONE` answers "".
  - `final class Said extends Exception implements Errors.Told`, built as `Said(String text, @Nullable Throwable cause)`.
    `getMessage()` is the text.
  - `CoreWelcome.login(server, user, password)`:
    - with any field blank after `strip()`, it fails at once with `Said(I18n.t("login.fillAll"))`;
    - every failure of `login`, `useLocal` and `demo` is `Said(Errors.shown(cause), cause)`.

- [ ] **Step 1: Write the failing tests.**
  - `CoreWelcomeTest.aBlankFieldIsRefusedBeforeAnythingIsAsked`: `login(" ", "u", "p")` fails with a `Said` whose
    message is `login.fillAll`'s text, and no `MatrixLogin` is reached (a server address that would throw if dialled).
  - `CoreWelcomeTest.aRefusalIsSaidInThePersonsWords`: a login to an unreachable `http://127.0.0.1:1` fails with a
    `Said` whose message equals `Errors.shown` of its cause.
  - `WebSignInUiTest.theFirstScreenSaysWhatTheCoreSays`:
    - submitting the empty form shows `#error` with `login.fillAll`'s text, and no input has `required`;
    - `#help` has `href` = `welcome.helpAddress()` and `rel` with `noopener`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest=CoreWelcomeTest` and
  `-Pheadless-ui -Dtest=WebSignInUiTest`. Expected: compilation fails, because `Said` and `helpAddress` are missing.
- [ ] **Step 3: Implement it.**
  - `LoginView` drops its own blank check and shows `Errors.shown(err)`. It is the Said's message, and both windows show
    the same.
  - `helpLink` opens `welcome.helpAddress()`.
  - `signin.js` drops `required` and gets `help` from `ui.js` (`welcome_helpAddress()`, asked in `leave()`).
  - Regenerate the contract (minor) and the uses lists.
- [ ] **Step 4: Run the tests until they pass.** Run `-Dtest=CoreWelcomeTest`, then
  `-Pheadless-ui -Dtest='WebSignInUiTest,WebShellUiTest,LoginViewUiTest,WebNoLogicTest'`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(core): the first screen's checks and words are the core's`.

### Task 2: The sign-in rules leave the Java window

The pure rules move as they are, with their tests. The Java window calls them where they now live. Nothing changes
for the person.

**Files:**
- Move with `git mv`, and their tests with them, to `src/test/java/app/unichat/service/`:
  - `ui/login/LoginTexts.java` → `service/SignInTexts.java`. `rootMessage` goes; its callers use `Errors.shown`.
  - `ui/login/LoginCopy.java` → `service/SignInCopy.java`, with `LoginCopyTest` → `SignInCopyTest`.
  - `ui/login/LoginUrls.java` → `api/LoginUrls.java` (`login/LoginUrlsTest` stays where it is, with its import changed).
- Create:
  - `service/SignInFields.java`: `BridgeLoginPane.invalid`, `sampleDigits`, the phone cleaning, the input kinds and
    placeholders. `BridgeLoginPaneTest`'s phone, pattern and code-hint cases move to `SignInFieldsTest`.
  - `service/QrCodes.java`: ZXing's encode as modules. `qrDecodesBackToTheBridgesData` moves to `QrCodesTest`.
  - `service/BotCommands.java`: `LoginChoosers`' `!<id> login-token user <token>` and the cookies' JSON.
  - `api/SignIns.java`, holding only `enum Input` and `record Qr` for now (Task 3 completes it).
- Modify: `ui/login/{BridgeLoginPane,LoginWizard,LoginChoosers,AccountsPane,MissingHereList,CookieFileButton,LoginView,DiscordServersPage,LoginWebView}.java`.
  They call the moved code.
- Test: `service/{SignInTextsTest,SignInCopyTest,SignInFieldsTest,QrCodesTest,BotCommandsTest}.java`

**Interfaces:**
- Produces (all `public final class`, static, pure):
  - `SignInTexts`, the same methods as `LoginTexts` minus `rootMessage`: `method`, `instructions`, `qrNetwork`,
    `sessionLabel`, `missingMessage`, `loggedIn`, `failed`, `asksInput`, `promptFor`.
  - `SignInCopy`: `choices(Network, List<Flow>)`, `step(Network, Step)`, `digits(String)`, `fieldLabel(Field)`, and
    the records `Choice`, `StepText`, as `LoginCopy` had them.
  - `SignInFields`:
    - `@Nullable String invalid(BridgeSignIn.Field f, String value)`: the person's words, or null
    - `String cleaned(BridgeSignIn.Field f, String typed)`: `strip()`; a `phone_number` also loses `[\s()\-]`
    - `String placeholder(BridgeSignIn.Field f)`: `"+57 300 123 4567"`, `sampleDigits(pattern)`,
      `login.field.emailExample`, or ""
    - `SignIns.Input input(BridgeSignIn.Field f)`: `select` with options gives CHOICE, `password` PASSWORD,
      `phone_number` PHONE, `2fa_code` CODE, `email` EMAIL, and anything else TEXT
    - `String label(BridgeSignIn.Field f)`: `fieldLabel`, wrapped in `login.field.optional` when optional
    - `static String sampleDigits(@Nullable String pattern)`
  - `enum SignIns.Input { TEXT, PASSWORD, PHONE, CODE, EMAIL, CHOICE, LONG_TEXT }` and
    `record SignIns.Qr(int size, List<String> rows)`.
  - `QrCodes.modules(String data): SignIns.Qr`: the matrix with a 1-module margin, rows of `'1'` (dark) and `'0'`.
  - `BotCommands`:
    - `String discordToken(Network n, String token)` gives `"!" + n.protocolId() + " login-token user " + token`. It
      throws `IllegalArgumentException(I18n.t("login.discord.badToken"))`, without the value, unless
      `DiscordTokens.isUserToken(token)`.
    - `String cookies(SessionCookies c)` gives `c.toBridgeJson()`. It refuses any value with a control character or a
      line break, with the same kind of message.

- [ ] **Step 1: Write the new failing tests** (the moved ones come along unchanged except their class names):
  - `SignInFieldsTest.aPhoneIsCleanedThenNeedsItsCountryCode` (Review Focus 4): `cleaned(phone, " +57 (300) 123-4567 ")`
    is `"+573001234567"`. `invalid(phone, "3001234567")` is `login.pane.phoneFormat`'s text.
  - `SignInFieldsTest.aPatternJavaCantReadIsLeftToTheBridge` (Review Focus 4): a field with pattern `(?<x` and value
    `"1"` gives null.
  - `SignInFieldsTest.eachFieldTypeHasItsInputAndPlaceholder`: `2fa_code` with `^[0-9]{4}$` gives CODE and `"1234"`.
  - `QrCodesTest.theModulesDecodeBackToTheBridgesData`: rows drawn to a `BufferedImage` decode with `QRCodeReader` to
    `"2@abc"`. Every row has `size` characters.
  - `BotCommandsTest.aDiscordTokenGoesAsTheBotsCommand`: a valid-shaped token gives `"!discord login-token user " + t`.
  - `BotCommandsTest.aTokenWithALineBreakIsRefusedNeverSent` (Review Focus 4): `t + "\n!discord logout"` throws, and
    the message doesn't contain `t`.
  - `BotCommandsTest.aCookieWithALineBreakIsRefused`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='SignInFieldsTest,QrCodesTest,BotCommandsTest'`.
  Expected: compilation fails.
- [ ] **Step 3: Move and create the classes.**
  - `BridgeLoginPane.qr(data, size)` draws `QrCodes.modules(data)`.
  - `LoginChoosers` builds its two messages with `BotCommands`.
  - Delete `BridgeLoginPaneTest` once its cases live in `SignInFieldsTest` and `QrCodesTest`.
- [ ] **Step 4: Run the tests until they pass.** Run
  `-Dtest='SignIn*Test,QrCodesTest,BotCommandsTest,LoginUrlsTest,MissingHereTest,ArchitectureTest'`, then
  `-Pheadless-ui -Dtest='BridgeLoginUiTest,AccountsPaneBridgeUiTest,MissingHereListUiTest,LoginCaptureUiTest,LoginViewUiTest'`.
  Expected: PASS.
- [ ] **Step 5: Commit** `refactor(core): the sign-in rules are the core's`.

### Task 3: The `signIns` role and the picker

Row: the picker, which phase 6's Accounts row gets in Task 10.

**Files:**
- Create:
  - `api/SignIns.java` (the role and its records; completes what Task 2 declared)
  - `service/WindowSignIns.java`: one window's sign-in. It follows the place, holds the current screen and
    dispatches to the runs.
  - `service/SignInPlans.java`
  - `service/PickerView.java`
  - `web/views/signin/sheet.js`, `web/views/signin/parts.js`, `web/views/signin/signin.css`
- Modify: the shared files of the header for this role (`WindowRoles`, `WindowViews`, `WindowStates`, `CoreRoles`,
  `RemoteCore`, `ui.js`, `index.html`)
- Test: `service/SignInsTest.java`, `service/SignInPlansTest.java`, `web/WebSignInUiTest.java`

**Interfaces:**
- Consumes: `WindowStates.addPlaceListener` (phase 2) and the new `removePlaceListener`; `Toasts.tell`; Task 2's classes.
- Produces:
  - `interface SignIns`, served as `signIns`, `perWindow`:
    - `View view()`
    - `void start(@Nullable Network n)`: the window's sheet becomes `Sheet(SETTINGS, n, "addAccount")`
    - `void choose(String choiceId)`
    - `void submit(Map<String, String> values)`: the view's fields, by id
    - `void useCookieFile(Path file)`: a handle on the wire
    - `void captured(Map<String, String> values)`: what the window's embedded site gave
    - `void back()`
    - `void canEmbedSites(boolean yes)`
    - `void onChanged(@Nullable Runnable l)`

    Task 8 adds `set` and `press`.
  - Its records and enums:
    - `enum Screen { NONE, PICKER, TELEGRAM_KEYS, WORKING, FLOWS, STEP, COOKIES, DISCORD, BOT_CHAT, DONE, FAILED }`
    - `enum Look { PRIMARY, SECONDARY, LINK, CARD, FILE }`. FILE is a choice the window answers by letting the person
      pick a file, then calling `useCookieFile`.
    - `record View(Screen screen, String title, @Nullable String back, String heading, String step, List<String> lines, String note, @Nullable Shown shown, List<Field> fields, String submit, List<Choice> choices, String status, boolean busy, String problem, @Nullable String problemField, @Nullable Embed embed)`.
      `back` is the back button's accessible name, or null when there is none. "" means none for every other text.
      Task 8 appends `SettingsPages.@Nullable Group keys`.
    - `record Shown(Kind kind, @Nullable Qr qr, @Nullable Path picture, String text, String a11y, String copy, String note)`,
      with `enum Kind { QR, CODE, EMOJI }`. `copy` is the copy button's text, "" when there is none.
    - `record Field(String id, String label, Input input, String placeholder, String initial, List<String> options, String help)`
    - `record Choice(String id, String title, String detail, Look look, boolean enabled, boolean more, String badge, String a11y, String chat)`:
      - `more` means listed under "More options";
      - `badge` is a pill such as "2 connected";
      - `chat` is the chat a choice opens.

      `badge` and `chat` are "" when unused.
    - `record Embed(Mode mode, Network network, BridgeSignIn.@Nullable CookieParams params)`, with
      `enum Mode { COOKIES, CAPTURE, TOKEN }` and `public CookieSpec spec()`: `CookieSpec.forNetwork(network)` without
      params, `BridgeCookies.spec(network, params)` with them.
  - `SignInPlans.plan(ChatService svc, Network n, TelegramApiKeys keys, BrowserSignIn browser): Plan`, with
    `enum Plan { BRIDGE_API, TELEGRAM_KEYS_FIRST, BOT_COOKIES, BOT_DISCORD, BOT_PLAIN }`. This is
    `AccountsPane.startLogin`'s order, moved:
    1. a `BridgeAccess` whose `bridgeLogin(n)` is not null: TELEGRAM with `!keys.saved()` gives TELEGRAM_KEYS_FIRST,
       otherwise BRIDGE_API;
    2. otherwise `isCookieNetwork` gives BOT_COOKIES;
    3. otherwise DISCORD gives BOT_DISCORD;
    4. otherwise BOT_PLAIN.

    Until Task 8, TELEGRAM_KEYS_FIRST shows WORKING `accounts.preparing`, like every run not built yet. No test
    relies on it, and the Java window keeps its own form until Task 9.
  - `PickerView.of(ChatService svc): View`:
    - title `accounts.add`, heading `accounts.pickNetwork`, note `accounts.riskNotice`, back `common.back`;
    - one CARD per bridged network in `Network.values()` order, with id `network:<NAME>`;
    - each card's detail is `SignInTexts.method(n)`, or `accounts.bridgeMissing` and `enabled=false`;
    - its badge is `accounts.connectedCount` when the network has accounts;
    - its a11y is as `AccountsPane.showPicker` said it.
  - `WindowViews`:
    - `SignIns signIns(String window)`: the same `WindowSignIns` per window while its sheet is `addAccount`, a fresh
      one otherwise.
    - `start(svc, states, later, clock, Executor work)`. The existing overloads give `r -> Thread.ofVirtual().start(r)`.
  - `WindowStates.removePlaceListener(BiConsumer<String, Place> l)`.
  - `choose("network:<NAME>")` is `start(n)`.
  - `back()`: from PICKER it gives `Sheet(SETTINGS, null, "accounts")`. From any network's screen it cancels the run
    and gives the picker.

- [ ] **Step 1: Write the failing core tests.**
  - `SignInPlansTest.eachNetworkGoesItsWay`: on `BridgeDemo` with a scripted `bridgeLogin`:
    - TELEGRAM without keys gives TELEGRAM_KEYS_FIRST, and with keys BRIDGE_API.
    - Without `bridgeLogin`, INSTAGRAM gives BOT_COOKIES, DISCORD BOT_DISCORD and SIGNAL BOT_PLAIN.
  - `SignInsTest`, on `WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), clock, Runnable::run)`:
    - `startingWithNoNetworkShowsThePicker`: the view's screen is PICKER, with one card per bridged network, and a
      network whose bridge is missing is disabled.
    - `aSheetSetFromElsewhereStartsTheSignIn`: `states.of("a").showSheet(new Sheet(SETTINGS, SIGNAL, "addAccount"))`
      (the rail, an alert, phase 6's "sign in again") gives the Signal flow's first screen.
    - `eachWindowHasItsOwnSignIn`: window `a` on SIGNAL, window `b` on the picker.
    - `aWindowThatComesBackFindsItsSignInWhereItWas` (Review Focus 2): a second `signIns("a")` sees the same view.
    - `startingTheSameNetworkAgainKeepsTheRunning` (Review Focus 2): `start(SIGNAL)` twice gives one `addAccount`.
    - `leavingTheSheetEndsTheSignIn`: `closeSheet()` gives screen NONE and the run cancelled. `WindowViews` holds no
      `WindowSignIns` for `a` afterwards.
    - `backFromThePickerIsTheAccountsPage`.
    - `everyChangeIsTold`: `onChanged` hears each screen change.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='SignInPlansTest,SignInsTest'`. Expected: compilation
  fails, because `SignIns` is incomplete and `WindowSignIns` is missing.
- [ ] **Step 3: Implement the role and serve it.**
  - `WindowSignIns` listens to the place. On entering `addAccount` with network `n` it asks `SignInPlans` and starts
    the screen. On leaving, it cancels and drops itself from `WindowViews`.
  - Until Tasks 4–7, a plan whose run isn't built yet shows WORKING with `accounts.preparing`.
  - Serve `signIns` in `CoreRoles.full` with `views::signIns` as `perWindow`, and `RemoteCore.windowRoles` adds it.
  - Regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing web test** in `WebSignInUiTest`, on `CoreAlone` with `BridgeDemo`:
  - `thePickerListsEveryNetworkTheCoreGives`:
    - `signIns.start(null)` from the test shows `#sign-in .choice` per card, with title, detail, badge and
      `aria-label`;
    - a disabled card has `disabled`;
    - Tab reaches every card, and Enter on one starts it (`place.sheet.network`);
    - Back gives the accounts page.
- [ ] **Step 5: Implement the web views.**
  - `sheet.js`: the `SignInSheet` component.
    - On mount it registers `signIns_onChanged` and asks `signIns_view`; on unmount it gives null.
    - It draws a `section role=dialog aria-modal=true aria-labelledby` with the title, back and close
      (`window_closeSheet`).
  - `parts.js`:
    - `Fields`: one labelled input per field, by `input`; `aria-invalid`, and focus on `problemField`.
    - `Choices`: a `button` per choice, with the `more` ones under a toggle.
    - `Shown`: the QR as an SVG of `rect`s from `rows`; a picture by `fileAddress`; a code with copy.
    - `Problem`, `Status`.
  - `ui.js` mounts `SignInSheet` while `place.sheet.kind === 'SETTINGS' && place.sheet.page === 'addAccount'`.
- [ ] **Step 6: Run the tests until they pass.** Run `-Dtest='SignInPlansTest,SignInsTest,ContractTest,CoreRolesTest'`,
  then `-Pheadless-ui -Dtest='WebSignInUiTest,WebShellUiTest,WebBarsUiTest,WebNoLogicTest'`. Expected: PASS.
- [ ] **Step 7: Commit** `feat: signing in has its own role, starting with the picker`.

### Task 4: A bridge's own sign-in, step by step, in the core

Row: through a bridge's API (`BridgeSignIn.flows/start/submit/await/cancel`).

**Files:**
- Create:
  - `service/BridgeFlowRun.java`: `BridgeLoginPane`'s flow without drawing
  - `service/CookieSources.java`: a cookie step's sessions, file, embed and Chrome (for `chromeFor`)
  - `support/UploadFolder.java`
  - `src/test/java/app/unichat/service/ScriptedBridgeSignIn.java`
  - `src/test/java/app/unichat/login/FakeBrowserSignIn.java`
- Modify: `service/WindowSignIns.java`, `wire/WireServer.java` (the uploads folder), `service/BridgeDemo.java` (test),
  `web/views/signin/*.js`
- Test: `service/BridgeFlowRunTest.java`, `service/CookieSourcesTest.java`, `service/SignInSecretsTest.java`,
  `web/WebBridgeSignInUiTest.java`

**Interfaces:**
- Consumes: Task 2's `SignInCopy`, `SignInFields`, `QrCodes`; Task 3's role.
- Produces:
  - `BridgeFlowRun(Network n, BridgeAccess access, Executor work, Consumer<View> show, Runnable done, Runnable useBotChat)`,
    with `void begin()`, `void choose(String id)`, `void submit(Map<String,String> values)` and `void cancel()`. Its
    screens:
    1. WORKING `accounts.preparing` while `prepareBridge` runs. Its failure is FAILED `accounts.prepareFailed`; a
       login gone once prepared is FAILED `login.pane.failed`.
    2. FLOWS: `SignInCopy.choices` as CARDs `flow:<id>`, those `advanced` with `more=true`. One choice goes straight
       to it, and none is FAILED `login.pane.noFlows`.
    3. STEP: `step` is `login.pane.step` with N, where a refreshed QR (same `stepId`) keeps N. `heading` and `lines`
       come from `SignInCopy.step`.
       - `display_and_wait` gives a `Shown` (QR modules, a CODE with copy, or EMOJI) and status
         `login.pane.waitingPhone`, and `await` runs on `work`.
       - `user_input` gives `Field`s from `SignInFields` and submit `common.continue`.
       - `cookies` gives `CookieSources`' choices.
       - any other type gives `login.pane.unsupported` and a choice `botChat`, which runs `useBotChat`.
    4. DONE: `login.step.connected`, `login.pane.chatsComing`, choice `done`. `done` calls `loginFinished(n)`, tells
       the window's toast `login.wizard.connected`, and gives the accounts page.
    5. FAILED: `login.pane.failed` with `problem` = `login.pane.detail` of the bridge's message, and choice `retry`.
  - FAILED's `problem` is the bridge's message with every value submitted in this run replaced by "…".
  - `submit`:
    - It cleans and checks every field in order (`SignInFields`). The first refusal sets `problem`/`problemField` and
      sends nothing.
    - An optional field left empty is left out.
    - While a submit or await is on its way, `busy` is true, and another `submit` or `choose` is ignored.
  - `cancel()` stops listening first. Then it calls `api.cancel(step)` on `work` for a step not complete, and
    `ChromeRun.cancel()`. Any answer arriving after it is dropped.
  - `CookieSources(Network n, BrowserSignIn browser, boolean embeds, Executor work)`:
    - `List<Choice> choices(CookieParams params, String status)`:
      - `session:<i>` per `findSessions(BridgeCookies.spec(n, params))`, titled
        `login.pane.useMySession(Profile)`. The values stay inside.
      - `here` (Look SECONDARY), only when `embeds`: its `Embed` is CAPTURE when
        `BridgeCookies.needsWindowCapture(params)`, otherwise COOKIES.
      - `chrome`, when `browser.chromeFor(n)` isn't null.
      - `file` (Look FILE), unless the step needs a capture.
    - `@Nullable Map<String,String> values(String choiceId)`: a session's values, by `BridgeCookies.values`.
    - `CookieTxtResult read(Path file)`: `browser.fromCookieTxt(file, spec)`. Then, in a `finally`, it deletes the
      file when its real path is under `UploadFolder.path()`'s. A MISSING result gives
      `SignInTexts.missingMessage`.
    - `void chrome(CookieParams params, Consumer<@Nullable Map<String,String>> then)`: runs
      `browser.chrome(n, params, path)` on `work`. The screen is WORKING `login.pane.chromeWait` with choice `cancel`.
    - `void cancel()`.
  - `support/UploadFolder.path()`: `DataDir.of().resolve("cache").resolve("uploads")`. `WireServer`'s default uses it.
  - `ScriptedBridgeSignIn implements BridgeSignIn` (test):
    - `flows`, `starts` (flow id to Step), `afterSubmit` (a queue);
    - `afterAwait`, waiting for `release()`;
    - `submitted` (the values maps), `cancelled`.
  - `BridgeDemo.signIn`: a settable `@Nullable BridgeSignIn`, which `bridgeLogin` returns.
  - `FakeBrowserSignIn implements BrowserSignIn` (test): settable `sessions`, `chrome` (a path or null),
    `chromeAnswer`, `cookieTxt` (a result) and `readFiles`; and `chromeCancelled`.

- [ ] **Step 1: Write the failing core tests.**
  - `BridgeFlowRunTest`, with `ScriptedBridgeSignIn` and a direct executor except where it says:
    - `twoFlowsAreOfferedAndOneGoesStraightIn`: WhatsApp's `qr` and `phone` give two CARDs in `SignInCopy` order. A
      hidden flow (Telegram `bot`) is never offered.
    - `aQrWaitsThenTheLoginEnds`: the QR step's `shown.qr` equals `QrCodes.modules("2@abc")`. After `release()`,
      DONE. `done` calls `loginFinished(WHATSAPP)`.
    - `aRefreshedQrKeepsItsStepNumber`.
    - `aPhoneIsCheckedThenSentCleaned`: `submit(phone_number="300")` gives a problem and sends nothing.
      `"+57 300 123-4567"` sends `"+573001234567"`.
    - `aSecondSubmitWhileTheFirstIsOnItsWayIsIgnored` (Review Focus 5): with a manual executor, two `submit`s give one
      submitted.
    - `anUnknownStepOffersTheBotChat` (Review Focus 5): type `webauthn` gives the `botChat` choice, which runs
      `useBotChat`.
    - `aFailureSaysTheBridgesWordsAndRetries`: `start` throwing `BridgeLoginException("M_FORBIDDEN", "nope")` gives
      FAILED with problem containing "nope". `retry` asks `flows` again.
    - `leavingCancelsTheLoginAndALateAnswerChangesNothing` (Review Focus 1): on a waiting QR step, `cancel()` calls
      `api.cancel`. A `release()` after it shows nothing new, and `onChanged` is silent.
  - `CookieSourcesTest`:
    - `sessionsFoundAreLabelsAndTheirCookiesStayInside`: the choices' text never contains a session's values, and
      `values("session:0")` is `BridgeCookies.values(params, cookies)`.
    - `hereOnlyForAWindowThatEmbeds`: `embeds=false` gives no `here`. `embeds=true` with LinkedIn's params gives
      `Embed(CAPTURE…)`.
    - `anUploadedCookieFileIsDeletedOnceReadAndThePersonsOwnNever` (Review Focus 3):
      - a file under `UploadFolder.path()` is gone after `read`, even when the fake says ERROR;
      - a file in `@TempDir` stays.
    - `leavingClosesChromeAtOnce` (Review Focus 1): `cancel()` during `chrome` calls the run's `cancel`.
  - `SignInSecretsTest.aRefusedValueIsNeverRepeated` (Review Focus 3): a password and a phone refused, and a bridge
    answering `BridgeLoginException` whose message repeats the value. The view's texts, the toast and the captured
    `System.err` never contain the typed values: the core's detail drops any submitted value from the bridge's message
    (`String.replace(value, "…")`).
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='BridgeFlowRunTest,CookieSourcesTest,SignInSecretsTest'`.
  Expected: compilation fails.
- [ ] **Step 3: Implement `BridgeFlowRun` and `CookieSources`.**
  - `WindowSignIns` runs `BridgeFlowRun` for BRIDGE_API (and, from Task 8, after TELEGRAM_KEYS_FIRST).
  - `useCookieFile` and `captured` reach the cookie step in progress. A `captured` with no embed offered to this
    window is ignored.
- [ ] **Step 4: Write the failing web tests** in `WebBridgeSignInUiTest`, on `CoreAlone` with `BridgeDemo` +
  `ScriptedBridgeSignIn`:
  - `aBridgesOwnSignInGoesStepByStep` (parity row bridge API):
    - the WhatsApp card shows two `.choice` cards; the QR card shows `svg.qr[aria-label]` with as many rows as the
      view;
    - after `release()`, the done screen shows, and Done gives the accounts page and the toast;
    - then the phone flow: a short number shows `#problem` and focuses `#field-phone_number`, and a right one shows
      the code with its copy button.
  - `aCookieStepOffersSessionsAndAFile`:
    - the cookies step shows one `.choice` per fake session and no cookie value anywhere in `document.body.innerHTML`;
    - choosing the file input (`WebPage.setFiles`) with a cookies.txt sends the fake's cookies, and the uploaded file
      is gone.
  - `aBridgesWordsAreTextAndAnUnknownStepOffersTheBotChat` (Review Focus 5): a flow named
    `<img src=x onerror="window.bad=1">` and a 3,000-character instruction show as text, and `window.bad` is
    undefined. A `webauthn` step shows the bot-chat choice.
  - `aReloadFindsTheSameStep` (Review Focus 2): reloading on the code step shows the same code.
- [ ] **Step 5: Implement the web side.**
  - `parts.js` draws STEP, FLOWS, DONE and FAILED.
  - A FILE choice is a labelled `input type=file`: `upload(file)`, then `signIns_useCookieFile(handle)`.
  - `fileAddress` is added to `client.js`.
- [ ] **Step 6: Run the tests until they pass.** Run
  `-Dtest='BridgeFlowRunTest,CookieSourcesTest,SignInSecretsTest,SignInsTest,UploadsTest'`, then
  `-Pheadless-ui -Dtest='WebBridgeSignInUiTest,WebSignInUiTest,WebNoLogicTest'`. Expected: PASS.
- [ ] **Step 7: Commit** `feat: a bridge's own sign-in runs in the core, and the web window goes through it`.

### Task 5: The bot-chat wizard in the core

Row: through a bot chat (`addAccount`, `LoginWizard`).

**Files:**
- Create: `service/BotChatRun.java`: `LoginWizard.update/success/failure/submit/cancel` without drawing
- Modify: `service/WindowSignIns.java`, `web/views/signin/parts.js`
- Test: `service/BotChatRunTest.java`, `web/WebBotSignInUiTest.java`

**Interfaces:**
- Consumes: `SignInTexts`, `BotCommands` (Task 2); `svc.addAccount`, `cancelLogin`, `sendText`, `messages`, `media`.
- Produces:
  - `BotChatRun(ChatService svc, Network n, Clock clock, Executor work, Consumer<View> show)`, with
    `void begin()`, `void submit(Map<String,String> values)`, `void choose(String id)`, `void sent()`,
    `void sendFailed(String why)` and `void cancel()`.
  - Its screens:
    - `begin()` shows WORKING `accounts.preparingLogin`, then `addAccount(n)`. A failure is FAILED
      `accounts.startFailed`.
    - It remembers `since = clock.instant().minusSeconds(2)` and the bot chat's id, and listens to `messagesChanged`
      of that chat only.
    - BOT_CHAT:
      - `heading` is `SignInTexts.instructions(n)`;
      - `shown` is a QR `picture` from the latest image the bot sent since `since`, its file from `svc.media(url,0,0)`;
      - `status` is `login.wizard.bridgeSays` with the bot's latest text;
      - the field `answer` (LONG_TEXT, placeholder `promptFor(n)`) shows when `SignInTexts.asksInput` and, after a
        session was sent, only for a prompt newer than the send;
      - choice `technicalChat` carries `chat` = the bot chat.
    - DONE: on `loggedIn`, with lines the bot's text with "successfully logged in as" rewritten
      (`login.wizard.loggedInAs`) and `login.wizard.chatsComing`, and choices `another` (picker) and `done` (accounts).
    - FAILED: on `failed`, with `login.wizard.bridgeAnswered` and `retry`.
  - `submit({"answer": text})` strips it. Blank does nothing. Over 64 KiB is refused with `login.wizard.tooLong`.
    Otherwise it is sent with `sendText(bot, text, null)`, and a failed send is the toast `login.sendFailed`.
  - `technicalChat` leaves the sheet without cancelling the login, and opens the bot chat in the window's place.
  - `cancel()` before the end calls `cancelLogin(n, bot)` once, and stops listening.

- [ ] **Step 1: Write the failing tests.**
  - `BotChatRunTest`, on `ScriptedChatService` playing the bot:
    - `theBotsQrAndWordsShowAndAnAnswerGoes`: a bot image gives `shown.picture` = `svc.media(url,0,0)`'s file, and a
      bot text "Send your password" gives `status` with it and the `answer` field. `submit(answer=" pw ")` sends
      `"pw"` to the bot chat.
    - `onlyMessagesSinceTheStartCount`: a "Successfully logged in" from before `since` leaves BOT_CHAT.
    - `successRewritesTheBotsWords`: "Successfully logged in as Ana" gives DONE, its first line
      `login.wizard.loggedInAs` + " Ana".
    - `failureOffersRetry`: "Login failed: x" gives FAILED with `retry`, and `retry` calls `addAccount` again.
    - `afterASessionIsSentOnlyANewerPromptAsksAgain`: after `sent()`, an older "code" prompt gives no field, and a
      newer one gives it.
    - `aPasteTooLongIsRefused` (Review Focus 4): 64 KiB + 1 gives `problem` `login.wizard.tooLong`, and nothing is
      sent.
    - `leavingCancelsTheLoginOnce`: `cancel()` twice gives one `cancelLogin`. After DONE, `cancel()` gives none.
    - `theTechnicalChatOpensWithoutCancelling`: the place's chat is the bot chat, the sheet is `NONE`, and there is
      no `cancelLogin`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest=BotChatRunTest`. Expected: compilation fails.
- [ ] **Step 3: Implement `BotChatRun`.** `WindowSignIns` runs it for BOT_PLAIN, and for `useBotChat` from a bridge flow.
- [ ] **Step 4: Write the failing web test** in `WebBotSignInUiTest`, on `CoreAlone` with `MockChatService` (its
  `DemoAccounts` plays the bot):
  - `aBotChatSignInShowsItsQrTakesAnswersAndEnds` (parity row bot chat):
    - Signal's card shows `#sign-in img.qr` once the demo's QR arrives;
    - the bot's words show as text;
    - the demo's "scan" ends on the done screen;
    - "add another" gives the picker.
  - `leavingABotSignInCancelsIt`: Back before the end gives the demo bot's "Login cancelled." in the bot chat.
- [ ] **Step 5: Implement the web side** (BOT_CHAT and the picture QR), then run the tests until they pass. Run
  `-Dtest='BotChatRunTest,SignInsTest'`, then `-Pheadless-ui -Dtest='WebBotSignInUiTest,WebSignInUiTest,WebNoLogicTest'`.
  Expected: PASS.
- [ ] **Step 6: Commit** `feat: the bot-chat sign-in is the core's, in the web window too`.

### Task 6: Cookie networks, and the secrets stay in the core

Row: cookie networks (Instagram, Messenger, X, LinkedIn, Google Messages): sessions found, in-app web login, paste,
cookies.txt.

**Files:**
- Modify:
  - `service/CookieSources.java`: the bot path's sources, and Chrome for a window that can't embed
  - `service/WindowSignIns.java`: BOT_COOKIES
  - `api/BrowserSignIn.java`: `installedChrome()`
  - `login/BrowserSignIns.java`
  - `api/BridgeCookies.java`: `paramsFor`
  - `wire/NeverServed.java`, `wire/Contract.java` (the major)
  - `web/views/signin/parts.js`
- Test: `service/CookieSourcesTest.java`, `service/SignInSecretsTest.java`, `wire/CoreRolesTest.java`,
  `login/BridgeCookiesTest.java`, `web/WebBotSignInUiTest.java`

**Interfaces:**
- Consumes: `BotChatRun.sent/sendFailed` (Task 5), `BotCommands.cookies` (Task 2), `CookieSources` (Task 4).
- Produces:
  - `@Nullable Path BrowserSignIn.installedChrome()`: Chrome on this computer for any network
    (`ChromeLogin.findChrome()`). `NONE` answers null.
  - `static BridgeSignIn.CookieParams BridgeCookies.paramsFor(Network n, CookieSpec spec)`: `LoginUrls.startUrl(n)`,
    no user agent, one required `cookie` field per `spec.required()` on its first domain, no `extractJs`.
  - `CookieSources.botChoices(): List<Choice>`, the COOKIES screen of the bot path:
    - heading `login.cookies.choose`; status `login.cookies.searching` until the sessions come; on a Mac, note
      `login.cookies.macNotice`;
    - `session:<i>` titled `SignInTexts.sessionLabel`, or `login.cookies.noneFound`;
    - `here` (`Embed(COOKIES, n, null)`) for a window that embeds, otherwise `chrome` when `installedChrome()` isn't
      null, titled `login.pane.signInChrome` with a11y `login.pane.signInChromeA11y`;
    - `file`; and `paste` (LINK), which goes to BOT_CHAT with the `answer` field.
  - A chosen session, an embed's `captured`, Chrome's values or a cookies.txt become a `SessionCookies`.
    `BotCommands.cookies` sends it to the bot. BOT_CHAT then says `login.wizard.sessionSent`
    (`BotChatRun.sent()`). A send that fails goes back to COOKIES with status `login.sendFailed`.
  - `NeverServed` leaves out `BrowserSignIn.findSessions`, `fromCookieTxt`, `chromeFor` and `installedChrome`, and
    `TelegramApiKeys.apiHash`, for every window that isn't on this disk. The web's `contract.js` loses them. The Java window (owner, `paths`)
    still reaches them until Task 9.
  - `Contract.CURRENT`'s major is raised as Global Constraints says.

- [ ] **Step 1: Write the failing tests.**
  - `CookieSourcesTest.aWindowThatCantEmbedIsOfferedChromeForAnyCookieNetwork`: `embeds=false` with
    `installedChrome` gives `chrome` for Instagram. `embeds=true` gives `here` and no `chrome` (Instagram's `chromeFor`
    is null).
  - `CookieSourcesTest.chromesValuesGoToTheBotAsTheCookiesJson`: the bot chat gets exactly
    `BotCommands.cookies(new SessionCookies(n, values))`.
  - `CookieSourcesTest.aSendThatFailsComesBackToTheChoices`.
  - `BridgeCookiesTest.aCookieNetworksParamsAskForItsRequiredCookies`.
  - `SignInSecretsTest.noSecretReachesAWindowOrTheLog` (Review Focus 3). Over a real `WireServer` with a page's
    session (no `paths`), it walks a cookie sign-in with a session found, a cookies.txt upload and Chrome. Every answer
    body of `/rpc` and every `/events` line contains none of the cookie values, and neither does `System.err`.
  - `CoreRolesTest.secretGettersAreNeverServedToAPage`: a page calling `browserSignIn.findSessions`, `fromCookieTxt`,
    `chromeFor`, `installedChrome` or `telegramKeys.apiHash` is refused. `contract.json` names none of them.
- [ ] **Step 2: Run them and watch them fail.** Run
  `-Dtest='CookieSourcesTest,BridgeCookiesTest,SignInSecretsTest,CoreRolesTest'`. Expected: FAIL.
- [ ] **Step 3: Implement it.** Then raise the major, regenerate the contract and the uses lists, and check
  `uses-web.txt` names none of the five.
- [ ] **Step 4: Write the failing web test** in `WebBotSignInUiTest`:
  - `aCookieNetworkSignsInWithASessionFoundOrACookieFile` (parity row cookie networks):
    - Instagram's card shows the found session's label (never a value), and choosing it puts the cookies' JSON in the
      demo bot chat and shows `login.wizard.sessionSent`;
    - a second sign-in through a cookies.txt (`setFiles`) does the same, and the upload is gone;
    - Chrome (fake) does the same;
    - "paste" shows the `answer` field.
- [ ] **Step 5: Implement the web side, then run the tests until they pass.** Run
  `-Dtest='CookieSourcesTest,BridgeCookiesTest,SignInSecretsTest,CoreRolesTest,ContractTest,WebUsageTest'`, then
  `-Pheadless-ui -Dtest='WebBotSignInUiTest,WebBridgeSignInUiTest,WebSignInUiTest,WebNoLogicTest'`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: cookie networks sign in through the core, and no secret leaves it`.

### Task 7: Discord, the token as the bot's command

Row: Discord: discord.com inside the app; the token goes as a bot command.

**Files:**
- Modify:
  - `login/ChromeLogin.java`: `extractJs`
  - `api/DiscordToken.java`: `chromeParams()`
  - `service/CookieSources.java`, or a small `service/DiscordSignIn.java` if `CookieSources` would pass 300 lines
  - `service/WindowSignIns.java`: BOT_DISCORD
  - `web/views/signin/parts.js`
- Test: `login/ChromeLoginTest.java`, `login/DiscordTokenTest.java`, `service/DiscordSignInTest.java`,
  `web/WebBotSignInUiTest.java`

**Interfaces:**
- Consumes: `BotChatRun` (Task 5), `BotCommands.discordToken` (Task 2).
- Produces:
  - `ChromeLogin`, when `params.extractJs()` isn't null: each look evaluates it on the site's tab
    (`Runtime.evaluate`, `returnByValue: true`). A string result that fits the field's `pattern` fills every field whose
    source type is `special`. The pure part is
    `static @Nullable Map<String,String> values(CookieParams p, String url, Map<String,String> cookies, @Nullable String extracted)`,
    which the existing `values(url, cookies)` calls with null.
  - `DiscordToken.chromeParams()`: `new CookieParams(LOGIN_URL, null, List.of(new CookieField("token", true, List.of(new Source("special", "token", null)), DiscordTokens.PATTERN)), EXTRACT_JS, null)`.
    `DiscordTokens.PATTERN` is the pattern string `support/DiscordTokens` already uses, made public if it isn't.
  - The DISCORD screen:
    - heading `login.discord.connect`, note `login.discord.help`;
    - choice `here` (`Embed(TOKEN, DISCORD, null)`) for a window that embeds, otherwise `chrome` with `chromeParams()`
      when `installedChrome()` isn't null;
    - with neither, the bot's QR (BOT_CHAT) as before.
  - A token from `captured({"token": t})` or Chrome goes through `BotCommands.discordToken`. A refused one shows
    `problem` `login.discord.badToken` and sends nothing. A sent one is `BotChatRun.sent()`. A failed send comes back
    to DISCORD with status `login.sendFailed`.

- [ ] **Step 1: Write the failing tests.**
  - `ChromeLoginTest.aTokenThePageHoldsFillsTheSpecialField`: `values(chromeParams(), url, Map.of(), validToken)`
    gives `{"token": validToken}`. A token not fitting gives null.
  - `DiscordTokenTest.chromeAsksForTheTokenThePageHolds`.
  - `DiscordSignInTest.theTokenGoesAsTheBotsCommandOnly`: the bot chat's only outgoing message is
    `BotCommands.discordToken(DISCORD, t)`.
  - `DiscordSignInTest.aCapturedValueThatIsntATokenIsRefused` (Review Focus 4): `t + "\n!discord logout"` gives the
    problem, and the bot chat gets nothing.
  - `DiscordSignInTest.aWindowThatEmbedsGetsHereAndOneThatCantGetsChrome`.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest='ChromeLoginTest,DiscordTokenTest,DiscordSignInTest'`.
  Expected: FAIL.
- [ ] **Step 3: Implement it.**
- [ ] **Step 4: Write the failing web test** in `WebBotSignInUiTest`:
  - `discordSignsInThroughChromeAndItsTokenGoesAsTheBotsCommand` (parity row Discord):
    - the Discord card shows the `chrome` choice;
    - pressing it runs the fake Chrome, whose answer is a valid token;
    - the demo bot chat gets the command;
    - the page shows `login.wizard.sessionSent`, and the token is nowhere in the page.
- [ ] **Step 5: Implement the web side, then run the tests until they pass.** Run
  `-Dtest='ChromeLoginTest,DiscordTokenTest,DiscordSignInTest,CookieSourcesTest'`, then
  `-Pheadless-ui -Dtest='WebBotSignInUiTest,WebNoLogicTest'`. Expected: PASS.
- [ ] **Step 6: Commit** `feat: Discord signs in through the core, with Chrome for the web window`.

### Task 8: Telegram's keys first, through phase 6's group

Row: Telegram, your own API keys first.

**Before this task:** merge the finished `web/phase-6` into `web/phase-7`. Regenerate the contract and uses lists, and
rename `LoginTexts` → `SignInTexts` in phase 6's code that named it. Then run
`-Dtest='ContractTest,WebUsageTest,ArchitectureTest,TelegramKeysGroupTest'`, and commit the merge.

**Files:**
- Create: `api/ItemActions.java`; `src/test/java/app/unichat/service/FakeTelegramKeys.java` (if phase 6 has none;
  otherwise use phase 6's fake)
- Modify:
  - `api/SettingsPages.java`: `extends ItemActions`
  - `ui/settings/ItemControls.java`: `of(Item, ItemActions)`
  - `web/views/settings/items.js`: its components take an `actions` prop (`set`, `press`) instead of calling
    `settings_*` themselves
  - `api/SignIns.java`: `extends ItemActions`, and `View.keys`
  - `service/WindowSignIns.java`: TELEGRAM_KEYS
  - `web/views/signin/parts.js`
- Test: `service/TelegramFirstTest.java`, `web/WebSignInUiTest.java`

**Interfaces:**
- Consumes: phase 6's `Form`, `Context`, `Drawn`, `Steps` and
  `TelegramKeysGroup.add(Form f, Context c, String saveLabelKey)`, with its items `telegram.id` (FIELD),
  `telegram.hash` (SECRET), `telegram.save` (BUTTON) and its result line; `WindowViews.session()`.
- Produces:
  - `interface ItemActions { void set(String itemId, String value); CompletableFuture<String> press(String itemId, String option); }`.
    `SettingsPages` and `SignIns` extend it. The item controls of both windows take it, so one control draws a
    settings item and a sign-in item alike.
  - `View` gains its last component, `SettingsPages.@Nullable Group keys`. It is set only on TELEGRAM_KEYS.
  - TELEGRAM_KEYS:
    - title `login.connectTitle` with "Telegram", back `common.back` (to the picker);
    - `keys` is the one group of a `Form` built with
      `TelegramKeysGroup.add(form, context, "accounts.saveContinue")`, made again on each draw.
    - `set` and `press` run the `Drawn`'s setters and pressers, refused as phase 6 refuses (an item not drawn, or the
      wrong kind).
    - After a `press("telegram.save", "")` whose future completes with `Core.telegramKeys().saved()` true, the core
      goes on with `BridgeFlowRun` (Task 4). Otherwise it stays, with the group's result line.
  - `Context` is built for the window as phase 6's `WindowViews` builds it for a page (`session()`, `steps()`,
    `toasts`, `later`, `clock`). Its `changed` is this sign-in's `onChanged`.

- [ ] **Step 1: Write the failing tests.**
  - `TelegramFirstTest`, on `BridgeDemo` with a scripted `bridgeLogin` and `FakeTelegramKeys`:
    - `telegramAsksForItsKeysFirst`: `start(TELEGRAM)` gives TELEGRAM_KEYS whose `keys` has the group's three items,
      in phase 6's order.
    - `theHashIsNeverInTheView` (Review Focus 3): with a saved hash `"0123456789abcdef0123456789abcdef"`, the view, as
      `WireJson` writes it, doesn't contain it. The hash item's `value` is "".
    - `wrongKeysStayWithTheGroupsWords`: `set("telegram.id", "x")` then `press("telegram.save", "")` keeps
      TELEGRAM_KEYS, with the line phase 6's group says, and nothing is saved.
    - `rightKeysGoOnToTheBridge`: right keys give the bridge's FLOWS or first step.
    - `anItemNotDrawnIsRefused`: `press("settings.gone.x", "")` fails with `settings.gone`.
  - Phase 6's `PageViewUiTest` and `WebSettingsUiTest` keep passing with `ItemActions`. They are the proof that the
    controls didn't change for pages.
- [ ] **Step 2: Run them and watch them fail.** Run `-Dtest=TelegramFirstTest`. Expected: compilation fails, because
  `ItemActions` and `View.keys` are missing.
- [ ] **Step 3: Implement it.** Regenerate the contract and the uses lists.
- [ ] **Step 4: Write the failing web test** in `WebSignInUiTest`:
  - `telegramAsksForYourOwnKeysFirst` (parity row Telegram):
    - the Telegram card shows the group drawn by `items.js` inside `#sign-in`, with `[data-item="telegram.id"]`,
      `[data-item="telegram.hash"]` as `type=password` with an empty value, and the save button;
    - wrong keys show the group's line;
    - right keys reach `FakeTelegramKeys` and the screen moves on to the bridge's first step.
- [ ] **Step 5: Implement the web side.** `parts.js` draws `view.keys` with `items.js`'s group, passing
  `{set: signIns_set, press: signIns_press}` as `actions`. Then run the tests until they pass. Run
  `-Dtest='TelegramFirstTest,TelegramKeysGroupTest,SignInsTest'`, then
  `-Pheadless-ui -Dtest='WebSignInUiTest,WebSettingsUiTest,WebNetworksUiTest,PageViewUiTest,WebNoLogicTest'`.
  Expected: PASS.
- [ ] **Step 6: Commit** `feat: Telegram's keys come first in the core's sign-in, drawn as the Networks page draws them`.

### Task 9: The Java window signs in through `signIns`

The Java window draws the same role. Its own flows go.

**Files:**
- Create:
  - `ui/login/SignInPane.java`: draws a `View` (screens, back, problem, status, busy, and `keys` through
    `ItemControls`). It says `canEmbedSites(true)`.
  - `ui/login/SignInParts.java`: the field inputs by `Input`, the QR from modules, choice cards (Enter/Space), the
    file chooser for FILE.
- Delete:
  - `ui/login/BridgeLoginPane.java`, `LoginWizard.java`, `LoginChoosers.java`, `CookieFileButton.java` and
    `TelegramKeysForm.java`, with `TelegramKeysFormUiTest` (phase 6's `TelegramKeysGroupTest` covers its rules)
  - `ui/login/AccountsPane.java` itself: what phase 6 left of it (`showPicker`, `startLogin`, the flows, `navigation`)
    is now `SignInPane` over the core
- Modify: `ui/settings/SettingsWindow.java` (page `addAccount` shows `SignInPane`; `accountsPage()` goes with
  `AccountsPane`), `ui/login/CLAUDE.md`,
  `login/CLAUDE.md`
- Test: port `ui/login/BridgeLoginUiTest.java` and `AccountsPaneBridgeUiTest.java` onto `SignInPane`, and add
  `ui/login/SignInPaneUiTest.java`

**Interfaces:**
- Consumes: everything of Tasks 3–8; phase 6's `SettingsWindow.show(Window, WindowRoles, Consumer<String>)`.
- Produces:
  - `SignInPane(SignIns signIns, Consumer<String> openChat, Consumer<SignIns.Embed> openEmbed)`, a `StackPane`.
    - It draws `view()` on each `onChanged` on the FX thread.
    - It keeps what is typed while the screen and step stay the same, and focuses `problemField`.
    - `SettingsWindow` passes `roles.signIns()`, its own `openChatId`, and an `openEmbed` that calls
      `LoginWebView.open`, `openCapturing` or `openForToken` by the embed's mode, with the settings window as owner.
      What that captures goes to `signIns.captured`.

- [ ] **Step 1: Port the failing UI tests** (`-Pheadless-ui`). The role runs over `WindowViews`, with a real
  `BridgeLogin` against the test's fake HTTP bridge, as `BridgeLoginUiTest` does now.
  - `BridgeLoginUiTest.qrLoginFromChoiceToConnected`, `phoneFlowValidatesThenShowsTheCode` on `SignInPane`.
  - `AccountsPaneBridgeUiTest.aBridgeWhoseLoginIsGoneOncePreparedSaysSo`, renamed `SignInPaneUiTest.aBridgeWhoseLoginIsGoneOncePreparedSaysSo`.
  - `SignInPaneUiTest.thePickerAndBackAreTheCores`: the picker's cards are the view's. Back shows the accounts page.
  - `SignInPaneUiTest.eachControlHasItsNameAndIsReachedByKeyboard`: Tab reaches every choice and field, each with
    the view's a11y, and Enter on a card chooses it.
  - `SignInPaneUiTest.anEmbedOpensTheWindowsOwnSignIn`: on a Discord sign-in, pressing `here` calls the test's
    `openEmbed` with `Embed(TOKEN, DISCORD, null)`. The token it gives to `captured` reaches the bot chat as the
    command.
  - `SignInPaneUiTest.telegramsKeysAreTheNetworksPagesControls`: the TELEGRAM_KEYS screen holds `ItemControls`'
    nodes for the three items.
  - `SignInPaneUiTest.theTechnicalChatOpensTheBotChat`.
  - `SignInPaneUiTest.itFitsAt160PercentText`: the picker and a step at 160 % show every choice's title unclipped,
    measured as the other 160 % tests do.
- [ ] **Step 2: Run them and watch them fail.** Run
  `-Pheadless-ui -Dtest='BridgeLoginUiTest,SignInPaneUiTest'`. Expected: compilation fails.
- [ ] **Step 3: Implement `SignInPane` and `SignInParts`, and delete the old screens.**
  `grep -rn "BridgeLoginPane\|LoginWizard\|LoginChoosers\|CookieFileButton\|TelegramKeysForm\|AccountsPane\|Core.browserSignIn()\|Core.telegramKeys()" src/main/java/app/unichat/ui`
  then finds nothing. `uses-java.txt`, regenerated, has no `browserSignIn.*` and no `telegramKeys.apiHash`.
- [ ] **Step 4: Run the tests until they pass.** Run
  `-Pheadless-ui -Dtest='BridgeLoginUiTest,SignInPaneUiTest,PageViewUiTest,SettingsLayoutUiTest,LoginCaptureUiTest,KeyboardUiTest,EmptyInboxRecoverUiTest'`.
  Run the same with `-Pover-the-wire`. Expected: PASS.
- [ ] **Step 5: Commit** `feat(ui): the Java window signs in through the core's role`.

### Task 10: The parity rows, the notes, the review and the whole run

**Files:**
- Modify:
  - `docs/WEB-PARITY.md` (5 rows, and the Accounts row), `docs/PROTOCOL.md` ("Signing in"), `docs/ARCHITECTURE.md`
    (the `ui.login` row, and `service`'s sign-in classes)
  - `wire/CLAUDE.md` (NeverServed's five), `service/CLAUDE.md` (a "Signing in" section)
  - `ui/login/CLAUDE.md`, `login/CLAUDE.md`
  - `.claude/lessons.tsv` where a lesson has a pattern

| Row | Web test |
|---|---|
| Through a bridge's API | `WebBridgeSignInUiTest.aBridgesOwnSignInGoesStepByStep` |
| Through a bot chat | `WebBotSignInUiTest.aBotChatSignInShowsItsQrTakesAnswersAndEnds` |
| Cookie networks | `WebBotSignInUiTest.aCookieNetworkSignsInWithASessionFoundOrACookieFile` |
| Discord | `WebBotSignInUiTest.discordSignsInThroughChromeAndItsTokenGoesAsTheBotsCommand` |
| Telegram | `WebSignInUiTest.telegramAsksForYourOwnKeysFirst` |
| Settings, Accounts (phase 6's row) | `WebSignInUiTest.thePickerListsEveryNetworkTheCoreGives`, appended to phase 6's tests |

- [ ] **Step 1: Fill the rows** and run `-Dtest=ParityListTest`. Expected: PASS. Every named test exists.
- [ ] **Step 2: Hunt what is left.** Run `grep -rn "I18n\.\|svc\.\(addAccount\|cancelLogin\|sendText\)\|Pattern\.\|matches(" src/main/java/app/unichat/ui/login src/main/resources/app/unichat/wire/web/views/signin`.
  Each hit is a static label or `LoginWebView`'s capture, which `api` decides (Ruling 3). Any decision of this phase's
  scope still there goes to the core now.
- [ ] **Step 3: Review.**
  - Dispatch the `security-reviewer` agent on `git diff 0cef4466...HEAD -- . ':!docs'`, with Rulings 4 and 5 and
    Review Focus 3–4 as its brief.
  - Dispatch the `reviewer` agent on the same diff.
  - Fix every finding, whatever its severity, each with its test and lesson (root `CLAUDE.md`).
- [ ] **Step 4: Run the whole suite.**
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o verify -Pheadless-ui`
  - `JAVA_HOME=/opt/homebrew/opt/openjdk@25 ./mvnw -o test -Pover-the-wire`

  Expected: BUILD SUCCESS on both.
- [ ] **Step 5: Commit** `docs: signing in at parity in the web window`.
