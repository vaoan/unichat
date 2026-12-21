# app.unichat.wire — notes for Claude

The boundary (`api`, `service`) on HTTP, so a window can live in another process or language: `WireServer` (the core's side), `WireClient` (a Java window's), `WireJson` (the encoding), `CoreRoles` (what is served), `StaticFiles` (a page's files). The protocol is in `WireServer`'s javadoc; `WireOtherLanguageTest` (Python, standard library only) and the web page (`src/main/resources/app/unichat/wire/web`, `--web-front`, `WebFrontUiTest`) are clients in other languages.

## Rules
- Whoever holds the token can do what the roles served can: serve the least a window needs (`CoreRoles.web`: `ChatWindow` and `Texts`). Never all of `Core`: `preferences.set` runs a command (`stt.command`), `getString` reads secrets (`matrix.accessToken`), `browserSignIn` starts any program, `sendFile` sends any file. A role for a new window is a narrow interface here, with a test that names its methods (`CoreRolesTest`).
- The token never goes in an address: an address is kept by the browser (history, sync) and seen by other users of the computer (the process's arguments). A page gets `oneTimeCode` after `#`, traded once at `POST /session`, and clears it from the address bar (`app.js`).
- The core's threads never write to a socket: `publish` only queues, each `/events` handler writes for its own window, and one too far behind is dropped (`Limits.queued`). A window that stops reading must never stop the sync.
- A parameter the core calls back (`WireJson.staysThere`) is only ever `{"callback": id}`: built from JSON, it would be an app object of the caller's choosing that the core then calls.
- Everything a window can make the server keep or wait for has a limit (`Limits`: the body's size, callbacks and handed-out roles, a future's wait). Text from a chat reaches the page only through `textContent`.

## Lessons
- The first `CoreRoles` served every getter of `Core` to any token holder, and `WebFront` opened `…/#<token>`: a leaked address (another user reading the browser's arguments) gave running programs and the Matrix token. The security reviewer found it before it shipped; `CoreRolesTest`, `WireGuardTest.theCodeInTheAddressOpensOneSessionOnceAndSoon`, `WebFrontTest`.
- `publish` wrote each event to every `/events` socket from the core's callback, so a window that never read held the sync thread for good once the socket's buffer was full (`WireGuardTest.aWindowThatStopsReadingNeverHoldsTheCoreUp`, which hangs without the queue).
- A test meant to prove "callbacks only" passed without the fix: it named an interface (`Texts`), which Jackson can't build anyway. The harm needs a concrete app class implementing the callback (`WireGuardTest.Recorder`). Break the fix and watch the test fail before trusting it.
