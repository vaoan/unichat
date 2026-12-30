package app.unichat.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Map;

/** What a part merged per entry holds in the account, for tests to look at ({@link EntriesPart}). */
final class PartFiles {
    private PartFiles() {}

    /** The value that stands for {@code key} of {@code tag}'s family in {@code file}, or null (none, removed, or not such a file). */
    static @Nullable JsonNode value(byte @Nullable [] file, String tag, String key) throws IOException {
        Map<String, Stamp> entries = file == null ? null : EntriesPart.entriesOf(file);
        Stamp s = entries == null ? null : entries.get(Stamps.key(tag, key));
        return s == null ? null : s.value();
    }

    /** A setting as the settings part in {@code file} has it, or null. */
    static @Nullable String setting(byte @Nullable [] file, String key) throws IOException {
        JsonNode v = value(file, SettingsEntries.TAG, key);
        return v == null ? null : v.asText();
    }
}
