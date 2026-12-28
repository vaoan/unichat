# The Java window, inventoried for the web window (2026-12-21)

What the JavaFX window does, and what it still decides, read from `src/main/java/app/unichat/ui/**` on `main` at
`08b1f760`. Companion of `2026-12-21-web-window-design.md`. Paths are under `src/main/java/app/unichat/`; `svc` is
`service.ChatService` and its parts, `Core.x()` the `api.Core` roles. Line numbers are as of that commit.

## Part 1: what the person can do

### Window frame, bars, toasts (`ui/MainView`)
- Three columns: rail, chat list (260 to 480 px), open chat with its side panel.
- Connection banner: connecting, syncing, offline, logged out, "Syncing <networks>…", disk low or failing, server
  stopped. Uses `svc.connectionState`, `support.Storage.SHARED`, `AccountAlerts.syncingLine/storageLine`.
- Task bars, one above the other:
  - audio playing (`AudioBar`)
  - uploads (`UploadQueue.of`)
  - forwards (`Forwarding.Job`)
  - exploring a chat's past (`Saving.exploring`)
  - waking archived chats (`ArchiveWaking.waking`)
  - protecting a photo (`Core.protection().status`)
  - older chats loading (`OlderChats.loading`)
- Update bar: download or dismiss (`Core.updates().pending/dismiss`).
- Account alerts at the foot of the list (session closed, with a link to fix it; `addAccount`).
- Toast above the composer, shown for 3 s (5 s with reduced motion).
- Preferences warning (`svc.preferencesWarning`, `onSaveFailure`).
- The chat is marked read when the window gets the focus (`markRead`).
- A chat opened from a notice before it synced: waits 20 s, then says it is slow.
- Sheets: a click outside or Esc closes them.

### Rail (`chats/Rail`)
- Buttons: inbox, archived, folders, add account, settings.
- The inbox badge counts unread chats (`UnreadCount.inboxUnread`).
- One button per network in use, with:
  - how many accounts it has
  - its status tooltip, and a broken or recovering mark
  - its unread count
- A network's menu:
  - all of its accounts, or one of them
  - "Load older chats…", or "Loading…" while it runs (`OlderChats.plans/loading`)
  - add another account
- The gear opens Settings, straight on Cloud while files are going up.

### Chat list (`chats/ChatListPane`, `ChatRowCell`, `FilterBar`, `FavoritesRow`, `SpaceChannelsView`, `FolderView`)
- New chat, accounts, and a search box with a clear button.
- Filters: all, unread, favorites, low priority.
- Views: inbox, unread, favorites, low priority, archived, folders. Each has its title and its empty state.
- A favorites row of tiles for favorite chats and folders, with "+N" for the rest.
- Each row shows:
  - the avatar with its network badge and the title
  - the account tag, when the network has two or more accounts
  - the time, and the preview with "You:" or the sender's first name before it
  - typing dots
  - reminder, muted and pinned marks
  - the unread badge, "@", or a dot
- Discord servers:
  - unread totals and the newest channel
  - channels not joined yet, which join when opened
  - offers to add a server (`groupOffers`, `addGroup`, `joinChat`, `spaceNames`)
  - a channels view with back and "Mark all read" (`loadAllChannels`)
- An empty inbox offers "Recover from cloud" (RecoverPane).
- Archive open (`ArchiveWaking.setArchiveOpen`, `archivedChatOpened`, `setOpenChat`).
- A chat's menu:
  - mark read or unread (`markRead`, `setMarkedUnread`)
  - favorite, pin, mute (`setFavorite`, `setPinned`, `setMuted`)
  - remind me in 1 h or 3 h, tomorrow at 9:00, next Monday at 9:00, or clear (`setReminder`)
  - low priority or back to the inbox (`setLowPriority`); archive (`setArchived`)
  - a tick per folder (`ChatFolders.setInFolder`) and "New folder…"
  - leave the group or delete the chat (`leaveChat`)
- A server's menu: favorite, pin, mute, archive, folders.
- Folders:
  - the list, and "New folder"
  - inside a folder: back, and per row remove, rename or delete
  - `createFolder`, `renameFolder`, `deleteFolder`, `setFolderFavorite`

### Command bar ⌘K (`chats/CommandBar`, MainView 670-688)
- Commands:
  - the views, new chat, accounts, add account, settings, log out
  - "Load older chats" per network
