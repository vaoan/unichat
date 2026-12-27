package app.unichat.ui.timeline;

import java.util.List;

/** The rows on screen made the core's new ones touching only what differs. Pure, tested. */
final class RowUpdates {
    private RowUpdates() {}

    /**
     * Makes {@code current} equal to {@code next} touching only what differs. A list redraws every row on screen when all of it
     * is replaced, and in a busy chat that happened with each message.
     */
    static <T> void update(List<T> current, List<T> next) {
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
}
