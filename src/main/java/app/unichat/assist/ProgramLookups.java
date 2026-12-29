package app.unichat.assist;

import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Where each AI program is, looked up at most once a {@link #FRESH} each: a program not found asked a login shell every
 * time, and the box's drawing asks which program writes (the window asks on the FX thread). On CI's Linux, without
 * either program, that was hundreds of shells a second, and the AI's UI tests took minutes. One found is looked up
 * again once its file is gone; one installed meanwhile is found within a minute.
 */
final class ProgramLookups {
    static final Duration FRESH = Duration.ofMinutes(1);

    private record Found(@Nullable Path path, long atMs) {}

    private final Map<AiEngine, Found> found = new ConcurrentHashMap<>();
    private final Function<AiEngine, @Nullable Path> look;
    private final LongSupplier clockMs;

    ProgramLookups(Function<AiEngine, @Nullable Path> look, LongSupplier clockMs) {
        this.look = look;
        this.clockMs = clockMs;
    }

    @Nullable Path find(AiEngine engine) {
        long now = clockMs.getAsLong();
        Found f = found.get(engine);
        if (f == null || now - f.atMs() >= FRESH.toMillis() || (f.path() != null && !Files.isExecutable(f.path()))) {
            f = new Found(look.apply(engine), now);
            found.put(engine, f);
        }
        return f.path();
    }
}
