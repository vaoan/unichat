package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import app.unichat.model.Chat;
import app.unichat.service.MessageActions;
import app.unichat.ui.Clipboards;
import app.unichat.ui.Icons;
import app.unichat.ui.chats.ChatMenus;
import app.unichat.ui.emoji.EmojiPicker;
import app.unichat.ui.emoji.LibraryMenu;
import app.unichat.ui.emoji.MediaItems;
import app.unichat.ui.emoji.ReactionEmoji;
import app.unichat.ui.media.MediaSaver;
import app.unichat.ui.media.MessageMedia;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;
import javafx.stage.Popup;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import javafx.scene.Scene;
import org.jspecify.annotations.Nullable;
import java.util.function.Supplier;

/** What you can do with a message from the screen: reactions, hover buttons and its context menu. */
final class MessageActionsUi {
    private final ChatService svc;
    /** This window's open chat in the core: each message's menu and hover buttons. */
    private final Timeline timeline;
    private final Consumer<String> toast;
    private final Composer composer;
    private final MessageMedia media;
    private final Supplier<@Nullable Chat> chat;
    private final MediaLibrary library;
    private final Supplier<Scene> scene;
    private final Consumer<Message> jumpTo;
    private Consumer<String> onShowStickerSet = url -> { };

    private Consumer<Message> onForward = m -> { };
    private Consumer<Message> onDelete = m -> { };
    private Consumer<Message> onDeleteSeveral = m -> { };
    private Consumer<Message> onSavedText = m -> { };
    private Consumer<Message> onCapture = m -> { };

    /** "Capturar conversación…": picking the stretch to capture starts with {@code m}. */
    void setOnCapture(Consumer<Message> capture) {
        this.onCapture = capture;
    }

    private @Nullable MessageFixer fixer;

    /** "Corregir con IA": corrects a message already sent, apart from the message box. */
    void setFixer(MessageFixer fixer) {
        this.fixer = fixer;
    }

    /** Whether {@code m} is being corrected now: its row says so. */
    boolean fixing(Message m) {
        return fixer != null && fixer.fixing(m.id());
    }

    /** "Ver lo que decía…": what {@code m} said, from the copy of the chat's texts. */
    void setOnSavedText(Consumer<Message> show) {
        this.onSavedText = show;
    }

    /** "Reenviar…": picking messages to forward starts with {@code m}. */
    void setOnForward(Consumer<Message> forward) {
        this.onForward = forward;
    }

    /** "Eliminar para todos…" asks about {@code m} ({@code one}); "Eliminar varios…" starts picking with it ({@code several}). */
    void setOnDelete(Consumer<Message> one, Consumer<Message> several) {
        this.onDelete = one;
        this.onDeleteSeveral = several;
    }

    /** Where "see this sticker's set" opens it (the side panel's Stickers tab). */
    void setOnShowStickerSet(Consumer<String> c) { this.onShowStickerSet = c; }

    MessageActionsUi(ChatService svc, Timeline timeline, Consumer<String> toast, Composer composer, MessageMedia media, Supplier<@Nullable Chat> chat,
                     MediaLibrary library, Supplier<Scene> scene, Consumer<Message> jumpTo) {
        this.jumpTo = jumpTo;
        this.svc = svc;
        this.timeline = timeline;
        this.toast = toast;
        this.composer = composer;
        this.media = media;
        this.chat = chat;
        this.library = library;
        this.scene = scene;
    }

    Node reactions(Message m) {
        HBox box = new HBox(4);
        box.getStyleClass().add("reactions");
        for (Timeline.Pill r : timeline.reactions(chatId(), m.id())) {
            Label emoji = ReactionEmoji.of(r.reaction(), svc);
            emoji.getStyleClass().add("reaction-emoji");
            HBox content = new HBox(4, emoji);
            content.setAlignment(Pos.CENTER);
            if (r.count() > 1) {
                Label count = new Label(Integer.toString(r.count()));
                count.getStyleClass().add("reaction-count");
                content.getChildren().add(count);
            }
            Button b = new Button();
            b.setGraphic(content);
            b.getStyleClass().add("reaction-pill");
            if (r.mine()) b.getStyleClass().add("mine");
            b.setTooltip(new javafx.scene.control.Tooltip(r.who()));
            b.setOnAction(e -> toggle(m, r.reaction()));
            b.setFocusTraversable(false);
            b.setAccessibleText(r.a11y());
            box.getChildren().add(b);
        }
        return box;
    }

