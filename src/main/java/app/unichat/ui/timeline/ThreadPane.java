package app.unichat.ui.timeline;



import app.unichat.api.Core;

import app.unichat.support.Formats;
import app.unichat.ui.FxCoalescer;
import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import app.unichat.ui.Shortcuts;
import app.unichat.ui.chats.Avatar;
import app.unichat.ui.chats.RowMenus;
import app.unichat.ui.chats.TypingDots;
import app.unichat.ui.media.AudioPlayback;
import app.unichat.ui.media.MessageMedia;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/** Right side: chat header, message timeline, typing line and composer. */
public final class ThreadPane extends BorderPane {
    private final ChatService svc;
    private final ObservableList<app.unichat.api.Timeline.Row> rows = FXCollections.observableArrayList();
    private final ListView<app.unichat.api.Timeline.Row> list = new ListView<>(rows);
    private final Composer composer;
    private final AudioPlayback audio;
    private final MessageMedia media;
    private final MessageActionsUi messageActions;

    /** The message actions (reacting), for tests. */
    MessageActionsUi actions() { return messageActions; }

    MessageFixer fixer() { return messageFixer; }

    @Nullable CaptureSheet captureSheet() { return captureSheet; }
    private final Label typing = new Label();
    private final TimelineScroll scroll;
    private final MessageRowView messageRows;
    private final Runnable toggleInfo;
    private final ToggleButton infoButton = new ToggleButton();
    private final ThreadTitle titleRow;
    private Consumer<String> onShowServer = id -> { };
    private final Button favButton;
    private final Button archiveButton;
    private final VBox emptyState;
    private final BorderPane content = new BorderPane();
    private @Nullable Chat chat;
    /** Each ask for the open chat's header, counted: only the latest's answer is drawn. */
    private long headerAsks;
    /** This window's open chat in the core: menus, pins and older history as it draws them. */
    private final app.unichat.api.Timeline timeline;
    private final PinnedBar pinnedBar;
    private final OlderBar olderBar = new OlderBar(this::loadOlder);
    /** Snapshot diagnostics: the bar as if the chat had history, working when true (the demo's chats are whole). */
    private @Nullable Boolean shownOlder;
    private int drawnWith;
    /** Newest message shown, to notice your own new message (always jumps to it). */

    private final RowMenus menus;
    /** Picking messages to forward several at once. */
    private final MessageSelection selection;
    private @Nullable ForwardSheet forwardSheet;
    private @Nullable DeleteSheet deleteSheet;
    private @Nullable SavedTextSheet savedTextSheet;
    private final MessageFixer messageFixer;
    private final SendQueueView sendQueueView;
    /** The core's AI around the box: what waits to be corrected, and what is being corrected after it went. */
    private final app.unichat.api.Writing writing;
    private @Nullable CaptureSheet captureSheet;
    private final Consumer<String> toast;
    private final app.unichat.ui.KeptPlace place;

