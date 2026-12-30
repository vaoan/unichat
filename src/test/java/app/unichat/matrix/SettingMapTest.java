package app.unichat.matrix;

import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A small map kept in a machine-only setting, read back by the next launch. */
class SettingMapTest {
    private static final String KEY = "cloud.settingMap.test";

    @AfterEach
    void forget() {
        Settings.get().set(KEY, null);
    }

    @Test
    void whatIsPutIsReadBackByAnotherAndRemoved() {
        new SettingMap(KEY).put("a/1", "x");
        SettingMap later = new SettingMap(KEY);
        assertEquals("x", later.get("a/1"));
        later.remove("a/1");
        assertNull(new SettingMap(KEY).get("a/1"));
        assertNull(Settings.get().getString(KEY), "nothing left: the setting goes");
    }

    @Test
    void aSettingThatDoesntReadHoldsNothing() {
        Settings.get().set(KEY, "{not json");
        assertNull(new SettingMap(KEY).get("a/1"));
    }
}