    HBox hoverActions(Message m) {
        HBox box = new HBox(2);
        box.getStyleClass().add("hover-actions");
        box.setAlignment(Pos.CENTER);
        Timeline.Hover hover = timeline.hover(chatId(), m.id(), asking(m));
        if (hover.react()) {
            Button react = Icons.iconButton(Icons.EMOJI, I18n.t("message.react"), null);
            react.setOnAction(e -> reactionPopup(m, react));
            box.getChildren().add(react);
        }
        if (hover.reply()) box.getChildren().add(Icons.iconButton(Icons.REPLY, I18n.t("message.reply"), () -> composer.reply(m)));
        box.getChildren().add(more(m));
        // Reachable with the timeline keys instead; tabbing through every message would be unusable.
        box.getChildren().forEach(n -> n.setFocusTraversable(false));
        return box;
    }

    /** The "⋯" that opens the message's menu. */
    private Button more(Message m) {
        Button more = Icons.iconButton(Icons.MORE, I18n.t("message.more"), null);
        more.setOnAction(e -> messageMenu(m).show(more, Side.BOTTOM, 0, 0));
        return more;
    }

    /** The core's quick reactions for {@code m}, and "more" when the chat takes any emoji. */
    private void reactionPopup(Message m, Node anchor) {
        Timeline.Hover hover = timeline.hover(chatId(), m.id(), asking(m));
        Popup p = new Popup();
        p.setAutoHide(true);
        HBox row = new HBox(2);
        row.getStyleClass().addAll("popup-surface", "quick-reactions");
        row.getStylesheets().addAll(scene.get().getStylesheets());
        row.getStyleClass().addAll(scene.get().getRoot().getStyleClass());
        row.setStyle(scene.get().getRoot().getStyle());
        for (String e : hover.quick()) {
            Button b = new Button(e);
            b.getStyleClass().add("emoji-button");
            b.setAccessibleText(I18n.t("message.reactWith", e));
            b.setOnAction(ev -> {
                react(m, e);
                p.hide();
            });
            row.getChildren().add(b);
        }
        if (hover.more()) {
            Button plus = Icons.iconButton(Icons.PLUS, I18n.t("message.moreEmojis"), null);
            plus.setOnAction(ev -> {
                p.hide();
                EmojiPicker.showForReaction(anchor, library, e -> react(m, e));
            });
            row.getChildren().add(plus);
        }
        p.getContent().add(row);
        var b = anchor.localToScreen(anchor.getBoundsInLocal());
        p.show(anchor, b.getMinX() - 120, b.getMinY() - 52);
    }

    /** The quick reactions the core offers on {@code m}: the ones the person reacts with most, as its chat allows. */
    List<String> quick(Message m) {
        return timeline.hover(chatId(), m.id(), asking(m)).quick();
    }

    /**
     * What this window still knows of its own for the core's menu, until the library and the fixer are the core's: the
     * person's reactions most used first (the usual six until there's history), whether {@code m} is a favourite, and
     * whether the AI is correcting it.
     */
    private Timeline.Asking asking(Message m) {
        MessageFixer fix = fixer;
        boolean favorite = m.mediaUrl() != null && MessageActions.isStickerOrGif(m) && library.isFavorite(MediaItems.of(m));
        return new Timeline.Asking(library.mostReacted(EmojiPicker.QUICK.size(), EmojiPicker.QUICK), favorite,
                fix != null && fix.fixing(m.id()));
    }

    /** Adds or takes away the person's {@code e} on {@code m}; an added one counts towards the quick ones. */
    void react(Message m, String e) {
        Set<String> who = m.reactions().get(e);
        if (who == null || !who.contains(svc.myUserId())) library.reacted(e);
        toggle(m, e);
    }

