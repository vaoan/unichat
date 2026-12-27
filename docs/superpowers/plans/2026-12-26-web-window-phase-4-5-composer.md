# Web window, phases 4 and 5, the core's half: composer, sending, emoji, the AI (implementation plan)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or
> superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every decision the Java window still takes about the message box, sending, emoji/stickers/GIFs, the AI's
drafts and corrections and transcripts moves into the core behind per-window roles; the Java window draws what they
answer and tells them what the person did. The web window is not drawn here (on hold): its rows in
`docs/WEB-PARITY.md` name the core's tests and stay `—` for the web.

**Architecture:**
- A new subpackage `service.compose` (inside `..service..` for `ArchitectureTest`) holds the rules, one class per
  responsibility. `WindowViews` makes one `Composing` per session (like `SignInWindows`) and hands each window its
  roles from it.
- New per-window roles in `api`, served by `wire/CoreRoles` (`perWindow`) and carried by `api/WindowRoles`:
  - `messageBox` (`api.MessageBox`): the box's view (mode and banner, placeholder, send or microphone, keys, attach
    ways, formats, sticker suggestions, status lines), typing, drafts, sending, editing, attaching, pasting, voice notes,
    protecting a photo.
  - `picks` (`api.Picks`): emoji, stickers and GIFs: sections, search, recents and favourites, sets, sending, an item's
    menu.
  - `forwards` (`api.Forwards`): the forward sheet (choosing chats, what the copies say) and deleting for everyone's two
    questions.
  - `writing` (`api.Writing`, phase 5): the AI buttons and their jobs (⌘I draft, ⌘O fix), the correct-before-send
    queue, fixing a sent message, style learning and hearing voice notes ahead.
- Text the core puts in a window's box (a draft, a fix, an edit's text) reaches it through `MessageBox.onText`; the
  window never builds it.

**Tech Stack:** Java 25, JavaFX 27 (Java window only), JUnit 5, the wire's JSON roles.

