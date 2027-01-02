package app.unichat.service;

import app.unichat.api.WindowEnd;
import app.unichat.support.ErrLines;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The core says why each window went ({@link WindowEnds}): on Windows the window's program was gone with the core
 * running and nothing in the log said whether the person closed it or it died.
 */
final class WindowEndsTest {
    @TempDir Path dir;

    private final List<String> said = new CopyOnWriteArrayList<>();
    private final WindowEnds ends = new WindowEnds(said::add);

    /** Each reason a window tells is the one said as it goes, in the log's fixed words. */
    @Test
    void eachReasonToldIsTheOneSaid() {
        List<String> meant = new java.util.ArrayList<>();
        for (WindowEnd why : WindowEnd.values()) {
            ends.told("java", why);
            ends.gone("java", true);
            meant.add("The Java window went: " + why.why() + ".");
        }
        assertEquals(meant, said);
    }

    /** The Java window gone without a word crashed or was killed: said so, so the log tells it from a close. */
    @Test
    void aWindowHereGoneWithoutAWordIsSaidToHaveDied() {
        ends.gone("java", true);
        assertEquals(List.of("The Java window went " + WindowEnds.UNSAID_HERE + "."), said);
    }

    /** A page never says why it goes: closed, reloaded or cut off, and only its kind is named, never its id. */
    @Test
    void aPageGoneIsSaidAsAPageWithoutItsId() {
        ends.gone("tab-7f3a", false);
        assertEquals(List.of("A web window went " + WindowEnds.UNSAID_PAGE + "."), said);
        assertTrue(said.getFirst().indexOf("7f3a") < 0, "the page's id is never in the log");
    }

    /** The first reason told stays: the core asking the window to quit isn't undone by what the window says after. */
    @Test
    void theFirstReasonToldStays() {
        ends.told("java", WindowEnd.CORE_QUIT);
        ends.told("java", WindowEnd.SYSTEM);
        ends.gone("java", true);
        assertEquals(List.of("The Java window went: " + WindowEnd.CORE_QUIT.why() + "."), said);
    }

    /** A reason is the window's one going: the next time it goes with nothing told, nothing is left of the last. */
    @Test
    void aReasonIsForgottenOnceSaid() {
        ends.told("java", WindowEnd.CLOSED);
        ends.gone("java", true);
        ends.gone("java", true);
        assertEquals("The Java window went " + WindowEnds.UNSAID_HERE + ".", said.getLast());
    }

    /** The core ending lets its windows go: one that said nothing goes because of it, one that said keeps its reason. */
    @Test
    void theCoreEndingIsTheReasonOfTheWindowsThatSaidNothing() {
        ends.told("java", WindowEnd.QUIT);
        ends.coreEnds();
        ends.gone("java", true);
        ends.gone("tab", false);
        assertEquals(List.of("The Java window went: " + WindowEnd.QUIT.why() + ".",
                "A web window went: " + WindowEnd.CORE_GONE.why() + "."), said);
    }

    /** Reasons told by windows that never go are kept only as many as the places: never for good. */
    @Test
    void reasonsOfWindowsThatNeverGoAreBounded() {
        for (int i = 0; i <= WindowStates.PLACES_KEPT; i++) ends.told("w" + i, WindowEnd.CLOSED);
        ends.gone("w0", false);
        assertEquals("A web window went " + WindowEnds.UNSAID_PAGE + ".", said.getLast(), "the oldest was let go");
        ends.gone("w1", false);
        assertEquals("A web window went: " + WindowEnd.CLOSED.why() + ".", said.getLast());
    }

    /** What a window tells its state reaches the core's log as it goes (the wire's end calls {@code gone}). */
    @Test
    void aWindowsStateTellsTheCoresLog() throws Exception {
        WindowStates states = new WindowStates(dir.resolve("windows.json"));
        try (ErrLines err = new ErrLines()) {
            states.of(JavaWindowOpener.ID).ending(WindowEnd.CLOSED);
            states.gone(JavaWindowOpener.ID);
            assertEquals("The Java window went: " + WindowEnd.CLOSED.why() + ".", err.awaitLine("The Java window went"));
        } finally {
            states.flush();
        }
    }

    /** The core ending (its shutdown hook) is said for the windows it lets go. */
    @Test
    void theCoreEndingIsSaidThroughTheStates() throws Exception {
        WindowStates states = new WindowStates(dir.resolve("windows.json"));
        try (ErrLines err = new ErrLines()) {
            states.coreEnds();
            states.gone(JavaWindowOpener.ID);
            assertEquals("The Java window went: " + WindowEnd.CORE_GONE.why() + ".", err.awaitLine("The Java window went"));
        } finally {
            states.flush();
        }
    }

    /** Another program using the owner's link (a window being ported) is never called the Java window. */
    @Test
    void anotherWindowOnThisComputerIsNamedByItsKind() {
        ends.gone("slint", true);
        assertEquals(List.of("A window on this computer went " + WindowEnds.UNSAID_HERE + "."), said);
    }
}
