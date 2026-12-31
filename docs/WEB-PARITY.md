# The web window's parity list

What a person can do in the Java window (the inventory's Part 1: `docs/superpowers/specs/2026-12-21-web-window-inventory.md`),
one row per feature, with the test that shows the web window doing it, or `—` and the phase that brings it (the spec's
"Order": `docs/superpowers/specs/2026-12-21-web-window-design.md`). Each phase's plan starts from its rows here and ends
with a test in each. `ParityListTest` checks that every feature has its row and that every test named exists.

What phase 1 already shows beyond these rows: the chats listed in the core's order
(`WebShellUiTest.itListsTheCoresChats`), a chat opened, its messages as text and a text sent
(`aChatOpensAndWhatsSentReachesTheCoreAndComesBack`), strangers' text never read as markup
(`whatAStrangerWritesIsShownAsTextNeverAsMarkup`), a reload back where it was with the chat's draft
(`aReloadComesBackWhereItWas`), each tab its own place (`twoTabsKeepTheirOwnPlace`) and the person's language
(`itSpeaksThePersonsLanguage`).

Settings (phase 6) is the core's pages in both windows (`api/SettingsPages`, `service/pages`). Adding an account from
Accounts opens the sign-in sheet (`WebAccountsUiTest.addingAnAccountOpensTheSignInSheet`); the networks to pick from
and their sign-in are the core's (`api/SignIns`, phase 7), drawn by both windows: the "Signing in" rows.

The chat list (phase 2) is the core's drawing in both windows: the bars and toasts (`bars`), the list, its rows, menus and
their questions (`chatList`), new chat (`newChat`), loading older chats (`loadOlder`) and the rail. Two task bars stay
the Java window's own until their areas are the core's: forwards (phase 3) and audio playing (phase 5).

Notices and keys (phase 8) have their core half: every shortcut is the core's `keys` role (`service/KeyMap`: what a
key does where the keyboard is, how its keys are written, the table Ajustes → Atajos draws) and the command bar and
what an action does in the core are each window's `commands` (`service/WindowCommands`); the Java window asks both.
**The web window doesn't draw them yet**: the "Command bar ⌘K" and "Keys" rows name the core's tests until it does.
The timeline's and the composer's own keys are in the map, and so are those of the parts with keys of their own
(picking messages, a choice and its search, the forward sheet, the voice bar, a picture's viewer, a video's player:
`service/PartKeys`); every Java handler asks `keys` for them and never reads the event itself.

The open chat (phase 3) has its core half: the `timeline` role (per window) gives the rows (day lines, groups, kept
texts), what each message says as a tree of parts a window may draw (`api/MessageTree`, no HTML), its menu and hover,
the header, the reaction pills, the pinned bar, loading older messages, what was shared and which pictures a viewer steps through. The Java window draws
them; the web window doesn't yet. Phase 3's rows name the core's tests until the web window's own are written.
A spoiler's veil asks the core to show it (`timeline.reveal`: the n-th veil the window was given), and the rows come back
with what it hid in its place, revealed for good in that window (`TimelinesRevealTest`). When the web window draws the rows, its veil calls `reveal`
and never uncovers the text itself.

