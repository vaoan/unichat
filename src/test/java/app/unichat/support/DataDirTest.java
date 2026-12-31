package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Where Unichat keeps its data on each system, and the override that wins over all. */
class DataDirTest {
    private static final String HOME = Path.of("home", "ana").toString();

    @Test
    void theOverrideWinsEverywhere() {
        assertEquals(Path.of("elsewhere"), DataDir.of("elsewhere", HOME, true, false, "roaming", "xdg"));
        assertEquals(Path.of("elsewhere"), DataDir.of("elsewhere", HOME, false, false, null, null));
    }

    @Test
    void windowsKeepsItInAppDataOrTheHomeWithout() {
        assertEquals(Path.of("roaming", "Unichat"), DataDir.of(null, HOME, true, false, "roaming", null));
        assertEquals(Path.of(HOME, "Unichat"), DataDir.of(null, HOME, true, false, null, null));
    }

    @Test
    void aMacKeepsItInApplicationSupport() {
        assertEquals(Path.of(HOME, "Library", "Application Support", "Unichat"), DataDir.of(null, HOME, false, true, null, "xdg"));
    }

    @Test
    void linuxKeepsItInItsConfigFolder() {
        assertEquals(Path.of("xdg", "unichat"), DataDir.of(null, HOME, false, false, null, "xdg"));
        assertEquals(Path.of(HOME + "/.config", "unichat"), DataDir.of(null, HOME, false, false, null, null));
    }

    @Test
    void theRealOneIsTheTestsOwnFolder() {
        assertEquals(Path.of(System.getProperty("unichat.dataDir")), DataDir.of(), "surefire sets it: never the real data");
    }
}
