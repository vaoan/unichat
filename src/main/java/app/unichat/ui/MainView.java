package app.unichat.ui;

import app.unichat.api.Core;
import app.unichat.api.CloudSync;

import app.unichat.ui.chats.ChatListPane;
import app.unichat.ui.chats.ChatOptions;
import app.unichat.ui.chats.CommandBar;
import app.unichat.ui.chats.AskSheet;
import app.unichat.ui.chats.RowMenus;
import app.unichat.ui.chats.InfoPane;
import app.unichat.ui.chats.NewChatPane;
import app.unichat.ui.chats.Rail;
import app.unichat.ui.chats.SidePanel;
import app.unichat.ui.emoji.EmojiGrid;
import app.unichat.ui.emoji.FavoritesPane;
import app.unichat.ui.emoji.GifGrid;
import app.unichat.ui.emoji.MediaItems;
import app.unichat.ui.emoji.StickerGrid;
import app.unichat.ui.emoji.StickerSuggestions;
import app.unichat.ui.media.AudioBar;
import app.unichat.ui.media.AudioPlayback;
import app.unichat.ui.media.ImageCache;
import app.unichat.ui.settings.SettingsWindow;
import app.unichat.ui.settings.LookFollower;
import app.unichat.ui.timeline.CloakSend;
import app.unichat.ui.timeline.Composer;
import app.unichat.ui.timeline.ThreadPane;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Network;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.animation.SequentialTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

/** Main window content: rail | chat list | thread (+ info panel), overlays and toasts. */
public final class MainView extends StackPane {
    public static final boolean MAC = Os.mac();

    private final ChatService svc;
    private final Stage stage;
    /** Where this window is, as the core keeps it. */
    private final KeptPlace place;
    /** The sheet the core puts over the window, drawn from its place. */
    private final PlaceSheet sheets;
    private final app.unichat.api.WindowRoles roles; // this window's in the core: its list and its settings too
    /** Stops following the core's look (a view replaced keeps nothing listening). */
    private final Runnable unfollowLook;
    private final ChatListPane listPane;
    private final ThreadPane thread;
    private final InfoPane info;
    private final Rail rail;
    private final RowMenus menus;
    private final BorderPane threadArea = new BorderPane();
    private final StackPane overlay = new StackPane();
    private Runnable protectPhoto = () -> { };
    private Consumer<Chat> chatOptions = c -> { };
    private final Label toast = new Label();
    /** What this window's core says around the list: the banner, the account alerts, a newer Unichat, the toasts. */
    private final BarsView barsView;
    /** New chat, drawn from the core's each time it puts the sheet over the window. */
    private final NewChatPane newChat;
    private final Runnable onLogout;
    /** The one audio playing, whichever chat is open. */
    private final AudioPlayback audio;
    /** The batch going up, whichever chat is open. */
    private final app.unichat.ui.timeline.ForwardBar forwards;
    /** "Load older chats" from ⌘K, as the core offers it. */
    private final app.unichat.ui.chats.OlderChatsLauncher olderLauncher;
    /** The card of the sheet the core put in the overlay (new chat's, older chats'), while it's there. */
    private @Nullable Node placeCard;
    /**
     * The chat this window last asked the core to open, and what to do once it's shown (where a notice's message is,
     * where it was read): drawn again at its newest even if it's the one open, as the core's place may never have shown
     * the chats between (a quick switch away and back). It ends once the place shows another chat than this and the one
     * open when it was asked (the core moved on: its wait ended or something newer opened), never run later by surprise.
     */
    private @Nullable String asked;
    private @Nullable String askedFrom;
    private @Nullable Runnable whenShown;
    private boolean infoVisible;
    private final SidePanel panel;
    private final StickerGrid stickers;
    private StickerSuggestions suggestions;
    /** Favourite and recent stickers/GIFs, shared by every chat. */
    private final MediaLibrary library =
            new MediaLibrary(Core.preferences().dir().resolve("media-library.json"));

    public MediaLibrary library() { return library; }

