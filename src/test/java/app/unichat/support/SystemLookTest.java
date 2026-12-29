package app.unichat.support;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the computer says about how apps should look, asked once, and no when it can't be asked. */
class SystemLookTest {
    @AfterEach
    void real() { SystemLook.probe(cmd -> Processes.capture(cmd, 3).out()); }

    @Test
    void aProbeThatFailsSaysOff() {
        SystemLook.probe(cmd -> { throw new IOException("no such command"); });
        assertFalse(SystemLook.dark());
        assertFalse(SystemLook.highContrast());
        assertFalse(SystemLook.reducedMotion());
    }

    @Test
    void eachIsAskedOnceUntilAskedAgain() {
        List<List<String>> asked = new ArrayList<>();
        SystemLook.probe(cmd -> {
            asked.add(cmd);
            return SystemLookAnswers.yes(cmd);
        });
        assertTrue(SystemLook.highContrast());
        assertTrue(SystemLook.highContrast());
        assertEquals(1, asked.size(), "asked once");
        SystemLook.askAgain();
        assertTrue(SystemLook.highContrast());
        assertEquals(2, asked.size());
    }

    /** Each computer is asked in its own words, and its "yes" understood: Windows' registry, GNOME's gsettings. */
    @Test
    void windowsAndLinuxAreAskedInTheirOwnWords() {
        List<String> firsts = new ArrayList<>();
        SystemLook.probe(cmd -> {
            firsts.add(cmd.getFirst());
            return switch (cmd.getLast()) {
                case "AppsUseLightTheme" -> "    AppsUseLightTheme    REG_DWORD    0x0";
                case "Flags" -> "    Flags    REG_SZ    127";
                case "MinAnimate" -> "    MinAnimate    REG_SZ    0";
                case "color-scheme" -> "'prefer-dark'";
                case "enable-animations" -> "false";
                default -> "true";
            };
        });
        assertEquals(List.of(true, true, true), OsAs.on("Windows 11", SystemLookTest::all));
        assertEquals(List.of("reg", "reg", "reg"), firsts);
        firsts.clear();
        assertEquals(List.of(true, true, true), OsAs.on("Linux", SystemLookTest::all));
        assertEquals(List.of("gsettings", "gsettings", "gsettings"), firsts);
    }

    /** Windows' flags too big for a number: no high contrast, read as such (never an exception out of the parse). */
    @Test
    void flagsThatAreNoNumberSayNoHighContrast() {
        assertTrue(SystemLook.contrastOn("    Flags    REG_SZ    127"), "its first bit, on");
        assertFalse(SystemLook.contrastOn("    Flags    REG_SZ    126"), "its first bit, off");
        assertFalse(SystemLook.contrastOn("    Flags    REG_SZ    99999999999"));
        SystemLook.probe(cmd -> "    Flags    REG_SZ    99999999999");
        assertFalse(OsAs.on("Windows 11", () -> {
            SystemLook.askAgain();
            return SystemLook.highContrast();
        }));
    }

    @Test
    void anInterruptedQuestionSaysOffAndKeepsTheInterrupt() {
        SystemLook.probe(cmd -> { throw new InterruptedException(); });
        try {
            assertFalse(SystemLook.dark());
            assertTrue(Thread.interrupted(), "the interrupt kept (and cleared here)");
        } finally {
            var _ = Thread.interrupted();
        }
    }

    /** Dark, more contrast and less motion, asked again. */
    private static List<Boolean> all() {
        SystemLook.askAgain();
        return List.of(SystemLook.dark(), SystemLook.highContrast(), SystemLook.reducedMotion());
    }
}