    /** {@code place}: the window's place in the core, told the chat open, its draft and where it was read. */
    public ThreadPane(ChatService svc, app.unichat.api.Timeline timeline, Consumer<String> openLink, Runnable toggleInfo, Consumer<String> toast, AudioPlayback audio, RowMenus menus, app.unichat.ui.KeptPlace place) {
        this.place = place;
        this.timeline = timeline;
        this.pinnedBar = new PinnedBar(timeline, this::reveal, toast);
        timeline.onChanged(chatId -> Platform.runLater(() -> chatChanged(chatId)));
        this.audio = audio;
        this.menus = menus;
        this.svc = svc;
        this.toggleInfo = toggleInfo;
        this.titleRow = new ThreadTitle(svc, timeline);
        this.toast = toast;
        getStyleClass().add("thread-pane");
        composer = new Composer(svc, toast, place);
        composer.setBeforeRecording(audio::pause);
        app.unichat.api.Picks picks = composer.picks(); // the core's library, every window's
        media = new MessageMedia(svc, timeline, openLink, toast, this::getScene, audio);
        messageActions = new MessageActionsUi(svc, timeline, toast, composer, media, () -> chat, picks, this::getScene, this::jumpTo);
        // The header's buttons show only with a chat open; each does the core's action of the chat's panel (its menu's).
        favButton = Icons.iconButton(Icons.STAR, I18n.t("thread.favorite"), () -> round(app.unichat.api.ChatList.FAVORITE_ROUND));
        archiveButton = Icons.iconButton(Icons.ARCHIVE, I18n.t("thread.archive", Shortcuts.keysOf(app.unichat.api.KeyAction.ARCHIVE)),
                () -> round(app.unichat.api.ChatList.ARCHIVE_ROUND));
        configureTimeline();
        selection = new MessageSelection(list, this::showSelectionBar, timeline, () -> chat == null ? null : chat.id(), toast);
        // What can be picked, and a capture's stretch between two markers, are the core's; then a picture of it as the chat draws it.
        selection.onGo(app.unichat.api.Timeline.PickFor.FORWARD, this::forward);
        selection.onGo(app.unichat.api.Timeline.PickFor.DELETE, this::delete);
        selection.onGo(app.unichat.api.Timeline.PickFor.CAPTURE, this::capture);
        messageActions.setOnCapture(m -> selection.start(m, app.unichat.api.Timeline.PickFor.CAPTURE));
        messageActions.setOnForward(m -> selection.start(m, app.unichat.api.Timeline.PickFor.FORWARD));
        messageActions.setOnDelete(m -> delete(List.of(m)), m -> selection.start(m, app.unichat.api.Timeline.PickFor.DELETE));
        // Correcting what's sent (before or after it goes) is the core's: this draws its queue and its marks.
        writing = place.roles(svc).writing();
        messageFixer = new MessageFixer(writing, () -> chat == null ? null : chat.id());
        messageFixer.addListener(onTranscript); // each message being corrected says so in its row
        messageActions.setFixer(messageFixer);
        sendQueueView = new SendQueueView(writing, () -> chat == null ? null : chat.id());
        composer.showAbove(sendQueueView);
        writing.onChanged(() -> {
            composer.writingChanged(); // the AI's buttons and lines
            messageFixer.changed();
            sendQueueView.onChange().run();
        });
        messageActions.setOnSavedText(m -> {
            if (savedTextSheet != null) savedTextSheet.show(app.unichat.service.Savings.of(svc).versions(m));
        });
        scroll = new TimelineScroll(list, rows, this, () -> chat != null, this::loadOlder);
        headerButtons = headerButtons();
        header = titleRow.row(headerButtons, toggleInfo, id -> onShowServer.accept(id)); // NOPMD: LambdaCanBeMethodReference, the field is set later (setOnShowServer)
        messageRows = new MessageRowView(svc, media, messageActions, openLink, () -> chat, this::member, this::jumpToId, transcripts,
                this::revealSpoiler);
        redrawOnTranscriptProgress();
        StackPane.setAlignment(scroll.indicator(), Pos.BOTTOM_RIGHT);
        StackPane timelineArea = new StackPane(list, scroll.indicator());
        composer.acceptDrops(timelineArea);
        typing.getStyleClass().add("typing-line");
        VBox bottom = new VBox(typing, composer);

        content.setTop(new VBox(header, selection.ends(), pinnedBar.node(), olderBar.node()));
        content.setCenter(timelineArea);
        content.setBottom(bottom);

        emptyState = emptyState();
        setCenter(emptyState);

        // Bubble widths come from the list's width when a cell is built: rebuilt (after the layout that changed it) only
        // when that width gives other bubbles. Opening the side panel used to rebuild every row, photos blinking, though
        // in most windows the bubbles stay as they were (MessageRowView.bubbleWidth).
        double[] built = {Double.NaN};
        FxCoalescer rewrap = new FxCoalescer(list::refresh);
        list.widthProperty().addListener((o, a, w) -> {
            double now = MessageRowView.bubbleWidth(w.doubleValue());
            if (Double.compare(now, built[0]) == 0) return; // a width, never -0 nor NaN once built
            built[0] = now;
            rewrap.request();
        });
    }

    /** What shows with no chat selected: the logo, a hint and the keys to start with. */
    private static VBox emptyState() {
        Node logo = Icons.logo(88);
        Label hint = new Label(I18n.t("thread.emptyHint"));
        hint.getStyleClass().add("empty-title");
        Label keys = new Label(I18n.t("thread.emptyKeys", keysOf(app.unichat.api.KeyAction.COMMAND_BAR,
                app.unichat.api.KeyAction.PREVIOUS_CHAT, app.unichat.api.KeyAction.NEXT_CHAT, app.unichat.api.KeyAction.ARCHIVE,
                app.unichat.api.KeyAction.SETTINGS)));
        keys.getStyleClass().add("empty-hint");
        VBox empty = new VBox(14, logo, hint, keys);
        empty.setAlignment(Pos.CENTER);
        empty.getStyleClass().add("thread-empty");
        return empty;
    }

    private final HBox header;
    private final HBox headerButtons;

