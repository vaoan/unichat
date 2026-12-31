package app.unichat.ui.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A picture seen once has its shape from the start the next time the app runs: its row doesn't grow and move the chat. */
class PictureShapesTest {
    @Test
    void aShapeSeenOnceIsKnownAfterARestart(@TempDir Path dir) {
        Path file = dir.resolve("picture-shapes.tsv");
        PictureShapes first = new PictureShapes(file);
        assertEquals(16.0 / 9, first.shape("mxc://s/reel", 16.0 / 9), 1e-9, "never seen: the default");
        first.remember("mxc://s/reel", 9.0 / 16);
        first.remember("mxc://s/bad", Double.NaN);
        first.flush();
        PictureShapes again = new PictureShapes(file);
        assertEquals(9.0 / 16, again.shape("mxc://s/reel", 16.0 / 9), 1e-9);
        assertEquals(1.5, again.shape("mxc://s/bad", 1.5), 1e-9, "a shape that isn't one isn't kept");
    }

    /**
     * The pictures' shapes are read where the window starts, told the folder: the first picture drawn asked the core
     * where its cache was, and a core slow to answer held the window there (2026-12-30).
     */
    @Test
    void theShapesAreKeptWhereTheWindowSaysAndDrawingAsksTheCoreNothing(@TempDir Path dir) {
        app.unichat.api.Preferences before = app.unichat.api.Core.preferences();
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        app.unichat.api.Preferences memory = new app.unichat.api.MemoryPreferences();
        app.unichat.api.Core.use((app.unichat.api.Preferences) java.lang.reflect.Proxy.newProxyInstance(
                app.unichat.api.Preferences.class.getClassLoader(), new Class<?>[] {app.unichat.api.Preferences.class}, (p, m, a) -> {
                    asked.incrementAndGet();
                    return m.invoke(memory, a);
                }));
        try {
            PictureShapes.forget();
            PictureShapes.get().remember("mxc://s/a", 2);
            assertEquals(2, PictureShapes.get().shape("mxc://s/a", -1), 1e-9, "before the window said where: this run's");
            assertEquals(0, asked.get(), "drawing a picture asks the core nothing");
            PictureShapes kept = new PictureShapes(dir.resolve("picture-shapes.tsv")); // a run before
            kept.remember("mxc://s/b", 3);
            kept.flush();
            PictureShapes.keepIn(dir);
            assertEquals(3, PictureShapes.get().shape("mxc://s/b", -1), 1e-9, "told where: those kept");
            assertEquals(0, asked.get());
        } finally {
            PictureShapes.forget();
            app.unichat.api.Core.use(before);
        }
    }

    @Test
    void onlyTheNewestAreKept(@TempDir Path dir) {
        PictureShapes shapes = new PictureShapes(dir.resolve("s.tsv"));
        for (int i = 0; i <= PictureShapes.KEPT; i++) shapes.remember("mxc://s/" + i, 1 + i);
        assertEquals(-1, shapes.shape("mxc://s/0", -1), 1e-9, "the oldest went");
        assertEquals(1 + PictureShapes.KEPT, shapes.shape("mxc://s/" + PictureShapes.KEPT, -1), 1e-9);
        shapes.flush();
    }
}