    /** The chat open on the right, or null. */
    public @Nullable String currentChatId() {
        Chat open = thread.chat();
        return open == null ? null : open.id();
    }
    /**
     * A busy account (big Discord servers) changes chats many times a second: rebuild at most every REFRESH_GAP_MS, so the UI
     * thread isn't redrawing the whole inbox nonstop. Same for a chat where many people write: a few updates a second at most.
     */
    private static final long REFRESH_GAP_MS = 250;
    private final Throttle chatsThrottle = new Throttle(REFRESH_GAP_MS);
    private final Throttle threadThrottle = new Throttle(REFRESH_GAP_MS);

    /**
     * The list and the rail hear their own role ({@code ChatList.onChanged}, told only when they'd draw otherwise): a
     * change of the session redraws the open chat's header here, never the whole list again, which every sync of a busy
     * account did twice (this and the list's own), asking the core for all of it each time.
     */
    private final ChatService.Listener listener = new ChatService.Listener() {
        @Override public void chatsChanged() { scheduleChats(); }
        @Override public void messagesChanged(String chatId) { scheduleThread(chatId); }
        @Override public void accountsChanged() {
            scheduleChats();
            Platform.runLater(() -> stickers.rebuildOnce(svc.accounts())); // Ajustes → Cuentas is the core's: it redraws itself
        }
        @Override public void stickerPackChanged(String url) { stickers.packChanged(url); }
        // A message's notice, a reminder and the unread count are the core's (service/Notices): they go on with no window.
    };

    /** A window of its own (tests): its roles the core's under an id no other view has, so none shares a place. */
    public MainView(ChatService given, Stage stage, Runnable onLogout, Consumer<String> openLink) {
        this(given, stage, testRoles(given), onLogout, openLink);
    }

    private static app.unichat.api.WindowRoles testRoles(ChatService given) {
        app.unichat.service.WindowViews.ofItsOwn(given); // its places in memory, unless the test gave it its own
        return app.unichat.service.WindowSide.roles(given, "test-" + java.util.UUID.randomUUID());
    }

