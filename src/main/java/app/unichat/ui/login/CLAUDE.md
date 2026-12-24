# ui.login — notes for Claude

Signing in and the accounts' screens: `LoginView` (the Matrix sign-in, the one UI class allowed to name `MatrixChatService`: `docs/ARCHITECTURE.md`), `LoginWizard`, `LoginChoosers`, `LoginWebView`, `CookieFileButton`, `BridgeLoginPane`, `AccountsPane` (adding an account: the networks, then the sign-in, until it is the core's in phase 7; Ajustes → Cuentas itself is the core's `service/pages/AccountsPage`; its waits are `ui/LoadingView`), `TelegramKeysForm`. How bridge logins and cookies work: `login/CLAUDE.md`. The sign-in rules are the core's, for every window: `service/SignInTexts`, `SignInCopy`, `SignInFields` (checks, cleaning, inputs), `QrCodes`, `BotCommands` (what a bot is sent), `api/LoginUrls`.

- What the vault signed in by itself (with X Chat's PIN), what's missing on this computer and "Recuperar desde la nube" are the core's (`service/pages/SharedSignInsGroup`, `MissingHereGroup`, `RecoverPage`): `AccountsPane` only signs a network in, and its back or a sign-in done shows the core's accounts page again (`toList`).

## Lessons
- `LoginWebView`: JavaFX's WebView keeps the first CookieHandler it saw for the whole process (`HTTP2Loader.HTTP_CLIENT`), so a second login window never saw its cookies. `LoginWebView.CurrentCookies` stays installed and forwards. More in `login/CLAUDE.md`.
- "Falta en este equipo" left out every cookie network on the grounds that the vault signs it in: one the vault didn't carry, or whose values were refused on an earlier launch (no line, no notice), had no way in at all. It's left out only while a sign-in of that network shows (`service/pages/MissingHereTest.aCookieNetworkNothingSignsInHereIsToLinkHere`). Something hidden because another screen handles it needs that screen to actually show it.
