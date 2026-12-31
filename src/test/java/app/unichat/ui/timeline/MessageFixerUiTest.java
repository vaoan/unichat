package app.unichat.ui.timeline;

import app.unichat.api.Writing;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A row says whether the AI is correcting its message from what the window last heard: a chat not heard of yet asked
 * the core while the row was drawn, and over the wire that waited there (the guard found it, 2026-12-31). It's asked
 * off the UI thread, and the rows told when it answers.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class MessageFixerUiTest {
    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @Test
    void aChatNotHeardOfIsAskedOffTheUiThreadAndItsRowsToldWhenItAnswers() throws InterruptedException {
        List<String> askedOn = new CopyOnWriteArrayList<>();
        Writing writing = (Writing) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {Writing.class},
                (p, m, a) -> {
                    if (!m.getName().equals("view")) throw new UnsupportedOperationException(m.getName());
                    askedOn.add(Thread.currentThread().getName());
                    return new Writing.WritingView(List.of(), List.of("$1"), List.of(), List.of());
                });
        MessageFixer fixer = new MessageFixer(writing, () -> "!c");
        AtomicInteger told = new AtomicInteger();
        fixer.addListener(told::incrementAndGet);
        FxWait.onFx(() -> {
            assertFalse(fixer.fixing("$1"), "not heard yet: drawn as not being corrected");
            assertFalse(fixer.fixing("$1"));
        });
        FxWait.settled();
        assertEquals(1, askedOn.size(), "asked once, however many rows were drawn: " + askedOn);
        assertNotEquals("JavaFX Application Thread", askedOn.getFirst(), "off the UI thread");
        assertEquals(1, told.get(), "the rows told when it answered");
        FxWait.onFx(() -> {
            assertTrue(fixer.fixing("$1"));
            assertFalse(fixer.fixing("$2"));
        });
        assertEquals(1, askedOn.size(), "heard: never asked again while drawing");
    }
}