    /** {@code roles}: this window's in the core: its place, where it opens and what it tells as the person moves, and its bars. */
    public MainView(ChatService given, Stage stage, app.unichat.api.WindowRoles roles, Runnable onLogout, Consumer<String> openLink) {
        this.svc = app.unichat.service.WindowSide.of(given); // the core, as this window speaks to it
        this.roles = roles;
        // Said as the window is made, before any sign-in starts (an alert's fix too): a run offers the site as it starts.
        roles.signIns().canEmbedSites(true); // this window signs in to a site inside itself (login/SignInEmbeds)
        this.place = new KeptPlace(roles.place());
        this.stage = stage;
        this.audio = new AudioPlayback(this.svc, this::toast);
        this.onLogout = () -> {
            audio.stop();
            onLogout.run();
        };
        getStyleClass().add("main-root");

        menus = new RowMenus(roles.list(), new AskSheet(this::showOverlay, this::hideOverlay, this::toast));
        listPane = new ChatListPane(this.svc, place, menus);
        listPane.setOnChatAsked(id -> expect(id, null));
        barsView = new BarsView(roles.bars(), stage, openLink, this::showToast, this::openChatId, this::toast);
        listPane.setFooter(barsView.update());
        listPane.setFooter(barsView.alerts());
        thread = new ThreadPane(this.svc, roles.timeline(), openLink, this::toggleInfo, this::toast, audio, menus, library, place);
        info = new InfoPane(this.svc, this::toggleInfo, this::toast);
        info.setAudio(audio);
        info.setTimeline(roles.timeline());
        panel = new SidePanel(info);
        thread.setOnShowServer(id -> {
            listPane.showSpace(id);
            listPane.setSelected(currentChatId());
        });
        stickers = new StickerGrid(this.svc, library, thread::chat, thread::takeReply, this::toast);
        MediaItems.keepCached(this.svc, library);
        library.addListener(() -> MediaItems.keepCached(this.svc, library));
        panel.setContent(SidePanel.Tab.STICKERS, stickers, stickers::refresh);
        suggestStickers();
        thread.setOnShowStickerSet(this::showStickerSet);
        GifGrid gifs = new GifGrid(this.svc, library, thread::chat, thread::takeReply, this::toast);
        panel.setContent(SidePanel.Tab.GIFS, gifs, gifs::refresh);
        EmojiGrid.Tab emojis = EmojiGrid.panel(library, text -> thread.composer().insert(text), this::toast);
        panel.setContent(SidePanel.Tab.EMOJIS, emojis.node(), emojis.refresh());
        FavoritesPane favorites = new FavoritesPane(library, stickers, gifs, text -> thread.composer().insert(text), this::toast);
        panel.setContent(SidePanel.Tab.FAVORITES, favorites, favorites::refresh);
        thread.composer().setOnPanel(this::togglePanel);
        offerProtectedPhotos(this.svc);
        forwards = new app.unichat.ui.timeline.ForwardBar(this.svc, this::openChatId);
        sheets(this.svc);
        offerChatOptions(this.svc);
        olderLauncher = new app.unichat.ui.chats.OlderChatsLauncher(roles.older(), place);
        app.unichat.ui.chats.OlderChatsSheet olderSheet = new app.unichat.ui.chats.OlderChatsSheet(card -> {
            placeCard = card; // the core's sheet
            showOverlay(card);
        }, this::hideOverlay, roles.older(), place);
        rail = new Rail(roles.list(), listPane::choose, menus);
        newChat = new NewChatPane(roles.newChat(), place, this.svc, this::hideOverlay);
        sheets = new PlaceSheet(place, this, new PlaceSheet.Overlays(_ -> showNewChatSheet(), _ -> olderSheet.open(), this::hideOverlay));
        listPane.setOnDrawn(() -> {
            app.unichat.api.WindowState.Place now = listPane.placeProperty().get();
            sheets.follow(now.sheet());
            showChat(now.chatId());
            rail.draw(); // the core's rail changes with its list
        });
        threadArea.setCenter(thread);
        SplitPane split = new SplitPane(listPane, threadArea);
        split.setDividerPositions(0.3);
        SplitPane.setResizableWithParent(listPane, false);
        listPane.setMinWidth(260);
        listPane.setMaxWidth(480);
        listPane.setPrefWidth(340);
        split.getStyleClass().add("main-split");

        BorderPane main = new BorderPane(split);
        main.setLeft(rail);
        main.setTop(new javafx.scene.layout.VBox(barsView.banner(), new AudioBar(audio, c -> openChatId(c.id())),
                barsView.task(app.unichat.service.TaskLines.UPLOADS), forwards, barsView.task(app.unichat.service.TaskLines.EXPLORING),
                barsView.task(app.unichat.service.TaskLines.WAKING), barsView.task(app.unichat.service.TaskLines.PROTECTION),
                barsView.task(app.unichat.service.TaskLines.OLDER_CHATS)));

        overlay.getStyleClass().add("overlay");
        overlay.setVisible(false);
        overlay.setOnMouseClicked(e -> { if (e.getTarget() == overlay) hideOverlay(); });

        styleToast();
        thread.composer().layoutBoundsProperty().addListener((o, a, b) -> { if (toast.isVisible()) placeToast(); }); // above the box, whatever its height: at a fixed place it covered a box grown to several lines

        getChildren().addAll(main, overlay, toast);
        WindowShortcuts shortcuts = new WindowShortcuts(this, this.svc, rail, listPane, thread, panel);
        addEventFilter(KeyEvent.KEY_PRESSED, shortcuts);
        addEventHandler(KeyEvent.KEY_PRESSED, shortcuts::typeIntoComposer); // a handler: after anything that used the key
        addEventFilter(KeyEvent.KEY_RELEASED, e -> thread.composer().aiKeyReleased(e.getCode()));
        stage.showingProperty().addListener(onShowing);
        unfollowLook = LookFollower.followWhileSeen(this, roles.look(), this::appearanceChanged); // seen only: a closed one hears none

        this.svc.addListener(listener);
        refreshAll();
        place.restore(this, stage.focusedProperty());
    }