- Chat search: 6 chats with no query, 30 otherwise, bridge bots included.

### New chat ⌘N (`chats/NewChatPane`)
- Choose a connected network and account, then a contact (`contactSupport`, `contacts`).
- Local matches show at once; the bridge's search follows after a 300 ms pause (`searchContacts`).
- A typed number or username is looked up (`resolveContact`), then opened (`openDm`), waiting up to 30 s for the room.

### Load older chats (`chats/OlderChatsSheet`, `OlderChatsLauncher`, `OlderChatsBar`)
- A sheet per network says what will happen:
  - how many chats
  - whether the bridge restarts and servers reconnect
  - the wait, and WhatsApp's pairing note
  - Instagram runs only if ticked, with its risk shown
  - Cancel has the focus
- It runs `OlderChats.plans/load/loading`; each result shows for 6 s.

### Side panel and info (`chats/SidePanel`, `InfoPane`, `ChatOptions`, `media/ProfileMedia`)
- Tabs: profile, emojis, stickers, GIFs, favorites. The last one is remembered (`panel.tab`, `panel.mediaTab`).
- Profile:
  - the avatar opens the viewer
  - a group or direct label
  - six actions: mute, favorite, pin, archive, low priority, options
  - the reminder line
  - members, with "You"
- Shared media: photos, videos, audio, links, files, with "Go to message". It can be hidden per chat (`mediaHidden`).
- Chat options, General:
  - auto-save what arrives, by kind (`setAutoSave(id,false,…)`, `Saving.startNow`)
  - auto-save what I send (`setAutoSave(id,true,…)`)
  - open, change or reset the chat's folder (`Saving.setOwn`)
  - show shared media (`setMediaHidden`)
  - "Explore the past", with its progress (`Saving.explore/exploring/stopExploring`)
- Chat options, Danger: leave or delete, asked twice.

### Open chat (`timeline/ThreadPane`, `ThreadTitle`, `TimelineScroll`, `MessageRowView`)
- Header:
  - avatar and title
  - "Server ›" for a channel
  - subtitle: network, participants, muted
  - follow mark, favorite, archive, info, chat menu
- Typing line.
- Pinned bar: "1 of 3", go to the pin (loading history page by page), unpin (`PinnedMessages.get().of/unpin`).
- "Load older messages" (`hasOlder`, `loadOlder`); it loads by itself when there are fewer than 20 messages.
- Texts kept from other computers, above the start (`Saving.olderThan`, `addArrivalListener`, `CloudSync.computers`).
- Day separators; consecutive messages grouped.
- A message shows:
  - the sender's color, and the quote it replies to (which jumps to it)
  - text, HTML or a big emoji
  - photo, video, sticker, GIF, voice note, file chip, caption
  - link previews, WhatsApp Business buttons
  - reactions
  - edited, time, status (sending, failed…), and "fixing with AI…"
- Reaction pills say who reacted; a click toggles yours (`toggleReaction`).
- Hover: react (six quick reactions and "more"), reply, menu.
- A message's menu, in order:
  - View; Enlarge sticker; Go to replied message; Open link (up to 5); Save link (`Saving.saveLink`)
  - Reply; Reply with AI; Copy text; Forward…
  - Open file; Save as…
  - Transcribe (`Core.transcription().request`); Copy transcript
  - Favorite (`MediaLibrary.toggleFavorite`); See sticker set
  - Pin or unpin
  - Edit; Fix with AI (`MessageFixer` → `editMessage`)
  - See what it said (`Saving.said`)
  - Capture conversation…
  - React (six); Delete for everyone…; Delete several…
- Selection modes (forward, delete, capture):
  - click, Shift+click, Space or Enter, Esc
  - a bar: "N selected", cancel, act
- Forward sheet:
  - chats you can write in (`ChatFilter.writable`)
  - who, where and when lines (`Forwarding.send`)
- Delete: asked twice, then one by one (`deleteMessage`).
- Capture:
  - one long picture or phone-sized pieces, with an optional footer
  - send to chats (`sendFile`), copy or save
- Saved texts: each version, with copy.
- Files dropped on the chat are sent (`sendFile`, `UploadQueue`).
- With no chat open, an empty state with key hints.

