package app.unichat.api;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The days an archived Discord server keeps its rooms: 7 by default, one of the days offered, never outside 1 to 90. */
class DiscordArchiveDaysTest {
    private final Preferences p = new MemoryPreferences(Path.of("x"));

    @Test
    void sevenByDefault() {
        assertEquals(7, p.discordArchiveDays());
    }

    @Test
    void theDaysOfferedGoFromADayToThreeMonths() {
        assertEquals(List.of(1, 3, 7, 14, 30, 60, 90), Preferences.DISCORD_ARCHIVE_DAYS);
        for (int d : Preferences.DISCORD_ARCHIVE_DAYS) {
            p.setDiscordArchiveDays(d);
            assertEquals(d, p.discordArchiveDays());
        }
    }

    @Test
    void aNumberNotOfferedIsRefusedAndNothingChanges() {
        for (int bad : new int[] {0, -1, 2, 91, 365}) assertThrows(IllegalArgumentException.class, () -> p.setDiscordArchiveDays(bad));
        assertNull(p.getString("discord.archiveDays"));
    }

    @Test
    void aValueFromElsewhereIsBroughtWithinTheBounds() {
        p.set("discord.archiveDays", "0");
        assertEquals(1, p.discordArchiveDays());
        p.set("discord.archiveDays", "1000");
        assertEquals(90, p.discordArchiveDays());
        p.set("discord.archiveDays", "10");
        assertEquals(10, p.discordArchiveDays(), "a number between those offered still counts");
        p.set("discord.archiveDays", "week");
        assertEquals(7, p.discordArchiveDays());
    }
}
