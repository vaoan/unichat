package app.unichat.matrix;

import app.unichat.api.Preferences;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * When each Discord server was archived (guild id → that moment), kept in this computer's settings so a restart never
 * starts its days again: {@code discord.guilds.archivedAt}, "id:epochSecond" entries joined by commas (a machine key:
 * the bridge it's about is this computer's). Not thread-safe: its one user holds its own lock.
 */
final class ArchiveMoments {
    static final String KEY = "discord.guilds.archivedAt";

    private final Preferences store;

    ArchiveMoments(Preferences store) {
        this.store = store;
    }

    /** Every server's moment, as kept; an entry that can't be read is left out (and dropped on the next write). */
    Map<String, Instant> read() {
        Map<String, Instant> out = new LinkedHashMap<>();
        for (String entry : store.getString(KEY, "").split(",")) {
            int colon = entry.indexOf(':');
            if (colon <= 0) continue;
            String guild = entry.substring(0, colon).strip();
            if (!BridgeProtocol.guildId(guild)) continue;
            try {
                out.put(guild, Instant.ofEpochSecond(Long.parseLong(entry.substring(colon + 1).strip())));
            } catch (NumberFormatException | java.time.DateTimeException e) {
                System.err.println("Discord archive: a moment that can't be read is dropped: " + e.getClass().getSimpleName());
            }
        }
        return out;
    }

    void write(Map<String, Instant> moments) {
        StringBuilder b = new StringBuilder();
        moments.forEach((guild, at) -> {
            if (!b.isEmpty()) b.append(',');
            b.append(guild).append(':').append(at.getEpochSecond());
        });
        store.set(KEY, b.isEmpty() ? null : b.toString());
    }
}