### Composer (`timeline/Composer`, `FormatMenu`, `Pasting`, `LineSelection`)
- The box grows up to 40 % of the window; its placeholder changes with AI on; a reply or edit banner.
- Sending:
  - send (`sendText`), or save the edit (`editMessage`)
  - Enter sends or breaks the line (`sendOnEnter`); Shift, Alt or ⌘ does the other
  - ↑ in an empty box edits my last text
- Typing notices (`sendTyping`), stopped after 4 s.
- A draft per chat.
- Attach:
  - file, photos and videos, document, moving picture
  - many files, many photos
  - a photo protected against AI
  - (`sendFile(…, SendAs)`, `UploadQueue.addAll`)
- Pasting:
  - ⌘V with an image or files sends it
  - ⌘V with the focus elsewhere pastes into the box
- Right-click: undo, redo, cut, copy, paste, delete, select all.
- Formats per network: bold ⌘B, underline ⌘U, strike ⌘⇧X, italic, code… (`RoomFeatures.formats`).
- The media button opens the side panel on its last tab.
- The microphone replaces Send when the box is empty and the chat takes voice notes.
- Sticker suggestions when the box holds one emoji (`suggestStickers`).
- Correct-before-send queue: a wheel per message, send as written, cancel.

### AI (`timeline/ComposerAi`, `AiReplyButton`, `MessageFixer`, `SendQueue`, `Correction`)
- ⌘I writes a draft (`Assistant.replyPrompt`, `run`) from:
  - the chat, the message it replies to, and an idea
  - voice notes, transcribed
  - the person's style and examples
- The first gap of the draft is selected; ⌘Z undoes it.
- ⌘O fixes the box (`fixPrompt`, `keepWrapping`).
- Press again to cancel; "Writing with X… N s"; a ready sound (`AiPreferences.playReady`).
- "Reply with AI" from a message.
- Learning the style (`DraftTracker`, `StyleStore`, `Assistant.learn`).
- Fix mode, off, after or before:
  - before sends through `SendQueue`
  - after: `MessageFixer` edits once the echo arrives
- Voice notes heard ahead (`Transcription.requestAhead/await`).

### Voice notes and transcripts
- Record (`Core.voice().record()`) with a level meter; discard or send:
  - notes under 700 ms are dropped
  - changing chat discards
  - then `improve` → `sendVoice`
- Play and pause, one player per window, which survives changing chat (`AudioPlayback`, `AudioBar`).
- Under a note: transcribe, progress, text, retry (`Transcription.request/state`).

### Viewers (`media/*`)
- Photos:
  - previous and next through the chat
  - zoom, fit, actual size, rotate, full screen
  - save
- Videos:
  - play, ±10 s, mute, volume, speed, repeat
  - save a frame, open elsewhere, always on top, full screen, save
  - keys: K J L, ←→ ↑↓, M, F, < > , . Home End, digits
- Videos and GIFs play inline, muted and looping.
- Reels (`Core.linkVideos().of`), link videos (`linkMedia`), link previews (`linkPreview`).
- Open a file in its app.

### Emoji, stickers, GIFs (`emoji/*`)
- Emojis:
  - favorites and recents first
  - search in the UI's language
  - a right-click marks a favorite (`MediaLibrary`)
  - the reaction picker puts the most used first
- Stickers:
  - favorites, recents, my Telegram sets (`stickerPacks/stickerPack`)
  - search, send (`sendSticker`), rebuild favorites (`FavoriteRefresh.run`)
- GIFs:
  - favorites, recents, the provider's search and trending (`Core.gifs()`)
  - send (`sendGif`); "this network refuses GIFs"
- Favorites tab.
- An item's menu: enlarge, favorite, remove from recents, see the set.

### Settings (`settings/SettingsWindow` pages)
- **Accounts**:
  - each account's status
  - Discord servers (`discordGuilds`, `setDiscordGuildBridged`); Telegram sync chats (`syncChats`)
  - rename, add another, disconnect (`disconnectAccount`)
  - the add-account picker, with its risk notice
  - shared sign-ins with a PIN (`SignsInShared`)
  - missing on this computer (`MissingHere`); recover from cloud
- **Profile**: avatar, name, id, server; log out.
- **Appearance**:
  - language, theme, accent, text size
  - compact list, network badges, Enter sends, suggest stickers
  - forward defaults