    /** The toast: hidden, under the box, wrapping, never in the way of the mouse. */
    private void styleToast() {
        toast.getStyleClass().add("toast");
        toast.setWrapText(true);
        toast.setMaxWidth(560);
        toast.setVisible(false);
        toast.setMouseTransparent(true);
        setAlignment(toast, Pos.BOTTOM_CENTER);
        toast.setTranslateY(-90);
    }

    /**
     * The stage outlives this view (a language change or a logout builds another on it): what this view listens to
     * there is removed in {@link #dispose}, or it stayed in memory.
     */
    private final javafx.beans.value.ChangeListener<Boolean> onShowing = this::showingChanged;

    private void showingChanged(javafx.beans.value.ObservableValue<? extends Boolean> o, Boolean was, Boolean showing) { // NOPMD: UnusedFormalParameter, a ChangeListener by method reference
        if (showing) catchingUp.request(); // the window shown again is brought up to date: a redraw to come
    }

    private final FxCoalescer catchingUp = new FxCoalescer(this::catchUp);

    /** Whether {@link #dispose} ran: a second one lets nothing go twice (tests' cleanup lets every view go after them). */
    private boolean disposed;

    public void dispose() {
        if (disposed) return;
        disposed = true;
        unfollowLook.run();
        stage.showingProperty().removeListener(onShowing);
        thread.dispose();
        audio.stop();
        forwards.dispose();
        barsView.dispose();
        newChat.dispose();
        listPane.dispose();
        svc.removeListener(listener);
        keptStop.run();
        place.leave(); // after the thread's: where it was read is told, and the next view reads it
    }

    // ------------------------------------------------------------------ updates (coalesced)

    private void scheduleChats() {
        chatsThrottle.schedule(chatsThrottle, () -> {
            chatsThrottle.ran();
            refreshOpen();
        });
    }

    private void scheduleThread(String chatId) {
        threadThrottle.schedule(chatId, () -> refreshThread(chatId));
    }

    private void refreshThread(String chatId) {
        Chat open = thread.chat();
        if (open != null && open.id().equals(chatId)) {
            if (!stage.isShowing()) {
                threadStale = true;
                return;
            }
            threadThrottle.ran();
            thread.rebuild(false);
            thread.refreshHeader(); // what arrives in a chat a focused window shows is read by the core (service/Reading)
            if (infoVisible) panel.refresh();
        }
    }

    private boolean avatarsPreloaded;

    /** Warms the photo cache with the most recent chats, so even the first open of a chat shows no initials. */
    private void preloadAvatars() {
        if (avatarsPreloaded) return;
        List<String> recent = roles.list().recentPictures();
        if (recent.isEmpty()) return;
        avatarsPreloaded = true;
        for (String url : recent) { var _ = ImageCache.load(url, svc, ImageCache.Tier.SMALL); }
    }

    /**
     * With the window closed to the menu bar nothing is drawn, and JavaFX only forgets the nodes that changed when it draws: all
     * that's built meanwhile stays in memory, even what's thrown away (1 GB in a night, a real heap dump). So it waits for the window.
     */
    private boolean staleWhileHidden;
    private boolean threadStale;

    private void catchUp() {
        if (!stage.isShowing()) return;
        if (staleWhileHidden) {
            staleWhileHidden = false;
            refreshAll();
        }
        barsView.catchUp();
        listPane.catchUp();
        if (threadStale) {
            threadStale = false;
            thread.rebuild(false);
        }
    }

    private void refreshAll() {
        if (!stage.isShowing()) {
            staleWhileHidden = true;
            return;
        }
        listPane.refresh(); // and the rail, once drawn
        refreshOpen();
    }

    /** The open chat's header and panel as the core has them now (and the photos, once there are chats). */
    private void refreshOpen() {
        if (!stage.isShowing()) {
            staleWhileHidden = true;
            return;
        }
        preloadAvatars();
        Chat open = thread.chat();
        // A chat shown that's gone (left, deleted) leaves the place in the core (service/OpenChatGone): the window follows.
        if (open != null && svc.chat(open.id()) != null) {
            thread.refreshHeader();
            if (infoVisible) panel.refresh();
        }
    }

    // ------------------------------------------------------------------ navigation

    public AudioPlayback audio() { return audio; }

    public ThreadPane thread() { return thread; }

