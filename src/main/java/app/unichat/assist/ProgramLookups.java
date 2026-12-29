package app.unichat.assist;

import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Where each AI program is. A program not found asked a login shell every time, and the box's drawing asks which
 * program writes (the window asks on the FX thread): on CI's Linux, without either program, that was hundreds of
 * shells a second, and the AI's UI tests took minutes. Now each is looked up once while asked (one asker looks, the
 * others wait for its answer); after that the last answer is given at once, and one older than {@link #FRESH}, or
 * found where its file is gone, is looked up again on {@code background}: a program installed meanwhile is known within
 * a minute, one removed is never named.
 */
final class ProgramLookups {
    static final Duration FRESH = Duration.ofMinutes(1);

    private record Found(@Nullable Path path, long atMs) {}

    private final Map<AiEngine, Found> found = new ConcurrentHashMap<>();
    private final Map<AiEngine, Object> firstLooks = new ConcurrentHashMap<>();
    private final Set<AiEngine> lookingAgain = ConcurrentHashMap.newKeySet();
    private final Function<AiEngine, @Nullable Path> look;
    private final LongSupplier clockMs;
    private final Executor background;

    /** {@code clockMs} only moves forward (a wall clock set back would keep an old answer for as long). */
    ProgramLookups(Function<AiEngine, @Nullable Path> look, LongSupplier clockMs, Executor background) {
        this.look = look;
        this.clockMs = clockMs;
        this.background = background;
    }

    @Nullable Path find(AiEngine engine) {
        Found f = found.get(engine);
        if (f == null) return firstLook(engine);
        Path path = f.path();
        boolean gone = path != null && !Files.isExecutable(path);
        if (gone || clockMs.getAsLong() - f.atMs() >= FRESH.toMillis()) lookAgain(engine);
        return gone ? null : path;
    }

    /** The first answer, looked up by the first to ask while the others wait for it: there is none to give before. */
    private @Nullable Path firstLook(AiEngine engine) {
        synchronized (firstLooks.computeIfAbsent(engine, e -> new Object())) {
            Found f = found.get(engine);
            if (f == null) {
                f = lookedUp(engine);
                found.put(engine, f);
            }
            return f.path();
        }
    }

    /** Looked up again on {@code background}, once at a time: meanwhile the last answer stands. */
    private void lookAgain(AiEngine engine) {
        if (!lookingAgain.add(engine)) return;
        background.execute(() -> {
            try {
                found.put(engine, lookedUp(engine));
            } finally {
                lookingAgain.remove(engine);
            }
        });
    }

    private Found lookedUp(AiEngine engine) {
        return new Found(look.apply(engine), clockMs.getAsLong());
    }
}