The composer, forwards and picks (phase 4, the core's half) are the core's in the Java window; the web window doesn't draw
them yet, so their rows keep `—` until it does. What the core decides, and the test of each:
- the box (`messageBox`): typing told once and stopped after 4 s (`MessageBoxTest.typingIsToldOnceAndStopsFourSecondsAfter`,
  `changingChatStopsTypingWhereItWasTyped`), the reply or edit banner (`aReplyAndAnEditSayWhatTheyAre`), sending or editing
  (`sendingSendsOrEditsAndLeavesTheMode`), ↑ edits (`upEditsMyLastTextOnTheServerOnly`), Enter's setting
  (`enterFollowsTheSetting`), the microphone in place of Send (`theMicIsOfferedOnlyInAChatThatTakesVoiceAndNotWhileEditing`);
- attaching and pasting: the clip's ways (`AttachingTest.theClipOffersTheWaysInWhatsAppsOrder`), one file or the uploads
  (`oneFileGoesAtOnceAnsweringTheReplyAndManyThroughTheUploads`), its turn behind a text corrected
  (`aFileWaitsForTheTextsBeingCorrectedBeforeIt`), what a paste is (`pastedFilesWinThenTextOverAPicture`,
  `aPastedPictureIsKeptAndGoesAsAPhoto`), the formats per network and their keys
  (`theFormatsAreTheNetworksAndTheirKeysAlwaysTheBoxs`), protected photos
  (`theProtectedPhotosSheetSaysWhenItCantAndKeepsTheLevel`);
- voice notes: `VoiceNotesTest` (sent with the reply, dropped under 700 ms, discarded on changing chat even while the mic
  opens, silence given up by the core's timer, 15 min at most, no mic said, a box let go for room ending its recording);
- the correct-before-send queue and fixing a sent message: `SendQueueTest`, `SentFixesTest`;
- forwarding, deleting and capturing (`forwards`): `ForwardsTest` (only writable chats, never a bot's; a failed forward stays,
  a newer one takes the bar, stopping sends no more; a capture only PNG, into the core's folder:
  `CoreRolesTest.aCaptureNeverGoesIntoAFolderAWebWindowNames`), `ForwardNoteTest`;
- emoji, stickers and GIFs (`picks`): `PicksTest` (refusals, the GIF search's 450 ms pause and 10 min results, suggestions of
  12 at most and none while editing, whether a GIF provider is on, what the library keeps, a GIF fetched only if the core
  found it), `StickerShelfTest`, `EmojiSearchTest`, `StickerFinderTest`, `GifSendFailureTest`.
Right-click's edit menu and the media button stay each window's own drawing.

The AI around the box (phase 5, the core's half) is the `writing` role too; the web window doesn't draw it yet. What the
core decides, and the test of each: ⌘I's draft lands in the box of the chat shown, its first gap selected, else becomes
that chat's draft with a toast (`AiWritingTest.aDraftLandsInTheBoxOfTheChatShownWithItsUndoSaid`,
`aDraftForAChatLeftGoesToItsDraftAndSaysSo`); ⌘O replaces only what was still written
(`aCorrectionReplacesOnlyWhatWasStillWritten`, `nothingToCorrectOrNothingChangedIsSaid`); pressing again cancels, and the
button and its line say so (`pressingAgainWhileItWritesCancelsIt`); a failure is said (`aFailureIsSaidAndTheButtonIsFreeAgain`);
"Reply with AI" answers that message (`replyingWithAiAnswersThatMessage`); with the AI off there are no buttons
(`withTheAiOffThereAreNoButtonsAndNothingStarts`). Learning the style from what is sent instead of a draft, the voice notes
heard for 3 min and heard ahead are the core's (`service/compose/AiWriting`, `Hearing`); the fix modes are `SendQueueTest`
and `SentFixesTest`. Transcribing a note is the core's `transcription` role already.

| Area | Feature | Web test | Phase |
|---|---|---|---|
| Window frame, bars, toasts | Three columns: rail, chat list (260 to 480 px), open chat with its side panel. | WebShellUiTest.itListsTheCoresChats | 1 |
| Window frame, bars, toasts | Connection banner: connecting, syncing, offline, logged out, "Syncing <networks>…", disk low or failing, server | WebBarsUiTest.theBannerSaysWhatTheCoreSays | 2 |
| Window frame, bars, toasts | Task bars, one above the other: | WebBarsUiTest.theCoresTasksShowOneAboveTheOther | 2 |
| Window frame, bars, toasts | Task bars: forwards (`Forwarding.Job`), still the Java window's own bar until the forward sheet is the core's. | — | 3 |
| Window frame, bars, toasts | Task bars: audio playing (`AudioBar`), with the player. | — | 5 |
| Window frame, bars, toasts | Update bar: download or dismiss (`Core.updates().pending/dismiss`). | WebBarsUiTest.anUpdateCanBeDownloadedOrDismissed | 2 |
| Window frame, bars, toasts | Account alerts at the foot of the list (session closed, with a link to fix it; `addAccount`). | WebBarsUiTest.aClosedSessionIsSaidAtTheFootWithItsFix | 2 |
| Window frame, bars, toasts | A phone network (WhatsApp, Signal, Google Messages) on another computer and not here: its line, its fix (`addAccount` at the QR) and its cross (`bars_dismissAlert`, `AccountAlert.dismiss`); the web draws the line and the fix, not the cross yet (web paused). | — | 2 |
| Window frame, bars, toasts | Toast above the composer, shown for 3 s (5 s with reduced motion). | WebBarsUiTest.aToastShowsForTheTimeTheCoreSays | 2 |
| Window frame, bars, toasts | Preferences warning (`svc.preferencesWarning`, `onSaveFailure`). | WebBarsUiTest.aPreferencesWarningIsShownAsAToast | 2 |
| Window frame, bars, toasts | The chat is marked read when the window gets the focus (`markRead`). | WebOpeningUiTest.theChatOpenIsReadWhenTheWindowGetsTheFocus | 2 |
| Window frame, bars, toasts | A chat opened from a notice before it synced: waits 20 s, then says it is slow. | WebOpeningUiTest.aChatNotSyncedYetOpensWhenItArrivesOrIsSaidSlow | 2 |
| Window frame, bars, toasts | Sheets: a click outside or Esc closes them. | WebMenusUiTest.aSheetClosesOnEscOrAClickOutside | 2 |
| Rail | Buttons: inbox, archived, folders, add account, settings. | WebRailUiTest.theRailsPlacesShowTheirLists | 2 |
| Rail | The inbox badge counts unread chats (`UnreadCount.inboxUnread`). | WebRailUiTest.theInboxBadgeCountsUnreadChats | 2 |
| Rail | One button per network in use, with: | WebRailUiTest.eachNetworkInUseHasItsButtonMarkAndCount | 2 |
| Rail | A network's menu: | WebRailUiTest.aNetworksMenuOffersItsAccountsOlderChatsAndAnother | 2 |
| Rail | The gear opens Settings, straight on Cloud while files are going up. | WebRailUiTest.theGearOpensSettingsOnCloudWhileFilesGoUp | 2 |
| Chat list | New chat, accounts, and a search box with a clear button. | WebChatListUiTest.theSearchFindsAndClears, ChatListsTest.theFiltersAndAccountsAreChoices | 2 |
| Chat list | Filters: all, unread, favorites, low priority. | WebChatListUiTest.theFiltersShowTheCoresLists | 2 |
| Chat list | Views: inbox, unread, favorites, low priority, archived, folders. Each has its title and its empty state. | WebChatListUiTest.eachViewHasItsTitleAndEmptyState, ChatListsTest.eachViewHasItsTitleAndEmptyText | 2 |
| Chat list | A favorites row of tiles for favorite chats and folders, with "+N" for the rest. | WebChatListUiTest.favoritesShowAsTilesWithMoreForTheRest, ChatListsTest.favoritesOnlyInTheInboxUnsearched | 2 |
| Chat list | Each row shows: | WebChatListUiTest.aRowShowsWhatTheCoreDrew, WebChatListUiTest.aStrangersNamesAreTextEverywhere, ChatRowsTest.aRowSaysYouOrTheSendersFirstName | 2 |
| Chat list | Discord servers: | WebOpeningUiTest.aServerOpensOnItsChannelsAndOffersJoinAndAdd | 2 |
| Chat list | An empty inbox offers "Recover from cloud" (RecoverPane). | WebChatListUiTest.anEmptyInboxOffersRecoverFromTheCloud, ChatListsTest.recoverIsOfferedOnlyWithNoAccountAndACloud | 2 |
| Chat list | Archive open (`ArchiveWaking.setArchiveOpen`, `archivedChatOpened`, `setOpenChat`). | WebOpeningUiTest.theArchiveWakesWhileShownAndAnArchivedChatOpensThere | 2 |
| Chat list | A chat's menu: | WebMenusUiTest.aChatsMenuDoesWhatItSays, WebMenusUiTest.aChoiceTheCoreRefusesIsSaidAndALateAnswerClosesNothing, ChatMenusTest.aChatsMenuIsInItsOrder | 2 |
| Chat list | A server's menu: favorite, pin, mute, archive, folders. | WebMenusUiTest.aServersMenuDoesWhatItSays, WebMenusUiTest.aServersHeaderAndAFavoriteTileOfferTheCoresToo, ChatMenusTest.aServersMenuHasNoReadNorLeave | 2 |
| Chat list | Folders: | WebMenusUiTest.foldersAreMadeFilledRenamedAndDeleted, ChatMenusTest.aFolderRowRenamesFavoritesAndDeletesAfterAsking | 2 |
| Command bar ⌘K | Commands: | WindowCommandsTest.noQueryOffersSixChatsThenEveryCommand, WindowCommandsTest.loadOlderIsOfferedOnlyWhileTheCoreOffersIt, WindowCommandsTest.theViewsAndNewChatMoveThePlace, WindowCommandsTest.theWindowsOwnAreLeftToIt, WindowCommandsTest.whatIsTheCoresIsSaidOnceAndRunDoesExactlyThat, RemoteCoreTest.theKeysAndTheCommandBarAreTheCoresOverTheWire | 8 |
| Command bar ⌘K | Chat search: 6 chats with no query, 30 otherwise, bridge bots included. | WindowCommandsTest.aQueryFindsUpToThirtyChatsAndTheCommandsThatSayIt, WindowCommandsTest.aServerIsNeverOfferedAsAChat, WindowCommandsTest.anArchivedChatSaysSo | 8 |
| New chat ⌘N | Choose a connected network and account, then a contact (`contactSupport`, `contacts`). | WebNewChatUiTest.aNetworkAndAccountAreChosenThenAContact | 2 |
| New chat ⌘N | Local matches show at once; the bridge's search follows after a 300 ms pause (`searchContacts`). | WebNewChatUiTest.localMatchesShowAtOnceAndTheBridgesFollow | 2 |
| New chat ⌘N | A typed number or username is looked up (`resolveContact`), then opened (`openDm`), waiting up to 30 s for the room. | WebNewChatUiTest.aTypedNumberIsLookedUpAndOpened | 2 |
| Load older chats | A sheet per network says what will happen: | WebOlderChatsUiTest.theSheetSaysWhatWillHappenPerNetwork | 2 |
| Load older chats | It runs `OlderChats.plans/load/loading`; each result shows for 6 s. | WebOlderChatsUiTest.loadingRunsAndEachResultShowsForItsTime | 2 |
| Side panel and info | Tabs: profile, emojis, stickers, GIFs, favorites. The last one is remembered (`panel.tab`, `panel.mediaTab`). | — | 3 |
| Side panel and info | Profile: | — | 3 |
| Side panel and info | Shared media: photos, videos, audio, links, files, with "Go to message". It can be hidden per chat (`mediaHidden`). | SharedMediaTest.eachThingOnItsShelfNewestFirstWithoutStickersNorDeleted, SharedMediaTest.aChatThatHidesItSharesNothingAndTheGalleryStepsThroughPictures | 3 |
| Side panel and info | Chat options, General: | — | 3 |
| Side panel and info | Chat options, Danger: leave or delete, asked twice. | — | 3 |
| Open chat | Header: | ChatHeadersTest.underTheNameItsNetworkAccountMembersAndMuteButACaptureSaysNoneOfWhatsOnesOwn, ChatHeadersTest.aChannelNamesItsServer | 3 |
| Open chat | Typing line. | — | 3 |
| Open chat | Pinned bar: "1 of 3", go to the pin (loading history page by page), unpin (`PinnedMessages.get().of/unpin`). | OpenChatsTest.severalPinsSayWhichAndTheBarGoesFromOneToTheNext, OpenChatsTest.aPinFromLongAgoIsFoundLoadingTheHistoryPageByPage | 3 |
| Open chat | "Load older messages" (`hasOlder`, `loadOlder`); it loads by itself when there are fewer than 20 messages. | OpenChatsTest.theBarShowsWhileThereIsMoreAndSaysWhenItLoads, OpenChatsTest.aShortChatLoadsMoreByItselfWhenOpened | 3 |
| Open chat | Texts kept from other computers, above the start (`Saving.olderThan`, `addArrivalListener`, `CloudSync.computers`). | KeptTextsTest.theyGoAboveTheMessagesGroupedAndSaidFromTheOtherComputer, KeptTextsTest.aComputerTheVaultDoesntNameIsNeverShown | 3 |
| Open chat | Day separators; consecutive messages grouped. | ThreadRowsTest.groupsConsecutiveMessagesAndInsertsDaySeparators | 3 |
| Open chat | A message shows: | MessageTreesTest.eachMessageHasItsShape, MessageTreesTest.whatCouldActOnItsOwnNeverGetsIn | 3 |
| Open chat | Reaction pills say who reacted; a click toggles yours (`toggleReaction`). | ReactionPillsTest.eachSaysWhoGaveItYouAmongThemAndHowMany | 3 |
| Open chat | Hover: react (six quick reactions and "more"), reply, menu. | MessageMenusTest.theHoverOffersTheChatsReactionsAndReply | 3 |
| Open chat | A message's menu, in order: | MessageMenusTest.aTextOfMineHasItsItemsInTheMenusOrder, MessageMenusTest.anItemNoLongerOfferedOrAWindowsOwnIsRefused | 3 |
| Open chat | Selection modes (forward, delete, capture): | PickingsTest.shiftPicksEveryOneFitForItInBetween, PickingsTest.aStretchHasBothEndsAtFirstAndItsNearerEndMoves | 3 |
| Open chat | Forward sheet: | — | 3 |
| Open chat | Delete: asked twice, then one by one (`deleteMessage`). | — | 3 |
| Open chat | Capture: | — | 3 |
| Open chat | Saved texts: each version, with copy. | — | 3 |
| Open chat | Files dropped on the chat are sent (`sendFile`, `UploadQueue`). | — | 3 |
| Open chat | With no chat open, an empty state with key hints. | — | 3 |
| Composer | The box grows up to 40 % of the window; its placeholder changes with AI on; a reply or edit banner. | — | 4 |
| Composer | Sending: | — | 4 |
| Composer | Typing notices (`sendTyping`), stopped after 4 s. | — | 4 |
| Composer | A draft per chat. | — | 4 |
| Composer | Attach: | — | 4 |
| Composer | Pasting: | — | 4 |
| Composer | Right-click: undo, redo, cut, copy, paste, delete, select all. | — | 4 |
| Composer | Formats per network: bold ⌘B, underline ⌘U, strike ⌘⇧X, italic, code… (`RoomFeatures.formats`). | — | 4 |
| Composer | The media button opens the side panel on its last tab. | — | 4 |
| Composer | The microphone replaces Send when the box is empty and the chat takes voice notes. | — | 4 |
| Composer | Sticker suggestions when the box holds one emoji (`suggestStickers`). | — | 4 |
| Composer | Correct-before-send queue: a wheel per message, send as written, cancel. | — | 4 |
| AI | ⌘I writes a draft (`Assistant.replyPrompt`, `run`) from: | — | 5 |
| AI | The first gap of the draft is selected; ⌘Z undoes it. | — | 5 |
| AI | ⌘O fixes the box (`fixPrompt`, `keepWrapping`). | — | 5 |
| AI | Press again to cancel; "Writing with X… N s"; a ready sound (`AiPreferences.playReady`). | — | 5 |
| AI | "Reply with AI" from a message. | — | 5 |
| AI | Learning the style (`DraftTracker`, `StyleStore`, `Assistant.learn`). | — | 5 |
| AI | Fix mode, off, after or before: | — | 5 |
| AI | Voice notes heard ahead (`Transcription.requestAhead/await`). | — | 5 |
| Voice notes and transcripts | Record (`Core.voice().record()`) with a level meter; discard or send: | — | 5 |
| Voice notes and transcripts | Play and pause, one player per window, which survives changing chat (`AudioPlayback`, `AudioBar`). | — | 5 |
| Voice notes and transcripts | Under a note: transcribe, progress, text, retry (`Transcription.request/state`). | — | 5 |
| Viewers | Photos: | ViewingTest.photosAndPicturesSentAsDocumentsInOrder, SharedMediaTest.aChatThatHidesItSharesNothingAndTheGalleryStepsThroughPictures | 3 |
| Viewers | Videos: | — | 3 |
| Viewers | Videos and GIFs play inline, muted and looping. | — | 3 |
| Viewers | Reels (`Core.linkVideos().of`), link videos (`linkMedia`), link previews (`linkPreview`). | — | 3 |
| Viewers | Open a file in its app. | — | 3 |
| Emoji, stickers, GIFs | Emojis: | — | 4 |
| Emoji, stickers, GIFs | Stickers: | — | 4 |
| Emoji, stickers, GIFs | GIFs: | — | 4 |
| Emoji, stickers, GIFs | Favorites tab. | — | 4 |
| Emoji, stickers, GIFs | An item's menu: enlarge, favorite, remove from recents, see the set. | — | 4 |
| Settings | **Accounts**: | WebAccountsUiTest.eachAccountShowsItsStateAndActions, WebAccountsUiTest.sharedSignInsSayHowTheyWentAndAskXsPin, WebAccountsUiTest.whatIsMissingHereIsListedUnderTheAccounts, WebAccountsUiTest.recoveringFromTheCloudConnectsRunsAndSaysWhatCame, WebSignInUiTest.thePickerListsEveryNetworkTheCoreGives | 6 |
| Settings | **Profile**: avatar, name, id, server; log out. | WebSettingsUiTest.theProfileSaysWhoAndLogsOut | 6 |
| Settings | **Appearance**: | WebLookUiTest.appearanceChangesHowTheWindowLooks | 6 |
| Settings | **Accessibility**: | WebLookUiTest.accessibilityOptionsApplyAndTheVoiceIsTried | 6 |
| Settings | **Notifications**: | WebSettingsUiTest.notificationsAreSetAndDesktopOnlyRowsSaySo | 6 |
| Settings | **Privacy**: | WebSettingsPagesUiTest.privacyChoicesLogsAndUpdates | 6 |
| Settings | **Networks**: | WebNetworksUiTest.everyNetworkSettingWorksFromTheWebWindow | 6 |
| Settings | **Cloud**: | WebCloudUiTest.theCloudIsConnectedFromTheWebWindow, WebCloudUiTest.whatSyncsIsChosenAndARoundIsRun | 6 |
| Settings | **Vault**: | WebVaultUiTest.aVaultIsMadeItsCodeKeptAndChecked, WebVaultUiTest.theKeyIsChangedWithTheComputersListed | 6 |
| Settings | **Speech**: engine, model, language, own command (`Core.speech()`). | WebSettingsPagesUiTest.speechIsSetFromTheWebWindow | 6 |
| Settings | **AI**: | WebAiSettingsUiTest.everyAiSettingWorksFromTheWebWindow | 6 |
| Settings | **GIFs**: each provider on or off, its key, "get a key". | WebSettingsPagesUiTest.gifProvidersAreTurnedOnWithTheirKeys | 6 |
| Settings | **Shortcuts**: a table. | WebSettingsUiTest.theShortcutsAreTheCoresTable, ShortcutsPageTest.theTableIsTheKeysAndWhatTheyDo, KeyMapTest.everyRowOfTheTableIsAKeyTheMapHas | 6 |
| Settings | **About**: | WebSettingsPagesUiTest.aboutChecksForUpdatesOpensTheLogsAndCopiesTheReport | 6 |
| Signing in | First screen: server, user and password (`SignIn.login`); "Use this computer" (`useLocal/localAvailable`); demo. | WebShellUiTest.theWebWindowSignsInSignsOutAndInAgain | 1 |
| Signing in | Through a bridge's API (`BridgeSignIn.flows/start/submit/await/cancel`): | WebBridgeSignInUiTest.aBridgesOwnSignInGoesStepByStep | 7 |
| Signing in | Through a bot chat (`addAccount`, `service/BotChatRun`): | WebBotSignInUiTest.aBotChatSignInShowsItsQrTakesAnswersAndEnds | 7 |
| Signing in | Cookie networks (Instagram, Messenger, X, LinkedIn, Google Messages): sessions found, in-app web login, paste, | WebBotSignInUiTest.aCookieNetworkSignsInWithASessionFoundOrACookieFile | 7 |
| Signing in | Discord: discord.com inside the app; the token goes as a bot command. | WebBotSignInUiTest.discordSignsInThroughChromeAndItsTokenGoesAsTheBotsCommand | 7 |
| Signing in | Telegram: your own API keys first. | WebSignInUiTest.telegramAsksForYourOwnKeysFirst | 7 |
| Notices, tray, desktop | A notice per message: | WebShellUiTest.aNoticeFromTheCoreIsShown | 1b |
| Notices, tray, desktop | Reminders: a notice, and speech. | NoticesTest.aReminderIsShownAndSpoken | 1b |
| Notices, tray, desktop | The unread count in the title and the tray. | WebShellUiTest.theTitleCarriesTheCoresCount | 1b |
| Notices, tray, desktop | A session ended elsewhere logs out. | NoticesTest.aLoggedOutSessionIsSignedOut | 1b |
| Notices, tray, desktop | The tray menu: open the window, mute notices, quit. | TrayTest.theTrayHearsNoticesTurnedOnOrOffUntilItGoes | 1b |
| Notices, tray, desktop | A notice's click opens its chat; reading a chat clears its notices. | NoticesTest.readingAChatClearsItsNotices | 1b |
| Notices, tray, desktop | Download and cloud progress ring; downloads done or failed; shared sign-ins. | TrayTest.whatASessionTellsTheComputerReachesTheTray | 1b |
| Notices, tray, desktop | The core lost: the window ends. | WindowLifeUiTest.theCoreGoingEndsTheWindow | 1b |
| Keys | **Window**: | KeyMapTest.theWindowsKeysAreItsActions, KeyMapTest.typingGoesToTheComposerOnlyOutsideABox, KeyMapTest.escClearsThenClosesThenGoesBack, KeyMapTest.windowCyclingKeys, KeyMapTest.macOnlyKeysOnlyOnAMac, KeyMapTest.theMapIsDataAWindowKeepsAndItSaysWhenEnterChanges, WindowCommandsTest.archiveAndReadActOnTheOpenChatAndSaySo, WindowCommandsTest.zoomSetsTheTextSizeAndSaysIt | 8 |
| Keys | **Timeline**: R reply, T transcribe, E edit, P play, ⌘C copy, Enter, Space or the menu key for the menu, Esc to the | KeyMapTest.theTimelinesKeys | 8 |
| Keys | **Composer**: Enter and ⇧Enter, ↑ edits, ⇧↑/↓ and ⇧⌘↑/↓ select lines, Esc, ⌘B/U/⇧X. | KeyMapTest.theComposersKeys, KeyMapTest.enterFollowsTheSetting | 8 |
| Keys | **Parts**: Space and Esc while picking messages, Space or Enter on a choice, ↓ and Enter in its search, ⌘Enter in the forward sheet, Esc in the voice bar, a picture's viewer and a video's player. | KeyMapTest.pickingMessagesTakesSpaceAndEscAndLeavesTheMessagesKeysAndTypingAlone, KeyMapTest.aChoiceASearchASheetAndTheVoiceBarHaveTheirKeys, KeyMapTest.aPicturesViewerHasItsKeys, KeyMapTest.aVideosPlayerHasItsKeys | 8 |
| Accessibility | Screen-reader texts (`A11yText`). | — | 9 |
| Accessibility | An accessible text on every icon; F6 zones. | WebShellUiTest.itIsUsableByKeyboardAlone | 1 |
| Accessibility | High contrast, strong focus and wide spacing; it follows the system's contrast and reduced motion. | — | 9 |
