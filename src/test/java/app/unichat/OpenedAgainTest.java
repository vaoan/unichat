package app.unichat;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Unichat opened again on a program's folder ({@link UnichatApp#openedAgain}): what comes, and who is brought forward. */
class OpenedAgainTest {
    private final List<String> did = new CopyOnWriteArrayList<>();

    /** One program: the tray here brings the window and has this program brought to the front, as its click does. */
    @Test
    void withTheTrayHereItBringsTheWindowAsTheTraysClickDoes() {
        UnichatApp.openedAgain(target -> did.add("tray " + target), target -> did.add("window " + target)).run();
        assertEquals(List.of("tray "), did);
    }

    /** A window alone: it just comes (its core brings it forward when the core is the one opened again). */
    @Test
    void aWindowAloneJustComes() {
        UnichatApp.openedAgain(null, target -> did.add("window " + target)).run();
        assertEquals(List.of("window "), did);
    }
}
