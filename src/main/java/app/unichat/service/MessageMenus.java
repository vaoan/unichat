package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.Timeline.Act;
import app.unichat.api.Timeline.Asking;
import app.unichat.api.Timeline.Hover;
import app.unichat.api.Timeline.MessageItem;
import app.unichat.api.Transcript;
import app.unichat.model.Chat;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageLinks;
import app.unichat.model.MessageType;
import app.unichat.model.SaveKind;
import app.unichat.model.StickerPack;
import app.unichat.support.Folders;
import app.unichat.support.I18n;
import app.unichat.support.Lines;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * A message's menu and hover buttons as the core offers them to every window: which items ({@link MessageActions}), in
 * which order, with which words, and what choosing one the core does does ({@link #act}).
 */
final class MessageMenus {
    /** Links offered in a message's menu: the keyboard has no other way to them. */
    static final int MENU_LINKS = 5;
    /** How much of an address a menu item shows. */
    static final int SHOWN_ADDRESS = 40;

    /** The menu's order for what a message allows; the quick reactions and "delete for everyone" come after, set apart. */
    private static final List<MessageActions.Action> MENU_ORDER = List.of(MessageActions.Action.SAVE_LINK,
            MessageActions.Action.REPLY, MessageActions.Action.COPY, MessageActions.Action.FORWARD, MessageActions.Action.OPEN_FILE,
            MessageActions.Action.SAVE_AS, MessageActions.Action.TRANSCRIBE, MessageActions.Action.FAVORITE, MessageActions.Action.PIN,
            MessageActions.Action.EDIT, MessageActions.Action.FIX, MessageActions.Action.SAVED_TEXT, MessageActions.Action.CAPTURE);

    /**
     * What the person's library says, the core's (every window's): the reactions used most, the usual ones filling in
     * ({@code quick}), and whether a sticker or GIF is a favourite.
     */
    interface Library {
        List<String> quick();

        boolean favorite(MediaLibrary.Item item);

        /** No history and no favourites: the usual reactions. */
        Library NONE = new Library() {
            @Override public List<String> quick() { return app.unichat.service.picks.EmojiList.QUICK; }

            @Override public boolean favorite(MediaLibrary.Item item) { return false; }
        };
    }

    private final ChatService svc;
    private final LoadedMessages loaded;
    private final Library library;
    private final Clock clock;
    private final BooleanSupplier aiOn;
    private final Consumer<String> toast;

    /** {@code toast}: what the window that asked is told. */
    MessageMenus(ChatService svc, LoadedMessages loaded, Library library, Clock clock, Consumer<String> toast) {
        this(svc, loaded, library, clock, () -> Core.ai().enabled(), toast);
    }

    /** {@code loaded}: where the message a reply answers is looked for; {@code aiOn}: whether the AI's buttons are shown. */
    MessageMenus(ChatService svc, LoadedMessages loaded, Library library, Clock clock, BooleanSupplier aiOn, Consumer<String> toast) {
        this.svc = svc;
        this.loaded = loaded;
        this.library = library;
        this.clock = clock;
        this.aiOn = aiOn;
        this.toast = toast;
    }

    /** What {@code m} allows in {@code c}, which may keep what I send (its versions to see). */
    Set<MessageActions.Action> allowed(Chat c, Message m) {
        boolean mineKept = svc.autoSaves(c.id(), true).contains(SaveKind.TEXTS);
        return MessageActions.of(m, c.features(), clock.instant(), mineKept);
    }

    /** What the message allows, as acts: what the keys and the picking modes go by. */
    Set<Act> offers(Chat c, Message m) {
        Set<Act> out = EnumSet.noneOf(Act.class);
        for (MessageActions.Action a : allowed(c, m)) {
            Act act = asAct(a);
            if (act != null) out.add(act);
        }
        return out;
    }

    /** The act a message's allowed action is offered as; null for deleting only here, which no item offers. */
    private static @Nullable Act asAct(MessageActions.Action a) {
        return switch (a) {
            case REPLY -> Act.REPLY;
            case COPY -> Act.COPY;
            case OPEN_FILE -> Act.OPEN_FILE;
            case SAVE_AS -> Act.SAVE_AS;
            case SAVE_LINK -> Act.SAVE_LINK;
            case SAVED_TEXT -> Act.SAVED_TEXT;
            case CAPTURE -> Act.CAPTURE;
            case TRANSCRIBE -> Act.TRANSCRIBE;
            case EDIT -> Act.EDIT;
            case FIX -> Act.FIX;
            case DELETE_FOR_EVERYONE -> Act.DELETE_FOR_ALL;
            case DELETE_FOR_ME -> null;
            case FAVORITE -> Act.FAVORITE;
            case FORWARD -> Act.FORWARD;
            case PIN -> Act.PIN;
        };
    }

    /** The quick reactions: the person's most used (the library's), as this chat allows. */
    private List<String> quick(Chat c) {
        return c.features().reactionsOffered(library.quick());
    }

    Hover hover(Chat c, Message m) {
        List<String> quick = quick(c);
        boolean more = c.features().anyReaction();
        boolean react = reacts(m, quick, more);
        return new Hover(react, react ? quick : List.of(), react && more, replies(c, m));
    }

    /**
     * The buttons over each message of {@code c}, as its row carries them (the quick reactions are asked when the button
     * is pressed: {@link #hover}); the library read once for the lot.
     */
    java.util.function.Function<Message, app.unichat.api.Timeline.HoverBar> hoverBars(Chat c) {
        List<String> quick = quick(c);
        boolean more = c.features().anyReaction();
        return m -> new app.unichat.api.Timeline.HoverBar(reacts(m, quick, more), replies(c, m));
    }

    /** A deleted message has only its menu left, with what it said. */
    private static boolean reacts(Message m, List<String> quick, boolean more) {
        return !m.deleted() && (!quick.isEmpty() || more);
    }

    private boolean replies(Chat c, Message m) {
        return allowed(c, m).contains(MessageActions.Action.REPLY);
    }

    /** {@code m}'s menu in {@code c}: the ways to it, what it allows in order, the reactions, then deleting, set apart. */
    List<MessageItem> menu(Chat c, Message m, Asking asking) {
        Set<MessageActions.Action> a = allowed(c, m);
        if (a.isEmpty()) return List.of();
        Items items = new Items();
        ways(c, m, items);
        for (MessageActions.Action act : MENU_ORDER) if (a.contains(act)) itemsFor(act, c, m, asking, items);
        boolean apart = true;
        for (String e : m.deleted() ? List.<String>of() : quick(c)) {
            items.add(Act.REACT, e, I18n.t("message.reactWith", e), false, apart);
            apart = false;
        }
        if (a.contains(MessageActions.Action.DELETE_FOR_EVERYONE)) {
            // Never at once: the window asks twice.
            items.add(Act.DELETE_FOR_ALL, "", I18n.t("message.deleteForAll"), true, true);
            items.add(Act.DELETE_SEVERAL, "", I18n.t("message.deleteSeveral"), true, false);
        }
        return items.list;
    }

    /** What only the mouse could do otherwise: view it, enlarge a sticker, go to what it answers, open its links. */
    private void ways(Chat c, Message m, Items items) {
        if (Viewing.viewable(m)) items.add(Act.VIEW, "", I18n.t("message.view"));
        if (m.type() == MessageType.STICKER && m.mediaUrl() != null) items.add(Act.ENLARGE, "", I18n.t("library.enlarge"));
        Message replied = replied(c, m);
        if (replied != null) items.add(Act.GO_TO_REPLIED, replied.id(), I18n.t("message.goToReplied"));
        for (String url : app.unichat.support.Urls.in(m.body()).stream().distinct().limit(MENU_LINKS).toList()) {
            items.add(Act.OPEN_LINK, url, I18n.t("message.openLink", shown(url)));
        }
    }

    private void itemsFor(MessageActions.Action act, Chat c, Message m, Asking asking, Items items) {
        switch (act) {
            case SAVE_LINK -> {
                for (String url : MessageLinks.of(m).stream().limit(MENU_LINKS).toList()) {
                    items.add(Act.SAVE_LINK, url, I18n.t("message.saveLink", shown(url)));
                }
            }
            case REPLY -> {
                items.add(Act.REPLY, "", I18n.t("message.reply"));
                if (aiOn.getAsBoolean()) items.add(Act.REPLY_WITH_AI, "", I18n.t("message.replyWithAi"));
            }
            case COPY -> items.add(Act.COPY, m.body(), I18n.t("message.copyText"));
            case FORWARD -> items.add(Act.FORWARD, "", I18n.t("message.forward"));
            case OPEN_FILE -> items.add(Act.OPEN_FILE, "", I18n.t("message.openFile"));
            case SAVE_AS -> items.add(Act.SAVE_AS, "", I18n.t("message.saveAs"));
            case TRANSCRIBE -> transcript(m, items);
            case FAVORITE -> {
                items.add(Act.FAVORITE, "", I18n.t(library.favorite(MediaLibrary.of(m)) ? "message.removeFavorite" : "message.addFavorite"));
                String set = m.type() == MessageType.STICKER ? StickerPack.urlOf(m.mediaInfo()) : null;
                if (set != null) items.add(Act.SHOW_SET, set, I18n.t("sticker.showSet"));
            }
            case PIN -> {
                PinnedMessages pins = PinnedMessages.get();
                if (pins.isPinned(pins.keyFor(c), m)) items.add(Act.UNPIN, "", I18n.t("message.unpin"));
                else items.add(Act.PIN, "", I18n.t("message.pin"));
            }
            case EDIT -> items.add(Act.EDIT, "", I18n.t("message.edit"));
            // With the AI turned on, and not twice: its row already says it's being corrected.
            case FIX -> {
                if (aiOn.getAsBoolean() && !asking.fixing()) items.add(Act.FIX, "", I18n.t("message.fix"));
            }
            case SAVED_TEXT -> items.add(Act.SAVED_TEXT, "", I18n.t(m.deleted() ? "message.savedText" : "message.versions"));
            case CAPTURE -> items.add(Act.CAPTURE, "", I18n.t("message.capture"));
            // Each its own case: CodeQL's missing-case-in-switch reads only a case's first label.
            case DELETE_FOR_EVERYONE -> { }
            case DELETE_FOR_ME -> { }
        }
    }

    /** A voice note's transcript to copy once it's done (none when it's empty), else the way to make one. */
    private static void transcript(Message m, Items items) {
        String url = m.mediaUrl();
        if (url != null && Core.transcription().state(url) instanceof Transcript.Done d) {
            if (!d.text().isEmpty()) items.add(Act.COPY_TRANSCRIPT, d.text(), I18n.t("message.copyTranscript"));
            return;
        }
        items.add(Act.TRANSCRIBE, "", I18n.t("message.transcribe"));
    }

    /** The message {@code m} answers, if it's in the timeline to go to. */
    private @Nullable Message replied(Chat c, Message m) {
        String id = m.replyToId();
        if (id == null) return null;
        return loaded.find(c.id(), id);
    }

    /**
     * Does item {@code itemId} of {@code m}'s menu, worked out again first: refused with {@code menu.gone} when the menu
     * no longer offers it, or when it's one a window does itself.
     */
    CompletableFuture<Void> act(Chat c, Message m, String itemId, Asking asking) {
        MessageItem item = menu(c, m, asking).stream().filter(i -> i.id().equals(itemId)).findFirst().orElse(null);
        if (item == null || item.act().windows()) return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone")));
        PinnedMessages pins = PinnedMessages.get();
        return switch (item.act()) {
            case PIN -> {
                pins.pin(pins.keyFor(c), m); // the same key on every computer: pins travel
                yield CompletableFuture.completedFuture(null);
            }
            case UNPIN -> {
                pins.unpin(pins.keyFor(c), m);
                yield CompletableFuture.completedFuture(null);
            }
            case SAVE_LINK -> {
                Saving save = Savings.of(svc);
                // Where it goes, in this window: the menu-bar ring and the notices tell how it went.
                toast.accept(I18n.t("message.savingLink", Folders.shown(save.folder(c))));
                var _ = save.saveLink(m, item.value());
                yield CompletableFuture.completedFuture(null);
            }
            default -> CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone")));
        };
    }

    private static String shown(String url) { return Lines.cut(url, SHOWN_ADDRESS - 1); } // with its "…", SHOWN_ADDRESS

    /** The menu as it's made: each item's id is its act, and its place among the same act's. */
    private static final class Items {
        final List<MessageItem> list = new ArrayList<>();

        void add(Act act, String value, String label) { add(act, value, label, false, false); }

        void add(Act act, String value, String label, boolean danger, boolean separatorBefore) {
            long same = list.stream().filter(i -> i.act() == act).count();
            String id = same == 0 ? act.name() : act.name() + ":" + same;
            list.add(new MessageItem(id, act, value, label, danger, separatorBefore));
        }
    }
}
