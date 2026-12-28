package app.unichat.service;

import app.unichat.api.Timeline.Content;
import app.unichat.api.Timeline.DayRow;
import app.unichat.api.Timeline.KeptHeaderRow;
import app.unichat.api.Timeline.KeptRow;
import app.unichat.api.Timeline.Look;
import app.unichat.api.Timeline.MessageRow;
import app.unichat.api.Timeline.Quoted;
import app.unichat.api.Timeline.Reply;
import app.unichat.api.Timeline.Row;
import app.unichat.model.KeptLine;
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
     * messages replies answer that aren't loaded ({@code far}, by id), the person's time zone and now.
     */
    public record Around(boolean group, Function<String, Far> far, ZoneId zone, Instant now) {}

    /** {@link #build(List, List, boolean, Around)} for a chat of two, with no reply answering anything not loaded. */
    public List<Row> build(List<Message> messages, List<KeptLine> kept, boolean hasOlder, ZoneId zone, Instant now) {
        return build(messages, kept, hasOlder, new Around(false, id -> Far.NOT_LOADED, zone, now));
    }

    /**
     * {@code kept}: older texts the person's computers kept (oldest first), shown above the messages under their header
     * only once the chat here has nothing older to load ({@code hasOlder} false): before that, loading goes first and
     * what it brings would show twice. Each day is said as it is from {@code now} ("Today", "Yesterday", a date).
     */
    public List<Row> build(List<Message> messages, List<KeptLine> kept, boolean hasOlder, Around around) {
        ZoneId zone = around.zone();
        Instant now = around.now();
        List<Row> rows = new ArrayList<>();
        if (!hasOlder && !kept.isEmpty()) {
            String from = kept.getFirst().machine();
            for (KeptLine l : kept) if (!java.util.Objects.equals(from, l.machine())) from = null;
            rows.add(new KeptHeaderRow(kept.size(), from));
            for (int i = 0; i < kept.size(); i++) {
                rows.add(new KeptRow(kept.get(i), i == 0 || !sameGroup(kept.get(i - 1), kept.get(i), zone),
                        i + 1 == kept.size() || !sameGroup(kept.get(i), kept.get(i + 1), zone)));
            }
        }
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
            Look look = RowLooks.of(m, first, last, around.group(), reply(m, byId, around), zone);
            int revision = 31 * m.revision() + look.hashCode(); // a reply's original changing redraws it too
            boolean ownMedia = mediaAt.getOrDefault(mediaKey(m), 0) > (isOwnMedia(m) ? 1 : 0);
            rows.add(new MessageRow(m, first, last, revision, content(m, ownMedia), look));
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

    private static boolean sameGroup(KeptLine a, KeptLine b, ZoneId zone) {
        return near(a.text().fromId(), a.text().at(), b.text().fromId(), b.text().at(), zone);
    }

    /** One sender, the same day, within {@link #GROUP_GAP}. */
    private static boolean near(String fromA, Instant a, String fromB, Instant b, ZoneId zone) {
        return fromA.equals(fromB) && a.atZone(zone).toLocalDate().equals(b.atZone(zone).toLocalDate())
                && Duration.between(a, b).abs().compareTo(GROUP_GAP) <= 0;
    }
}
