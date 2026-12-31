package app.unichat.service;

import app.unichat.api.Timeline.Content;
import app.unichat.api.Timeline.DayRow;
import app.unichat.api.Timeline.HoverBar;
import app.unichat.api.Timeline.Pill;
import app.unichat.api.Timeline.Look;
import app.unichat.api.Timeline.MessageRow;
import app.unichat.api.Timeline.Quoted;
import app.unichat.api.Timeline.Reply;
import app.unichat.api.Timeline.Row;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.support.Formats;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * Turns a chat's messages into display rows: day separators plus messages annotated with their
 * position in a sender group (consecutive messages from one sender within 5 minutes share one
 * name label and have tighter corners), as every window shows them ({@link app.unichat.api.Timeline#rows}). Pure, tested.
 */
public final class ThreadRows {
    static final Duration GROUP_GAP = Duration.ofMinutes(5);
    /** The most contents kept: a few big chats' worth, each a message's tree. */
    private static final int KEPT = 4096;

    /**
     * Each message's content by its id, its revision and whether its media follows it: rows are built again at each change
     * of the chat, and reading every message's HTML each time was thousands of parses for one message arriving.
     */
    private final Map<String, Content> contents = new java.util.LinkedHashMap<>(256, 0.75f, true);

    /** What's known of a message a reply answers that isn't loaded: fetched on its own ({@code message}), still coming, or not had. */
    public record Far(Quoted state, @Nullable Message message) {
        public static final Far LOADING = new Far(Quoted.LOADING, null);
        public static final Far NOT_LOADED = new Far(Quoted.NOT_LOADED, null);
    }

    /**
     * What a chat's rows are drawn in: whether it's a group (others' names and pictures show), what's known of the
     * messages replies answer that aren't loaded ({@code far}, by id), the person's time zone and now, each message's
     * buttons over it and reactions' pills ({@code actions}), sent with its row so drawing it never asks the core, and the
     * places of each message's spoilers the person revealed ({@code revealed}, by id: {@link Spoilers}).
     */
    public record Around(boolean group, Function<String, Far> far, ZoneId zone, Instant now, Function<Message, Actions> actions,
                         Function<String, Set<Integer>> revealed) {
        /** With no buttons over a message nor pills under it, and no spoiler revealed. */
        public Around(boolean group, Function<String, Far> far, ZoneId zone, Instant now) {
            this(group, far, zone, now, m -> Actions.NONE, id -> Set.of());
        }
    }

    /** A message's buttons over it and its reactions' pills, as its chat allows. */
    public record Actions(HoverBar hover, List<Pill> pills) {
        static final Actions NONE = new Actions(HoverBar.NONE, List.of());
    }

    /** {@code messages}' rows, each day said as it is from {@code now} ("Today", "Yesterday", a date). */
    public List<Row> build(List<Message> messages, Around around) {
        ZoneId zone = around.zone();
        Instant now = around.now();
        List<Row> rows = new ArrayList<>();
        Map<String, Message> byId = new HashMap<>();
        Map<String, Integer> mediaAt = new HashMap<>();
        for (Message m : messages) {
            byId.put(m.id(), m);
            if (isOwnMedia(m)) mediaAt.merge(mediaKey(m), 1, Integer::sum);
        }
        LocalDate lastDay = null;
        for (int i = 0; i < messages.size(); i++) {
            Message m = messages.get(i);
            LocalDate day = m.timestamp().atZone(zone).toLocalDate();
            if (!day.equals(lastDay)) {
                rows.add(new DayRow(m.timestamp(), Formats.daySeparator(m.timestamp(), now, zone)));
                lastDay = day;
            }
            Message prev = i > 0 ? messages.get(i - 1) : null;
            Message next = i + 1 < messages.size() ? messages.get(i + 1) : null;
            boolean first = !sameGroup(prev, m, zone);
            boolean last = !sameGroup(m, next, zone);
            Actions acts = around.actions().apply(m);
            Look look = RowLooks.of(m, first, last, around.group(), reply(m, byId, around), zone).with(acts.hover(), acts.pills());
            Set<Integer> shown = around.revealed().apply(m.id());
            // A reply's original changing redraws it too, and so does a spoiler revealed: they're only ever added, so
            // their count tells (a set's hash doesn't: the first spoiler's place, 0, hashes to 0).
            int revision = 31 * m.revision() + look.hashCode() + 37 * shown.size();
            boolean ownMedia = mediaAt.getOrDefault(mediaKey(m), 0) > (isOwnMedia(m) ? 1 : 0);
            rows.add(new MessageRow(m, first, last, revision, revealed(content(m, ownMedia), shown), look));
        }
        return rows;
    }

    /** The quote above {@code m} when it answers one: loaded here, else what {@code around} knows of it; null for none. */
    private static @Nullable Reply reply(Message m, Map<String, Message> byId, Around around) {
        String id = m.replyToId();
        if (id == null) return null;
        Message loaded = byId.get(id);
        Far far = loaded != null ? new Far(Quoted.LOADED, loaded) : around.far().apply(id);
        return RowLooks.reply(id, far);
    }

    private Content content(Message m, boolean ownMedia) {
        synchronized (contents) {
            Content c = contents.computeIfAbsent(m.id() + "\n" + m.revision() + "\n" + ownMedia, k -> MessageContents.of(m, ownMedia));
            // The least used goes once there are more than KEPT (in access order: the first).
            if (contents.size() > KEPT) contents.remove(contents.keySet().iterator().next());
            return c;
        }
    }

    private static Content revealed(Content c, Set<Integer> shown) {
        if (shown.isEmpty()) return c;
        return new Content(c.shape(), Spoilers.revealed(c.words(), shown), c.blocks(), c.links(), c.ownMedia(), c.card(), c.players());
    }

    /** A bridge sends the video or song it could get as a message of its own right after, at the same moment. */
    private static boolean isOwnMedia(Message m) {
        return m.type() == MessageType.VIDEO || m.type() == MessageType.AUDIO;
    }

    private static String mediaKey(Message m) {
        return m.timestamp() + "|" + m.senderId();
    }

    static boolean sameGroup(@Nullable Message a, @Nullable Message b, ZoneId zone) {
        if (a == null || b == null) return false;
        if (a.type() == MessageType.SYSTEM || b.type() == MessageType.SYSTEM) return false;
        return near(a.senderId(), a.timestamp(), b.senderId(), b.timestamp(), zone);
    }

    /** One sender, the same day, within {@link #GROUP_GAP}. */
    static boolean near(String fromA, Instant a, String fromB, Instant b, ZoneId zone) {
        return fromA.equals(fromB) && a.atZone(zone).toLocalDate().equals(b.atZone(zone).toLocalDate())
                && Duration.between(a, b).abs().compareTo(GROUP_GAP) <= 0;
    }
}