    /** The header's buttons: following, favourite, archive, the info panel and the chat's menu. */
    private HBox headerButtons() {
        infoButton.setGraphic(Icons.icon(Icons.INFO, 18));
        infoButton.getStyleClass().add("icon-button");
        infoButton.setTooltip(new javafx.scene.control.Tooltip(I18n.t("thread.chatInfo")));
        infoButton.setOnAction(e -> toggleInfo.run());
        infoButton.setAccessibleText(I18n.t("thread.chatInfo"));
        Button more = Icons.iconButton(Icons.MORE, I18n.t("thread.moreOptions"), null);
        more.setOnAction(e -> {
            Chat c = chat;
            javafx.scene.control.ContextMenu m = c == null ? null : menus.menu(c.id(), more::requestFocus);
            if (m != null) m.show(more, Side.BOTTOM, 0, 4);
        });
        HBox buttons = new HBox(10, scroll.following(), favButton, archiveButton, infoButton, more);
        buttons.setAlignment(Pos.CENTER_LEFT);
        return buttons;
    }

    /** The open chat's panel action led by {@code icon} ({@code ChatList.info}), done as its menu's item. */
    private void round(String icon) {
        Chat c = chat;
        if (c == null) return;
        menus.list().info(c.id()).actions().stream().filter(a -> a.icon().equals(icon) && a.item().enabled()).findFirst()
                .ifPresent(a -> menus.choose(c.id(), a.item(), () -> { }));
    }