- **Accessibility**:
  - text size, high contrast, readable font, wide spacing, reduced motion, strong focus
  - always show message actions
  - speak messages, test the voice, screen-reader note
- **Notifications**:
  - on, preview, sound, archived chats, close to tray
  - Dock icon and global shortcut (Mac)
  - downloads ring, downloads done
- **Privacy**:
  - read receipts, typing
  - data folder, media cache, sticker cache
  - update checks (`Core.updates().settingChanged`), link previews
  - log retention, clear logs (`Core.logs()`)
- **Networks**:
  - auto-save base folder (`Saving.setBase`)
  - voice enhancer (`Core.voice().setEnhancerOn`)
  - Discord media days, sticker mode per network
  - Telegram keys (`Core.telegramKeys().save`, `localBridges().restartBridge`)
  - converter: ffmpeg and GIF limits (`Core.gifConversion()`)
- **Cloud**:
  - connect (`CloudAccounts.connect/signIn`)
  - what syncs; sync now, verify now
  - disconnect (`forget`)
- **Vault**:
  - create, open, decline, delete when locked, leave when missing
  - add a password
  - a new recovery code (copy, save .txt, print, check two groups)
  - rotate the key, remove a computer, accept a changed key
  - forget here, turn off, rename this computer, passkey probe
- **Speech**: engine, model, language, own command (`Core.speech()`).
- **AI**:
  - show the buttons, program, folder, hear voice notes, learn the style
  - fix mode, keep the thread, instructions
  - ready sound and volume, try it
  - what it learned: forget, remove, undo (`Core.ai()`, `Core.style()`)
- **GIFs**: each provider on or off, its key, "get a key".
- **Shortcuts**: a table.
- **About**:
  - license and risks
  - check for updates (`Core.updates().checkNow`)
  - open the logs, copy an error report

### Signing in (`login/*`)
- First screen: server, user and password (`SignIn.login`); "Use this computer" (`useLocal/localAvailable`); demo.
- Through a bridge's API (`BridgeSignIn.flows/start/submit/await/cancel`):
  - steps: QR, code, emoji, fields (phone, 2FA, password, email, a choice), cookies
  - cookies through the in-app web window, own Chrome, browser sessions or cookies.txt (`BrowserSignIn.*`)
- Through a bot chat (`addAccount`, `service/BotChatRun`):
  - QR, prompts, answers (`sendText`)
  - success and failure; cancel (`cancelLogin`)
- Cookie networks (Instagram, Messenger, X, LinkedIn, Google Messages): sessions found, in-app web login, paste,
  cookies.txt (`fromCookieTxt`).
- Discord: discord.com inside the app; the token goes as a bot command.
- Telegram: your own API keys first.

### Notices, tray, desktop
- A notice per message:
  - not for the chat you're looking at
  - archived chats only if allowed
  - spoken if set
- Reminders: a notice, and speech.
- The unread count in the title and the tray.
- A session ended elsewhere logs out.
- The tray menu: open the window, mute notices, quit.
- A notice's click opens its chat; reading a chat clears its notices.
- Download and cloud progress ring; downloads done or failed; shared sign-ins.
- The core lost: the window ends.

### Keys
- **Window**:
  - ⌘K, ⌘N, ⌘, (settings), ⌘L (the box), ⌘F (search)
  - Alt+↑/↓ previous and next chat (Shift: unread)
  - ⌘E archive, ⌘⇧U read or unread, ⌘⇧I info
  - ⌘1–4 views, ⌘+/−/0 zoom, F6 and ⇧F6 zones
  - Esc, ⌘I, ⌘O
  - a key typed outside a box goes to the composer
- **Timeline**: R reply, T transcribe, E edit, P play, ⌘C copy, Enter, Space or the menu key for the menu, Esc to the
  box.
- **Composer**: Enter and ⇧Enter, ↑ edits, ⇧↑/↓ and ⇧⌘↑/↓ select lines, Esc, ⌘B/U/⇧X.

### Accessibility
- Screen-reader texts (`A11yText`).
- An accessible text on every icon; F6 zones.
- High contrast, strong focus and wide spacing; it follows the system's contrast and reduced motion.

## Part 2: what the Java window still decides (to move to the core)