    public ChatListPane list() { return listPane; }

    /**
     * Shows the chat the core's place has ({@code id}, null for none): what the window draws once the core moved it
     * (opened from the list, from outside, a chat that arrived late). A chat this session doesn't have yet shows nothing.
     */
    void showChat(@Nullable String id) {
        Chat c = id == null ? null : svc.chat(id);
        if (id != null && c == null) return;
        boolean wanted = id != null && id.equals(asked);
        if (!wanted && id != null && !id.equals(askedFrom)) expect(null, null); // the core moved on: what was asked ends
        if (wanted || !java.util.Objects.equals(id, currentChatId())) {
            if (c != null) hideOverlay();
            listPane.setSelected(id);
            thread.open(c);
            if (infoVisible && c != null) panel.show(c, panel.current());
            if (c == null) setInfo(false);
        }
        if (!wanted) return;
        Runnable then = whenShown;
        asked = null;
        whenShown = null;
        if (then != null) then.run();
    }

    /** Chat {@code chatId} asked of the core: once its place shows it, it's drawn here, then {@code then} (none: nothing). */
    void expect(@Nullable String chatId, @Nullable Runnable then) {
        askedFrom = currentChatId();
        asked = chatId;
        whenShown = then;
    }

    /** Shows the folders, or inside the one called {@code name} (snapshot diagnostics). */
    public void showFolders(String name) {
        if (name == null) listPane.showFolders();
        else listPane.showFolder(name);
    }

    /**
     * Asks for a new folder's name (the open chat's, else the folders' own), or to delete the second folder (snapshot
     * diagnostics); throws when the core offers it nowhere here, so a snapshot never shows a question that isn't there.
     */
    public void showFolderDialog(boolean delete) {
        String chat = currentChatId();
        boolean offered = delete ? menus.chooseById(app.unichat.api.ChatList.FOLDER_PREFIX + svc.folders().get(1).id(), "delete", () -> { })
                : menus.chooseById(chat != null ? chat : app.unichat.api.ChatList.HEADER, "newFolder", () -> { });
        if (!offered) throw new IllegalStateException("The core offers no " + (delete ? "folder to delete" : "new folder") + " here");
    }

    /** Shows a server's channels over the chat list (snapshot diagnostics). */
    public void showSpace(String id) {
        listPane.showSpace(id);
    }

    /** As if typed in the open chat's message box. */
    public void type(String text) {
        thread.composer().insert(text);
    }

    /** As if dropped on the open chat. */
    public void sendFiles(List<java.io.File> files, app.unichat.service.SendAs as) {
        thread.composer().sendFiles(files, as);
    }

    /**
     * A notice's click, or the core bringing this window to a chat: its chat open (and its message, for a notice about one
     * message: {@link app.unichat.api.NotificationTarget}). The core opens it and logs what it led to.
     */
    public void openNotified(String target) {
        String id = app.unichat.api.NotificationTarget.chat(target);
        String message = app.unichat.api.NotificationTarget.message(target);
        openChatId(id, message == null ? null : () -> showMessage(id, message)); // a notice about one message (a file not saved)
    }

    /** Goes to message {@code messageId} of the open chat {@code chatId}, if it's loaded (a notice about it was clicked). */
    public void showMessage(String chatId, String messageId) {
        if (!chatId.equals(currentChatId())) return;
        svc.messages(chatId).stream().filter(m -> messageId.equals(m.id())).findFirst().ifPresent(thread::jumpToMessage);
    }

    /**
     * Chat {@code id} opened from outside the list (a notice, a new chat's room, a bar's "go to chat"): the core opens it,
     * a channel inside its server, and one not here yet once it arrives; the window follows its place.
     */
    public void openChatId(String id) {
        openChatId(id, null);
    }

    /** {@link #openChatId(String)}, then {@code then} once it's drawn here (none: nothing). */
    public void openChatId(String id, @Nullable Runnable then) {
        expect(id, then);
        place.ask(() -> roles.list().openChat(id));
    }

    /** ⓘ button / ⌘⇧I: the side panel on its Perfil tab. */
    public void toggleInfo() {
        togglePanel(SidePanel.Tab.PROFILE);
    }

