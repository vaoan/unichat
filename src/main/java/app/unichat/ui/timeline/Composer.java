package app.unichat.ui.timeline;

import app.unichat.ui.FxCoalescer;
import app.unichat.ui.Icons;
import app.unichat.ui.KeptPlace;
import app.unichat.ui.Nodes;
import app.unichat.ui.chats.SidePanel;
import app.unichat.ui.emoji.EmojiPicker;
import app.unichat.support.I18n;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import app.unichat.support.Errors;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.layout.Region;
import javafx.scene.Node;
import javafx.scene.text.Text;
import javafx.stage.FileChooser;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.List;
import java.util.function.Consumer;

/**
 * Message input: auto-growing text area, reply/edit banner, attach + emoji + send buttons.
 * Enter sends (Shift+Enter newline) unless the user switched it off in settings. ↑ on an empty
 * input edits your last message, Esc cancels reply/edit. Drafts are kept per chat, in the core ({@link KeptPlace}).
 */
public final class Composer extends VBox {
    private final ChatService svc;
    /** Shift+↑ / Shift+↓: a line at a time ({@link LineSelection}). */
    private final LineSelection lineSelection;
    private final TextArea input = new TextArea() {
        @Override public void paste() { // ⌘V and the menu's Paste alike
            if (!pasteMedia()) super.paste();
        }

        @Override protected void layoutChildren() { // the text is wrapped to the new width here: measure it after
            super.layoutChildren();
            autoGrow();
        }
    };
    private final HBox banner = new HBox(8);
    /** Above the box: what the AI, the voice and the queue of texts being corrected are doing. */
    private final VBox statuses = new VBox();
    private final Label bannerTitle = new Label();
    private final Label bannerText = new Label();
    /** The core's, not this box's: a window built again (or another window) finds what was being written. */
    private final KeptPlace drafts;
    /** A chat's draft being put in the box: nothing new to tell the core. */
    private boolean loadingDraft;
    /** The box as the core runs it: its mode, banner, keys and typing are its. */
    private final app.unichat.api.MessageBox box;
    /** What the core said the box is, last asked. */
    private app.unichat.api.MessageBox.BoxView shown;
    private final Consumer<String> onError;
    private @Nullable String chatId;
    private final HBox row;
    /** The rounded box: one line (row), or the text above the buttons when they would leave it too little room. */
    private final VBox frame;
    private final Region rowGrow = new Region();
    private boolean stacked;
    /** Held here: the global properties only keep a weak reference, so a closed chat's composer can go. */
    @SuppressWarnings("UnusedVariable") // held, never read: that's what keeps the weak listeners' target alive
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "URF_UNREAD_FIELD", justification = "held so the weak listeners' target lives as long as the box")
    private final javafx.beans.InvalidationListener frameFit;
    @SuppressWarnings("UnusedVariable") // held, never read, as above
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "URF_UNREAD_FIELD", justification = "held, as above")
    private final javafx.beans.InvalidationListener aiFit;
    /** Below this many characters' width the text goes on its own line (160 % text, a narrow window, the info panel). */
    private static final double MIN_INPUT_EM = 14;
    private final Button send;
    private final VoiceRecording voice;
    private final ComposerAi ai;
    /** The core's AI around this window's box (and its queue). */
    private final app.unichat.api.Writing writing;
    /** The rounded box, or the voice bar while recording: what's in its place. */
    private Node boxShown;

    /**
     * A box whose drafts are kept nowhere but in memory (a test's, alone): a window of its own, so what the core says to
     * that window (a toast) is {@code onError}'s.
     */
    public Composer(ChatService svc, Consumer<String> onError) {
        this(svc, onError, KeptPlace.alone());
        drafts.roles(svc).bars().onToast(t -> Platform.runLater(() -> onError.accept(t.text())));
    }

    /** {@code drafts}: the window's place in the core, where each chat's draft is kept as it's typed. */
    public Composer(ChatService svc, Consumer<String> onError, KeptPlace drafts) {
        this.svc = svc;
        this.drafts = drafts;
        this.onError = onError;
        this.box = drafts.roles(svc).messageBox();
        this.shown = box.view(null);
        getStyleClass().add("composer");

        bannerTitle.getStyleClass().add("banner-title");
        bannerText.getStyleClass().add("banner-text");
        VBox bannerBody = new VBox(1, bannerTitle, bannerText);
        HBox.setHgrow(bannerBody, Priority.ALWAYS);
        Button close = Icons.iconButton(Icons.CLOSE, I18n.t("composer.cancelEsc"), this::cancelMode);
        banner.getChildren().addAll(bannerBody, close);
        banner.getStyleClass().add("composer-banner");
        banner.setAlignment(Pos.CENTER_LEFT);
        Nodes.show(banner, false);

        // With the AI on, the empty box says what the marks do ([+], [-], [a fact]). A binding: it holds SHOWN, which lives
        // as long as the app, only weakly, so a closed window's box isn't kept.
        input.setPromptText(shown.placeholder());
        input.setAccessibleText(shown.a11y());
        input.setAccessibleHelp(shown.help());
        input.setWrapText(true);
        input.setPrefRowCount(1);
        input.getStyleClass().add("composer-input");
        input.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        lineSelection = new LineSelection(input);
        input.setContextMenu(FormatMenu.of(input, new FormatMenu.Formats() {
            // As the core has it now: the network's formats may have changed since the box was drawn.
            @Override public app.unichat.api.MessageBox.BoxView view() { return box.view(chatId); }

            @Override public void apply(TextArea area, String formatId) { format(formatId); }
        }));
        input.textProperty().addListener((o, a, t) -> onTyped(t));
        input.textProperty().addListener((o, a, t) -> keepTyped(t));

        HBox.setHgrow(input, Priority.ALWAYS);

        Button attach = Icons.iconButton(Icons.ATTACH, I18n.t("composer.attach"), null);
        attach.setOnAction(e -> attachMenu().show(attach, javafx.geometry.Side.TOP, 0, -4));
        // One button for emojis, stickers and GIFs: opens the panel on whichever of them was used last.
        Button emoji = Icons.iconButton(Icons.EMOJI, I18n.t("composer.mediaPanel"), null);
        emoji.setOnAction(e -> {
            if (onPanel != null) onPanel.accept(SidePanel.lastMediaTab());
            else EmojiPicker.show(emoji, picks(), this::insert);
        });
        Button button = Icons.iconButton(Icons.SEND, I18n.t("composer.send"), this::send);
        button.getStyleClass().add("send-button");
        button.disableProperty().bind(input.textProperty().map(String::isBlank));

        this.send = button;
        voice = new VoiceRecording(box, new VoiceRecording.Box() {
            @Override public @Nullable String chatId() { return chatId; }

            @Override public void focus() { Composer.this.focus(); }

            @Override public void showInstead(@Nullable Node bar) { Composer.this.showInstead(bar); }
        });
        writing = drafts.roles(svc).writing();
        ai = new ComposerAi(writing, input, drafts, new ComposerAi.Box() {
            @Override public @Nullable String chatId() { return chatId; }

            @Override public void focus() { Composer.this.focus(); }
        });
        row = new HBox(4, attach, input, ai.replyButton(), ai.fixButton(), emoji, voice.button(), send);
        row.setAlignment(Pos.BOTTOM_CENTER);
        frame = new VBox(2, row);
        frame.getStyleClass().add("composer-row");
        // Again when the room changes: the width, the text size (icons grow with it), the AI buttons coming or going.
        // Decided right after the layout that changed the width, not during it: moving the text box mid-layout (the window
        // coming back from a notification's click) left the frame at the stacked height with the text beside the buttons.
        FxCoalescer refit = new FxCoalescer(() -> stack(frame.getWidth() < buttonsWidth() + MIN_INPUT_EM * input.getFont().getSize()));
        javafx.beans.InvalidationListener fit = o -> refit.request();
        frame.widthProperty().addListener(fit);
        Icons.SCALE.addListener(new javafx.beans.WeakInvalidationListener(fit));
        AiReplyButton.SHOWN.addListener(new javafx.beans.WeakInvalidationListener(fit));
        // The placeholder is the core's, which says what the AI's marks do while it's on: asked again as it turns.
        javafx.beans.InvalidationListener aiTurned = o -> refreshView();
        AiReplyButton.SHOWN.addListener(new javafx.beans.WeakInvalidationListener(aiTurned));
        frameFit = fit;
        aiFit = aiTurned;
        statuses.getChildren().addAll(ai.statuses());
        statuses.getChildren().add(voice.status());
        boxShown = frame;
        getChildren().addAll(banner, statuses, frame);
        input.textProperty().addListener((o, a, t) -> refreshVoice());
        refreshVoice();

        acceptDrops(this);
        box.onChanged(() -> Platform.runLater(this::refreshView)); // the core changed the mode (another chat opened)
        writing.onChanged(this::writingChanged); // a ThreadPane that takes the window's listener calls it in turn
    }

    /** Draws the box as the core says it is now for the open chat. */
    private void refreshView() {
        shown = box.view(chatId);
        input.setPromptText(shown.placeholder());
        updateBanner();
        refreshVoice();
        voice.draw(shown);
        ai.refresh();
    }

    private boolean editing() { return shown.mode() == app.unichat.api.MessageBox.Mode.EDIT; }

    /** Files dropped on {@code target} (this box, the timeline above it) are sent to the open chat. */
    void acceptDrops(Node target) {
        target.setOnDragOver(e -> {
            if (e.getDragboard().hasFiles()) e.acceptTransferModes(TransferMode.COPY);
            e.consume();
        });
        target.setOnDragDropped(e -> {
            sendFiles(e.getDragboard().getFiles());
            e.setDropCompleted(true);
            e.consume();
        });
    }

    /** {@code bar} where the rounded box is (recording a voice note); null puts the box back. */
    private void showInstead(@Nullable Node bar) {
        Node now = bar == null ? frame : bar;
        getChildren().set(getChildren().indexOf(boxShown), now);
        boxShown = now;
    }

    public void setChat(@Nullable String newChatId) {
        keepDraft();
        String was = chatId;
        // The core also hears the place move; told here too, so a recording of the chat left goes before the next shows.
        // In the window's order: after what was typed there, which it ends.
        if (!java.util.Objects.equals(was, newChatId)) drafts.call(() -> box.opened(newChatId));
        chatId = newChatId;
        refreshView();
        loadingDraft = true; // NOPMD: UnusedAssignment, read by the text's listener the change below fires
        try {
            input.setText(chatId == null ? "" : drafts.draft(chatId));
        } finally {
            loadingDraft = false;
        }
        input.positionCaret(input.getLength()); // the core hears the chat's voice notes ahead as the box opens it
    }

    /** This window's emoji, stickers and GIFs (the core's). */
    public app.unichat.api.Picks picks() { return drafts.roles(svc).picks(); }

    /** Whether a voice note is being recorded: the window isn't let go under it. */
    public boolean recording() { return voice.recording(); }

    /** What's written in the open chat is kept as its draft (leaving it, or the window let go), and typing stops. */
    void keepDraft() {
        String open = chatId;
        if (open == null) return;
        stopTyping();
        drafts.setDraft(open, editing() ? "" : input.getText());
    }

    /** What's typed is the open chat's draft at once: the window may end any moment (its process closed). */
    private void keepTyped(String text) {
        String open = chatId;
        if (open != null && !editing() && !loadingDraft) drafts.setDraft(open, text);
    }

    public void focus() { input.requestFocus(); }

    /** What the buttons beside the text take, as they are now (the AI ones and the mic come and go). */
    private double buttonsWidth() {
        double w = row.getSpacing() * (row.getChildren().size() - 1) + frame.getInsets().getLeft() + frame.getInsets().getRight();
        for (Node n : row.getChildren()) {
            if (n != input && n != rowGrow && n.isManaged()) w += n.prefWidth(-1);
        }
        return w;
    }

    private void stack(boolean on) {
        if (on == stacked) return;
        stacked = on;
        boolean focused = input.isFocused();
        if (on) {
            row.getChildren().remove(input);
            HBox.setHgrow(rowGrow, Priority.ALWAYS);
            row.getChildren().add(1, rowGrow);
            frame.getChildren().add(0, input);
            // On its own line nothing stretches it any more: at least as tall as the buttons were, or a scroll bar shows.
            input.minHeightProperty().bind(row.heightProperty());
        } else {
            input.minHeightProperty().unbind();
            input.setMinHeight(USE_COMPUTED_SIZE);
            frame.getChildren().remove(input);
            row.getChildren().remove(rowGrow);
            row.getChildren().add(1, input);
        }
        if (focused) input.requestFocus();
    }

    /**
     * A key typed elsewhere in the window writes here (as in Telegram): takes the focus with the caret at the end, so
     * the character lands in the box. False while it can't take text (recording a voice note).
     */
    public boolean takeTyping() {
        if (chatId == null || !input.isVisible() || input.isDisabled() || voice.recording()) return false;
        input.requestFocus();
        input.end();
        return true;
    }

    /** The microphone takes the send button's place while there's nothing written, as the core offers it. */
    void refreshVoice() {
        boolean offer = shown.micWhenEmpty() && input.getText().isBlank();
        Nodes.show(voice.button(), offer);
        Nodes.show(send, !offer);
    }

    /** Runs before a recording starts: what's playing shouldn't end up in it. */
    void setBeforeRecording(Runnable r) { voice.setBeforeRecording(r); }

    /** The core transcribes now the voice notes a draft of the open chat would answer (a note just arrived). */
    void hearAhead() {
        String open = chatId;
        if (open != null) drafts.call(() -> writing.hearAhead(open)); // whether the AI hears them is the core's
    }

    /** The core's AI changed (a draft started or ended): its buttons and lines are drawn again. */
    void writingChanged() {
        Platform.runLater(ai::refresh);
    }

    /** Answers {@code m} with a draft ({@link ComposerAi#replyWithAi}). */
    void replyWithAi(Message m) { ai.replyWithAi(m); }

    /** Whether it replies to or edits a message (Esc leaves that): what the window tells the core's keys. */
    public boolean inMode() {
        return shown.mode() != app.unichat.api.MessageBox.Mode.NONE;
    }

    public void reply(Message m) {
        String open = chatId;
        if (open == null) return;
        modeCall(() -> box.reply(open, m.id())); // after what was typed and sent: its mode is the next text's
        focus();
    }

    public void edit(Message m) {
        String open = chatId;
        if (open == null) return;
        drafts.call(() -> {
            String body = box.edit(open, m.id());
            Platform.runLater(() -> {
                refreshView();
                if (editing() && open.equals(chatId)) putEdited(body); // else the core refused it: not one of mine on the server
            });
        });
    }

    /** {@code call} changes the box's mode after what was told before (a text sent just now goes as it was), then it's drawn. */
    private void modeCall(Runnable call) {
        drafts.call(() -> {
            call.run();
            Platform.runLater(this::refreshView);
        });
    }

    /** The text of the message being edited, in the box, the caret at its end. */
    private void putEdited(String body) {
        input.setText(body);
        input.positionCaret(input.getLength());
        focus();
    }

    private @Nullable Consumer<SidePanel.Tab> onPanel;
    private @Nullable Runnable onProtect;

    /** "Foto protegida contra IA" in the clip's menu: the window asks how hard ({@link CloakSend}). */
    public void setOnProtect(Runnable onProtect) {
        this.onProtect = onProtect;
    }

    /** The media button opens the side panel on that tab. */
    public void setOnPanel(Consumer<SidePanel.Tab> onPanel) {
        this.onPanel = onPanel;
    }

    public void insert(String text) {
        input.insertText(input.getCaretPosition(), text);
        focus();
    }

    /** Pastes into the message box, from wherever the focus is (⌘V with a chat open). */
    public void paste() {
        focus();
        input.paste();
    }

    /** A picture or files in the clipboard are sent, as the core says; text is left to the box. */
    private boolean pasteMedia() {
        String open = chatId;
        if (open == null) return false;
        try {
            return Pasting.send(box, open, Pasting.Copied.from(javafx.scene.input.Clipboard.getSystemClipboard()));
        } catch (java.io.IOException e) {
            onError.accept(I18n.t("composer.sendFailed", Errors.message(e)));
            return true;
        }
    }

    /** Dropped files go to the open chat, as the core sends them: one as it is, several one by one. */
    public void sendFiles(List<File> files) {
        attach("file", files);
    }

    /** {@code as}: as they are, as photos, as documents or as moving pictures (the snapshots' uploads). */
    public void sendFiles(List<File> files, app.unichat.service.SendAs as) {
        attach(switch (as) {
            case PHOTO -> "photo";
            case DOCUMENT -> "document";
            case MOVING -> "moving";
            default -> "file";
        }, files);
    }

    /** {@code files} to the open chat the way {@code wayId} says (the core's), answering what's replied to. */
    private void attach(String wayId, @Nullable List<File> files) {
        String open = chatId;
        if (open == null || files == null || files.isEmpty()) return;
        var _ = box.attach(open, wayId, Pasting.paths(files));
        refreshView();
    }

    /** The clip's menu: the core's ways to attach, in its order. */
    private javafx.scene.control.ContextMenu attachMenu() {
        javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu();
        for (app.unichat.api.MessageBox.Way w : shown.attach()) {
            javafx.scene.control.MenuItem item = new javafx.scene.control.MenuItem(w.label(), Icons.icon(icon(w.icon()), 16));
            item.setOnAction(e -> {
                if ("protected".equals(w.id())) {
                    if (onProtect != null) onProtect.run();
                } else {
                    choose(w);
                }
            });
            menu.getItems().add(item);
        }
        menu.getStyleClass().add("attach-menu");
        return menu;
    }

    /** The icon the core names for a way. */
    private static String icon(String name) {
        return switch (name) {
            case "image" -> Icons.IMAGE;
            case "file" -> Icons.FILE;
            case "replay" -> Icons.REPLAY;
            case "upload" -> Icons.UPLOAD;
            case "camera" -> Icons.CAMERA;
            case "shield" -> Icons.SHIELD;
            default -> Icons.ATTACH;
        };
    }

    /** The system's file chooser for {@code w}, with the core's title and filter; what's chosen goes that way. */
    private void choose(app.unichat.api.MessageBox.Way w) {
        FileChooser fc = chooser(w.title(), w.filterLabel(), w.extensions());
        javafx.stage.Window owner = getScene().getWindow();
        if (w.many()) {
            attach(w.id(), fc.showOpenMultipleDialog(owner));
        } else {
            File f = fc.showOpenDialog(owner);
            if (f != null) attach(w.id(), List.of(f));
        }
    }

    /** A file chooser titled {@code title}, showing only {@code extensions} (none: any file) under {@code filterLabel}. */
    static FileChooser chooser(String title, String filterLabel, List<String> extensions) {
        FileChooser fc = new FileChooser();
        fc.setTitle(title);
        if (!extensions.isEmpty()) {
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter(filterLabel, extensions.stream().map(x -> "*." + x).toList()));
        }
        return fc;
    }

    /** ⌘I writes and ⌘O corrects ({@code AI_DRAFT}, {@code AI_FIX}), from anywhere in the window. True with the AI buttons on. */
    public boolean aiKeyPressed(app.unichat.api.KeyAction a) { return ai.keyPressed(a); }

    /** A key let go: the next ⌘I or ⌘O asks again (held, it asks once). */
    public void aiKeyReleased() { ai.keyReleased(); }

    /** {@code view} once its message went: no mode, as the core will say when it has it. */
    private static app.unichat.api.MessageBox.BoxView sent(app.unichat.api.MessageBox.BoxView view) {
        return new app.unichat.api.MessageBox.BoxView(view.chatId(), app.unichat.api.MessageBox.Mode.NONE, "", "", view.placeholder(),
                view.a11y(), view.help(), view.micWhenEmpty(), view.attach(), view.formats(), view.recording(), view.statuses());
    }

    /** {@code formatId} on what's selected, as the core edits it (the same text when the chat doesn't show it). */
    private void format(String formatId) {
        String open = chatId;
        if (open == null) return;
        app.unichat.api.MessageBox.FormatEdit edit = box.format(open, formatId, input.getText(), input.getSelection().getStart(),
                input.getSelection().getEnd());
        if (!edit.text().equals(input.getText())) FormatMenu.put(input, edit);
    }

    /** Where the keyboard is when it's in the box: the chat open, its text, a reply or an edit. */
    public app.unichat.api.KeyState keyState() {
        java.util.Set<app.unichat.api.KeyState.Flag> flags = java.util.EnumSet.noneOf(app.unichat.api.KeyState.Flag.class);
        if (chatId != null) flags.add(app.unichat.api.KeyState.Flag.CHAT_OPEN);
        if (!input.getText().isEmpty()) flags.add(app.unichat.api.KeyState.Flag.HAS_TEXT);
        if (inMode()) flags.add(app.unichat.api.KeyState.Flag.REPLYING);
        return new app.unichat.api.KeyState(app.unichat.api.KeyState.Zone.COMPOSER, flags);
    }

    /** What the core's keys say a key in the box does ({@code Shortcuts.action}): nothing here reads which key it was. */
    private void onKey(KeyEvent e) {
        app.unichat.api.KeyAction a = app.unichat.ui.Shortcuts.action(e, keyState());
        String open = chatId;
        switch (a) {
            case BOLD, UNDERLINE, STRIKE -> format(a.name()); // the box's whether or not the chat shows it: nothing else takes it
            case SEND -> send();
            case NEW_LINE -> input.replaceSelection("\n"); // what's selected goes, as a plain Enter in any box
            case SELECT_LINE_UP, SELECT_LINE_DOWN -> lineSelection.step(a == app.unichat.api.KeyAction.SELECT_LINE_UP);
            // From where the selection started to the text's start / end, as macOS does. JavaFX's own extended from the
            // selection's nearer end: a second ⇧⌘↑ lost it, and after ⇧⌘↑ a ⇧⌘↓ grew it the wrong way.
            case SELECT_TO_START, SELECT_TO_END -> input.selectRange(input.getAnchor(), a == app.unichat.api.KeyAction.SELECT_TO_START ? 0 : input.getLength());
            case CANCEL_MODE -> cancelMode();
            case EDIT_LAST -> {
                if (open == null) return;
                editLastSent(open);
            }
            default -> {
                return; // the box's own
            }
        }
        e.consume();
    }

    /** ↑ in an empty box: the last text I sent, to edit, as the core finds it (none still going: only deleted). */
    private void editLastSent(String open) {
        drafts.call(() -> {
            String body = box.editLast(open); // after a text sent just now: that's the last one then
            if (body == null) return;
            Platform.runLater(() -> {
                refreshView();
                if (open.equals(chatId) && input.getText().isEmpty()) putEdited(body);
            });
        });
    }

    private void send() {
        String text = input.getText().strip();
        String open = chatId;
        if (text.isEmpty() || open == null) return;
        // After what was typed: the core edits it, or sends it (corrected first or after, as the person chose).
        drafts.call(() -> { var _ = box.send(open, text); });
        input.clear();
        drafts.setDraft(open, "");
        shown = sent(shown); // what the core makes of it, drawn at once
        updateBanner();
        refreshVoice();
    }

    /** What the box holds, as it's typed: stickers are suggested from it. */
    public javafx.beans.value.ObservableValue<String> typed() {
        return input.textProperty();
    }

    /** Whether a sent message is being edited: no sticker can take its place. */
    public boolean isEditing() {
        return editing();
    }

    /**
     * What empties the box later (a suggested sticker went instead of what was typed): only if it's still this chat's,
     * holding the same text, and not an edit; anything else typed or another chat open meanwhile stays.
     */
    public Runnable clearLater() {
        String chat = chatId;
        String text = input.getText();
        return () -> {
            if (!editing() && java.util.Objects.equals(chat, chatId) && text.equals(input.getText())) {
                input.clear();
                if (chat != null) drafts.setDraft(chat, "");
            }
        };
    }

    /** {@code r} runs when the chat or the box's mode (replying, editing) changes. */
    public void setOnModeChange(Runnable r) {
        onModeChange = r;
    }

    /** Puts {@code n} just above the box (under what's already there), for another package's line. */
    public void showJustAbove(Node n) {
        statuses.getChildren().add(n);
    }

    /** Shows {@code n} above the box, with what the AI and the voice are doing. */
    void showAbove(Node n) {
        statuses.getChildren().add(0, n);
    }

    private void cancelMode() {
        String open = chatId;
        if (open == null) return;
        drafts.call(() -> {
            if (!box.cancelMode(open)) return;
            Platform.runLater(() -> {
                if (open.equals(chatId)) input.clear();
                refreshView();
            });
        });
    }

    private Runnable onModeChange = () -> { };

    private void updateBanner() {
        onModeChange.run();
        Nodes.show(banner, shown.mode() != app.unichat.api.MessageBox.Mode.NONE);
        bannerTitle.setText(shown.bannerTitle());
        bannerText.setText(shown.bannerText());
    }

    /** What the person types is told to the core, after what was told before: it says typing, and when it stops. */
    private void onTyped(String text) {
        String open = chatId;
        if (loadingDraft || open == null) return; // a draft put back isn't typing
        drafts.call(() -> box.typed(open, text));
    }

    /** The box goes with its window: the person stopped typing; the core hears nothing more from it. */
    public void dispose() {
        app.unichat.ui.LetGo.quietly("The box", () -> {
            stopTyping();
            box.onChanged(null);
        });
        ai.dispose();
    }

    private void stopTyping() {
        String open = chatId;
        if (open != null) drafts.call(() -> box.stopTyping(open));
    }

    /** The text the box draws, found after its first layout. */
    private @Nullable Text drawn;

    /** Most of the window the box may take; past it, it scrolls. */
    private static final double MAX_SHARE = 0.4;

    /**
     * As tall as the text the box draws (its own Text node: right whatever the width, size or font), up to
     * {@link #MAX_SHARE} of the window. Guessing it from the font size cut lines at large text sizes.
     */
    private void autoGrow() {
        if (drawn == null) {
            for (Node n : input.lookupAll(".text")) { // the paragraph, inside a Group; the placeholder isn't
                if (n instanceof Text t && t.getParent() instanceof javafx.scene.Group) drawn = t;
            }
            // Wrapped to a new width after the box's own layout: its size changing is what says so.
            if (drawn != null) drawn.layoutBoundsProperty().addListener((o, a, b) -> autoGrow());
        }
        if (drawn == null || !(input.lookup(".scroll-pane") instanceof ScrollPane sp) || !(sp.getContent() instanceof Region content)) {
            return; // no skin yet: the first layout comes back here
        }
        double h = drawn.getLayoutBounds().getHeight() + content.snappedTopInset() + content.snappedBottomInset()
                + sp.snappedTopInset() + sp.snappedBottomInset() + input.snappedTopInset() + input.snappedBottomInset();
        double max = getScene() == null ? 300 : Math.max(80, getScene().getHeight() * MAX_SHARE);
        input.setPrefHeight(Math.ceil(Math.min(h, max))); // the minimum is the stacked layout's (stack)
    }
}
