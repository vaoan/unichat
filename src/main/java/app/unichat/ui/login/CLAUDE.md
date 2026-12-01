# ui.login — notes for Claude

Signing in and the accounts' screens: `LoginView` (the Matrix sign-in, the one UI class allowed to name `MatrixChatService`: `docs/ARCHITECTURE.md`), `LoginWizard`, `LoginChoosers`, `LoginWebView`, `LoginTexts` (pure, tested), `LoginUrls`, `CookieFileButton`, `BridgeLoginPane`, `AccountsPane` (+ `DiscordServersPage`; their waits are `ui/LoadingView`), `TelegramKeysForm`. How bridge logins and cookies work: `login/CLAUDE.md`.

- `SharedSignInLines`: above the accounts in Ajustes → Cuentas while the session signed any in by itself from the vault (`BridgeAccess.sharedSignIns`): network, account, how it went and the bridge's words; a failed one has "Iniciar sesión de nuevo" (Enter or Space, its accessible text names the network) → `AccountsPane.startLogin`. The same line is the toast and the desktop notice (`UnichatApp.signInEnded`, `Notifier.sharedSignIn`: a failure always, a sign-in when notices are on). `SharedSignInLinesUiTest`.

## Lessons
- `LoginWebView`: JavaFX's WebView keeps the first CookieHandler it saw for the whole process (`HTTP2Loader.HTTP_CLIENT`), so a second login window never saw its cookies. `LoginWebView.CurrentCookies` stays installed and forwards. More in `login/CLAUDE.md`.
