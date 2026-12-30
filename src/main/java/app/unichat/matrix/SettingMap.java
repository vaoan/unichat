package app.unichat.matrix;

import app.unichat.settings.Settings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Map;
import java.util.TreeMap;

/**
 * A small map of texts by account key ({@code bridge/account}), kept in a machine-only setting ({@code cloud.…}: never
 * synced) so the next launch reads it back. Never a secret's value: hashes and times only.
 */
final class SettingMap {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String setting;

    /** @param setting the machine-only setting that holds it */
    SettingMap(String setting) {
        this.setting = setting;
    }

    synchronized @Nullable String get(String key) {
        return all().get(key);
    }

    synchronized void put(String key, String value) {
        Map<String, String> all = all();
        if (value.equals(all.put(key, value))) return;
        save(all);
    }

    synchronized void remove(String key) {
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
            out.clear(); // a setting that doesn't read holds nothing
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