    /** Opens the side panel on {@code t}; if it's already showing {@code t}, closes it (same button toggles). */
    public void togglePanel(SidePanel.Tab t) {
        if (infoVisible && panel.current() == t) setInfo(false);
        else showPanel(t);
    }

    /** The side panel's Stickers tab with {@code url}'s set open (a sticker's menu, the snapshot's {@code unichat.stickerSet}). */
    public void showStickerSet(String url) {
        showPanel(SidePanel.Tab.STICKERS);
        stickers.showPack(url);
    }

    public void showPanel(SidePanel.Tab t) {
        if (thread.chat() == null) return;
        infoVisible = true;
        threadArea.setRight(panel);
        thread.setInfoSelected(t == SidePanel.Tab.PROFILE);
        panel.show(thread.chat(), t);
    }

    boolean infoVisible() { return infoVisible; }

    private void setInfo(boolean show) {
        if (show) {
            showPanel(panel.current());
            return;
        }
        infoVisible = false;
        threadArea.setRight(null);
        thread.setInfoSelected(false);
    }

    /** Just above the open chat's message box and centered on it; with no chat, near the bottom of the window. */
    private void placeToast() {
        Node box = thread.composer();
        if (thread.chat() == null || box.getScene() == null || !box.isVisible()) {
            toast.setTranslateX(0);
            toast.setTranslateY(-90);
            return;
        }
        javafx.geometry.Bounds b = box.localToScene(box.getLayoutBounds());
        javafx.geometry.Bounds me = localToScene(getLayoutBounds());
        toast.setTranslateY(-(me.getMaxY() - b.getMinY()) - 12);
        toast.setTranslateX(b.getCenterX() - me.getCenterX());
    }

    /** The gear among the profile's actions: the chat's own options, what it saves of what arrives among them. */
    private void offerChatOptions(ChatService service) {
        ChatOptions options = new ChatOptions(service, this::showOverlay, this::hideOverlay, this::toast);
        chatOptions = chat -> options.open(chat, () -> thread.composer().focus());
        info.setOnOptions(chatOptions);
        info.setOnJump(thread::jumpToMessage);
    }

    /** A chat's options sheet, for the chat open (snapshot diagnostics). */
    public void showChatOptions() {
        if (thread.chat() != null) chatOptions.accept(thread.chat());
    }

    /** The clip's "Foto protegida contra IA": asks how hard, then protects and sends ({@link CloakSend}). */
    private void offerProtectedPhotos(ChatService service) {
        CloakSend cloak = new CloakSend(service, this::showOverlay, this::hideOverlay, this::toast);
        protectPhoto = () -> {
            String open = currentChatId();
            if (open != null) cloak.open(open, () -> thread.composer().focus());
        };
        thread.composer().setOnProtect(protectPhoto);
    }

    /** Forwarding for the open chat: the sheet, or several messages picked (snapshot diagnostics). */
    public void showForwarding(boolean several) {
        if (thread.chat() != null) thread.showForwarding(several);
    }

    /** The question before deleting the newest messages of mine for everyone (snapshot diagnostics). */
    public void showDeleting() {
        if (thread.chat() != null) thread.showDeleting();
    }

    /** A stretch of the open chat picked to capture, or ({@code sheet}) its capture (snapshot diagnostics). */
    public void showCapture(boolean sheet) {
        if (thread.chat() != null) thread.showCapture(sheet);
    }

    /** Texts waiting in the open chat to be corrected before they go (snapshot diagnostics). */
    public void showQueue() {
        if (thread.chat() != null) thread.showQueue();
    }

    /** "Cargar mensajes anteriores" over the open chat, ({@code loading}) working (snapshot diagnostics). */
    public void showOlder(boolean loading) {
        if (thread.chat() != null) thread.showOlder(loading);
    }

    /** My newest message in the open chat waiting for the connection, or ({@code failed}) given up (snapshot diagnostics). */
    public void showSendNote(boolean failed) {
        if (thread.chat() != null) thread.showSendNote(failed);
    }

    /** My newest message in the open chat being corrected with AI (snapshot diagnostics). */
    public void showFixing() {
        if (thread.chat() != null) thread.showFixing();
    }