**Spec:** `docs/superpowers/specs/2026-12-21-web-window-design.md` (sections 1.3 "Composer and sending" and "Emoji,
stickers, GIFs", 1b, 1c, 6; Order items 4 and 5). Inventory: `docs/superpowers/specs/2026-12-21-web-window-inventory.md`
Part 1 "Composer", "AI", "Voice notes and transcripts", "Emoji, stickers, GIFs", and Part 2 "Composer and sending",
"Emoji, stickers, GIFs", "Timers that mean something".

## Global Constraints
- Every window is only a window: no rule, list, wording, validation or meaningful timer stays in `ui/` for these areas;
  a rule copied into the core while the Java window keeps its own is not done.
- Nothing in `web/` (on hold).
- Files owned: `ui/timeline/{Composer,ComposerAi,Correction,MessageFixer,AiReplyButton,SendQueue,SendQueueView,Pasting,
  UploadBar,VoiceBar,VoiceRecording,CaptureSheet,ForwardBar,ForwardNote,ForwardSheet,ChatChooser,DeleteSheet,FormatMenu,
  SavedTextSheet,KeptTexts,CloakBar,CloakSend,BusinessButtons}`, all of `ui/emoji/`, and new classes. Another agent's
  files (`ThreadPane`, `MessageActionsUi`, `MessageRowView`, `ui/media/*`) get only minimal hooks, said in the report.
  Shared files (`WindowViews`, `WindowRoles`, `RemoteCore`, `CoreRoles`, `MainView`, docs) only get added lines.
- Timers go through `support/Later`; tests use `ManualLater`. Values: typing stops after 4 s; a voice note under 700 ms
  is dropped; the AI hears voice notes for 3 min at most; GIF search waits 450 ms; GIF results reused for 10 min;
  sticker favourites rebuilt again after 10 min; a sticker set retried after 1 min.
- The AI program and transcription are reached through `Core.assistant()`/`Core.transcription()`; tests put stand-ins
  with `Core.use`. Blocking work runs on an `Executor` given to `Composing` (tests: at once or by hand).
- After each change to a role: regenerate the contract
  (`./mvnw -o -q compile exec:java -Dexec.mainClass=app.unichat.wire.Contract`) and the uses files
  (`./mvnw -o -q test -Dtest=WebUsageTest -Dunichat.writeUses=true`); additions are minor, a removal raises the major.
- Every Maven run goes through `one-suite.sh`. Texts through `I18n`, English and Spanish. Files under 800 lines,
  methods under 100, no copied code.
- What strangers write (names, bodies) is only text in the views: a forward's note keeps `Lines.one`, a banner quotes
  `Message.preview`.

## Review Focus
1. **A draft or fix arriving after the person moved to another chat or kept typing.** It goes to that chat's draft
   (said in a toast), never into the open box; a fix whose text changed meanwhile is dropped. Test (Task 9):
   `WritingTest.aDraftForAChatLeftGoesToItsDraftAndAFixOfChangedTextIsDropped`.
2. **Changing chat while recording or typing.** The recording is discarded (said), typing stops in the chat it was
   typed in, never the new one. Tests (Tasks 1, 3): `MessageBoxTest.changingChatStopsTypingWhereItWasTyped`,
   `VoiceNotesTest.changingChatDiscardsTheRecording`.
3. **A command (`!wa sync`, `/me`) with fix-before on.** It goes as typed, never through the AI. Test (Task 8):
   `SendingRulesTest.aCommandGoesAsTyped`.
4. **Quitting with texts waiting to be corrected.** They go as written, in order. Test (Task 8): the moved
   `SendQueueTest` and `QuitSendsWhatsWaitingTest` stay green.
5. **A sticker or GIF the chat refuses, or one without an address.** Offered as refused (said), never sent; no
   favourite without an address. Tests (Tasks 5, 6): `PicksTest.aChatThatRefusesStickersSaysSoAndSendsNothing`,
   `PicksTest.aGifTheChatRefusesIsSaidAndNotSent`.

---

### Task 1: The message box is the core's (mode, banner, typing, drafts, sending, keys)

**Files:**
- Create: `api/MessageBox.java`, `service/compose/Composing.java` (the session's per-window boxes, bounded like
  `WindowViews.newChats`), `service/compose/Box.java` (one window's box), `service/compose/BoxKeys.java`.
- Modify: `service/WindowViews.java` (a `Composing` made with the views, stopped with them; `messageBox(window)`),
  `api/WindowRoles.java` (+ `messageBox`), `wire/CoreRoles.java` (`MESSAGE_BOX`), `wire/RemoteCore.java`,
  `ui/timeline/Composer.java`, `ui/MainView.java` (passes the role).
- Test: `src/test/java/app/unichat/service/compose/MessageBoxTest.java`.

**Interfaces:**
- Produces:
  - `interface MessageBox` with
    - `record BoxView(@Nullable String chatId, Mode mode, String bannerTitle, String bannerText, String placeholder,
      String a11y, String help, boolean micOffered, List<Key> keys, List<Way> attach, List<Format> formats,
      List<Picks.Item> suggestions, List<Status> statuses)`; `enum Mode { NONE, REPLY, EDIT }`;
    - `record Key(String combo, String action)`: combos `Enter`, `Shift+Enter`, `Alt+Enter`, `Shortcut+Enter`,
      `Shortcut+B`, `Shortcut+U`, `Shortcut+Shift+X`, `Up`; actions `send`, `newline`, `format:<TextFormat>`, `editLast`;
    - `record BoxText(String chatId, String text, int selectFrom, int selectTo)` (what the core puts in the box);
    - `record Status(String id, String text, long startedAt)` (a working line; the window counts the seconds);
    - `BoxView view()`, `String draft(String chatId)`, `void typed(String text)`,
      `CompletableFuture<Void> send(String text)`, `void reply(String messageId)`, `void edit(String messageId)`,
      `boolean editLast()`, `void cancelMode()`, `@Nullable String takeReply()`, `void onChanged(@Nullable Runnable)`,
      `void onText(@Nullable Consumer<BoxText>)`.
  - `Composing.box(String window): Box`, `Composing.stop()`.
- Rules moved from `Composer`: Enter by `sendOnEnter` (with a modifier, the other); ↑ in an empty box edits my last
  text that is on the server (`MessageActions.onServer` rule copied into the core as `Box.onServer`, and
  `MessageActions.onServer` then calls it); typing told once and stopped 4 s after the last `typed` (Later), when the
  box empties, on send, and on the window's chat changing (place listener) — told to the chat typed in; an edit always
  sends `editMessage`; a reply's banner "replying to X" / "yourself", an edit's "editing"; the placeholder by
  `Core.ai().enabled()`; the mic offered with an empty box, no edit and `features().voiceSend() != null`; failures as
  this window's toast (`composer.sendFailed`).

- [ ] **Step 1: Write the failing tests** in `MessageBoxTest` (MockChatService, `WindowViews.start` with `ManualLater`):
  `typingIsToldOnceAndStopsFourSecondsAfter` (two `typed`, one `sendTyping(c,true)`; `later.runDue(4000)` → `false`),
  `changingChatStopsTypingWhereItWasTyped`, `aReplyAndAnEditSayWhatTheyAre`, `sendingSendsOrEditsAndEmptiesTheDraft`,
  `upEditsMyLastTextOnTheServerOnly`, `enterFollowsTheSetting` (keys with `sendOnEnter` true: `Enter`→send,
  `Shift+Enter`→newline; false: `Enter` absent, `Shortcut+Enter`→send), `theMicIsOfferedOnlyWithAnEmptyBoxInAChatThatTakesVoice`,
  `aFailedSendIsThisWindowsToast`.
- [ ] **Step 2: Run them, watch them fail** (`-Dtest=MessageBoxTest`).
- [ ] **Step 3: Implement** `api/MessageBox`, `Composing`, `Box`, `BoxKeys`; serve it; regenerate the contract.
- [ ] **Step 4: The Java `Composer` draws the view**: banner, placeholder, mic/send from `view()`; keys from
  `view().keys()`; `typed`, `send`, `reply`, `edit`, `editLast`, `cancelMode`, `takeReply` to the role; `onText` puts
  text; its own `PauseTransition`, `sendOnEnter`, `editLastSent` and banner wording are deleted.
- [ ] **Step 5: Run** `MessageBoxTest` and the composer UI tests (`ComposerTypingUiTest,ComposerEditUiTest,
  DraftUndoUiTest,ComposerSelectionUiTest,ComposerHeightUiTest`) headless; commit.

### Task 2: Attaching, dropping, pasting, formats and the protected photo

**Files:**
- Create: `service/compose/Attaching.java` (the ways and their files), `service/compose/Formats.java` is avoided (name
  taken in `support`): `service/compose/BoxFormats.java`; `service/compose/Protecting.java`.
- Modify: `api/MessageBox.java`, `ui/timeline/{Composer,Pasting,FormatMenu,CloakSend}.java`.
- Test: `service/compose/AttachingTest.java`, `service/compose/BoxFormatsTest.java`, `service/compose/ProtectingTest.java`;
  `PastingTest` moves its rule test to `AttachingTest`.

**Interfaces:**
- Produces on `MessageBox`:
  - `record Way(String id, String label, String icon, String title, String filterLabel, List<String> extensions,
    boolean many)`; ids `file`, `photo`, `document`, `moving`, `batch`, `photoBatch`, `protected`.
  - `CompletableFuture<Void> attach(String wayId, List<Path> files)` (also `drop` → way `file`): one file alone goes at
    once (`sendFile` with the way's `SendAs`), several or a batch way through `FileSendings.of(svc).addAll`, the first
    answering the reply; in the chat's turn (`inTurn`, Task 8's queue; at once until then); the mode is left.
  - `String paste(boolean files, boolean text, boolean image)`: `files` | `image` | `text` (files win, text wins
    over a picture).
  - `CompletableFuture<Void> pasteImage(byte[] png)`: saved as `image-yyyyMMdd-HHmmss.png` under
    `cache/sending/pasted-<ms>`, sent as `PHOTO`.
  - `record Format(String id, String label, String combo)`; `record FormatEdit(String text, int from, int to)`;
    `FormatEdit format(String formatId, String text, int from, int to)` (refused for a format the chat doesn't show).
  - `record ProtectSheet(@Nullable String refusal, List<Level> levels, String chosen, @Nullable String download)`,
    `record Level(String id, String label, String help)`; `ProtectSheet protectSheet()`;
    `CompletableFuture<Void> protect(String level, Path picture)`: the level remembered (`cloak.level`, in the core),
    then `FileSendings.protectAndSend`.

- [ ] **Step 1: Failing tests**: `AttachingTest.eachWayHasItsFilesAndSendAs`, `oneFileGoesAtOnceSeveralAsABatch`,
  `pastingPrefersFilesThenText`, `aPastedPictureIsSavedAndSentAsAPhoto`; `BoxFormatsTest.onlyTheChatsFormatsAreOffered`,
  `aFormatWrapsAndUnwraps`; `ProtectingTest.theLevelIsRememberedAndBusyOrUnsupportedIsSaid`.
- [ ] **Step 2: Run, watch them fail.**
- [ ] **Step 3: Implement**; `Composer.attachMenu/choose` draw `view().attach()`, `Pasting` keeps only the
  clipboard's reading and writes the PNG bytes, `FormatMenu` lists `view().formats()` and applies `format(...)`,
  `CloakSend` draws `protectSheet()` and calls `protect` (no `Core.preferences().set/getString` left).
- [ ] **Step 4: Run** the new tests and `PasteUiTest,FormatMenuUiTest,CloakSendUiTest` headless; commit.

### Task 3: Voice notes

**Files:**
- Create: `service/compose/VoiceNoting.java`.
- Modify: `api/MessageBox.java`, `ui/timeline/{VoiceRecording,VoiceBar}.java`.
- Test: `service/compose/VoiceNotesTest.java`.

**Interfaces:**
- Produces on `MessageBox`: `record Voice(boolean recording, long ms, double level, boolean anySound)`;
  `Voice voice()`; `CompletableFuture<Void> record()` (fails with the microphone's words); `void sendVoice()`;
  `void discardVoice()`. While preparing, a `Status("voice", "Preparing the voice note", t)`.
- Rules moved: under 700 ms dropped (`composer.voiceTooShort`); improved (installing said once, not cleaned said) then
  `sendVoice` in the chat's turn with the reply; the window's chat changing discards (`composer.recordingDiscarded`).

- [ ] **Step 1: Failing tests** (a fake `VoiceNotes` via `Core.use`): `aShortNoteIsDroppedAndSaid`,
  `aNoteIsImprovedThenSentAnsweringTheReply`, `changingChatDiscardsTheRecording`.
- [ ] **Step 2: Run, fail. Step 3: Implement**; `VoiceRecording` draws `voice()` and calls the role.
- [ ] **Step 4: Run** `VoiceNotesTest,VoiceUiTest`; commit.

### Task 4: Forwarding and deleting for everyone

**Files:**
- Create: `api/Forwards.java`, `service/compose/ForwardSheets.java`; `git mv ui/timeline/ForwardNote.java
  service/compose/ForwardNote.java` (and its test).
- Modify: `ui/timeline/{ForwardSheet,ChatChooser,DeleteSheet,CaptureSheet}.java`, `WindowViews`, `WindowRoles`,
  `CoreRoles`, `RemoteCore`.
- Test: `service/compose/ForwardsTest.java`.

**Interfaces:**
- Produces: `interface Forwards` with
  - `record ChatChoice(String chatId, String title, String network, boolean chosen, String a11y)`;
  - `record ForwardView(String title, String search, List<ChatChoice> chats, String count, boolean who, boolean where,
    boolean when, String preview, boolean gifsOffered, boolean gifs, boolean canSend)`;
  - `void open(String chatId, List<String> messageIds)`, `ForwardView view()`, `void search(String q)`,
    `void toggle(String chatId)`, `void say(boolean who, boolean where, boolean when)`, `void gifs(boolean on)`,
    `CompletableFuture<Void> send()` (`Forwarding.send`, its job shown by the task bar as today);
  - `record DeleteAsk(String title, String preview, String next, String sure, String sureText, String yes)`;
    `DeleteAsk deleteAsk(String chatId, List<String> messageIds)`.
- Rules moved: `ChatFilter.writable` for the chats, `forward.chosen` count, the note's preview, the GIF option shown
  only for a GIF that came as a video, starting from Ajustes' choices; `DeleteSheet.preview` (60 characters).

- [ ] **Step 1: Failing tests**: `theSheetListsWritableChatsAndCountsTheChosen`, `theNoteSaysWhatIsTickedAsItWillGo`,
  `deletingAsksTwiceQuotingTheFirst`.
- [ ] **Step 2: Run, fail. Step 3: Implement**; the sheets draw the views. Capture's chooser uses `Forwards` too.
- [ ] **Step 4: Run** `ForwardsTest,ForwardNoteTest,ForwardBarUiTest,CaptureUiTest` headless; commit.

### Task 5: Emoji and the library are the core's

**Files:**
- Create: `api/Picks.java`, `service/compose/Picking.java` (per window), `service/compose/Libraries.java` (one
  `MediaLibrary` per session, from `media-library.json`); `git mv ui/emoji/{EmojiSearch,StickerFinder}.java`
  `service/compose/` with their tests; the emoji categories list moves with them (`service/compose/EmojiList.java`).
- Modify: `ui/emoji/{EmojiGrid,EmojiPicker,FavoritesPane,LibraryMenu,MediaItems}.java`, `ui/MainView.java`.
- Test: `service/compose/PicksTest.java`.

**Interfaces:**
- Produces: `interface Picks` with
  - `record Item(String id, Kind kind, String label, String a11y, @Nullable String url, @Nullable String mime, int width,
    int height, boolean accepted)`; `enum Kind { EMOJI, STICKER, GIF }`;
  - `record Section(String id, String title, @Nullable String action, List<Item> items, @Nullable String hint)`;
  - `List<Section> emoji(String query, boolean forReaction)` (favourites and recents first; for a reaction the most used
    first; names in the UI's language); `void usedEmoji(String emoji)`;
  - `List<MenuItem> menu(String itemId)`, `CompletableFuture<Void> choose(String itemId, String menuId)` (`enlarge`,
    `favorite`, `forget`, `set`);
  - `void onChanged(@Nullable Runnable)`.

- [ ] **Step 1: Failing tests**: `emojiSearchFindsInTheUisLanguage`, `favouritesAndRecentsComeFirst`,
  `aReactionOffersTheMostUsedFirst`, `aFavouriteIsToggledFromItsMenu`.
- [ ] **Step 2: Run, fail. Step 3: Implement**; `EmojiGrid`, `EmojiPicker`, `FavoritesPane` draw sections; `MainView`
  no longer builds the library.
- [ ] **Step 4: Run** `PicksTest,EmojiSearchTest,EmojiPickerUiTest,QuickReactionsUiTest`; commit.

### Task 6: Stickers, GIFs and the suggestions

**Files:**
- Create: `service/compose/StickerPicks.java`, `service/compose/GifPicks.java`.
- Modify: `api/Picks.java`, `ui/emoji/{StickerGrid,StickerSetSection,GifGrid,StickerSuggestions}.java`.
- Test: `PicksTest` (stickers and GIFs), `service/compose/SuggestionsTest.java`.

**Interfaces:**
- Produces on `Picks`: `List<Section> stickers(String query)` (favourites with `rebuild`, recents, sets; a search's
  hits up to 60 and named sets), `List<Section> gifs(String query)` (a 450 ms pause, trending for blank, results
  reused 10 min, "needs a provider", "network refuses"), `CompletableFuture<Void> send(String itemId)` (refused said;
  a reply taken; recent added; a suggestion empties the box only if it still holds the emoji), `void rebuildFavorites()`
  (once by itself with Telegram connected, again after 10 min); suggestions in `BoxView.suggestions` (one emoji alone,
  12 at most, `suggestStickers` on, not editing).

- [ ] **Step 1: Failing tests**: `aChatThatRefusesStickersSaysSoAndSendsNothing`, `aStickerSearchFindsByEmojiAndSetName`,
  `aGifTheChatRefusesIsSaidAndNotSent`, `gifsWaitForThePauseAndReuseResults`, `SuggestionsTest.oneEmojiAloneSuggests`.
- [ ] **Step 2: Run, fail. Step 3: Implement**; the grids draw sections, their timers and caches are deleted.
- [ ] **Step 4: Run** the sticker/GIF UI tests (`GifGridUiTest,StickerSearchUiTest,StickerSetsUiTest,
  FavoritesRebuildUiTest,StickerSuggestionsUiTest,ReplyStickerUiTest`); commit.

### Task 7: Phase 4's rows, protocol and notes

- [ ] Add each phase-4 row's core test to `docs/WEB-PARITY.md` (the web column stays `—`, phase 4, "core: <test>"),
  the roles to `docs/PROTOCOL.md`, the package's `service/compose` line to `docs/ARCHITECTURE.md` and
  `service/CLAUDE.md`; run `ParityListTest,ContractTest,WebUsageTest,ArchitectureTest`; commit phase 4 green after the
  full runs pass.

### Task 8: The send queue, fixing after sending, and what decides between them (phase 5)

**Files:**
- `git mv ui/timeline/{SendQueue,MessageFixer,Correction}.java service/compose/` with their tests;
  `AiReplyButton.Writer` becomes `service/compose/AiWriter.java`.
- Create: `api/Writing.java`, `service/compose/Writings.java` (per window), `service/compose/SendingRules.java`.
- Modify: `Box.send` (Task 1) asks `SendingRules`; `ui/timeline/{SendQueueView,ComposerAi,AiReplyButton}.java`;
  minimal hooks in `ThreadPane` and `MessageActionsUi` (they take the role instead of the classes).
- Test: `service/compose/SendingRulesTest.java`, `service/compose/WritingTest.java`.

**Interfaces:**
- Produces: `interface Writing` with
  - `record Queued(long n, String text, @Nullable String wouldAnswer, String a11y)`;
  - `record AiButton(String icon, String label, boolean shown, boolean busy)`;
  - `record WritingView(AiButton draft, AiButton fix, List<Queued> queued, Set<String> fixing)`;
  - `WritingView view()`, `void cancelQueued(long n)`, `void sendQueuedNow(long n)`,
    `CompletableFuture<Void> fixMessage(String messageId)`, `void onChanged(@Nullable Runnable)`.
- Rules moved: a command goes as typed; with the AI shown, `FixMode.BEFORE` queues, `AFTER` expects; the queue's
  toasts to the window that sent; signing out drains (`SignOutWaits`).

- [ ] **Step 1: Failing tests**: `SendingRulesTest.aCommandGoesAsTyped`, `beforeQueuesAndAfterExpects`;
  `WritingTest.theOpenChatsQueueIsShownAndCanBeCancelledOrSentNow`, `aSentMessageIsFixedAndShownWhileItIs`.
- [ ] **Step 2: Run, fail. Step 3: Implement; Step 4: Run** with `SendQueueTest,MessageFixerTest,SendQueueUiTest,
  MessageFixUiTest,QuitSendsWhatsWaitingTest`; commit.

### Task 9: The AI's draft and fix jobs, style learning, hearing ahead

**Files:**
- Create: `service/compose/AiJobs.java`.
- Modify: `api/Writing.java`, `ui/timeline/{ComposerAi,AiReplyButton}.java` (only drawing and keys).
- Test: `WritingTest`.

**Interfaces:**
- Produces on `Writing`: `void draft()` (⌘I: start, or cancel while busy), `void fix()` (⌘O), `void replyWithAi(String
  messageId)`; a job's status line in `BoxView.statuses` ("Writing with X", or "searching the web"); the result through
  `MessageBox.onText` with the first gap selected, or into another chat's draft (`composer.draftElsewhere`,
  `composer.fixedElsewhere`); a fix of a box changed meanwhile dropped (`composer.fixChanged`), nothing to fix said;
  the ready sound; voice notes heard for 3 min at most before the prompt; learning after a draft and once a corrected
  draft is sent (`DraftTracker`, `StyleStore`); the open chat's voice notes requested ahead when the window's chat
  changes and as messages arrive.

- [ ] **Step 1: Failing tests**: `aDraftComesIntoTheBoxWithItsFirstGapSelected`,
  `aDraftForAChatLeftGoesToItsDraftAndAFixOfChangedTextIsDropped`, `pressingAgainCancels`,
  `sendingAChangedDraftTeachesTheStyle`, `theOpenChatsVoiceNotesAreHeardAhead`.
- [ ] **Step 2: Run, fail. Step 3: Implement; Step 4: Run** with `AiReplyUiTest,AiShortcutUiTest`; commit.

### Task 10: Phase 5's rows, notes, full runs, review

- [ ] Rows, protocol, notes as Task 7; the two full runs; a fresh `reviewer` and `security-reviewer`; every finding
  fixed with a failing test first; the full runs again.
