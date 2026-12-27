package app.unichat.ui;

import app.unichat.api.KeyBindings;
import javafx.scene.input.KeyCode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A JavaFX key named as the core names keys ({@code docs/PROTOCOL.md}), on a Mac and elsewhere. */
class ShortcutsTest {
    private static String mac(KeyCode c, String text, boolean cmd, boolean ctrl, boolean alt, boolean shift) {
        return Shortcuts.name(c, text, cmd, ctrl, cmd, alt, shift, true);
    }

    private static String pc(KeyCode c, String text, boolean ctrl, boolean win, boolean alt, boolean shift) {
        return Shortcuts.name(c, text, ctrl, ctrl, win, alt, shift, false);
    }

    @Test
    void aKeyEventIsNamedAsTheCoreNamesIt() {
        assertEquals("Shortcut+K", mac(KeyCode.K, "k", true, false, false, false));
        assertEquals("Shortcut+K", pc(KeyCode.K, "k", true, false, false, false), "Ctrl is the PC's shortcut, said once");
        assertEquals("Shortcut+Shift+U", mac(KeyCode.U, "U", true, false, false, true));
        assertEquals("Ctrl+Alt+U", mac(KeyCode.U, "", false, true, true, false), "a Mac's Ctrl is a key of its own");
        assertEquals("Meta+A", pc(KeyCode.A, "a", false, true, false, false), "the Windows key");
        assertEquals("Alt+Up", mac(KeyCode.UP, "", false, false, true, false));
        assertEquals("Shift+F6", pc(KeyCode.F6, "", false, false, false, true));
        assertEquals("Esc", mac(KeyCode.ESCAPE, "", false, false, false, false));
        assertEquals("Menu", pc(KeyCode.CONTEXT_MENU, "", false, false, false, false));
        assertEquals("Shortcut++", mac(KeyCode.ADD, "+", true, false, false, false));
        assertEquals("Shortcut+=", mac(KeyCode.EQUALS, "=", true, false, false, false));
        assertEquals("Shortcut+-", pc(KeyCode.SUBTRACT, "-", true, false, false, false));
        assertEquals("Shortcut+0", mac(KeyCode.NUMPAD0, "0", true, false, false, false), "a numpad digit is the digit");
        assertEquals("Shortcut+1", mac(KeyCode.DIGIT1, "1", true, false, false, false));
        assertEquals("Shortcut+,", mac(KeyCode.COMMA, ",", true, false, false, false));
        assertEquals("Shortcut+`", mac(KeyCode.BACK_QUOTE, "`", true, false, false, false));
        assertEquals("Shortcut+º", mac(KeyCode.UNDEFINED, "º", true, false, false, false), "a key with no name of its own: what it types");
        assertEquals("Shift+!", pc(KeyCode.UNDEFINED, "!", false, false, false, true));
        assertEquals("Alt+A", mac(KeyCode.A, "å", false, false, true, false), "a letter is its key, whatever it types");
        assertEquals("R", mac(KeyCode.R, "r", false, false, false, false));
        assertEquals("Shift+1", pc(KeyCode.DIGIT1, "!", false, false, false, true));
        assertEquals("Shortcut+L", Shortcuts.name(KeyCode.L, "", true, true, true, false, false, true), "⌘ and Ctrl both held, on a Mac: the shortcut's");
        assertEquals("Shortcut+L", Shortcuts.name(KeyCode.L, "", true, true, true, false, false, false), "and elsewhere");
        assertEquals("Caps Lock", mac(KeyCode.CAPS, "", false, false, false, false), "nothing typed: the key's own name");
    }

