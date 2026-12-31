package app.unichat.ui.timeline;

import app.unichat.api.Writing;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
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

    /** What the core says the AI corrects in a chat, call by call (it may wait or fail). */
    @FunctionalInterface
    private interface Answers {
        List<String> fixing(String chat) throws InterruptedException;
    }

    /** A {@link Writing} whose {@code view} answers as {@code answers} says; anything else isn't expected. */
    private static Writing writing(Answers answers) {
        return (Writing) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {Writing.class},
                (p, m, a) -> {
                    if (!m.getName().equals("view")) throw new UnsupportedOperationException(m.getName());
                    return new Writing.WritingView(List.of(), answers.fixing((String) a[0]), List.of(), List.of());
                });
    }

    @Test
    void anAnswerForAChatLeftBeforeItCameIsNeverDrawnOnTheChatOpenNow() throws InterruptedException {
        CountDownLatch aAnswers = new CountDownLatch(1);
        Writing writing = writing(chat -> {
            if (!chat.equals("!a")) return List.of("$b");
            aAnswers.await(); // let go at the latest when the test ends
            return List.of("$a");
        });
        AtomicReference<String> open = new AtomicReference<>("!a");
        MessageFixer fixer = new MessageFixer(writing, open::get);
        try {
            FxWait.onFx(() -> fixer.fixing("$a")); // asked of !a, which hasn't answered
            open.set("!b");
            FxWait.onFx(() -> fixer.fixing("$b"));
            FxWait.until("!b heard", () -> FxWait.fx(() -> fixer.fixing("$b")));
        } finally {
            aAnswers.countDown(); // !a answers last
        }
        FxWait.settled();
        FxWait.onFx(() -> {
            assertTrue(fixer.fixing("$b"), "the chat open now's answer kept");
            assertFalse(fixer.fixing("$a"), "!a's answer, older, dropped");
        });
    }

    @Test
    void aCoreThatFailedToSayIsNotAskedAtEachRowButAgainOnceItTells() throws InterruptedException {
        AtomicInteger asked = new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean fails = new java.util.concurrent.atomic.AtomicBoolean(true);
        Writing writing = writing(chat -> {
            asked.incrementAndGet();
            if (fails.get()) throw new IllegalStateException("the core didn't answer");
            return List.of("$1");
        });
        MessageFixer fixer = new MessageFixer(writing, () -> "!c");
        AtomicInteger told = new AtomicInteger();
        fixer.addListener(told::incrementAndGet);
        FxWait.onFx(() -> assertFalse(fixer.fixing("$1"), "not heard: not being corrected"));
        FxWait.settled();
        FxWait.onFx(() -> {
            assertFalse(fixer.fixing("$1"), "it failed: still not being corrected");
            assertFalse(fixer.fixing("$2"));
        });
        FxWait.settled();
        assertEquals(1, asked.get(), "asked once: the rows drawn after it failed ask nothing");
        assertEquals(0, told.get(), "nothing heard, nothing told");
        fails.set(false);
        fixer.changed(); // the core tells what it corrects changed
        assertEquals(2, asked.get());
        assertEquals(1, told.get());
        FxWait.onFx(() -> assertTrue(fixer.fixing("$1"), "heard once it told"));
    }

    @Test
    void whatTheCoreToldWhileAnAskWasOutIsKeptOverThatAsksOlderAnswer() throws InterruptedException {
        CountDownLatch firstAnswers = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        Writing writing = writing(chat -> {
            if (calls.incrementAndGet() > 1) return List.of("$new");
            firstAnswers.await(); // let go at the latest when the test ends
            return List.of("$old");
        });
        MessageFixer fixer = new MessageFixer(writing, () -> "!c");
        try {
            FxWait.onFx(() -> fixer.fixing("$old")); // asked off the UI thread, not answered yet
            FxWait.until("the ask is out", () -> calls.get() == 1);
            fixer.changed(); // the core told meanwhile
        } finally {
            firstAnswers.countDown();
        }
        FxWait.settled();
        FxWait.onFx(() -> {
            assertTrue(fixer.fixing("$new"), "what it told kept");
            assertFalse(fixer.fixing("$old"), "the older ask's answer dropped");
        });
    }
}
