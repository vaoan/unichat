# native — notes for Claude

Native builds and the no-Docker stack, and the macOS menu-bar helper (the Java side: the tray, the helper and notices in `src/main/java/app/unichat/desk/CLAUDE.md`, the Dock and quitting in `src/main/java/app/unichat/ui/desktop/CLAUDE.md`; `emoji-list.py` makes the emoji list: `ui/emoji/CLAUDE.md`).

- `native/` — no-Docker stack (tuwunel + mautrix bridge binaries + SQLite): `versions.env` pins every component,
  `setup-mac.sh` / `run-mac.sh` are the reference for the installer Unichat will run at startup (install whatever
  is missing, start and supervise). Read `docs/NATIVE-SERVER.md` before touching it.
  **Bump `versions.env` → run `native/pin-hashes.sh`** and commit the `sha256sums.txt` it writes beside it: the app,
  `setup-mac.sh`, `fetch-natives.sh` and `package.ps1` install only files whose SHA-256 is pinned there (a release's
  own sha256sums.txt would vouch for a swapped binary), and `ManifestTest` fails the build while one is missing.
  `patches/<bridge>/*.patch`: Unichat's changes to a bridge in `NATIVES_ALL` (built by `natives.yml` for both
  platforms, from a tag or a full commit SHA). Made with `git diff` against that exact ref and checked with
  `git apply --check` on a clean checkout; one that no longer applies fails the build, so a bump means remaking it.
  WhatsApp's `sync-history-chats.patch` adds `!whatsapp sync-history-chats <n>` (1–500: rooms for the n newest
  history-sync chats not bridged yet, "Created <k> chats from history sync") for "Load older chats"
  (`matrix/OlderChatSteps`). Until natives-3 is published, pinned and installed, the bridge answers "Unknown command"
  and the person sees "not possible: needs the next Unichat update" (`whatsappWithoutThePatchIsNotPossible`).
  Chats the bridge skips (status broadcast, PSA, a chat-info error) are never marked synced and keep their place among
  the newest, so in rare cases a "Created 0" can end WhatsApp's older chats early (Unichat stores "nothing more").
  Messenger's `redirect-keeps-session.patch` (`facebook` in `NATIVES_ALL`): messagix sets the session as a Cookie
  header by hand, and Go drops it when a redirect leaves the first host, so Facebook's regional www → web.facebook.com
  redirect reached the login page; `checkHTTPRedirect` sets it again for another host of the same Meta site
  (facebook.com, messenger.com, instagram.com; never a lookalike or another site), with Go tests in the patch.
  Discord (v0.7.8, natives-7): `resume-subscribe-pace.patch` (resume subscribes 2 s per guild, one pass at a time) and
  `ping-before-connect.patch` (`ping` answers a session whose Open failed, `pingReply`, instead of panicking, with Go
  tests). natives.yml's `patch-tests` job runs the `Test…` functions the patches add or change, on the patched bridge,
  before any build (only the builds with patches), with no token scope and nothing uploaded, and neither it nor the
  build uses a Go cache (what it runs could write one under the build's key); each named test must have run; the steps both jobs share are
  `native/patched-bridge.sh` (apply, vars, test). On a Discord bump, check each patch is still needed against the new
  tag (upstream may have fixed it: then drop it) and that it applies (`git apply --check`).
  Bridges run with `direct_media` (`mxc://media-<bridge>.localhost/…`, nothing copied to the server); Unichat
  downloads those from the bridge's port (`LocalServer.directMediaBase`).
  `server/MediaPrune` deletes Discord attachments older than `discord.mediaDays` (default 30, 0 = never; Ajustes →
  Redes) on each server start; avatars/emoji kept.
- `native/UnichatBar.swift` (`native/build-bar.sh`) — macOS helper, built as `UnichatBar.app` (bundle id
  `app.unichat.helper`, shown as "Unichat"): the menu-bar item (narrower than Java's TrayIcon, real NSMenu; its icon is a template drawn there, `Bar.glyph`, so macOS colours it like its own; as in Telegram, a left click brings the window when there is none, it is minimised or behind other apps and opens the menu while one is shown and focused (`Tray.follow`: what the core knows of every window, `WindowStates.Presence`), a right click or Control-click always opens it: open the window, notifications off/on, quit) and
  **system notifications** (UNUserNotificationCenter needs a bundle; clicks come back as `open <chat id>`). It brings the window to the front only when Unichat says `front` (`bringUnichatForward`: it makes itself active through LaunchServices and hands the turn to the programs of Unichat's bundle besides the core, its parent; `desk/CLAUDE.md` Lessons). It also says when the screen locks or the displays sleep (`screen 1`, and `screen 0` when both are over; `desk/MacScreen` hands it to `Seen`, and the helper's end counts as the screen back). The Java side is tested (`NativeBarScreenTest`); the helper's own two flags (locked, asleep) and its notifications only by hand, with a real lock and display sleep on a Mac after installing. Driven by
  `desk/NativeBar` over stdin (the unread count, `UnreadCount.inboxUnread` like the inbox badge, shows beside the icon, with a red dot on the icon's corner, a view of its own since the template icon can't keep a colour; the AWT tray draws it on the icon, `Tray.withCount`); `Tray` uses it when macOS allows notifications (else no notice is shown, and the log says so once), and the AWT TrayIcon if the helper is missing or dies. package.sh ships it as
  `Contents/app/native/UnichatBar.app`.
- `native/build-glass.sh <out>` + `patches/javafx/glass-layer-leak.patch` — JavaFX's macOS `libglass.dylib` rebuilt from openjdk/jfx27u at the pinned tag and commit (clone cached in `~/Library/Caches/unichat-build/javafx`; the script applies every patch in that folder and refuses any other commit). OpenJFX's Glass never freed a closed window's layer and view (GlassLayer.m and GlassView3D.m missing a release after addSublayer:/addSubview:; those two are what held the memory): with the window closed the app kept 848 MB of IOSurface (51 regions); with the patched dylib 0.1 MB (2), no crash. The third hunk, GlassMTLOffscreen.m's `[super dealloc]` moved out of its `if`, is a latent fix (`_fbo` is always set there). The sources come from git's objects at the pinned commit (`git archive`), never from the clone's working tree. `REQUIRE_GLASS=1 ./package.sh` (CI) fails when the dylib can't be built, `install-mac.sh` refuses a package without it; a plain `package.sh` only warns. The patch also ships in `Contents/app/licenses/` (modified GPL library: THIRD-PARTY.md). `package.sh` ships it as `Contents/app/libglass.dylib`, next to `unichat.jar`, where JavaFX's `NativeLibLoader` loads it before extracting its own; if it can't be built the app just uses JavaFX's. Windows (D3D) isn't affected and uses JavaFX's own natives. **Bumping JavaFX:** `GlassPatchTest` fails while `javafx.version` differs from the script's `JFX_VERSION`; check the new tag's three files still need the patch (upstream may have fixed them: then drop the patch), remake it with `git diff` against the new tag, update `JFX_VERSION`, `JFX_TAG`, `JFX_COMMIT` and the two jar SHA-256s.

## Lessons
- Discord's bridge said "failed to find API version" (2026-12-23) and the page's shape was suspected; the page was fine, its edge refused v0.7.7's TLS fingerprint (curl and plain Go got 200, the bridge's uTLS a 403 block page). A patch reading the build number another way was written and then dropped: upstream's v0.7.8 (new uTLS) fixed it. Before changing a bridge's parsing, fetch through the bridge's own transport (a throwaway program calling its `compileTransport` and `LoadMainPage`) next to curl; a refused fingerprint is fixed by uTLS, not by parsing.
- Appending to a generated YAML without a trailing newline glued `rc_message:` to a comment line (Synapse test config). Use `printf '\n...'` when appending.
- A notification's first click often didn't open its chat (no "Notification click" line in the log: it never reached Unichat): each message posted a notification of its own, so a busy chat stacked them, and the first click on a stack only unfolds it. One request per chat now (`identifier: chat`), which replaces the last and alerts again: nothing to unfold. Only a real click can check it.
- Messenger said "Got logged out immediately" with cookies that were still valid (curl with them got the inbox at web.facebook.com): Facebook began redirecting www.facebook.com to web.facebook.com for this region, and Go's client drops a hand-set Cookie header on a redirect to a host that isn't the first one or its subdomain. Before blaming the cookies, replay them against the URL the bridge's log says it was redirected to; a fix to how a bridge speaks HTTP is a patch with a Go test (`patches/facebook/redirect-keeps-session.patch`).
