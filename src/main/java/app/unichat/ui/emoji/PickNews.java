package app.unichat.ui.emoji;

import app.unichat.api.Picks;
import javafx.application.Platform;

import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * What a window's tabs hear of its {@link Picks}: the role keeps one listener a window, so this one hears it and tells
 * each tab (the Emojis, Stickers, GIFs and Favoritos tabs, the suggestions), on the FX thread.
 */
final class PickNews {
    private static final Map<Picks, List<Runnable>> HEARD = new WeakHashMap<>();

    private PickNews() {}

    /** {@code r} runs on the FX thread each time {@code picks} changes, while the window lives. */
    static void listen(Picks picks, Runnable r) {
        List<Runnable> all;
        boolean first;
        synchronized (HEARD) {
            first = !HEARD.containsKey(picks);
            all = HEARD.computeIfAbsent(picks, p -> new CopyOnWriteArrayList<>());
        }
        all.add(r);
        if (first) picks.onChanged(() -> Platform.runLater(() -> all.forEach(Runnable::run)));
    }
}
