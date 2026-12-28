package app.unichat.api;

import app.unichat.model.Gif;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Searching GIFs with the providers the person turned on (only the search text goes to them), and fetching one. */
@CoreOnly
public interface GifSearching {
    /** No provider: until the app sets the real one, and in tests. */
    GifSearching NONE = new GifSearching() {
        @Override public List<GifProviderInfo> providers() { return List.of(); }
        @Override public int active() { return 0; }
        @Override public List<Gif> search(String query, int limit) { return List.of(); }
        @Override public List<Gif> trending(int limit) { return List.of(); }
        @Override public Path download(String url, String ext) throws IOException { throw new IOException("no GIF provider"); }
    };

    /** Every provider Unichat knows, on or off. */
    List<GifProviderInfo> providers();

    /** How many are on now. */
    int active();

    /** Blocking: off the UI thread. */
    List<Gif> search(String query, int limit);

    /** Blocking: off the UI thread. */
    List<Gif> trending(int limit);

    /** The provider's file in the cache, to send; blocking. */
    Path download(String url, String ext) throws IOException, InterruptedException;
}
