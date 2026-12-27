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
    /** The days last chosen on this computer ({@link Preferences#setDiscordArchiveDays} writes it). */
    static final String DAYS_HERE = "discord.guilds.archiveDaysHere";
    /** Days that came from elsewhere and since when they count here: "days:epochSecond". */
    static final String DAYS_FROM = "discord.guilds.archiveDaysFrom";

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

    /**
     * From when {@code days} count: chosen on this computer, from each server's own moment ({@link Instant#EPOCH}
     * here); come from another computer (or never chosen), from when this computer first counted with them, so a
     * shorter choice made elsewhere never makes servers due at once here.
     */
    Instant daysFrom(int days, Instant now) {
        if (Integer.toString(days).equals(store.getString(DAYS_HERE))) return Instant.EPOCH;
        String kept = store.getString(DAYS_FROM, "");
        int colon = kept.indexOf(':');
        if (colon > 0 && kept.substring(0, colon).equals(Integer.toString(days))) {
            try {
                return Instant.ofEpochSecond(Long.parseLong(kept.substring(colon + 1)));
            } catch (NumberFormatException | java.time.DateTimeException e) {
                System.err.println("Discord archive: when the days began can't be read; from now: " + e.getClass().getSimpleName());
            }
        }
        store.set(DAYS_FROM, days + ":" + now.getEpochSecond());
        return now;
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
