package app.unichat.ui.media;

import app.unichat.support.BackgroundWriter;
import app.unichat.support.BoundedMap;
import app.unichat.support.SafeFile;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * The shape (width / height) of each picture in messages' HTML once seen, kept across restarts in
 * {@code cache/picture-shapes.tsv}: its size isn't known before it loads, so its box started as 16:9 and grew when the
 * picture came, moving the chat, each time the app was opened again. The newest {@link #KEPT} only.
 */
public final class PictureShapes {
    static final int KEPT = 4000;
    private static @Nullable PictureShapes shared;
    /** Until the window says where they're kept: the shapes of this run only. */
    private static @Nullable PictureShapes unkept;

    private final @Nullable Path file;
    private final Map<String, Double> shapes = BoundedMap.byUse(KEPT);
    private final BackgroundWriter writer;

    PictureShapes(@Nullable Path file) {
        this.file = file;
        this.writer = new BackgroundWriter("picture-shapes", this, this::save);
        try {
            if (file != null && Files.isRegularFile(file)) {
                for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                    int tab = line.lastIndexOf('\t');
                    if (tab > 0) shapes.put(line.substring(0, tab), Double.parseDouble(line.substring(tab + 1)));
                }
            }
        } catch (IOException | NumberFormatException e) {
            System.err.println("Picture shapes not read (they're only a cache): " + e);
        }
    }

    /**
     * Kept in {@code cacheDir} from now on, read once: told where the window starts ({@code MainView}), never asked of
     * the core while a picture is drawn (a call there held the window while the core was slow, 2026-12-30).
     */
    public static synchronized void keepIn(Path cacheDir) {
        if (shared == null) shared = new PictureShapes(cacheDir.resolve("picture-shapes.tsv"));
    }

    /** The shapes known: those kept, or before the window said where, this run's own. Asks the core nothing. */
    public static synchronized PictureShapes get() {
        PictureShapes s = shared;
        if (s != null) return s;
        PictureShapes u = unkept;
        if (u == null) {
            u = new PictureShapes(null);
            unkept = u;
        }
        return u;
    }

    /** Forgotten, for a test: where they're kept is told again. */
    static synchronized void forget() {
        shared = null;
        unkept = null;
    }

    /** What {@code url}'s picture looked like last time, else {@code unknown}. */
    public synchronized double shape(String url, double unknown) {
        Double s = shapes.get(url);
        return s == null ? unknown : s;
    }

    /** {@code url}'s picture turned out {@code shape} wide per unit of height; saved in the background. */
    public void remember(String url, double shape) {
        if (!(shape > 0) || Double.isInfinite(shape)) return; // NOPMD: LogicInversion, !(x > 0) is also true for NaN
        synchronized (this) {
            Double was = shapes.put(url, shape);
            if (was != null && Math.abs(was - shape) < 1e-6) return;
        }
        writer.request();
    }

    void flush() {
        writer.flush();
    }

    private void save() {
        Path to = file;
        if (to == null) return; // this run's only
        StringBuilder out = new StringBuilder();
        synchronized (this) {
            shapes.forEach((url, s) -> out.append(url).append('\t').append(s).append('\n'));
        }
        try {
            SafeFile.replace(to, out.toString().getBytes(StandardCharsets.UTF_8), false);
        } catch (IOException e) {
            System.err.println("Picture shapes not saved (they're only a cache): " + e);
        }
    }
}