    @Test
    void aKeyIsAlsoNamedByTheSignOrDigitItTypes() {
        assertEquals("=", Shortcuts.typed("=", false, false, false, false), "Shift+0 on a Spanish keyboard");
        assertEquals("-", Shortcuts.typed("-", false, false, false, false), "the 6 key on a French one (review)");
        assertEquals("1", Shortcuts.typed("1", false, false, false, false), "Shift+1 on a French one (review)");
        assertEquals("Alt+<", Shortcuts.typed("<", false, false, true, true));
        assertEquals("@", Shortcuts.typed("@", true, false, true, false), "AltGr+2 on a Spanish Windows keyboard, sent as Ctrl+Alt (review)");
        assertEquals(">", Shortcuts.typed(">", true, false, true, false), "a layout's AltGr sign");
        org.junit.jupiter.api.Assertions.assertNull(Shortcuts.typed("@", true, false, true, true), "a Mac's ⌃⌥ is no AltGr");
        org.junit.jupiter.api.Assertions.assertNull(Shortcuts.typed("<", false, true, false, true), "⌘⇧, is never ⌘< (review)");
        org.junit.jupiter.api.Assertions.assertNull(Shortcuts.typed("<", true, false, false, false), "nor Ctrl+Shift+,");
        org.junit.jupiter.api.Assertions.assertNull(Shortcuts.typed("=", false, true, false, true),
                "⌘⇧0 on a Spanish keyboard is never ⌘=: the price of ⌘⇧, not being ⌘<; ⌘+ zooms (review)");
        org.junit.jupiter.api.Assertions.assertNull(Shortcuts.typed("E", false, false, false, false), "⇧E is never E");
        org.junit.jupiter.api.Assertions.assertNull(Shortcuts.typed("", false, false, false, false), "nothing typed");
    }

