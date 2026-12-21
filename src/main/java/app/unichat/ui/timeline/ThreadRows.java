package app.unichat.ui.timeline;

import app.unichat.model.KeptLine;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Turns a chat's messages into display rows: day separators plus messages annotated with their
 * position in a sender group (consecutive messages from one sender within 5 minutes share one
 * name label and have tighter corners). Pure logic, unit-tested.
 */
public final class ThreadRows {
    private ThreadRows() {}

    static final Duration GROUP_GAP = Duration.ofMinutes(5);

    public sealed interface Row permits DayRow, MessageRow, KeptHeaderRow, KeptRow {}

    public record DayRow(Instant day) implements Row {}

    /** {@code first}/{@code last}: position in the sender group; {@code revision}: another value means drawing it again. */
    public record MessageRow(Message message, boolean first, boolean last, int revision) implements Row {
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
     * Above the kept texts ({@link KeptRow}): how many, and the machine they all came from ({@code texts/<machine>/}); null
     * when they came from several, or from this computer.
     */
    public record KeptHeaderRow(int count, @Nullable String computer) implements Row {}

    /**
     * An older text one of the person's computers kept, shown above the chat at its start: never a {@link MessageRow}, so
     * menus, replies, forwarding, capture, reactions and unread counts never see it. {@code first}/{@code last} as a message's.
     */
    public record KeptRow(KeptLine line, boolean first, boolean last) implements Row {}

    public static List<Row> build(List<Message> messages, ZoneId zone) {
        return build(messages, List.of(), true, zone);
    }

    /**
     * {@code kept}: older texts the person's computers kept (oldest first), shown above the messages under their header
     * only once the chat here has nothing older to load ({@code hasOlder} false): before that, loading goes first and
     * what it brings would show twice.
     */
    public static List<Row> build(List<Message> messages, List<KeptLine> kept, boolean hasOlder, ZoneId zone) {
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
        for (Message m : messages) byId.put(m.id(), m);
        LocalDate lastDay = null;
        for (int i = 0; i < messages.size(); i++) {
            Message m = messages.get(i);
            LocalDate day = m.timestamp().atZone(zone).toLocalDate();
            if (!day.equals(lastDay)) {
                rows.add(new DayRow(m.timestamp()));
                lastDay = day;
            }
            Message prev = i > 0 ? messages.get(i - 1) : null;
            Message next = i + 1 < messages.size() ? messages.get(i + 1) : null;
            // A reply shows a piece of the message it answers.
            String replyToId = m.replyToId();
            Message replied = replyToId == null ? null : byId.get(replyToId);
            int revision = 31 * m.revision() + (replied == null ? 0 : replied.revision());
            rows.add(new MessageRow(m, !sameGroup(prev, m, zone), !sameGroup(m, next, zone), revision));
        }
        return rows;
    }

    /**
     * Makes {@code current} equal to {@code next} touching only what differs. A list redraws every row on screen when all of it
     * is replaced, and in a busy chat that happened with each message.
     */
    static void update(List<Row> current, List<Row> next) {
        int from = 0;
        int shared = Math.min(current.size(), next.size());
        while (from < shared && current.get(from).equals(next.get(from))) from++;
        int oldEnd = current.size();
        int newEnd = next.size();
        while (oldEnd > from && newEnd > from && current.get(oldEnd - 1).equals(next.get(newEnd - 1))) {
            oldEnd--;
            newEnd--;
        }
        if (oldEnd == newEnd) {
            for (int i = from; i < oldEnd; i++) {
                if (!current.get(i).equals(next.get(i))) current.set(i, next.get(i));
            }
            return;
        }
        if (oldEnd > from) current.subList(from, oldEnd).clear();
        if (newEnd > from) current.addAll(from, next.subList(from, newEnd));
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
