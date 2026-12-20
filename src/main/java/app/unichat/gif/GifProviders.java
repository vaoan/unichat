package app.unichat.gif;

import java.nio.file.Path;

import java.io.IOException;

import app.unichat.settings.Settings;

import app.unichat.model.Gif;

import app.unichat.api.GifSearching;

import app.unichat.api.GifProviderInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/**
 * The GIF providers Unichat knows and which ones the user turned on (Ajustes → GIFs: {@code gif.<id>.enabled} and
 * {@code gif.<id>.key}). Adding a provider = one adapter + one line here.
 */
public final class GifProviders {
    private GifProviders() {}

    /** The providers as the window asks for them: the ones on are read from the settings at each search. */
    public static final GifSearching ROLE = new GifSearching() {
        @Override public List<GifProviderInfo> providers() {
            return known().stream().map(k -> new GifProviderInfo(k.id(), k.name(), k.keyUrl())).toList();
        }
        @Override public int active() { return on().size(); }
        @Override public List<Gif> search(String query, int limit) { return new GifSearch(on()).search(query, limit); }
        @Override public List<Gif> trending(int limit) { return new GifSearch(on()).trending(limit); }
        @Override public Path download(String url, String ext) throws IOException, InterruptedException {
            return GifFiles.download(url, ext, GifFiles.TIMEOUT);
        }
    };

    private static List<GifProvider> on() { return active(k -> Settings.get().getString(k)); }

    /** A provider as shown in Ajustes: where to get a free key. */
    public record Known(String id, String name, String keyUrl, Function<String, GifProvider> create) {}

    private static final List<Known> KNOWN = List.of(
            new Known("giphy", "Giphy", "https://developers.giphy.com/dashboard/", GiphyProvider::new),
            new Known("klipy", "Klipy", "https://partner.klipy.com/api-keys", KlipyProvider::new));

    public static List<Known> known() {
        return KNOWN;
    }

    /** Providers turned on that have a key; {@code setting} reads a settings value (null when unset). */
    public static List<GifProvider> active(Function<String, @Nullable String> setting) {
        List<GifProvider> out = new ArrayList<>();
        for (Known k : KNOWN) {
            String key = setting.apply("gif." + k.id() + ".key");
            if ("true".equals(setting.apply("gif." + k.id() + ".enabled")) && key != null && !key.isBlank()) {
                out.add(k.create().apply(key.strip()));
            }
        }
        return out;
    }
}
