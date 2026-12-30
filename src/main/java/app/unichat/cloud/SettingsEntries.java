package app.unichat.cloud;

import app.unichat.settings.Settings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * The settings as entries of the settings part ({@link EntriesPart}): every portable one but what changes as the person
 * moves around the window ({@link Bundle#travels}), and the cloud's own two switches ({@link #SWITCHES}: a choice the
 * person made, kept with this computer's other {@code cloud.} keys, whose login and vault never travel).
 */
final class SettingsEntries {
    private SettingsEntries() {}

    static final String TAG = "s";
    /** "Sync settings" and "Upload media": they travel even while the first is off, so turning it on again anywhere reaches every computer. */
    static final Set<String> SWITCHES = Set.of(CloudAccount.SETTINGS_SWITCH, CloudAccount.MEDIA_SWITCH);

    /** The family, telling {@code adopted} after anything came in (whatever shows the settings applies them). */
    static EntryFamily family(Runnable adopted) {
        return EntryFamily.whole(TAG, SettingsEntries::here, changes -> {
            Map<String, @Nullable String> values = new TreeMap<>();
            changes.forEach((k, v) -> { if (travels(k)) values.put(k, v == null ? null : v.asText()); });
            boolean any = Settings.get().adoptEntries(values, SWITCHES);
            if (any) adopted.run();
            return any;
        });
    }

    /** Whether a key of the account's may be taken in here (a key of this computer's, put in through the account, never is). */
    private static boolean travels(String key) {
        return SWITCHES.contains(key) || (Bundle.travels(key) && !Settings.staysHere(key));
    }

    private static Map<String, JsonNode> here() {
        Map<String, JsonNode> out = new TreeMap<>();
        Settings.get().portable().forEach((k, v) -> { if (Bundle.travels(k)) out.put(k, TextNode.valueOf(v)); });
        for (String k : SWITCHES) {
            String v = Settings.get().getString(k);
            if (v != null) out.put(k, TextNode.valueOf(v));
        }
        return out;
    }

    /** The entries of a file of before's settings, under their keys in the part. */
    static Map<String, JsonNode> of(Map<String, String> settings) {
        Map<String, JsonNode> out = new TreeMap<>();
        settings.forEach((k, v) -> { if (travels(k)) out.put(Stamps.key(TAG, k), TextNode.valueOf(v)); });
        return out;
    }

    /** Only the switches: what a round takes while "Sync settings" is off here and no vault carries everything. */
    static Predicate<String> switchesOnly() {
        Set<String> keys = Set.copyOf(SWITCHES.stream().map(k -> Stamps.key(TAG, k)).toList());
        return keys::contains;
    }
}