    /** Puts the reaction on or takes it off, and says so when it couldn't be (the network refused it, no connection). */
    private void toggle(Message m, String emoji) {
        var _ = svc.toggleReaction(chat.get().id(), m.id(), emoji).exceptionally(err -> {
            Platform.runLater(() -> toast.accept(Errors.shown(err)));
            return null;
        });
    }

    /** Whether {@code m} allows {@code a}, as the core says: the same rules as its menu, for the keys and the picking. */
    boolean allows(Message m, Timeline.Act a) {
        return timeline.offers(chatId(), m.id()).contains(a);
    }

    /** {@code m}'s menu as the core offers it, each item doing what it says. */
    ContextMenu messageMenu(Message m) {
        ContextMenu menu = new ContextMenu();
        List<MenuItem> items = menu.getItems();
        for (Timeline.MessageItem i : timeline.menu(chatId(), m.id(), asking(m))) {
            if (i.separatorBefore()) items.add(new SeparatorMenuItem());
            MenuItem item = ChatMenus.item(i.label(), () -> choose(m, i));
            items.add(i.danger() ? ChatMenus.danger(item) : item);
        }
        return menu;
    }

    /** The person chose {@code i} of {@code m}'s menu: what the core does it's asked, the rest this window does. */
    private void choose(Message m, Timeline.MessageItem i) {
        if (!i.act().windows()) {
            var _ = timeline.act(chatId(), m.id(), i.id(), asking(m)).exceptionally(err -> {
                Platform.runLater(() -> toast.accept(Errors.shown(err)));
                return null;
            });
            return;
        }
        switch (i.act()) {
            case VIEW -> media.view(m);
            case ENLARGE -> { if (scene.get() != null) LibraryMenu.enlarge(scene.get().getWindow(), svc, MediaItems.of(m), toast); }
            case GO_TO_REPLIED -> {
                Message replied = byId(chatId(), i.value());
                if (replied != null) jumpTo.accept(replied);
            }
            case OPEN_LINK -> media.openLink(i.value());
            case REPLY_WITH_AI -> composer.replyWithAi(m);
            case COPY, COPY_TRANSCRIPT -> Clipboards.copy(i.value());
            case FORWARD -> onForward.accept(m);
            case OPEN_FILE -> media.openFile(m);
            case SAVE_AS -> { if (scene.get() != null) MediaSaver.save(scene.get().getWindow(), svc, m, toast); }
            case FAVORITE -> {
                boolean now = library.toggleFavorite(MediaItems.of(m));
                toast.accept(I18n.t(now ? "message.favoriteAdded" : "message.favoriteRemoved"));
            }
            case SHOW_SET -> onShowStickerSet.accept(i.value());
            case FIX -> {
                MessageFixer fix = fixer; // optional (setFixer): nothing to do without one
                if (fix != null) { var _ = fix.fix(m); }
            }
            case SAVED_TEXT -> onSavedText.accept(m);
            case CAPTURE -> onCapture.accept(m);
            case REACT -> react(m, i.value());
            case DELETE_FOR_ALL -> onDelete.accept(m); // never at once: the sheet asks twice (DeleteSheet)
            case DELETE_SEVERAL -> onDeleteSeveral.accept(m);
            default -> run(i.act(), m);
        }
    }

    /** The chat open: menus and buttons are drawn only on its messages. */
    private String chatId() {
        Chat c = chat.get();
        return c == null ? "" : c.id();
    }

    /** Message {@code id} of chat {@code chatId}, if it's in the timeline to go to. */
    private @Nullable Message byId(String chatId, String id) {
        if (chatId == null) return null;
        for (Message x : svc.messages(chatId)) if (x.id().equals(id)) return x;
        return null;
    }

    /**
     * Does {@code act} on {@code m}, for the actions a key does too (R, T, E on the timeline): the menu and the keys
     * do the same thing.
     */
    void run(Timeline.Act act, Message m) {
        switch (act) {
            case REPLY -> composer.reply(m);
            case TRANSCRIBE -> media.transcribe(m);
            case EDIT -> composer.edit(m);
            default -> throw new IllegalArgumentException("no key does " + act);
        }
    }
}