    /** The chat's questions and sheets, in the window's overlay: forwarding, deleting, capturing, what a message said. */
    private void sheets(ChatService service) {
        thread.setForwardSheet(new app.unichat.ui.timeline.ForwardSheet(service, this::showOverlay, this::hideOverlay, forwards::show));
        thread.setDeleteSheet(new app.unichat.ui.timeline.DeleteSheet(this::showOverlay, this::hideOverlay));
        thread.setCaptureSheet(new app.unichat.ui.timeline.CaptureSheet(service, this::showOverlay, this::hideOverlay, this::toast));
        thread.setSavedTextSheet(new app.unichat.ui.timeline.SavedTextSheet(this::showOverlay, this::hideOverlay, this::toast));
    }

    /** What a deleted message said, or ({@code none}) that there's no copy, for the open chat (snapshot diagnostics). */
    public void showSavedText(boolean none) {
        if (thread.chat() != null) thread.showSavedText(none);
    }

    /** The sheet that asks how hard to protect a photo, for the open chat (snapshot diagnostics). */
    public void showProtectPhoto() {
        protectPhoto.run();
    }

    /** A line this window says itself, for as long as the core's toasts last. */
    public void toast(String text) {
        showToast(app.unichat.service.Toasts.of(text));
    }

    /** {@code t} above the message box, for the time it gives. */
    private void showToast(app.unichat.api.Bars.Toast t) {
        placeToast();
        toast.setText(t.text());
        toast.setAccessibleText(t.text());
        toast.setVisible(true);
        toast.setOpacity(1);
        FadeTransition out = new FadeTransition(Duration.millis(Theme.reduceMotion() ? 1 : 400), toast);
        out.setToValue(0);
        SequentialTransition seq = new SequentialTransition(
                new PauseTransition(Duration.millis((double) (Theme.reduceMotion() ? t.reducedMotionMillis() : t.millis()))), out);
        seq.setOnFinished(e -> toast.setVisible(false));
        seq.play();
    }

    private void showOverlay(Node card) {
        // Another card over a sheet of the core's (the command bar, ⌘K, over new chat or older chats) closes it in the core:
        // else the room new chat awaits opens later, and older chats' sheet, still the place's, is never drawn again.
        Node shown = placeCard;
        if (shown != null && card != shown && overlay.getChildren().contains(shown)) sheets.overlayClosed();
        if (card instanceof javafx.scene.layout.Region r) r.maxHeightProperty().bind(overlay.heightProperty().subtract(130));
        overlay.getChildren().setAll(card);
        setAlignment(card, Pos.TOP_CENTER);
        card.setTranslateY(90);
        overlay.setVisible(true);
        app.unichat.ui.media.AnimatedImage.cover(getScene(), overlay);
    }

    boolean overlayOpen() { return overlay.isVisible(); }

    void hideOverlay() {
        sheets.overlayClosed();
        overlay.setVisible(false);
        overlay.getChildren().clear();
        app.unichat.ui.media.AnimatedImage.cover(getScene(), null);
        if (thread.chat() != null) thread.composer().focus();
    }

    /** The core put new chat's sheet in the place: it's drawn over the window, the keyboard in its search. */
    private void showNewChatSheet() {
        placeCard = newChat; // the core's sheet
        showOverlay(newChat);
        newChat.open();
        Platform.runLater(newChat::focus);
    }

    /** Nuevo chat (⌘N / Ctrl+N): the core puts its sheet over the window, for the network the list shows. */
    public void showNewChat() {
        place.ask(() -> roles.list().choose("newChat"));
    }