    @Test
    void aKeyAShiftedSignNamesIsFoundByWhatItTypes() {
        app.unichat.api.KeyState viewer = app.unichat.api.KeyState.of(app.unichat.api.KeyState.Zone.VIEWER);
        assertEquals(app.unichat.api.KeyAction.PICTURE_BIGGER, Shortcuts.action(new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "=", "=", KeyCode.DIGIT0, true, false, false, false), viewer), "= on a Spanish keyboard");
        assertEquals(app.unichat.api.KeyAction.PICTURE_BIGGER, Shortcuts.action(new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "+", "+", KeyCode.EQUALS, true, false, false, false), viewer), "+ on a US one");
        assertEquals(app.unichat.api.KeyAction.PICTURE_SMALLER, Shortcuts.action(new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "-", "-", KeyCode.DIGIT6, false, false, false, false), viewer), "- on a French one (review)");
        assertEquals(app.unichat.api.KeyAction.FIT, Shortcuts.action(new javafx.scene.input.KeyEvent(
                javafx.scene.input.KeyEvent.KEY_PRESSED, "0", "0", KeyCode.DIGIT0, true, false, false, false), viewer), "a French Shift+0 types 0");
        assertEquals(0.1, Shortcuts.action(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "1", "1", KeyCode.DIGIT1,
                true, false, false, false), app.unichat.api.KeyState.of(app.unichat.api.KeyState.Zone.VIDEO)).seekPart(), 1e-9, "and Shift+1 seeks");
        boolean mac = app.unichat.support.Os.mac();
        assertEquals(app.unichat.api.KeyAction.NONE, Shortcuts.action(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "<",
                "<", KeyCode.COMMA, true, !mac, false, mac), app.unichat.api.KeyState.of(app.unichat.api.KeyState.Zone.LIST)),
                "a US ⌘⇧, goes to no other window (review)");
    }

    @Test
    void whatTypesACharacterIsSaid() {
        org.junit.jupiter.api.Assertions.assertTrue(Shortcuts.types("ñ"));
        org.junit.jupiter.api.Assertions.assertFalse(Shortcuts.types(" "));
        org.junit.jupiter.api.Assertions.assertFalse(Shortcuts.types(""));
        org.junit.jupiter.api.Assertions.assertFalse(Shortcuts.types("\r"));
    }

    /** The core's keys, counting what a window asks of them. */
    private static class Counted implements app.unichat.api.Keys {
        final java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.concurrent.atomic.AtomicInteger bindings = new java.util.concurrent.atomic.AtomicInteger();
        final java.util.List<Runnable> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
        static final app.unichat.api.Keys REAL = app.unichat.service.KeyMap.ROLE;

        @Override public app.unichat.api.KeyAction action(String key, app.unichat.api.KeyState s) {
            asked.incrementAndGet();
            return REAL.action(key, s);
        }

        @Override public String keysOf(app.unichat.api.KeyAction a) { return REAL.keysOf(a); }

        @Override public String allKeysOf(app.unichat.api.KeyAction a) { return REAL.allKeysOf(a); }

        @Override public java.util.List<Row> table() { return REAL.table(); }

        @Override public String zoomKeys() { return REAL.zoomKeys(); }

        @Override public String sendsWithoutEnter() { return REAL.sendsWithoutEnter(); }

        @Override public KeyBindings bindings() {
            bindings.incrementAndGet();
            return REAL.bindings();
        }

        @Override public void addChangeListener(Runnable l) { listeners.add(l); }

        @Override public void removeChangeListener(Runnable l) { listeners.remove(l); }
    }

    private static javafx.scene.input.KeyEvent press(KeyCode c, String text, boolean shortcut) {
        boolean mac = app.unichat.support.Os.mac();
        return new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, text, text, c, false, shortcut && !mac, false, shortcut && mac);
    }

    @Test
    void aKeyPressAsksTheCoreNothingOnceItsKeysAreKept() {
        Counted core = new Counted();
        app.unichat.api.Core.use(core);
        app.unichat.api.KeyState list = app.unichat.api.KeyState.of(app.unichat.api.KeyState.Zone.LIST, app.unichat.api.KeyState.Flag.CHAT_OPEN);
        assertEquals(app.unichat.api.KeyAction.COMMAND_BAR, Shortcuts.action(press(KeyCode.K, "k", true), list));
        assertEquals(app.unichat.api.KeyAction.TYPE_INTO_COMPOSER, Shortcuts.action(press(KeyCode.H, "h", false), list));
        for (int i = 0; i < 20; i++) {
            var _ = Shortcuts.action(press(KeyCode.A, "a", false), list);
        }
        assertEquals(1, core.bindings.get(), "the keys asked once");
        assertEquals(0, core.asked.get(), "and no key asked of the core");
        assertEquals(1, core.listeners.size(), "it hears when they change");

        core.listeners.forEach(Runnable::run); // Enter's setting changed
        var _ = Shortcuts.action(press(KeyCode.A, "a", false), list);
        var _ = Shortcuts.action(press(KeyCode.A, "a", false), list);
        assertEquals(2, core.bindings.get(), "asked again once, after the core said");

        Counted another = new Counted();
        app.unichat.api.Core.use(another); // a window alone speaking to its core, or a test's new roles
        var _ = Shortcuts.action(press(KeyCode.A, "a", false), list);
        assertEquals(1, another.bindings.get());
        assertEquals(0, core.listeners.size(), "the core before is heard no more");
        assertEquals(1, another.listeners.size());
    }

    /** The core's keys behind a lock of their own, as the settings' is: what they are is read under it. */
    private static final class Locked implements app.unichat.api.Keys {
        final Object lock = new Object();
        final java.util.concurrent.CountDownLatch asking = new java.util.concurrent.CountDownLatch(1);
        final java.util.List<Runnable> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();
        static final app.unichat.api.Keys REAL = app.unichat.service.KeyMap.ROLE;
        volatile boolean signal;

        @Override public app.unichat.api.KeyAction action(String key, app.unichat.api.KeyState s) { return REAL.action(key, s); }

        @Override public String keysOf(app.unichat.api.KeyAction a) { return REAL.keysOf(a); }

        @Override public String allKeysOf(app.unichat.api.KeyAction a) { return REAL.allKeysOf(a); }

        @Override public java.util.List<Row> table() { return REAL.table(); }

        @Override public String zoomKeys() { return REAL.zoomKeys(); }

        @Override public String sendsWithoutEnter() { return REAL.sendsWithoutEnter(); }

        @Override public KeyBindings bindings() {
            if (signal) asking.countDown();
            synchronized (lock) {
                return REAL.bindings();
            }
        }

        @Override public void addChangeListener(Runnable l) { listeners.add(l); }

        @Override public void removeChangeListener(Runnable l) { listeners.remove(l); }
    }

    @Test
    void aChangeToldUnderTheSettingsLockNeverWaitsForAKeyPress() {
        Locked core = new Locked();
        app.unichat.api.Core.use(core);
        var _ = Shortcuts.bindings();
        core.listeners.forEach(Runnable::run); // a change: the next press asks again
        core.signal = true;
        // A deadline of its own, the one place: a lock-order bug would otherwise hold the test JVM, and the shared Maven lock, for good.
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofMinutes(1), () -> {
            java.util.concurrent.CountDownLatch holding = new java.util.concurrent.CountDownLatch(1);
            Thread settings = new Thread(() -> {
                synchronized (core.lock) { // the settings, telling a second change while a press asks for the keys
                    holding.countDown();
                    try {
                        core.asking.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    core.listeners.forEach(Runnable::run);
                }
            });
            settings.setDaemon(true);
            settings.start();
            holding.await();
            java.util.concurrent.CompletableFuture<KeyBindings> press =
                    java.util.concurrent.CompletableFuture.supplyAsync(Shortcuts::bindings);
            settings.join(); // lesson-ok: test-future-join, a Thread; the deadline above ends it
            org.junit.jupiter.api.Assertions.assertNotNull(press.get(), "both go on: neither waits for the other");
        });
    }

    @Test
    void aCoreThatWentDoesntStopTheNextFromBeingAsked() {
        Counted gone = new Counted() {
            @Override public void removeChangeListener(Runnable l) {
                throw new java.lang.reflect.UndeclaredThrowableException(new java.io.IOException("closed")); // its wire closed
            }
        };
        app.unichat.api.Core.use(gone);
        var _ = Shortcuts.bindings();
        Counted next = new Counted();
        app.unichat.api.Core.use(next);
        assertEquals(KeyBindings.class, Shortcuts.bindings().getClass(), "the next core's keys");
        assertEquals(1, next.bindings.get());
        assertEquals(1, next.listeners.size(), "and it is heard");
    }

    /** Following the keys failed once (a wire call timing out): the keys were kept anyway, and never heard to change. */
    @Test
    void keysThatCouldntBeFollowedAreNeverKept() {
        java.util.concurrent.atomic.AtomicBoolean failing = new java.util.concurrent.atomic.AtomicBoolean(true);
        Counted flaky = new Counted() {
            @Override public void addChangeListener(Runnable l) {
                if (failing.get()) throw new java.lang.reflect.UndeclaredThrowableException(new java.io.IOException("timed out"));
                super.addChangeListener(l);
            }
        };
        app.unichat.api.Core.use(flaky);
        assertThrows(java.lang.reflect.UndeclaredThrowableException.class, Shortcuts::bindings);
        failing.set(false);
        var _ = Shortcuts.bindings();
        assertEquals(1, flaky.listeners.size(), "the next press follows them");
        flaky.listeners.getFirst().run();
        var _ = Shortcuts.bindings();
        assertEquals(2, flaky.bindings.get(), "and asks again after they change");
    }

    /** A failed follow set the kept keys back even when another core had been set meanwhile: that one was followed twice. */
    @Test
    void aFailedFollowLeavesAnotherCoreSetMeanwhileFollowedOnce() {
        Counted next = new Counted();
        Counted flaky = new Counted() {
            @Override public void addChangeListener(Runnable l) {
                app.unichat.api.Core.use(next); // another core set, and a press read it, while this one was asked
                var _ = Shortcuts.bindings();
                throw new java.lang.reflect.UndeclaredThrowableException(new java.io.IOException("timed out"));
            }
        };
        app.unichat.api.Core.use(flaky);
        assertThrows(java.lang.reflect.UndeclaredThrowableException.class, Shortcuts::bindings);
        var _ = Shortcuts.bindings();
        assertEquals(1, next.listeners.size(), "the core in use is followed once");
    }
}
