package app.unichat.ui;

import javafx.application.Platform;

import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Asks the core off the UI thread and draws what it says on it: what a drawing needs that its rows don't bring is fetched
 * so, with a placeholder meanwhile, and the window never waits on the core (a slow core froze it for a minute,
 * 2026-12-30). Counted in {@link Redraws#PENDING} until it's drawn, so tests wait for it.
 */
public final class FxAsk {
    private FxAsk() {}

    /**
     * {@code ask} run on a thread of its own, then {@code draw} given its answer on the UI thread, or {@code failed} what
     * it threw (a call the core didn't answer in time). Any thread.
     */
    public static <T> void then(Supplier<T> ask, Consumer<T> draw, Consumer<RuntimeException> failed) {
        Redraws.ask();
        Thread.ofVirtual().name("fx-ask").start(() -> {
            Runnable[] then = {() -> { }}; // an Error thrown: nothing drawn, the redraw ended all the same
            try {
                T answer = ask.get();
                then[0] = () -> draw.accept(answer);
            } catch (RuntimeException e) {
                then[0] = () -> failed.accept(e);
            } finally {
                Runnable drawn = then[0];
                Platform.runLater(() -> {
                    try {
                        drawn.run();
                    } finally {
                        Redraws.done();
                    }
                });
            }
        });
    }
}
