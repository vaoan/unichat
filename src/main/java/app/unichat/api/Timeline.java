package app.unichat.api;

import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * One window's open chat as the core draws it: what each message's menu and its hover buttons offer, in their order and
 * words; its rows (days, groups); the pinned bar; the older history and its loading. A window draws what it answers and tells the core what the person chose ({@link #act}); what only a window can
 * do (its clipboard, its sheets, its composer's banners) it does itself for the items the core says are its own
 * ({@link Act#windows}). Whatever strangers wrote is in it as text.
 */
public interface Timeline {
    /** One row of the open chat, oldest first: a day, a message, or a text kept on another computer and its header. */
    sealed interface Row permits DayRow, MessageRow, KeptHeaderRow, KeptRow {}

    /** A day's separator: the day, and how it's said ("Today", "Yesterday", a date) in the person's words. */
    record DayRow(Instant day, String label) implements Row {}

    /**
     * A message: {@code first}/{@code last} its place in its sender's group (one sender within 5 minutes, the same day),
     * {@code revision} what it draws (another value means drawing it again), what it says ({@code content}) and what's
     * drawn around it ({@code look}).
     */
    record MessageRow(Message message, boolean first, boolean last, int revision, Content content, Look look) implements Row {
        /**
         * The same row by what it draws: its message's id, its place and its revision, whichever copy holds it. A window
         * in another process gets new copies each time it asks, and only what changed is drawn again.
         */
        @Override
        public boolean equals(Object o) {
            return o instanceof MessageRow r && r.message.id().equals(message.id()) && r.first == first && r.last == last
                    && r.revision == revision;
        }

        @Override
        public int hashCode() { return java.util.Objects.hash(message.id(), first, last, revision); }
    }

    /**
     * What's drawn around a message, decided by the core: its sender's name over it ({@code showSender}, in
     * {@code senderColor}), whether its row keeps a column for the sender's picture ({@code avatarColumn}: someone else's in
     * a group) and shows it there ({@code avatar}: the group's last), the quote of what it answers ({@code reply}, null for
     * none), "edited" ({@code edited}, "" for none) and its time, a WhatsApp Business message's buttons in words
     * ({@code buttons}), the buttons over it as the pointer passes ({@code hover}) and its reactions' pills
     * ({@code reactions}): all a window needs to draw it, so drawing never asks the core.
     */
    record Look(boolean showSender, String senderColor, boolean avatarColumn, boolean avatar, @Nullable Reply reply,
                String edited, String time, List<String> buttons, HoverBar hover, List<Pill> reactions) {
        /** Without the buttons over it nor pills: what the rows' rules alone say. */
        public Look(boolean showSender, String senderColor, boolean avatarColumn, boolean avatar, @Nullable Reply reply,
                    String edited, String time, List<String> buttons) {
            this(showSender, senderColor, avatarColumn, avatar, reply, edited, time, buttons, HoverBar.NONE, List.of());
        }

        /** This look with {@code bar}'s buttons and {@code pills}. */
        public Look with(HoverBar bar, List<Pill> pills) {
            return new Look(showSender, senderColor, avatarColumn, avatar, reply, edited, time, buttons, bar, List.copyOf(pills));
        }
    }

    /**
     * The buttons over a message as the pointer passes, sent with its row: whether it can be reacted to ({@code react};
     * which quick reactions are asked when the button is pressed, {@link #hover}) and answered ({@code reply}). Its "⋯"
     * (the menu) is always there.
     */
    record HoverBar(boolean react, boolean reply) {
        /** Only the menu. */
        public static final HoverBar NONE = new HoverBar(false, false);
    }

    /** How much is known of the message a reply answers: loaded in the chat (a click goes to it), fetched on its own, still coming, or not had. */
    enum Quoted { LOADED, FETCHED, LOADING, NOT_LOADED }

    /**
     * The quote above a reply: the message it answers ({@code messageId}), how much is known of it, who wrote it
     * ({@code who}, "You" for one's own, "Original message" while unknown), what it said or why it isn't shown
     * ({@code text}), and what a screen reader says of it ({@code a11y}, "" while unknown).
     */
    record Reply(String messageId, Quoted state, String who, String text, String a11y) {}

    /** How a message is drawn, by what it is: deleted, a picture or sticker, a video or GIF playing in it, a voice note or song, a file, big emoji, or words. */
    enum Shape { DELETED, PICTURE, INLINE_VIDEO, AUDIO, FILE, JUMBO, WORDS }

    /**
     * What a message says, decided by the core: its {@code shape}; its words (its text or HTML, or a picture's caption) as a
     * tree, drawn as blocks when they came as HTML ({@code blocks}) or else as one line; the web addresses it leads to,
     * written or behind a link ({@code links}); and what goes under it: {@code ownMedia} when its bridge sent what it leads
     * to as the next message (its previews then get no video), the link that gets a card fetched for it ({@code card}, null
     * for none), and whether its links get players instead ({@code players}: an embed already shows the page). A window
     * draws this, never the HTML.
     */
    record Content(Shape shape, List<MessageTree.Part> words, boolean blocks, List<String> links, boolean ownMedia,
                   @Nullable String card, boolean players) {}

    /**
     * Above the kept texts ({@link KeptRow}): how many, its {@code title} (where they were kept: the one computer they all
     * came from, by the vault's name), what can't be done with them ({@code hint}) and what a screen reader says.
     */
    record KeptHeaderRow(int count, String title, String hint, String a11y) implements Row {}

    /**
     * An older text one of the person's computers kept, shown above the chat at its start: never a {@link MessageRow}, so
     * menus, replies, forwarding, capture, reactions and unread counts never see it. The core decides what shows (only this
     * computer's and those the open vault names) and cuts what a stranger wrote: its {@code id}, the {@code computer} it was
     * kept on by name, who said it and on which day ({@code heading}, shown on the first of a group), what it said
     * ({@code text}, at most 4,000 characters), its {@code time}, whether the person said it ({@code mine}) and what a
     * screen reader says. {@code first}/{@code last} as a message's.
     */
    record KeptRow(String id, String computer, String heading, String text, String time, boolean mine, String a11y,
                   boolean first, boolean last) implements Row {}

    /**
     * What a message's menu item does. The core does a few ({@link #act}: pins and saving a link); a window does the
     * others with {@code value}, telling the core what the person did as usual (a reaction is {@link #react}).
     */
    enum Act {
        /** Opens the message's photo, video or reel in its viewer. */
        VIEW,
        /** Shows the sticker big. */
        ENLARGE,
        /** Goes to the message it answers: {@code value} is that message's id. */
        GO_TO_REPLIED,
        /** Opens the link {@code value}. */
        OPEN_LINK,
        /** Saves what the link {@code value} leads to into the chat's folder, as auto-save would. The core's. */
        SAVE_LINK,
        /** Answers it from the composer. */
        REPLY,
        /** Answers it with a draft the AI writes. */
        REPLY_WITH_AI,
        /** Copies what it says ({@code value}). */
        COPY,
        /** Starts picking messages to forward, with it. */
        FORWARD,
        /** Opens its file in the computer's app for it. */
        OPEN_FILE,
        /** Saves its file where the person chooses. */
        SAVE_AS,
        /** Transcribes the voice note. */
        TRANSCRIBE,
        /** Copies the voice note's transcript ({@code value}). */
        COPY_TRANSCRIPT,
        /** Adds the sticker or GIF to the favourites, or takes it from them. */
        FAVORITE,
        /** Shows the sticker's set ({@code value}: its address). */
        SHOW_SET,
        /** Pins it in the chat. The core's. */
        PIN,
        /** Unpins it. The core's. */
        UNPIN,
        /** Edits it from the composer. */
        EDIT,
        /** Corrects it with the AI, apart from the composer. */
        FIX,
        /** Shows what it said, or its versions, from the chat's kept texts. */
        SAVED_TEXT,
        /** Starts picking the stretch of the chat to capture, with it. */
        CAPTURE,
        /** Reacts with {@code value}, or takes that reaction away ({@link Timeline#react}). */
        REACT,
        /** Deletes it for everyone, after asking twice. */
        DELETE_FOR_ALL,
        /** Starts picking several of the person's messages to delete, with it. */
        DELETE_SEVERAL;

        /** Whether a window does it itself (its clipboard, a sheet, the composer); the others it asks of {@link #act}. */
        public boolean windows() { return this != SAVE_LINK && this != PIN && this != UNPIN; }
    }

    /**
     * One item of a message's menu: its {@code id} (to give back to {@link #act}), what it does, the value it does it
     * with ("" for none), its {@code label}, whether it destroys something ({@code danger}) and whether a line goes
     * before it.
     */
    record MessageItem(String id, Act act, String value, String label, boolean danger, boolean separatorBefore) {}

    /** What the window still knows of its own, until its fixer is the core's: whether the AI is correcting it now ({@code fixing}). */
    record Asking(boolean fixing) {
        /** Nothing known: nothing being corrected. */
        public static final Asking NONE = new Asking(false);
    }

    /**
     * The buttons shown over a message as the pointer passes: whether it can be reacted to ({@code react}), the quick
     * reactions to offer, whether "more" opens every emoji, and whether it can be answered ({@code reply}).
     */
    record Hover(boolean react, List<String> quick, boolean more, boolean reply) {}

    /** Message {@code messageId}'s menu in chat {@code chatId}, in its order; none for a message the chat doesn't have. */
    @Reads
    List<MessageItem> menu(String chatId, String messageId, Asking asking);

    /** The buttons over message {@code messageId} of chat {@code chatId}; none of them for a message it doesn't have. */
    @Reads
    Hover hover(String chatId, String messageId);

    /**
     * What message {@code messageId} of chat {@code chatId} allows, as its menu and the keys do (R replies, E edits, T
     * transcribes; forwarding and deleting pick what allows them): none for a message the chat doesn't have.
     */
    @Reads
    Set<Act> offers(String chatId, String messageId);

    /**
     * The person chose item {@code itemId} of message {@code messageId}'s menu. The core works the menu out again first:
     * an item it no longer offers fails with the reason to show ("menu.gone"), and so does one a window does itself.
     */
    CompletableFuture<Void> act(String chatId, String messageId, String itemId, Asking asking);

    /**
     * The bar of a chat's pins, on the one shown: its {@code title}, "1 of 3" ({@code count}, "" for one), who said what
     * ({@code preview}), what a screen reader says for going to it ({@code goA11y}) and the unpin button's name.
     */
    record PinsView(String title, String count, String preview, String goA11y, String unpin) {}

    /** "Load older messages" over a chat: whether it shows, whether it's loading, and its words. */
    record OlderView(boolean shown, boolean loading, String label) {}

    /**
     * Chat {@code chatId}'s rows: its messages grouped and their days said, under the older texts the person's computers
     * kept ({@link KeptRow}) once the chat has nothing older to load here. Those come later: {@link #onChanged} tells when
     * they arrive, or the vault changes what may show.
     */
    @Reads
    List<Row> rows(String chatId);

    /** The rows of only messages {@code messageIds} of chat {@code chatId}, grouped among themselves: a capture's. */
    @Reads
    List<Row> rowsOf(String chatId, List<String> messageIds);

    /**
     * The {@code veil}-th spoiler (from 0, in reading order) of message {@code messageId} that the window was given still
     * veiled, shown from now on: this window's rows give what it hides in its place, drawn again however often, until the
     * session ends. {@link #onChanged} tells the window to ask its rows again; a veil that isn't there changes nothing.
     */
    void reveal(String chatId, String messageId, int veil);

    /**
     * The open chat's header: its {@code title}, what's under it ({@code subtitle}: its network, the account it's on, how
     * many are in a group, muted), what a capture says there ({@code shared}: never the account nor one's own settings, the
     * picture goes to others), and the server a channel belongs to ({@code serverId}, null for none, with its link's words
     * and what a screen reader says of it).
     */
    record Header(String title, String subtitle, String shared, @Nullable String serverId, String serverLink, String serverA11y) {}

    /** Chat {@code chatId}'s header; null for a chat this window can't have open. */
    @Reads
    @Nullable Header header(String chatId);

    /**
     * A reaction under a message: the {@code reaction} (an emoji, or a custom one's address), how many gave it and the
     * count shown beside it ({@code countText}, "" for one), whether one of them is you, who they are ({@code who}, for a
     * tooltip) and what a screen reader says.
     */
    record Pill(String reaction, int count, String countText, boolean mine, String who, String a11y) {}

    /** The reactions under message {@code messageId} of chat {@code chatId}, in the order they came. */
    @Reads
    List<Pill> reactions(String chatId, String messageId);

    /**
     * The person reacted to message {@code messageId} of chat {@code chatId} with {@code emoji} (a quick one, the picker's,
     * a pill under it, the menu's): put on, or taken away when it's already theirs. One put on counts towards the quick
     * reactions; taking one away doesn't. Fails with the words to show (the network refused it, no connection).
     */
    CompletableFuture<Void> react(String chatId, String messageId, String emoji);

    /** The kinds of what was shared in a chat, each on its shelf: photos, videos, audio, links, files. */
    enum ShelfKind { PHOTOS, VIDEOS, AUDIOS, LINKS, FILES }

    /**
     * One thing shared: the message it came in ({@code messageId}), what a window shows of it ({@code url}: a photo's or a
     * link's; a video's own picture, "" for none), its {@code title} (a file's or a song's name, a link) and who sent it and
     * when ({@code detail}).
     */
    record SharedItem(String messageId, String url, String title, String detail) {}

    /** A shelf: its kind, how many, its name with that count ({@code label}), and its things, newest first. */
    record Shelf(ShelfKind kind, int count, String label, List<SharedItem> items) {}

    /** What was shared in a chat, by kind: only the shelves that hold something; none when the chat hides it. */
    record SharedView(List<Shelf> shelves) {}

    /** What was shared in chat {@code chatId} (the profile's "Media"), at most 60 of each kind. */
    @Reads
    SharedView shared(String chatId);

    /**
     * The pictures a photo viewer opened on message {@code messageId} of chat {@code chatId} steps through, oldest first:
     * the chat's photos and pictures sent as documents; that message alone when it's none of them.
     */
    @Reads
    List<String> gallery(String chatId, String messageId);

    /**
     * What picking several messages is for: forwarding them, deleting them for everyone, or capturing a stretch of the
     * chat between two ends (nothing between them left out).
     */
    enum PickFor { FORWARD, DELETE, CAPTURE }

    /**
     * The most messages a capture draws: a stretch longer is refused ({@link Picking#refusal}) before it's made. One
     * picture of a thousand messages at 2x is gigabytes: a window's heap would run out.
     */
    int MAX_CAPTURE = 400;

    /** One end of a stretch picked: the start or the end, said ("From: Ana, 10:02"), and its ✕'s name. */
    record PickEnd(boolean start, String label, String remove) {}

    /**
     * Picking messages in this window's chat, as the core decides it: whether it's on and for what; the messages that
     * count ({@code picked}: still in the chat and still fit for it, in its order); a stretch's ends ({@code start},
     * {@code end}: null for none) and what's said of them; the count said; the button's words ({@code go}) and whether it
     * can be pressed; and why going on is refused ({@code refusal}, "" for nothing: a capture too long).
     */
    record Picking(boolean on, PickFor purpose, List<String> picked, @Nullable String start, @Nullable String end,
                   List<PickEnd> ends, String count, String go, boolean goEnabled, String refusal) {
        /** Nothing being picked. */
        public static final Picking OFF = new Picking(false, PickFor.FORWARD, List.of(), null, null, List.of(), "", "", false, "");
    }

    /** What's being picked in chat {@code chatId} in this window now; {@link Picking#OFF} for nothing. */
    @Reads
    Picking picking(String chatId);

    /** Starts picking in chat {@code chatId} for {@code purpose}, with message {@code messageId} picked. */
    Picking startPicking(String chatId, PickFor purpose, String messageId);

    /**
     * The person picked message {@code messageId} (a click, Space or Enter): one by one it's picked or unpicked, and
     * {@code extend} (Shift) picks every one fit for it from the last picked to it; a stretch moves its end on that side,
     * or the nearer one inside it, or puts back an end taken away. One not fit for it does nothing.
     */
    Picking pickMessage(String chatId, String messageId, boolean extend);

    /** Takes a stretch's start ({@code start}) or end away: the stretch is the other one alone until the next pick. */
    Picking removePickEnd(String chatId, boolean start);

    /** Picking in chat {@code chatId} ends (cancelled, or done). */
    void endPicking(String chatId);

    /** Chat {@code chatId}'s pinned bar in this window, on the pin it shows now; null when the chat has none. */
    @Nullable PinsView pins(String chatId);

    /**
     * The person pressed the pinned bar of chat {@code chatId}: answers the id of the message pinned there, its history
     * loaded page by page until it's found, and the bar moves on to the next pin. Fails with the words to show when the
     * chat's start, or a page from before it was sent, comes first ("pinned.gone").
     */
    CompletableFuture<String> goToPin(String chatId);

    /** The person unpinned the pin chat {@code chatId}'s bar shows. */
    void unpin(String chatId);

    /** Chat {@code chatId}'s "Load older messages" now. */
    @Reads
    OlderView older(String chatId);

    /**
     * Older messages of chat {@code chatId} (the bar, or the list's top reached): one load at a time per chat, a second
     * ask joining the one going; answers whether there may be more. Fails with the words to show.
     */
    CompletableFuture<Boolean> loadOlder(String chatId);

    /** This window shows chat {@code chatId} from now: its bar on its newest pin, and under 20 messages it loads more by itself. */
    void opened(String chatId);

    /** Hears the chat whose pins, history or kept texts changed (ask {@link #pins}, {@link #older} and {@link #rows} again); null stops. */
    void onChanged(@Nullable Consumer<String> listener);
}
