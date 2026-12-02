package app.unichat.matrix;

import app.unichat.settings.Settings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;

/**
 * The vault's values a bridge refused, per account key ({@code bridge/account}) by their {@code valuesHash}, kept in a
 * machine-only setting so a launch never signs in again with them nor tells the person again; tried again only once they
 * change. Only hashes are kept, never a value.
 */
final class RefusedValues {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String setting;

    /** @param setting the machine-only setting that holds them ({@code cloud.…}: never synced) */
    RefusedValues(String setting) {
        this.setting = setting;
    }

    /** Whether {@code key}'s values with {@code hash} were refused (compared in constant time: a hash of secrets). */
    synchronized boolean refused(String key, String hash) {
        return same(all().get(key), hash);
    }

    /** Whether two values' hashes are one, compared in constant time (hashes of secrets). */
    static boolean same(@Nullable String a, String b) {
        return a != null && MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    synchronized void refuse(String key, String hash) {
        Map<String, String> all = all();
        if (same(all.put(key, hash), hash)) return;
        save(all);
    }

    synchronized void forget(String key) {
        Map<String, String> all = all();
        if (all.remove(key) != null) save(all);
    }

    private Map<String, String> all() {
        Map<String, String> out = new TreeMap<>();
        String json = Settings.get().getString(setting);
        if (json == null) return out;
        try {
            for (var e : JSON.readTree(json).properties()) {
                JsonNode v = e.getValue();
                if (v.isTextual()) out.put(e.getKey(), v.asText());
            }
        } catch (IOException | RuntimeException e) {
            out.clear(); // a setting that doesn't read refuses nothing: those values are tried once more
        }
        return out;
    }

    private void save(Map<String, String> all) {
        try {
            Settings.get().set(setting, all.isEmpty() ? null : JSON.writeValueAsString(all));
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
