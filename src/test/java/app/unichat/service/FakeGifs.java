package app.unichat.service;

import app.unichat.api.GifProviderInfo;
import app.unichat.api.GifSearching;
import app.unichat.model.Gif;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** One GIF provider to show in Ajustes, searching nothing. */
public final class FakeGifs implements GifSearching {
    public static final GifProviderInfo KLIPY = new GifProviderInfo("klipy", "Klipy", "https://partner.klipy.com/api-keys");

    @Override public List<GifProviderInfo> providers() { return List.of(KLIPY); }
    @Override public int active() { return 0; }
    @Override public List<Gif> search(String query, int limit) { return List.of(); }
    @Override public List<Gif> trending(int limit) { return List.of(); }
    @Override public Path download(String url, String ext) throws IOException { throw new IOException("a test's"); }
}