    private void configureTimeline() {
        list.getStyleClass().add("timeline");
        list.setCellFactory(v -> new RowCell());
        list.setAccessibleText(I18n.t("thread.messages"));
        list.setAccessibleHelp(I18n.t("thread.messagesHelp", Shortcuts.keysOf(app.unichat.api.KeyAction.REPLY),
                Shortcuts.keysOf(app.unichat.api.KeyAction.EDIT), Core.keys().allKeysOf(app.unichat.api.KeyAction.MESSAGE_MENU),
                Shortcuts.keysOf(app.unichat.api.KeyAction.PLAY), Shortcuts.keysOf(app.unichat.api.KeyAction.TRANSCRIBE),
                Shortcuts.keysOf(app.unichat.api.KeyAction.COPY), Shortcuts.keysOf(app.unichat.api.KeyAction.TO_COMPOSER)));
        list.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, this::onTimelineKey);
        list.focusedProperty().addListener((o, a, focused) -> {
            if (focused && list.getSelectionModel().isEmpty() && !rows.isEmpty()) {
                list.getSelectionModel().select(rows.size() - 1);
            }
        });
    }

    /**
     * Transcript progress and a message being corrected redraw the visible rows; coalesced so a model download doesn't
     * flood the FX thread.
     */
    private final FxCoalescer transcriptRedraw = new FxCoalescer(list::refresh);
    private final Runnable onTranscript = transcriptRedraw::request;
    /** The voice notes' transcripts as the core last said them: rows draw them from here, never asking the core. */
    private final HeldTranscripts transcripts = new HeldTranscripts(Core.transcription(), onTranscript);
    private final Runnable onTranscriptMoved = transcripts::changed;

    private void redrawOnTranscriptProgress() {
        Core.transcription().addListener(onTranscriptMoved);
    }

    /** Stops listening to what outlives this pane (the transcripts are the app's): the window is being rebuilt. */
    public void dispose() {
        composer.keepDraft(); // the next window's box finds it
        composer.dispose(); // its typing timer goes with it
        keepWhereRead();
        Core.transcription().removeListener(onTranscriptMoved);
        messageFixer.removeListener(onTranscript);
        app.unichat.ui.LetGo.quietly("The box's writing", () -> writing.onChanged(null)); // the core's queue outlives this window
        app.unichat.ui.LetGo.quietly("The open chat", () -> timeline.onChanged(null));
    }

    /**
     * The core says chat {@code chatId}'s pins, history or rows changed (a load ended, one the core started by itself; a
     * reply's original came): drawn again if it's the one open, only the rows that differ. FX thread.
     */
    private void chatChanged(String chatId) {
        Chat c = chat;
        if (c == null || !c.id().equals(chatId)) return;
        pinnedBar.changed(chatId);
        // A load done, the bar gone (the chat's start) or kept texts come: the rows are drawn first, then the bar, so a bar
        // gone under the focus hands it to the oldest message now there (rebuild draws the bar last).
        rebuild(false);
    }

    /** Goes to a pinned message the core found (its history loaded as far as it took): selected and in view. */
    private void reveal(String messageId) {
        if (chat == null) return;
        // The load that found it may not be drawn yet (its tell still to come): its row is drawn first.
        if (rowOf(messageId) == null) rebuild(false);
        app.unichat.api.Timeline.MessageRow r = rowOf(messageId);
        if (r == null) return;
        scroll.jumpTo(r.message());
        list.requestFocus();
    }

    private app.unichat.api.Timeline.@Nullable MessageRow rowOf(String messageId) {
        for (app.unichat.api.Timeline.Row r : rows) {
            if (r instanceof app.unichat.api.Timeline.MessageRow mr && mr.message().id().equals(messageId)) return mr;
        }
        return null;
    }

    /** Selects and shows {@code target} (the message a reply quotes). */
    private void jumpTo(Message target) { scroll.jumpTo(target); }

    /** Message {@code messageId}'s {@code veil}-th veil pressed: the core shows it, and the row comes again without it. */
    private void revealSpoiler(String messageId, int veil) {
        if (chat != null) timeline.reveal(chat.id(), messageId, veil);
    }

    /** Selects and shows message {@code id} (the one a reply quotes), when it's drawn here. */
    private void jumpToId(String id) {
        app.unichat.api.Timeline.MessageRow r = rowOf(id);
        if (r != null) scroll.jumpTo(r.message());
    }

    /** Where the open chat is being read: its message drawn first, "" at its newest, null when nothing's drawn to tell. */
    public @Nullable String readingAt() { return scroll.topShown(); }

    /** The open chat's message {@code id} first in the list, as it was left (a window built again). */
    public void showFromTop(String id) { scroll.showAtTop(id); }

    /** The core keeps where the open chat was read, for the next time it's shown (this window or the next). */
    private void keepWhereRead() {
        Chat open = chat;
        if (open == null) return;
        String top = readingAt();
        if (top != null) place.scrolledTo(open.id(), top); // nothing drawn yet: what the core has stays
    }

    /** Shows {@code m} in the timeline, selected (from the profile's media); the keys work from there. */
    public void jumpToMessage(Message m) {
        scroll.jumpTo(m);
        list.requestFocus();
    }

    public @Nullable Chat chat() { return chat; }

    /** Where forwarding asks which chats (the window's overlay). */
    public void setForwardSheet(ForwardSheet sheet) { this.forwardSheet = sheet; }

    /** Asks where {@code messages} go; once they're sent, picking ends. */
    private void forward(List<Message> messages) {
        if (forwardSheet == null || chat == null || messages.isEmpty()) return;
        forwardSheet.open(messages, chat, selection::end, () -> {
            if (selection.active()) list.requestFocus();
            else composer.focus();
        });
    }

    /** Where deleting for everyone asks twice (the window's overlay). */
    public void setDeleteSheet(DeleteSheet sheet) { this.deleteSheet = sheet; }

    /** Where a capture of a stretch of the chat is looked at and sent (the window's overlay). */
    public void setCaptureSheet(CaptureSheet sheet) { this.captureSheet = sheet; }

    /**
     * A picture of {@code messages} (the stretch picked) as the chat draws them, under the chat's header: the sheet
     * shows it and sends, copies or saves it. Picking ends.
     */
    private void capture(List<Message> messages) {
        selection.end();
        if (captureSheet == null || chat == null || messages.isEmpty()) return;
        double width = ConversationShot.WIDTH;
        Chat of = chat; // taken now: the open chat may change while the sheet is up (a notice's click)
        javafx.scene.Scene look = getScene();
        List<app.unichat.api.Timeline.Row> shown = timeline.rowsOf(of.id(), messages.stream().map(Message::id).toList());
        captureSheet.open(messages.size(), of, footer -> ConversationShot.take(captureHeader(of), shown,
                mr -> messageRows.node(mr, width), look, width, footer, java.time.Duration.ofSeconds(15)));
    }

    /** {@code c}'s header as a capture shows it: its picture, name and what's under it, without the buttons. */
    Node captureHeader(Chat c) {
        Avatar avatar = new Avatar(34);
        avatar.set(c.title(), c.id(), c.avatarUrl(), svc);
        avatar.setNetwork(c.network(), app.unichat.ui.Theme.networkBadges()); // the core's look, held
        Label title = new Label(c.title());
        title.getStyleClass().add("thread-title");
        app.unichat.api.Timeline.Header said = timeline.header(c.id());
        Label sub = new Label(said == null ? "" : said.shared());
        sub.getStyleClass().add("thread-subtitle");
        VBox titles = new VBox(1, title, sub);
        titles.setAlignment(Pos.CENTER_LEFT);
        HBox h = new HBox(10, avatar, titles);
        h.getStyleClass().add("thread-header");
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    /** Where what a deleted or edited message said shows (the window's overlay). */
    public void setSavedTextSheet(SavedTextSheet sheet) { this.savedTextSheet = sheet; }

    /**
     * Asks twice about deleting {@code messages} for everyone; after the second yes the core deletes them, one at a time
     * in the chat's order, and says how it went; picking ends.
     */
    private void delete(List<Message> messages) {
        if (deleteSheet == null || chat == null || messages.isEmpty()) return;
        deleteSheet.ask(messages, chat, selection::end);
    }

    /** The open chat's id, for the snapshot's diagnostics below: the snapshot opens a chat before it asks for one. */
    private String shownChatId() {
        return java.util.Objects.requireNonNull(chat, "the snapshot opens a chat before it shows this").id();
    }

    /** Snapshot diagnostics: the question before deleting the newest three of mine that can be deleted for everyone. */
    public void showDeleting() {
        List<Message> mine = svc.messages(shownChatId()).stream().filter(m -> messageActions.allows(m, app.unichat.api.Timeline.Act.DELETE_FOR_ALL)).toList();
        delete(mine.subList(Math.max(0, mine.size() - 3), mine.size()));
    }

    /**
     * Snapshot diagnostics: the newest six messages picked as a stretch to capture, or ({@code sheet}) their capture's
     * sheet, as phone pieces.
     */
    public void showCapture(boolean sheet) {
        List<Message> all = svc.messages(shownChatId());
        if (all.size() < 2) return;
        List<Message> six = all.subList(Math.max(0, all.size() - 6), all.size());
        selection.start(six.getFirst(), app.unichat.api.Timeline.PickFor.CAPTURE);
        selection.toggle(six.getLast());
        if (sheet) capture(selection.messages());
    }

    /** Snapshot diagnostics: four texts waiting to be corrected before they go, in {@code core} (answers that never come). */
    public void showQueue(app.unichat.service.compose.Composing core) {
        core.correctNever();
        for (String t : snapshotDrafts()) core.queue(shownChatId(), t);
    }

    /** The four texts {@link #showQueue} puts in the queue, as the person would write them, in the UI language. */
    static List<String> snapshotDrafts() {
        return List.of(I18n.t("demo.draft.1"), I18n.t("demo.draft.2"), I18n.t("demo.draft.3"), I18n.t("demo.draft.4"));
    }

    /** Snapshot diagnostics: my newest message being corrected with AI by {@code core} (an answer that never comes). */
    public void showFixing(app.unichat.service.compose.Composing core) {
        List<Message> mine = svc.messages(shownChatId()).stream().filter(Message::outgoing).toList();
        if (mine.isEmpty()) return;
        core.correctNever();
        var _ = messageFixer.fix(mine.getLast());
    }

    /** Snapshot diagnostics: the sheet with {@code versions}, the core's demo of the open chat's newest message ({@code WindowViews.demos}). */
    public void showSavedText(List<app.unichat.service.Saving.Version> versions) {
        if (savedTextSheet != null) savedTextSheet.show(java.util.concurrent.CompletableFuture.completedFuture(versions));
    }

    /** Snapshot diagnostics: the sheet for the newest message, or ({@code several}) the newest three picked. */
    public void showForwarding(boolean several) {
        List<Message> last = svc.messages(shownChatId()).stream().filter(m -> messageActions.allows(m, app.unichat.api.Timeline.Act.FORWARD)).toList();
        if (last.isEmpty()) return;
        if (!several) {
            forward(List.of(last.getLast()));
            return;
        }
        List<Message> three = last.subList(Math.max(0, last.size() - 3), last.size());
        selection.start(three.getFirst(), app.unichat.api.Timeline.PickFor.FORWARD);
        three.subList(1, three.size()).forEach(selection::toggle);
    }

    /** While picking, the bar takes the header's buttons' place; the message box stays. */
    private void showSelectionBar(boolean shown) {
        header.getChildren().set(2, shown ? selection.bar() : headerButtons);
        if (!shown) composer.focus();
    }
    public Composer composer() { return composer; }

    public void setInfoSelected(boolean selected) { infoButton.setSelected(selected); }

    /** Draws chat {@code c} (null: none); the keyboard to its message box when {@code toComposer}, else left where it is. */
    public void open(@Nullable Chat c, boolean toComposer) {
        keepWhereRead();
        selection.end();
        chat = c;
        if (c != null) timeline.opened(c.id()); // a short chat loads more by itself: nothing to ask, no "Cargando…" flash
        pinnedBar.show(c == null ? null : c.id());
        showOlderBar();
        scroll.pin();
        setCenter(c == null ? emptyState : content); // which chat is open is the core's place: this only draws it
        composer.setChat(c == null ? null : c.id());
        sendQueueView.refresh(); // the new chat's own queue
        if (c == null) return;
        headerAsks++; // an answer about the chat open before, or this one older, isn't drawn
        showHeader(c); // as the core just gave it
        rebuild(true);
        String left = place.openedAt(c.id()); // where the person left it on another computer, once
        if (!left.isEmpty()) scroll.showAtTop(left);
        if (toComposer) composer.focus();
    }

    /** Called with a server's id when its name in the header is clicked. */
    public void setOnShowServer(Consumer<String> r) { this.onShowServer = r; }
    /** Opens a sticker's set (its link) from the sticker's menu. */
    public void setOnShowStickerSet(Consumer<String> c) { messageActions.setOnShowStickerSet(c); }


    /**
     * The header drawn again with the core's chat as it is now (a window in another process holds a copy, which a change
     * never reaches), asked off the UI thread: a session's change is drawn when the core answers, never waited for.
     */
    public void refreshHeader() {
        refreshHeader(() -> { });
    }

    /**
     * The same, {@code then} run once it's drawn (the chat still there): asked off the UI thread, only the latest ask's
     * answer drawn (answers come in any order, and an older one put back a typing or a star since gone). A chat gone
     * meanwhile is left to the core's place ({@code service/OpenChatGone}).
     */
    public void refreshHeader(Runnable then) {
        Chat held = chat;
        if (held == null) return;
        long ask = ++headerAsks;
        app.unichat.ui.FxAsk.then(() -> java.util.Optional.ofNullable(svc.chat(held.id())), now -> {
            Chat c = now.orElse(null);
            if (ask != headerAsks || c == null) return; // asked again, or another chat opened, meanwhile; or gone
            chat = c;
            showHeader(c);
            then.run();
        }, e -> System.err.println("The open chat wasn't had from the core: " + e));
    }

    private void showHeader(Chat c) {
        titleRow.show(c);
        Nodes.style(favButton, "active", c.favorite());
        Nodes.style(archiveButton, "active", c.archived());
        TypingDots.show(typing, c.typing().isEmpty() ? null : Formats.typing(c.typing()));
        Nodes.show(typing, !c.typing().isEmpty());
    }

    /** Re-reads the messages of the open chat. Keeps the viewport pinned to the bottom if it was there. */
    public void rebuild(boolean forceBottom) {
        if (chat == null) return;
        boolean wasAtBottom = forceBottom || scroll.pinned();
        Message selected = selectedMessage();
        app.unichat.api.Timeline.OlderView older = timeline.older(chat.id());
        List<app.unichat.api.Timeline.Row> next = timeline.rows(chat.id());
        // Only being at the newest message follows it: sending one of yours while reading older ones leaves you there
        // (the indicator counts it among the new ones below), as the person asked.
        composer.refreshVoice(); // what the chat takes can arrive after it was opened
        composer.hearAhead(); // a voice note that just arrived is ready when a draft answers it
        if (forceBottom) rows.setAll(next);
        else RowUpdates.update(rows, next);
        // Drawn from elsewhere than the messages: photos of who's in the chat and what it allows. "Hoy" on the day separators
        // is the core's (DayRow.label, in its zone): a new day changes those rows, which RowUpdates draws again.
        int surroundings = java.util.Objects.hash(chat.id(), chat.members(), chat.features());
        if (surroundings != drawnWith && !forceBottom) list.refresh();
        drawnWith = surroundings;
        if (selected != null && !forceBottom) select(selected);
        if (wasAtBottom && !(list.isFocused() && selected != null)) scroll.scrollToBottom();
        showOlderBar(older); // a sync can tell there's history before any load did
    }

    /** "Cargar mensajes anteriores" while the chat has older history, working while it loads. */
    private void showOlderBar() {
        Chat c = chat;
        showOlderBar(c == null ? new app.unichat.api.Timeline.OlderView(false, false, "") : timeline.older(c.id()));
    }

    /** The same with the core's {@code older}, already asked. */
    private void showOlderBar(app.unichat.api.Timeline.OlderView older) {
        boolean was = olderBar.shown();
        Boolean shown = shownOlder;
        if (shown != null) olderBar.show(new app.unichat.api.Timeline.OlderView(true, shown, I18n.t(shown ? "thread.olderLoading" : "thread.older")));
        else olderBar.show(older);
        // Gone under the keyboard's focus (the chat's start): the focus goes on to the oldest message, not nowhere.
        // The scene's focus owner, not isFocused(): that one needs the window to have the system's focus.
        if (was && !olderBar.shown() && getScene() != null && getScene().getFocusOwner() == olderBar.button()) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i) instanceof app.unichat.api.Timeline.MessageRow) {
                    list.getSelectionModel().select(i);
                    break;
                }
            }
            list.requestFocus();
        }
    }

    /** Snapshot diagnostics: the bar loading older messages shown, working when {@code loading}. */
    public void showOlder(boolean loading) {
        shownOlder = loading;
        showOlderBar();
    }

    /** The bar loading older messages, for tests. */
    OlderBar olderBar() { return olderBar; }

    /** The same messages after a change of appearance (text size, settings): they all look different. */
    public void redraw() {
        rebuild(false);
        list.refresh();
    }

    /** Reaching the top or the button: the core loads older messages while the chat has any, one load at a time. */
    private void loadOlder() {
        Chat c = chat;
        if (c == null || !timeline.older(c.id()).shown()) return; // a short chat's scrollbar sits at the top
        String id = c.id();
        // Loaded because the chat is short (not because you scrolled to the top): keep showing the newest.
        boolean followBottom = scroll.pinned();
        var _ = timeline.loadOlder(id).whenComplete((more, err) -> Platform.runLater(() -> {
            Chat now = chat;
            if (now == null || !now.id().equals(id)) return; // another chat's load, if any, is its own
            app.unichat.api.Timeline.OlderView older = timeline.older(id);
            if (err != null) {
                showOlderBar(older);
                toast.accept(app.unichat.support.Errors.message(err)); // said, and the button is there to try again
                return;
            }
            List<app.unichat.api.Timeline.Row> next = timeline.rows(now.id());
            if (!rows.equals(next)) rows.setAll(next); // the core's tell may have drawn them already, with the focus on one
            showOlderBar(older); // after the rows: a bar gone under the focus hands it to the oldest message now there
            scroll.afterOlder(followBottom);
        }));
    }

    private @Nullable Member member(String userId) {
        if (chat == null) return null;
        for (Member m : chat.members()) if (m.id().equals(userId)) return m;
        return null;
    }

    // ------------------------------------------------------------------ rendering

    private final class RowCell extends ListCell<app.unichat.api.Timeline.Row> implements MessageSelection.Shows {
        /** The message's own row, before the range's markers (if any) go around it. */
        private @Nullable Node drawn;
        /** What {@link #drawn} was drawn for, and at which width: the same again is kept as it is. */
        private app.unichat.api.Timeline.@Nullable Row drawnRow;
        private double drawnWidth = -1;

        RowCell() {
            getStyleClass().add("row-cell");
            // Sized to the viewport, not to the widest row (mistakes.md): otherwise one wide row stretched every cell
            // and outgoing bubbles, aligned right, ended past the visible edge.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(app.unichat.api.Timeline.Row row, boolean empty) {
            super.updateItem(row, empty);
            app.unichat.support.Drawing.run(() -> drawItem(row, empty));
        }

        /** {@code row} drawn from what the core sent with it: nothing here waits on the core. */
        private void drawItem(app.unichat.api.Timeline.@Nullable Row row, boolean empty) {
            setText(null);
            if (empty || row == null) {
                drawnRow = null;
                setGraphic(null);
                setAccessibleText(null);
                pseudoClassStateChanged(MessageSelection.PICKED, false);
                return;
            }
            if (row instanceof app.unichat.api.Timeline.DayRow d) {
                drawn = null;
                drawnRow = null;
                Node day = MessageRowView.dayRow(d);
                setGraphic(day);
                setAccessibleText(((Label) ((HBox) day).getChildren().getFirst()).getText());
            } else if (row instanceof app.unichat.api.Timeline.MessageRow mr) {
                double width = getListView().getWidth();
                // Selecting a cell has it call updateItem again (Cell.updateSelected marks it dirty), and a press selects:
                // drawn anew, the photo or file just pressed left the scene before its release, and the first click on a
                // row did nothing. The row it already shows, at its width, is kept (a changed message is another Row).
                if (drawn == null || row != drawnRow || Double.compare(width, drawnWidth) != 0) {
                    drawn = messageRows.node(mr, width);
                    drawnRow = row;
                    drawnWidth = width;
                    setGraphic(drawn);
                }
                showActions(isSelected());
            } else { // what another computer kept: plain text, no message's actions
                drawn = null;
                drawnRow = null;
                setGraphic(KeptRowView.node(row, MessageRowView.bubbleWidth(getListView().getWidth())));
                setAccessibleText(KeptRowView.describe(row));
            }
            showPicked();
        }

        @Override
        public void showPicked() {
            app.unichat.support.Drawing.run(this::drawPicked);
        }

        private void drawPicked() {
            boolean picked = getItem() instanceof app.unichat.api.Timeline.MessageRow mr && selection.picked(mr.message());
            pseudoClassStateChanged(MessageSelection.PICKED, picked);
            showActions(isSelected());
            if (getItem() instanceof app.unichat.api.Timeline.MessageRow mr && drawn != null) {
                boolean start = selection.rangeStart(mr.message());
                boolean end = selection.rangeEnd(mr.message());
                Node shown = RangeMarkers.around(drawn, start, end, () -> selection.removeRangeEnd(true), () -> selection.removeRangeEnd(false));
                if (getGraphic() != shown) setGraphic(shown);
            }
            if (getItem() instanceof app.unichat.api.Timeline.MessageRow mr) {
                setAccessibleText(messageRows.describe(mr) + (picked ? ". " + I18n.t("select.picked") : ""));
            }
        }

        @Override
        public void updateSelected(boolean selected) {
            super.updateSelected(selected);
            showActions(selected);
        }

        private void showActions(boolean selected) {
            if (drawn instanceof MessageLine line) line.showActions(selected); // inside the range's markers too
        }
    }

    /** The message selected in the timeline (the keyboard's, or one gone to), or null. */
    public @Nullable Message selectedMessage() {
        return list.getSelectionModel().getSelectedItem() instanceof app.unichat.api.Timeline.MessageRow mr ? mr.message() : null;
    }

    private void select(Message target) {
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i) instanceof app.unichat.api.Timeline.MessageRow mr && mr.message().id().equals(target.id())) {
                list.getSelectionModel().select(i);
                return;
            }
        }
    }

    /** {@code actions}' keys as the core writes them on this computer, for a hint. */
    private static Object[] keysOf(app.unichat.api.KeyAction... actions) {
        return java.util.Arrays.stream(actions).map(Shortcuts::keysOf).toArray();
    }

    /** Where the keyboard is in the timeline: with the chat, picking messages or not. */
    public app.unichat.api.KeyState timelineState() {
        java.util.Set<app.unichat.api.KeyState.Flag> flags = java.util.EnumSet.noneOf(app.unichat.api.KeyState.Flag.class);
        if (chat != null) flags.add(app.unichat.api.KeyState.Flag.CHAT_OPEN);
        if (selection.active()) flags.add(app.unichat.api.KeyState.Flag.PICKING);
        return new app.unichat.api.KeyState(app.unichat.api.KeyState.Zone.TIMELINE, flags);
    }

    /**
     * Keyboard control of the focused timeline, as the core's keys name it: a message's actions under the same rules as
     * its menu ({@link MessageActionsUi#run}). Arrow keys move the selection (ListView default).
     */
    private void onTimelineKey(javafx.scene.input.KeyEvent e) {
        app.unichat.api.KeyAction a = Shortcuts.action(e, timelineState());
        Message m = selectedMessage();
        if (selection.key(a, m)) {
            e.consume();
            return;
        }
        if (a == app.unichat.api.KeyAction.TO_COMPOSER) {
            composer.focus();
            e.consume();
        } else if (m != null && m.type() != MessageType.SYSTEM && message(a, m)) {
            e.consume();
        } // else no key reacts: a digit typed here is a digit for the message box (reacting is the menu's, meant)
    }

    /** What {@code a} does to {@code m}; false when nothing. */
    private boolean message(app.unichat.api.KeyAction a, Message m) {
        switch (a) {
            case REPLY, TRANSCRIBE, EDIT, COPY -> {
                app.unichat.api.Timeline.Act act = app.unichat.api.Timeline.Act.valueOf(a.name());
                if (!messageActions.allows(m, act)) return false; // not on this message: left untaken, for the list and the window
                messageActions.run(act, m);
            }
            case PLAY -> {
                if (m.type() != MessageType.AUDIO || m.mediaUrl() == null) return false;
                audio.toggle(m, chat);
            }
            case MESSAGE_MENU -> { // a deleted one's too: what it said
                var cell = list.lookupAll(".row-cell").stream()
                        .filter(n -> n instanceof RowCell rc && rc.isSelected()).findFirst().orElse(list);
                MessageActionsUi.showUnder(messageActions.messageMenu(m), cell, 40, -10);
            }
            default -> {
                return false;
            }
        }
        return true;
    }

    /** Moves keyboard focus into the message list (F6 cycle). */
    public void focusTimeline() {
        if (chat == null) return;
        list.requestFocus();
        // Explicit, not only via the focused listener: a node only counts as focused while its window has the
        // OS focus, so F6 must not depend on that.
        if (list.getSelectionModel().isEmpty() && !rows.isEmpty()) list.getSelectionModel().select(rows.size() - 1);
    }
}
