package app.unichat.matrix;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiConsumer;

/**
 * A whole /sync on disk, read as it streams: one room's tree at a time, never the account's (85 MB of JSON was a tree
 * of most of a 1 GB heap, 2026-12-22). Each section is a pass over the file, which stays open from the first pass to
 * the last, so a snapshot replaced meanwhile is never half read. Not interruptible ({@link RandomAccessFile}, not a
 * channel): a wake-up mid-replay would close a channel under it.
 */
final class SyncFile implements SyncParts {
    private final RandomAccessFile file;
    private final @Nullable Path deleteOnClose;
    private @Nullable String nextBatch;
    private JsonNode accountData = MissingNode.getInstance();

    /** Rooms the file holds blanked, as they came ({@link #key}): what the model takes in for them. */
    private final java.util.Map<String, byte[]> asTheyCame;

    private SyncFile(RandomAccessFile file, @Nullable Path deleteOnClose, java.util.Map<String, byte[]> asTheyCame) {
        this.file = file;
        this.deleteOnClose = deleteOnClose;
        this.asTheyCame = asTheyCame;
    }

    /** A room's key among those kept as they came: its section and id. */
    static String key(String section, String roomId) { return section + "/" + roomId; }

    /** The file read through once: its token and the account's data, and that it's whole JSON (a cut file throws here). */
    static SyncFile open(Path path) throws IOException { return open(path, false, java.util.Map.of()); }

    /**
     * The same for a download of ours, deleted once taken in ({@link #close}); the rooms in {@code asTheyCame} (blanked on
     * disk, {@link #key}) are read as they came.
     */
    static SyncFile download(Path path, java.util.Map<String, byte[]> asTheyCame) throws IOException { return open(path, true, asTheyCame); }

    private static SyncFile open(Path path, boolean delete, java.util.Map<String, byte[]> asTheyCame) throws IOException {
        SyncFile f = new SyncFile(new RandomAccessFile(path.toFile(), "r"), delete ? path : null, asTheyCame);
        try {
            f.readTop();
            return f;
        } catch (IOException | RuntimeException e) {
            f.close();
            throw e;
        }
    }

    private void readTop() throws IOException {
        try (JsonParser p = parser()) {
            if (p.nextToken() != JsonToken.START_OBJECT) return;
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String name = p.currentName();
                p.nextToken();
                // As the tree's path(): the last of a name counts.
                if ("next_batch".equals(name)) nextBatch = tree(p).asText(null);
                else if ("account_data".equals(name)) accountData = tree(p);
                else p.skipChildren(); // still read through: a cut or broken file fails here, before anything is shown
            }
        }
    }

    @Override public @Nullable String nextBatch() { return nextBatch; }

    @Override public Iterable<JsonNode> accountData() { return accountData.path("events"); }

    @Override
    public void rooms(String section, BiConsumer<String, JsonNode> each) {
        try (JsonParser p = parser()) {
            if (p.nextToken() != JsonToken.START_OBJECT) return;
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String name = p.currentName();
                if (p.nextToken() == JsonToken.START_OBJECT && "rooms".equals(name)) section(p, section, asTheyCame, each);
                else p.skipChildren();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Inside {@code rooms}: each room of {@code section}, a tree of its own, the rest skipped. */
    private static void section(JsonParser p, String section, java.util.Map<String, byte[]> asTheyCame,
                                BiConsumer<String, JsonNode> each) throws IOException {
        while (p.nextToken() == JsonToken.FIELD_NAME) {
            String name = p.currentName();
            if (p.nextToken() != JsonToken.START_OBJECT || !section.equals(name)) {
                p.skipChildren();
                continue;
            }
            while (p.nextToken() == JsonToken.FIELD_NAME) {
                String id = p.currentName();
                p.nextToken();
                JsonNode room = tree(p);
                byte[] came = asTheyCame.get(key(section, id));
                each.accept(id, came == null ? room : MatrixClient.JSON.readTree(came)); // one room's JSON. lesson-ok: whole-sync-tree
            }
        }
    }

    private static JsonNode tree(JsonParser p) throws IOException {
        JsonNode n = p.readValueAsTree();
        return n == null ? MissingNode.getInstance() : n;
    }

    /** A parser from the file's start, over the one open file. */
    private JsonParser parser() throws IOException {
        file.seek(0);
        return MatrixClient.JSON.createParser(new InputStream() {
            @Override public int read() throws IOException { return file.read(); }

            @Override public int read(byte[] b, int off, int len) throws IOException { return file.read(b, off, len); }
        });
    }

    @Override
    public void close() {
        try {
            file.close();
            if (deleteOnClose != null) Files.deleteIfExists(deleteOnClose);
        } catch (IOException e) {
            System.err.println("Could not let go of a sync on disk: " + e);
        }
    }
}
