package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import app.unichat.ui.LetGo;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What a window's tabs hear of its {@link Picks}: the role keeps one listener a window, so this one hears it and tells
 * each tab (the Emojis, Stickers, GIFs and Favoritos tabs, the suggestions), on the FX thread, until the window lets
 * its picks go ({@link #forget}).
 */
public final class PickNews {
    /** A window's picks and its tabs. */
    private record Heard(Picks picks, List<Runnable> tabs) {}

    /** Each window's, found by identity (a proxy's equals is the core's). Guarded by itself. */
    private static final List<Heard> HEARD = new ArrayList<>();

    private PickNews() {}

    /** {@code r} runs on the FX thread each time {@code picks} changes, until {@link #forget}. */
    static void listen(Picks picks, Runnable r) {
        List<Runnable> all;
        boolean first;
        synchronized (HEARD) {
            int at = at(picks);
            first = at < 0;
            if (first) HEARD.add(new Heard(picks, new CopyOnWriteArrayList<>()));
            all = HEARD.get(first ? HEARD.size() - 1 : at).tabs();
        }
        all.add(r);
        if (first) picks.onChanged(() -> Platform.runLater(() -> all.forEach(Runnable::run)));
    }

    /** The window went: its tabs hear nothing more, and none of them is kept from here (the core may be gone too). */
    public static void forget(Picks picks) {
        Heard h;
        synchronized (HEARD) {
            int at = at(picks);
            if (at < 0) return;
            h = HEARD.remove(at); // by its place: a record's equals would ask the picks, a proxy over the wire
        }
        h.tabs().clear();
        LetGo.quietly("The picks", () -> picks.onChanged(null));
    }

    /** Where {@code picks}' entry is, the very one; -1 for none (the caller holds the lock). */
    private static int at(Picks picks) {
        for (int i = 0; i < HEARD.size(); i++) if (HEARD.get(i).picks() == picks) return i;
        return -1;
    }

    /** How many windows' picks are heard now (tests: a view let go leaves none). */
    public static int heard() {
        synchronized (HEARD) {
            return HEARD.size();
        }
    }
}