### Chat list
- `ChatFilter.matches/apply/ORDER`: which chats each view shows, the search, the order.
- `UnreadCount.inboxUnread`: what counts as unread.
- `ChatFilter.writable/normalize`: chats you can write in, accent-free search.
- `InboxRows`, `SpaceTree`: the server and channel tree, unread per server, newest channel.
- `FolderRows`: what a folder holds and counts.
- `Spaces`: offers, re-checks, join-then-open waits.
- `Rail.refresh`: which networks show, the worst status, unread per network.
- `AccountAlerts`: who needs attention, and the banner's words.
- `Accounts.name/of/forChat`: alias over label; the tag only with two or more accounts.
- `ChatListPane`: titles and empty states, and when "Recover" is offered.
- `ChatRowCell.drawChat`: the preview's "You:" or first name; the badge as "@", a count or a dot.
- `MainView.openChat/openChatId`:
  - an archived chat opens the archive view
  - a channel opens inside its server
  - the 20 s pending open
- `MainView.preloadAvatars`: the 150 newest.
- `CommandBar.chatsFor` (6 and 30, bots) and the command list.
- `NewChatPane`: matching, merging, the identifier rules, which networks and accounts.
- `OlderChatsSheet`: each plan's wording, Instagram's opt-in, WhatsApp's note.
- `ChatMenus.reminderMenu` choices and `ChatMenus.forChat/forSpace` items (leave or delete).

### Timeline
- `MessageActions` (pure): every action a message allows.
- `MessageActionsUi`:
  - the menu's order, at most 5 links
  - reply with AI only when on; fix hidden while fixing
  - the quick reactions
  - a use is counted only when adding
- The rule for what can be picked when capturing, forwarding or deleting.
- `ThreadPane`:
  - deleting several, and the failure wording
  - finding a pin through history
  - loading by itself under 20 messages, and the older-history policy
- `ThreadTitle`, `captureSubtitle`: the header's subtitle.
- `ThreadRows`: day separators and grouping.
- `MessageRowView`:
  - sender color, status, which link gets a preview
  - whether a message is followed by its own media
- `HtmlView`: sanitizing a stranger's HTML (only http(s) links, only mxc images, depth 64, spoilers, tables,
  colors). A browser must never insert `formatted_body` itself.
- `RichText`: spans, links, a big emoji.
- `BusinessButtons.label`.
- `ForwardNote`: the English "↪ Forwarded from…" line other people get.
- `KeptTexts`, `KeptRowView.MAX_TEXT`:
  - when to ask, and which computers are trusted
  - the cut at 4000 characters
- `PinnedMessages.get()`: a static singleton, not reached through a role.
- `MessageMedia`: what can be viewed, what may be animated, WebM, link players (5 at most).
- `ProfileMedia.Contents.of`: shared media by kind.
- `Gallery`: which messages the viewer steps through.
- `Formats.*`: every date and text choice.
- `A11yText.*`: screen-reader and spoken texts.

### Composer and sending
- `Composer`:
  - edit or send; ↑ edits the last
  - microphone or send
  - what Enter does
  - typing stopped after 4 s
- `Drafts`: in the window's memory, so a browser reload loses them.
- `Composer.attachMenu/choose`: the ways to send and the accepted extensions.
- `Composer.clearLater/takeReply`.
- `Pasting.toSend`: an image's file name.
- `FormatMenu`: formats per network.
- `ThreadPane.setSending`: commands (`!`, `/`), and choosing before or after.
- `SendQueue` (all of it), `MessageFixer`, `Correction`.
- `ComposerAi`:
  - the prompt, the voice notes to hear
  - where the draft goes, and the gap selected
  - when the style is learned
- `AiReplyButton`: runs the AI, cancel, 3 min to hear notes, the ready sound.
- `VoiceRecording`: 700 ms, discard on changing chat, improve then send.
- `StickerSuggestions.oneEmoji`.
- `CloakSend`: the level remembered, the output folder, the busy checks.
- `UploadQueue.of(svc, path)`: the path chosen in `MainView`.

### Emoji, stickers, GIFs
- `MediaLibrary`: built by the window from a file.
- `EmojiPicker`, `QUICK`, `EmojiSearch` (names per language), `EmojiRows`.
- `StickerFinder`, `StickerGrid`:
  - sections and `MOST_FOUND`
  - rebuild once, retry after 10 min, the `favoritesRebuilt` mark
