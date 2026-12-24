package app.unichat.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * What must finish before the session signs out, whoever asks for it (any window, the core's settings): messages still
 * waiting to go are sent first, so signing out never loses one. Each piece of work is held weakly, gone with its owner.
 */
public final class SignOutWaits {
    /** Work that finishes on its own once asked. */
    @FunctionalInterface
    public interface Work {
        CompletableFuture<?> finish();
    }

    /** The longest signing out waits for all of it. */
    static final long MOST_SECONDS = 10;

    private static final Set<Work> WAITING = Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private SignOutWaits() {}

    /** {@code w} is asked to finish before each sign-out, while it lives. */
    public static void add(Work w) { WAITING.add(w); }

    /** Asks every piece of work to finish and waits for it, {@link #MOST_SECONDS} at most; what fails is only said. */
    public static void finishAll() {
        List<Work> all;
        synchronized (WAITING) {
            all = new ArrayList<>(WAITING);
        }
        List<CompletableFuture<?>> going = all.stream().<CompletableFuture<?>>map(Work::finish).toList();
        try {
            CompletableFuture.allOf(going.toArray(CompletableFuture[]::new)).get(MOST_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            System.err.println("Signing out: what was waiting didn't all finish: " + e);
        }
    }
}
