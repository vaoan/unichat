package app.unichat.api;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The person's preferences over any store of keys ({@link Preferences}): here one in memory, as a window without the core has. */
class MemoryPreferencesTest {
    private final Preferences p = new MemoryPreferences(Path.of("datos"));

    @Test
    void aValueSetIsReadAndTold() {
        List<String> told = new ArrayList<>();
        p.addListener(told::add);
        p.set("ui.accent", "#112233");
        assertEquals("#112233", p.accent());
        assertEquals("#112233", p.getString("ui.accent", "x"));
        p.clear("ui.accent");
        assertNull(p.getString("ui.accent"));
        assertEquals(List.of("ui.accent", "ui.accent"), told);
        p.removeListener(told::add); // another reference: the listener stays
        p.clear("ui.accent"); // nothing there: nothing told
        assertEquals(2, told.size());
    }

    @Test
    void theTypedOnesKeepTheirDefaultsAndLimits() {
        assertEquals(Preferences.Theme.SYSTEM, p.theme());
        assertTrue(p.sendOnEnter());
        assertEquals(1.0, p.fontScale());
        p.setFontScale(9);
        assertEquals(Preferences.MAX_FONT_SCALE, p.fontScale());
        p.set("logs.retentionDays", "0");
        assertEquals(1, p.logRetentionDays(), "never under its least");
        p.set("logs.retentionDays", "abc");
        assertEquals(7, p.logRetentionDays(), "unreadable: the default");
        p.setBool("privacy.readReceipts", false);
        assertEquals(Preferences.ReadReceipts.NEVER, p.readReceipts(), "the old switch still read");
        p.set("ui.theme", "PURPLE");
        assertEquals(Preferences.Theme.SYSTEM, p.theme(), "an unknown one: the default");
        p.setAccountAlias("a", "  Trabajo ");
        assertEquals("Trabajo", p.accountAlias("a"));
        p.setAccountAlias("a", " ");
        assertNull(p.accountAlias("a"));
        assertFalse(p.localServer());
    }

    @Test
    void itsFoldersAreUnderItsOwn() {
        assertEquals(Path.of("datos"), p.dir());
        assertEquals(Path.of("datos", "cache"), p.cacheDir());
        p.flush();
    }

    @Test
    void everyPreferenceSetIsTheOneRead() throws Exception {
        int pairs = 0;
        for (java.lang.reflect.Method set : Preferences.class.getMethods()) {
            if (!set.getName().startsWith("set") || set.getParameterCount() != 1 || set.getName().equals("set")) continue;
            String name = Character.toLowerCase(set.getName().charAt(3)) + set.getName().substring(4);
            java.lang.reflect.Method get = Preferences.class.getMethod(name);
            Class<?> type = set.getParameterTypes()[0];
            Object[] values = type == boolean.class ? new Object[] {true, false}
                    : type == int.class && name.equals("discordArchiveDays") ? new Object[] {14, 30} // only the days offered
                    : type == int.class ? new Object[] {142, 143} // above every one's least
                    : type == double.class ? new Object[] {1.2, 1.3}
                    : type == String.class ? new Object[] {"es", "en"}
                    : type.getEnumConstants();
            for (Object v : values) {
                set.invoke(p, v);
                assertEquals(v, get.invoke(p), name);
            }
            pairs++;
        }
        assertTrue(pairs > 30, "the window's preferences: " + pairs);
    }

    @Test
    void theAppsSessionIsReadButNotWritten() {
        assertNull(p.backend());
        assertNull(p.homeserver());
        p.set("session.backend", "demo");
        p.set("matrix.homeserver", "https://matrix.example");
        assertEquals("demo", p.backend());
        assertEquals("https://matrix.example", p.homeserver());
        assertFalse(p.favoritesRebuilt());
    }
}
