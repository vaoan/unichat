package app.unichat.cloud;

import app.unichat.settings.Settings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;

/**
 * The settings as entries of the settings part ({@link EntriesPart}): every portable one but what changes as the person
 * moves around the window ({@link Bundle#travels}). Never a {@code cloud.} key, the two switches of Ajustes → Nube
 * included: each computer says itself whether it uploads what chats save and whether it takes the account's settings
 * (the account is anyone's to write: one that could turn either on could take this computer's media or settings, and
 * the off switch would no longer keep it out), and its login and vault never travel.
 */
final class SettingsEntries {
    private SettingsEntries() {}

    static final String TAG = "s";

    /** The family, telling {@code adopted} after anything came in (whatever shows the settings applies them). */
    static EntryFamily family(Runnable adopted) {
        // A key that stays on each computer is never a removal: one that became so (a disk budget) never goes as removed.
        return new EntryFamily(TAG, SettingsEntries::here, SettingsEntries::travels, changes -> {
            Map<String, @Nullable String> values = new TreeMap<>();
            changes.forEach((k, v) -> { if (travels(k)) values.put(k, v == null ? null : v.asText()); });
            boolean any = Settings.get().adoptEntries(values);
            if (any) adopted.run();
            return any;
        });
    }

    /** Whether a key of the account's may be taken in here (a key of this computer's, put in through the account, never is). */
    private static boolean travels(String key) {
        return Bundle.travels(key) && !Settings.staysHere(key);
    }

    private static Map<String, JsonNode> here() {
        Map<String, JsonNode> out = new TreeMap<>();
        Settings.get().portable().forEach((k, v) -> { if (Bundle.travels(k)) out.put(k, TextNode.valueOf(v)); });
        return out;
    }

    /** The entries of a file of before's settings, under their keys in the part. */
    static Map<String, JsonNode> of(Map<String, String> settings) {
        Map<String, JsonNode> out = new TreeMap<>();
        settings.forEach((k, v) -> { if (travels(k)) out.put(Stamps.key(TAG, k), TextNode.valueOf(v)); });
        return out;
    }

    /** The merge's settings as a file of before holds them. */
    static Map<String, String> settings(Map<String, JsonNode> live) {
        Map<String, String> out = new TreeMap<>();
        Stamps.own(live, TAG).forEach((k, v) -> out.put(k, v.asText()));
        return out;
    }
}
