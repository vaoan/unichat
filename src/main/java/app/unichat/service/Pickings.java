package app.unichat.service;

import app.unichat.api.Timeline.PickEnd;
import app.unichat.api.Timeline.PickFor;
import app.unichat.api.Timeline.Picking;
import app.unichat.model.Message;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

/**
 * Picking several messages in each window's chat, as the core decides it ({@link app.unichat.api.Timeline#picking}): one
 * by one, Shift picking those in between, or a stretch between two ends ({@link PickRange}) for a capture; what counts
 * (still in the chat and fit for it), the count and the button said, and a capture too long refused. A window draws it
 * and tells what the person clicked; which messages are fit for it is given by the timeline ({@code pickable}).
 */
final class Pickings {
    /** One window's picking: in which chat, for what, what's picked one by one or the stretch, and the last one clicked. */
    private static final class State {
        final String chatId;
        final PickFor purpose;
        final Set<String> picked = new LinkedHashSet<>();
        final PickRange range = new PickRange();
        @Nullable String last;

        State(String chatId, PickFor purpose) {
            this.chatId = chatId;
            this.purpose = purpose;
        }
    }

    private final Map<String, State> byWindow = new ConcurrentHashMap<>();

    /** {@code window} starts picking in {@code chatId} for {@code purpose}, with {@code first} picked. */
    Picking start(String window, String chatId, PickFor purpose, String first, List<Message> chat, Predicate<Message> pickable, ZoneId zone) {
        State s = new State(chatId, purpose);
        byWindow.put(window, s);
        return click(window, chatId, first, false, chat, pickable, zone);
    }

    /** A pick of {@code id} in {@code window}'s chat; {@code extend}: those in between too. */
    Picking click(String window, String chatId, String id, boolean extend, List<Message> chat, Predicate<Message> pickable, ZoneId zone) {
        State s = of(window, chatId);
        if (s == null) return Picking.OFF;
        synchronized (s) {
            Message m = find(chat, id);
            if (m != null && pickable.test(m)) pick(s, m, extend, chat, pickable);
        }
        return view(window, chatId, chat, pickable, zone);
    }

    private static void pick(State s, Message m, boolean extend, List<Message> chat, Predicate<Message> pickable) {
        List<String> ids = chat.stream().map(Message::id).toList();
        if (s.purpose == PickFor.CAPTURE) {
            s.range.click(m.id(), ids); // a stretch: the click moves an end (or puts one back), never leaves one out
        } else {
            String last = s.last;
            int from = last == null ? -1 : ids.indexOf(last);
            int to = ids.indexOf(m.id());
            if (extend && from >= 0 && to >= 0) {
                for (int i = Math.min(from, to); i <= Math.max(from, to); i++) if (pickable.test(chat.get(i))) s.picked.add(ids.get(i));
            } else if (!s.picked.remove(m.id())) {
                s.picked.add(m.id());
            }
        }
        s.last = m.id();
    }

    /** Takes the stretch's start (or end) away in {@code window}'s chat. */
    Picking removeEnd(String window, String chatId, boolean start, List<Message> chat, Predicate<Message> pickable, ZoneId zone) {
        State s = of(window, chatId);
        if (s == null) return Picking.OFF;
        synchronized (s) {
            if (start) s.range.removeStart();
            else s.range.removeEnd();
        }
        return view(window, chatId, chat, pickable, zone);
    }

    void end(String window, String chatId) {
        byWindow.computeIfPresent(window, (w, s) -> s.chatId.equals(chatId) ? null : s);
    }

    /** {@code window} went: its picking with it. */
    void gone(String window) { byWindow.remove(window); }

    /** What {@code window} is picking for in {@code chatId}; null for nothing. */
    @Nullable PickFor purpose(String window, String chatId) {
        State s = of(window, chatId);
        return s == null ? null : s.purpose;
    }

    private @Nullable State of(String window, String chatId) {
        State s = byWindow.get(window);
        return s != null && s.chatId.equals(chatId) ? s : null;
    }

    /** What {@code window} picks in {@code chatId} now, of {@code chat} as it is (a message deleted meanwhile no longer counts). */
    Picking view(String window, String chatId, List<Message> chat, Predicate<Message> pickable, ZoneId zone) {
        State s = of(window, chatId);
        if (s == null) return Picking.OFF;
        synchronized (s) {
            boolean range = s.purpose == PickFor.CAPTURE;
            List<String> ids = chat.stream().map(Message::id).toList();
            Set<String> in = range ? Set.copyOf(s.range.of(ids)) : s.picked;
            List<String> picked = chat.stream().filter(m -> in.contains(m.id()) && pickable.test(m)).map(Message::id).toList();
            int n = picked.size();
            Message start = range ? find(chat, s.range.start()) : null;
            Message end = range ? find(chat, s.range.end()) : null;
            List<PickEnd> ends = new ArrayList<>();
            if (start != null) ends.add(end(true, start, zone));
            if (end != null) ends.add(end(false, end, zone));
            String refusal = range && n > app.unichat.api.Timeline.MAX_CAPTURE ? I18n.t("capture.tooLong", app.unichat.api.Timeline.MAX_CAPTURE) : "";
            return new Picking(true, s.purpose, picked, start == null ? null : start.id(), end == null ? null : end.id(), List.copyOf(ends),
                    I18n.n(range ? "select.rangeCount" : "select.count", n), I18n.t(goKey(s.purpose)), n > 0, refusal);
        }
    }

    private static @Nullable Message find(List<Message> chat, @Nullable String id) {
        if (id == null) return null;
        for (Message m : chat) if (m.id().equals(id)) return m;
        return null;
    }

    /** "Desde: Ana, 10:02" or "Hasta: …", and its ✕'s name. */
    private static PickEnd end(boolean start, Message m, ZoneId zone) {
        String said = I18n.t(start ? "select.rangeFrom" : "select.rangeTo", m.senderName(), Formats.time(m.timestamp(), zone));
        return new PickEnd(start, said, I18n.t("select.rangeRemove", said));
    }

    private static String goKey(PickFor purpose) {
        return switch (purpose) {
            case FORWARD -> "select.forward";
            case DELETE -> "select.delete";
            case CAPTURE -> "select.capture";
        };
    }
}