- `StickerSetSection.loadAll`: retried after 1 min.
- `GifGrid`:
  - whether the chat accepts GIFs
  - the provider's send or the mxc send
  - recents
- `MediaItems.of/keepCached`.

### Settings
- GIF provider keys (`gif.<id>.enabled/key`) built in the window.
- Key names: `Notifier.TRAY_PROGRESS/NOTIFY_DONE`, `panel.tab`, `CloakSend.LEVEL_KEY`, `StickerMode.key`.
- Ranges and choices: text sizes, cache sizes, retention, GIF limits.
- Telegram keys: save and restart, and the failure wording.
- `SyncedSettings.apply`: what applies again live.
- `LastLearnedBox`: the style diff's wording.
- `CloudTexts` (all): the cloud's status in words, the ring's fraction.
- `VaultPage`, `KeyChangeFlow`, `RecoverPane`:
  - which screen for each vault state
  - the random groups asked back
- `MissingHere.of`.

### Signing in
- `AccountsPane.startLogin`: bridge API or bot chat, Telegram keys first, cookies or Discord or plain.
- `LoginWizard.update/success`: reads the bot chat for the last QR or text since the start, and rewrites "successfully
  logged in as".
- `LoginTexts`: parses the bridges' English replies.
- `LoginChoosers`: builds the bridge commands (`!<id> login-token user <token>`, the cookies' JSON).
- `BridgeLoginPane.render/form/invalid`:
  - routing by step type
  - cleaning the phone number, the `+\d{6,15}` check, the code's length
- `LoginCopy`: which flows are shown or hidden, and the steps' texts.
- `LoginUrls`: the start URL and user agent.
- `SharedSignInLines`: the 4-digit PIN check.

### Notices
- `SessionAlerts.incoming/reminder/showUnread`:
  - whether to notify or speak
  - the count, and the "Unichat (n)" title
- `Notifier.notify`:
  - title and body: "sender · chat", the preview, or "new message on X"
  - the sound
- `tellsSharedSignIn`.

### Timers that mean something
- typing stops after 4 s
- a pending open waits 20 s
- new chat waits 300 ms to search, and 30 s for the room
- Spaces' waits
- "up to date" shows 4 s; older chats' result 6 s
- stickers rebuilt again after 10 min
- the AI hears notes for 3 min at most
- a voice note lasts 700 ms at least

### The core reached outside the roles
- `codec.*`: `VideoViewer`, `AudioPlayback`, `AnimatedImage`, `ConverterSettings`.
- `autosave.AutoSave`.
- Statics: `Savings.of`, `UploadQueue.of`, `PinnedMessages.get()`, `FavoriteRefresh.run`, `Forwarding.send`.
- `support.Storage.SHARED`, `support.ErrorReport`.

## What a browser can't do the same way
- **Media comes as a local `Path`** (`media`, `sticker`, `gifs().download`, `linkVideos().of`): the browser needs
  HTTP addresses from the core.
- **Sending takes a `Path`** (`sendFile`, `sendGif`, `UploadQueue`, `ImageProtection.start`, `fromCookieTxt`): it
  needs an upload.
- **Pickers:**
  - choosing a file has a browser equivalent
  - choosing a folder on this computer has none (auto-save, a chat's folder, the AI's folder)
- **Opening a file or folder in its app** (`Browser.openFile/openFolder`).
- **The clipboard**, with its limits.
- **Files the window writes itself:**
  - `picture-shapes.tsv`
  - the pasted PNG
  - `cache/sending`
  - reading `logs/unichat.log`
- **Processes:**
  - the speaker (`say`, PowerShell)
  - the theme probes (`reg`, `defaults`, `gsettings`)
  - `NativeBar`
- **Signing in in-app** (`LoginWebView`: cookies, headers, a token): a page can't do it for another site.
- **Dropped files** come as Blobs.
- **WebM, Ogg and animated WebP:** most browsers play them themselves.

## JavaFX or the system only
- The tray icon, its badge and its ring.
- The macOS menu-bar helper and the global shortcut.
- The Dock; ⌘Q; reopening from the tray; menus; ⌘\`.
- Lock-screen and display-sleep detection; the notice card fallback.
- Drawing and memory work: `AwayRelease`, `AnimationBudget`, `DecodeBudget`, `ImageCache`, `EmojiArt`.
- Window geometry and its divider, always on top, minimising to the tray.