    public void showCommandBar() {
        List<CommandBar.Command> commands = new java.util.ArrayList<>(List.of(
                new CommandBar.Command(I18n.t("main.cmd.inbox"), "", () -> setView(app.unichat.api.WindowState.View.INBOX)),
                new CommandBar.Command(I18n.t("main.cmd.unread"), Shortcuts.key("2"), () -> setView(app.unichat.api.WindowState.View.UNREAD)),
                new CommandBar.Command(I18n.t("main.cmd.favorites"), Shortcuts.key("3"), () -> setView(app.unichat.api.WindowState.View.FAVORITES)),
                new CommandBar.Command(I18n.t("main.cmd.lowPriority"), Shortcuts.key("4"), () -> setView(app.unichat.api.WindowState.View.LOW_PRIORITY)),
                new CommandBar.Command(I18n.t("main.cmd.archived"), "", () -> setView(app.unichat.api.WindowState.View.ARCHIVED)),
                new CommandBar.Command(I18n.t("main.cmd.folders"), "", listPane::showFolders),
                new CommandBar.Command(I18n.t("main.cmd.newChat"), Shortcuts.key("N"), this::showNewChat),
                new CommandBar.Command(I18n.t("main.cmd.accounts"), "", this::showAccounts),
                new CommandBar.Command(I18n.t("main.cmd.addAccount"), "", () -> addAccount(null)),
                new CommandBar.Command(I18n.t("main.cmd.settings"), Shortcuts.key(","), this::showSettings),
                new CommandBar.Command(I18n.t("main.cmd.logout"), "", onLogout)
        ));
        commands.addAll(olderLauncher.commands(() -> listPane.placeProperty().get().network()));
        CommandBar bar = new CommandBar(svc, svc, commands, c -> listPane.openChatRow(c.id()), this::hideOverlay);
        showOverlay(bar);
        Platform.runLater(bar::focus);
    }

    /** ⌘1–4 and the command bar: the core goes to list {@code v}, its search cleared. */
    void setView(app.unichat.api.WindowState.View v) {
        place.ask(() -> roles.list().choose(app.unichat.api.ChatList.GO_PREFIX + v.name()));
    }

    /** Opens Settings → Accounts. */
    public void showAccounts() {
        showSettings();
        SettingsWindow.select("accounts");
    }

    /** Filters the inbox to one network (all its accounts). */
    public void showNetwork(@Nullable Network n) {
        listPane.showNetwork(n, null);
    }

    /** Starts the login of one more account on {@code n}, or offers the networks to pick from (null). */
    public void addAccount(@Nullable Network n) {
        showSettings();
        SettingsWindow.signIn(roles, n);
    }

    public void showSettings() {
        SettingsWindow.show(stage, roles, this::openChatId);
    }

    /** The stickers of the one emoji typed, above the message box. */
    private void suggestStickers() {
        Composer box = thread.composer();
        suggestions = new StickerSuggestions(stickers, box.typed(), box::isEditing, box::clearLater);
        box.setOnModeChange(suggestions::refresh);
        box.showJustAbove(suggestions.node());
    }

    /** What Ajustes does after a change: the theme, the lists and the open chat drawn again. */
    private void appearanceChanged() {
        Theme.applyAll();
        suggestions.refresh();
        refreshAll();
        thread.redraw();
    }

    /** The cloud changed (the gear's round is the core's, drawn with the rail). UI thread. */
    public void cloudChanged(CloudSync.Status s) {
        thread.kept().namesChanged(); // the vault locked: the other computers' kept texts go at once
    }

    /** Stops telling the open chat's older kept texts that others' arrived from the cloud (nothing without a cloud). */
    private Runnable keptStop = () -> { };

    /** The person's cloud for Ajustes → Nube; null: none (the demo). */
    public void useCloud(@Nullable CloudSync cloud) {
        // Older kept texts above a chat: this computer's and the vault's other computers', named as the vault names them.
        keptStop.run();
        keptStop = () -> { };
        if (cloud == null) {
            thread.kept().use(app.unichat.ui.timeline.KeptTexts.none(), machine -> null);
        } else {
            app.unichat.service.Saving a = app.unichat.service.Savings.of(svc);
            Runnable arrived = thread.kept()::textsArrived; // the same one is removed: an add and a remove, as on the wire
            a.addArrivalListener(arrived);
            keptStop = () -> a.removeArrivalListener(arrived);
            thread.kept().use(a::olderThan, machine -> cloud.computers().stream().filter(x -> x.machine().equals(machine))
                    .map(app.unichat.api.Computer::name).findFirst().orElse(null));
        }
    }

}
