package app.unichat.ui;

import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.service.WindowStates;
import javafx.beans.property.SimpleBooleanProperty;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the window tells its place in the core, in the order told, and what it reads back before the core has it. */
class KeptPlaceTest {
    /** The focus as the window has it, and as it loses it (a headless window never loses it: the property stands in). */
    @Test
    void theCoreHearsTheWindowsFocusAsItChanges() {
        WindowStates states = WindowStates.inMemory();
        KeptPlace kept = new KeptPlace(states.of("java"));
        kept.open("!one");
        SimpleBooleanProperty focused = new SimpleBooleanProperty(true);
        kept.followFocus(focused);
        KeptPlace.flush();
        assertTrue(states.viewing("!one"), "focused with the chat open: being read");
        assertEquals("java", states.focusedLast());
        assertFalse(states.canNotify("java"), "the computer shows the Java window's notices");
        focused.set(false);
        KeptPlace.flush();
        assertFalse(states.viewing("!one"), "another program in front");
        focused.set(true);
        kept.leave();
        assertFalse(states.viewing("!one"), "a view that went reads nothing");
        focused.set(true);
        KeptPlace.flush();
        assertFalse(states.viewing("!one"), "nor hears the window it was on");
    }

    /** A draft told is read back at once, before the core has it, and the latest wins. */
    @Test
    void aDraftToldIsReadBackAtOnceAndTheLatestWins() {
        WindowStates states = WindowStates.inMemory();
        KeptPlace kept = new KeptPlace(states.of("java"));
        kept.setDraft("!one", "ho");
        kept.setDraft("!one", "hola");
        assertEquals("hola", kept.draft("!one"));
        KeptPlace.flush();
        assertEquals("hola", states.of("web").draft("!one"));
        kept.setDraft("!one", "");
        KeptPlace.flush();
        assertEquals("", kept.draft("!one"));
    }

    /**
     * The same text told twice with another between ("x", "", "x") while the core is slow: at every step the window reads
     * back what was told last, never the one in between, and the core ends with the latest.
     */
    @Test
    void theSameDraftToldAgainIsNeverLostToTheOneBetween() throws Exception {
        java.util.concurrent.Semaphore answers = new java.util.concurrent.Semaphore(0);
        java.util.concurrent.BlockingQueue<String> steps = new java.util.concurrent.LinkedBlockingQueue<>();
        WindowState core = WindowStates.inMemory().of("java");
        WindowState slow = (WindowState) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {WindowState.class}, (proxy, m, args) -> { // NOPMD: UseProperClassLoader, the proxy lives where its interface does
                    if (m.getName().equals("setDraft")) {
                        steps.add("writing");
                        answers.acquire(); // the core over the wire, answering when the test lets it
                    }
                    return m.invoke(core, args);
                });
        KeptPlace kept = new KeptPlace(slow);
        kept.setDraft("!one", "x");
        kept.setDraft("!one", "");
        kept.setDraft("!one", "x");
        var _ = java.util.concurrent.CompletableFuture.runAsync(KeptPlace::flush).thenRun(() -> steps.add("done"));
        try {
            while (steps.take().equals("writing")) {
                assertEquals("x", kept.draft("!one"), "what was told last, whatever the core has heard so far");
                answers.release();
            }
        } finally {
            answers.release(1000); // the window's one queue is never left held for the tests after this one
        }
        assertEquals("x", kept.draft("!one"));
        assertEquals("x", core.draft("!one"), "the core has the latest");
    }

    /**
     * The core failing one draft while a newer one waits (a call over the wire cut short) never leaves the chat stuck:
     * the next text told reaches the core.
     */
    @Test
    void aDraftTheCoreFailedNeverStopsTheNextOne() {
        WindowState core = WindowStates.inMemory().of("java");
        java.util.concurrent.atomic.AtomicReference<KeptPlace> kept = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean failed = new java.util.concurrent.atomic.AtomicBoolean();
        WindowState failsOnce = (WindowState) java.lang.reflect.Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {WindowState.class}, (proxy, m, args) -> { // NOPMD: UseProperClassLoader, the proxy lives where its interface does
                    if (m.getName().equals("setDraft") && failed.compareAndSet(false, true)) {
                        kept.get().setDraft("!one", "newer"); // typed while the first went
                        throw new IllegalStateException("the core didn't answer");
                    }
                    return m.invoke(core, args);
                });
        kept.set(new KeptPlace(failsOnce));
        kept.get().setDraft("!one", "first");
        KeptPlace.flush();
        assertTrue(failed.get());
        kept.get().setDraft("!one", "latest");
        KeptPlace.flush();
        assertEquals("latest", core.draft("!one"), "the next text reached the core");
    }

    /**
     * Each move of the list reaches the core as it is, whatever the core's rules do on the way: a network chosen inside
     * the archive keeps the archive, and a server opened inside a folder keeps the folder.
     */
    @Test
    void theListsMovesReachTheCoreAsTheyAre() {
        WindowStates states = WindowStates.inMemory();
        KeptPlace kept = new KeptPlace(states.of("java"));
        WindowState.Place archived = WindowState.Place.START.withView(WindowState.View.ARCHIVED);
        kept.listMoved(WindowState.Place.START, archived);
        WindowState.Place discord = archived.withNetwork(Network.DISCORD, null);
        kept.listMoved(archived, discord);
        KeptPlace.flush();
        assertEquals(discord, kept.place(), "the archive stays, the network chosen in it");
        WindowState.Place folder = WindowState.Place.START.withView(WindowState.View.FOLDERS).withFolder("f");
        kept.listMoved(discord, folder);
        WindowState.Place server = folder.withSpace("!server");
        kept.listMoved(folder, server);
        KeptPlace.flush();
        assertEquals(server, kept.place(), "the folder stays, the server opened from it");
        WindowState.Place searched = WindowState.Place.START.withSearch("ana").withNetwork(Network.TELEGRAM, "a2");
        kept.listMoved(server, searched);
        KeptPlace.flush();
        assertEquals(searched, kept.place());
    }
}
