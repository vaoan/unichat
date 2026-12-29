package app.unichat.assist;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Where the AI programs are is looked up at most once a minute, not on every question (each a login shell when not found). */
class ProgramLookupsTest {
    private final AtomicInteger looked = new AtomicInteger();
    private final AtomicLong now = new AtomicLong(1_000);
    private final AtomicReference<@Nullable Path> there = new AtomicReference<>();
    private final ProgramLookups lookups = new ProgramLookups(e -> {
        looked.incrementAndGet();
        return there.get();
    }, now::get);

    @Test
    void oneNotFoundIsLookedUpAgainOnlyAfterAMinute() {
        for (int i = 0; i < 100; i++) assertNull(lookups.find(AiEngine.CLAUDE));
        assertEquals(1, looked.get(), "a hundred draws, one lookup");
        now.addAndGet(ProgramLookups.FRESH.toMillis() - 1);
        assertNull(lookups.find(AiEngine.CLAUDE));
        assertEquals(1, looked.get());
        now.incrementAndGet();
        assertNull(lookups.find(AiEngine.CLAUDE));
        assertEquals(2, looked.get(), "installed meanwhile, it's found a minute later at most");
        assertNull(lookups.find(AiEngine.CODEX));
        assertEquals(3, looked.get(), "each program its own");
    }

    @Test
    void oneFoundIsLookedUpAgainOnceItsFileIsGone(@TempDir Path dir) throws Exception {
        Path claude = Files.createFile(dir.resolve("claude"));
        assertEquals(true, claude.toFile().setExecutable(true));
        there.set(claude);
        assertEquals(claude, lookups.find(AiEngine.CLAUDE));
        assertEquals(claude, lookups.find(AiEngine.CLAUDE));
        assertEquals(1, looked.get());
        Files.delete(claude);
        there.set(null);
        assertNull(lookups.find(AiEngine.CLAUDE), "uninstalled: not named as there");
        assertEquals(2, looked.get());
    }
}
