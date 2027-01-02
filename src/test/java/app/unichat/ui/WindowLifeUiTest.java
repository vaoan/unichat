package app.unichat.ui;

import app.unichat.CoreAlone;
import app.unichat.api.Welcome;
import app.unichat.api.WindowEnd;
import app.unichat.support.ErrLines;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireClient;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java window beside its core, over the wire as a window alone speaks to it (a core in this program, the window's
 * roles through a real {@code WireClient}): closing it ends only its program, its core going ends it, "Salir" ends the
 * core, the core brings it to a chat and gives it its title. The window's program ending is a counter here.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WindowLifeUiTest {
    /** This test's window's name to the core: its own place, apart from the app's "java". */
    private static final String WINDOW = "window-life-test";

    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private MockChatService svc;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private CoreAlone core;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private WireClient client;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private Stage stage;
    private @Nullable MainView view;
    private final AtomicInteger ended = new AtomicInteger();
    private final CountDownLatch endedOnce = new CountDownLatch(1);
    private final CountDownLatch coreQuit = new CountDownLatch(1);
    /** This test's window's link gone (its events ended), as the wire tells the core. */
    private final CountDownLatch linkGone = new CountDownLatch(1);
    @SuppressWarnings("UnnecessaryLambda") // one instance: the same is taken away after the test
    private final java.util.function.Consumer<String> goneListener = w -> {
        if (WINDOW.equals(w)) linkGone.countDown();
    };
    /** A limit that never runs out: the core here answers. */
    private static final java.time.Duration NO_LIMIT = java.time.Duration.ofDays(1);
    /** What the window's Dock badge was asked to show, in order. */
    private final java.util.concurrent.BlockingQueue<Integer> badge = new java.util.concurrent.LinkedBlockingQueue<>();
    /** What the window and its core did, in order. */
    private final java.util.List<String> did = new java.util.concurrent.CopyOnWriteArrayList<>();

    @BeforeEach
    void windowAndCore() throws Exception {
        TimelineWindow.toolkit();
        svc = new MockChatService();
        WindowStates.shared().of(WINDOW).open(null); // a place left by an earlier run opens no chat here
        core = CoreAlone.start(svc, () -> {
            did.add("core quit");
            coreQuit.countDown();
        });
        WindowStates.shared().addGoneListener(goneListener);
        client = core.connect(WINDOW);
        app.unichat.api.WindowRoles kept = app.unichat.wire.RemoteCore.windowRoles(client);
        stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            MainView v = new MainView(svc, s, kept, () -> { }, url -> { });
            view = v;
            Scene scene = new Scene(v, 1000, TimelineWindow.HEIGHT);
            Theme.register(scene);
            s.setScene(scene);
            s.show();
            return s;
        });
        FxWait.settled();
    }

    @AfterEach
    void closeAll() throws Exception {
        FxWait.onFx(() -> {
            MainView v = view;
            if (v != null) v.dispose();
            stage.close();
        });
        client.close();
        core.close();
        linkGone.await(); // its going heard here, never in the next test
        WindowStates.shared().removeGoneListener(goneListener);
        WindowStates.flushShared(); // the core's places are on disk before the next test
        app.unichat.settings.Settings.get().clearSession();
        app.unichat.settings.Settings.get().clear("app.minimizeToTray");
    }

    /** The window's life as the app gives it, its program's end counted. */
    private WindowLife life() throws InterruptedException {
        WindowLife life = FxWait.fx(() -> {
            WindowLife l = new WindowLife(stage, client.role(CoreRoles.WINDOW, WindowState.class), () -> view, () -> { });
            l.endOnClose(then -> Thread.ofVirtual().start(() -> { // as the app's: its work, then what it's handed, off FX
                did.add("the window's work done");
                then.run();
                ended.incrementAndGet();
                endedOnce.countDown();
            }));
            return l;
        });
        life.tellPatience(NO_LIMIT);
        life.endWhenLost(client::onLost);
        life.follow(badge::add);
        return life;
    }

    /** The core may ask {@code life} to quit, as the app wires it (the tray's "Salir": the core asked it). */
    private void quitsWhenAsked(WindowLife life, java.util.function.BooleanSupplier closingQuits) {
        Welcome welcome = client.role(CoreRoles.WELCOME, Welcome.class);
        life.quitWhenAsked(welcome, closingQuits, () -> life.quit(welcome, WindowEnd.CORE_QUIT));
    }

    private Chat aChat() {
        return svc.chats().stream().filter(c -> !c.archived() && !c.space()).findFirst().orElseThrow();
    }

    /** Closing the window ends its program, once, and the core keeps where it was for the next one. */
    @Test
    void closingTheWindowEndsItsProgram() throws Exception {
        life();
        String chat = aChat().id();
        FxWait.onFx(() -> java.util.Objects.requireNonNull(view).openChatId(chat));
        FxWait.settled(); // the place told to the core, through the wire
        FxWait.onFx(() -> {
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)); // closed twice: still one end
        });
        endedOnce.await();
        FxWait.settled();
        assertEquals(1, ended.get(), "the window's program ends once");
        assertEquals(chat, WindowStates.shared().of(WINDOW).place().chatId(), "the core keeps the place");
        assertEquals(1, coreQuit.getCount(), "closing a window never ends the core");
    }

    /** The core ending (killed, crashed) ends the window instead of leaving it hanging (Review Focus 3). */
    @Test
    void theCoreGoingEndsTheWindow() throws Exception {
        life();
        core.close();
        endedOnce.await();
        FxWait.settled();
        assertEquals(1, ended.get());
    }

    /** "Salir" in the window ends the core (its quit runs), then the window, once though the core going says so too. */
    @Test
    void quittingFromTheWindowQuitsTheCore() throws Exception {
        WindowLife life = life();
        life.quit(client.role(CoreRoles.WELCOME, Welcome.class), WindowEnd.QUIT);
        coreQuit.await();
        endedOnce.await();
        core.close(); // the core's end, as its quit brings it: the window was already ending
        FxWait.settled();
        assertEquals(1, ended.get(), "the window ends once");
    }

    /** The core brings the window forward at a notice's chat (the tray, a notice's click): the chat opens. */
    @Test
    void aBringOpensTheChat() throws Exception {
        life();
        String chat = aChat().id();
        assertNull(FxWait.fx(() -> java.util.Objects.requireNonNull(view).currentChatId()), "no chat open before");
        WindowStates.shared().signals().tellBring(WINDOW, chat);
        FxWait.until("the chat the core asked for is open", () -> chat.equals(java.util.Objects.requireNonNull(view).currentChatId()));
        assertTrue(FxWait.fx(stage::isShowing));
    }

    /** The window's title is the core's, with the unread count in it, as every window shows it. */
    @Test
    void theTitleIsTheCores() throws Exception {
        life();
        FxWait.until("the title counts what the core counts",
                () -> app.unichat.service.WindowSignals.title(app.unichat.service.UnreadCount.of(svc.chats())).equals(stage.getTitle()));
    }

    /** "Salir": the window sends what's waiting and tells its place before the core is asked to end (finding: it lost them). */
    @Test
    void quittingFinishesTheWindowsWorkBeforeTheCoreQuits() throws Exception {
        WindowLife life = life();
        life.quit(client.role(CoreRoles.WELCOME, Welcome.class), WindowEnd.QUIT);
        coreQuit.await();
        endedOnce.await();
        assertEquals(java.util.List.of("the window's work done", "core quit"), did);
    }

    /** "Salir" in the tray: the core asks the window, which finishes its work and then asks the core to end. */
    @Test
    void theTraysQuitIsTheWindowsToFinishFirst() throws Exception {
        WindowLife life = life();
        quitsWhenAsked(life, () -> false);
        FxWait.settled();
        assertTrue(WindowStates.shared().signals().tellQuit(WINDOW), "the window listens");
        coreQuit.await();
        endedOnce.await();
        assertEquals(java.util.List.of("the window's work done", "core quit"), did);
    }

    /**
     * A view let go after its core went, a chat open (its box, its AI and its writing heard) and the forwards' bar
     * built: it throws nothing, and its tabs no longer hear the core's picks (review: they were kept for good).
     */
    @Test
    void aViewLetGoAfterItsCoreWentThrowsNothingAndKeepsNoTabs() throws Exception {
        String chat = aChat().id();
        FxWait.onFx(() -> java.util.Objects.requireNonNull(view).openChatId(chat));
        FxWait.settled();
        int heard = app.unichat.ui.emoji.PickNews.heard();
        assertTrue(heard > 0, "the tabs hear the window's picks");
        client.close();
        core.close();
        MainView v = java.util.Objects.requireNonNull(view);
        view = null;
        FxWait.onFx(v::dispose); // throws on the FX thread if a letting go wasn't quiet
        assertEquals(heard - 1, app.unichat.ui.emoji.PickNews.heard(), "its picks are no longer heard, nor its tabs kept");
    }

    /** "Keep running in the tray" off: closing the window quits the whole Unichat, the window's work first. */
    @Test
    void closingWithTheTrayOffQuitsEverything() throws Exception {
        app.unichat.settings.Settings.get().setMinimizeToTray(false);
        WindowLife life = life();
        quitsWhenAsked(life, () -> !app.unichat.settings.Settings.get().minimizeToTray());
        FxWait.onFx(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
        coreQuit.await();
        endedOnce.await();
        assertEquals(java.util.List.of("the window's work done", "core quit"), did);
    }

    /** "Keep running in the tray" on (the default): closing ends only the window. */
    @Test
    void closingWithTheTrayOnEndsOnlyTheWindow() throws Exception {
        WindowLife life = life();
        quitsWhenAsked(life, () -> !app.unichat.settings.Settings.get().minimizeToTray());
        FxWait.onFx(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
        endedOnce.await();
        assertEquals(java.util.List.of("the window's work done"), did);
        assertEquals(1, coreQuit.getCount(), "the core goes on");
    }

    /** The core has no Dock icon: the window's badge shows the core's count, as it is and as it changes. */
    @Test
    void theDockBadgeShowsTheCoresCount() throws Exception {
        life();
        WindowStates.shared().signals().tellCount(7);
        Integer told;
        do {
            told = badge.take();
        } while (told != 7);
        WindowStates.shared().signals().tellCount(0);
        assertEquals(0, badge.take(), "none left: no badge");
    }

    /** A reminder the computer couldn't show (a Mac where the helper's notices aren't allowed) is drawn in the window. */
    @Test
    void aNoticeTheComputerCouldntShowIsDrawnInTheWindow() throws Exception {
        life();
        FxWait.settled();
        assertTrue(WindowStates.shared().signals().tellNotice(WINDOW, new app.unichat.api.Notice(app.unichat.api.Notice.Kind.REMINDER, aChat().id(),
                "Laura", "hola", "the core's line")), "the window listens");
        FxWait.until("the notice is in the window", () -> {
            javafx.scene.Node toast = stage.getScene().getRoot().lookup(".toast");
            return toast instanceof javafx.scene.control.Label l && toast.isVisible() && l.getText().equals("the core's line");
        });
    }

    /** The line the window's program says as it ends because {@code why}. */
    private static String windowSays(WindowEnd why) { return "The window ends: " + why.why() + "."; }

    /** The window's link ends (the core's server closes its events): the core's line for it, as it says it. */
    private String coreSaysAsItGoes(ErrLines err) throws InterruptedException {
        core.close(); // its window's going heard before it returns
        return err.awaitLine(" window went");
    }

    /** Closing the window: its program says the person closed it, and the core, told before the link closes, says so too. */
    @Test
    void closingIsSaidByTheWindowAndByTheCore() throws Exception {
        try (ErrLines err = new ErrLines()) {
            life();
            FxWait.onFx(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
            endedOnce.await();
            assertEquals(windowSays(WindowEnd.CLOSED), err.awaitLine("The window ends"));
            assertTrue(coreSaysAsItGoes(err).endsWith(" went: " + WindowEnd.CLOSED.why() + "."));
        }
    }

    /** "Salir" in the window (its menu, ⌘Q): said as the person quitting, here and in the core. */
    @Test
    void quittingFromTheWindowIsSaidByTheWindowAndByTheCore() throws Exception {
        try (ErrLines err = new ErrLines()) {
            life().quit(client.role(CoreRoles.WELCOME, Welcome.class), WindowEnd.QUIT);
            coreQuit.await();
            endedOnce.await();
            assertEquals(windowSays(WindowEnd.QUIT), err.awaitLine("The window ends"));
            assertTrue(coreSaysAsItGoes(err).endsWith(" went: " + WindowEnd.QUIT.why() + "."));
        }
    }

    /** "Salir" in the tray: the window says the core asked it to quit. */
    @Test
    void theTraysQuitIsSaidAsTheCoreAsking() throws Exception {
        try (ErrLines err = new ErrLines()) {
            WindowLife life = life();
            quitsWhenAsked(life, () -> false);
            FxWait.settled();
            assertTrue(WindowStates.shared().signals().tellQuit(WINDOW), "the window listens");
            coreQuit.await();
            endedOnce.await();
            assertEquals(windowSays(WindowEnd.CORE_QUIT), err.awaitLine("The window ends"));
            assertTrue(coreSaysAsItGoes(err).endsWith(" went: " + WindowEnd.CORE_QUIT.why() + "."));
        }
    }

    /** Closing with "keep running in the tray" off quits everything, said as the person closing it. */
    @Test
    void closingWithTheTrayOffIsSaidAsAClose() throws Exception {
        app.unichat.settings.Settings.get().setMinimizeToTray(false);
        try (ErrLines err = new ErrLines()) {
            quitsWhenAsked(life(), () -> !app.unichat.settings.Settings.get().minimizeToTray());
            FxWait.onFx(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
            coreQuit.await();
            endedOnce.await();
            assertEquals(windowSays(WindowEnd.CLOSED), err.awaitLine("The window ends"));
        }
    }

    /** The core going: the window says so, and tells nobody (there's no core to hear it). */
    @Test
    void theCoreGoingIsSaidByTheWindow() throws Exception {
        try (ErrLines err = new ErrLines()) {
            life();
            core.close();
            endedOnce.await();
            assertEquals(windowSays(WindowEnd.CORE_GONE), err.awaitLine("The window ends"));
            assertEquals(0, err.count("wasn't told"), "nothing is asked of a core that went");
        }
    }

    /** Starting again by itself (Recovery): said, and told to the core before the program ends. */
    @Test
    void startingAgainIsSaidByTheWindowAndByTheCore() throws Exception {
        try (ErrLines err = new ErrLines()) {
            life().endsAnyway(WindowEnd.RESTART, () -> { });
            assertEquals(windowSays(WindowEnd.RESTART), err.awaitLine("The window ends"));
            assertTrue(coreSaysAsItGoes(err).endsWith(" went: " + WindowEnd.RESTART.why() + "."));
        }
    }

    /** The system ending the program (its shutdown hook, the signal faked) with nothing said before: said as the system's. */
    @Test
    void theSystemEndingWithNothingSaidIsSaidByTheWindowAndByTheCore() throws Exception {
        try (ErrLines err = new ErrLines()) {
            life().endsAnyway(WindowEnd.SYSTEM, () -> { });
            assertEquals(windowSays(WindowEnd.SYSTEM), err.awaitLine("The window ends"));
            assertTrue(coreSaysAsItGoes(err).endsWith(" went: " + WindowEnd.SYSTEM.why() + "."));
        }
    }

    /** Every ending runs the shutdown hook: after a close it says nothing more, and the core keeps the close. */
    @Test
    void theShutdownHookAfterACloseSaysNothingMore() throws Exception {
        try (ErrLines err = new ErrLines()) {
            WindowLife life = life();
            FxWait.onFx(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));
            endedOnce.await();
            life.endsAnyway(WindowEnd.SYSTEM, () -> { });
            assertTrue(coreSaysAsItGoes(err).endsWith(" went: " + WindowEnd.CLOSED.why() + "."));
            assertEquals(1, err.count("The window ends"), "one reason, said once");
        }
    }

    /** A state whose {@code ending} does {@code ending}, and nothing else (the window's life uses nothing more here). */
    private static WindowState endingDoes(Runnable ending) {
        return (WindowState) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {WindowState.class},
                (proxy, m, args) -> {
                    if ("ending".equals(m.getName())) ending.run();
                    return null;
                });
    }

    /** A life whose core's {@code ending} does {@code ending}, and whose program's end runs what it's handed. */
    private WindowLife lifeWhoseCore(Runnable ending) throws InterruptedException {
        return FxWait.fx(() -> {
            WindowLife l = new WindowLife(stage, endingDoes(ending), () -> view, () -> { });
            l.endOnClose(Runnable::run);
            return l;
        });
    }

    /** A core that never answers. */
    private static Runnable neverAnswers(CountDownLatch never) {
        return () -> {
            try {
                never.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        };
    }

    /** A core that doesn't answer as the system ends the program is given up on: said, and the program goes on ending. */
    @Test
    void aCoreThatDoesntHearTheEndInTimeIsGivenUpOn() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        try (ErrLines err = new ErrLines()) {
            WindowLife life = lifeWhoseCore(neverAnswers(never));
            life.tellPatience(java.time.Duration.ZERO);
            life.endsAnyway(WindowEnd.SYSTEM, () -> { });
            assertEquals(windowSays(WindowEnd.SYSTEM), err.awaitLine("The window ends"));
            err.awaitLine("wasn't told to the core within 0 ms");
        } finally {
            never.countDown();
        }
    }

    /** Closing while the core doesn't answer: the window's program still ends (it held its folder a minute, the review). */
    @Test
    void closingWhileTheCoreDoesntAnswerStillEnds() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        try (ErrLines err = new ErrLines()) {
            WindowLife life = lifeWhoseCore(neverAnswers(never));
            life.tellPatience(java.time.Duration.ZERO);
            FxWait.onFx(() -> life.end(WindowEnd.CLOSED)); // its end runs what it's handed right there: it returns
            err.awaitLine("wasn't told to the core within 0 ms");
        } finally {
            never.countDown();
        }
    }

    /** A core that fails the telling: said, and the window ends anyway. */
    @Test
    void aCoreThatFailsToHearTheEndIsSaid() throws Exception {
        try (ErrLines err = new ErrLines()) {
            lifeWhoseCore(() -> {
                throw new IllegalStateException("no core");
            }).endsAnyway(WindowEnd.RESTART, () -> { });
            assertTrue(err.awaitLine("wasn't told to the core").contains("no core"));
        }
    }

    /**
     * Ending on its own way: said first, then what must happen meanwhile (the windows hidden, the settings written), and
     * only then the core told, so a core slow to answer never holds those up (the review).
     */
    @Test
    void whatMustHappenMeanwhileComesBeforeTellingTheCore() throws Exception {
        java.util.List<String> order = new java.util.concurrent.CopyOnWriteArrayList<>();
        try (ErrLines err = new ErrLines()) {
            WindowLife life = lifeWhoseCore(() -> order.add("the core told"));
            life.tellPatience(NO_LIMIT);
            life.endsAnyway(WindowEnd.SYSTEM, () -> order.add(err.count("The window ends") == 1 ? "written, once said" : "written, unsaid"));
        }
        assertEquals(java.util.List.of("written, once said", "the core told"), order);
    }

    /**
     * Starting again for memory, the telling's thread may not even start: the windows still go (a window left up can't
     * draw while the JVM ends: "GraphicsPipeline.getPipeline() is null", the review).
     */
    @Test
    void theWindowsGoEvenWhenTheTellingCantStart() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean hidden = new java.util.concurrent.atomic.AtomicBoolean();
        WindowLife life = lifeWhoseCore(() -> { });
        life.startsTellingWith(t -> {
            throw new OutOfMemoryError("unable to create native thread");
        });
        life.endsAnyway(WindowEnd.RESTART, () -> hidden.set(true));
        assertTrue(hidden.get(), "the windows went, and nothing was thrown");
    }

    /** The core's telling itself running out of memory: nothing escapes its thread (Recovery's handler would hear it). */
    @Test
    void anErrorTellingTheCoreNeverEscapesItsThread() throws Exception {
        java.util.List<Throwable> escaped = new java.util.concurrent.CopyOnWriteArrayList<>();
        WindowLife life = lifeWhoseCore(() -> {
            throw new OutOfMemoryError("Java heap space");
        });
        life.tellPatience(NO_LIMIT);
        life.startsTellingWith(t -> Thread.ofVirtual().uncaughtExceptionHandler((th, e) -> escaped.add(e)).start(t));
        try (ErrLines err = new ErrLines()) {
            life.endsAnyway(WindowEnd.RESTART, () -> { }); // joins the telling's thread: its end is heard by now
            assertEquals(java.util.List.of(), escaped, "nothing reached the thread's handler");
            assertEquals(1, err.lines().stream().filter(l -> l.contains("wasn't told to the core") && l.contains("Java heap space")).count(),
                    "the error is said: " + err.lines());
        }
    }

    /** Saying it in a log that has no memory left never keeps the windows from going. */
    @Test
    void theWindowsGoEvenWhenSayingItRunsOutOfMemory() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean hidden = new java.util.concurrent.atomic.AtomicBoolean();
        WindowLife life = lifeWhoseCore(() -> { });
        life.tellPatience(NO_LIMIT);
        java.io.PrintStream err = System.err; // NOPMD: CloseResource, the JVM's own, put back below
        System.setErr(new java.io.PrintStream(new java.io.OutputStream() { // NOPMD: RelianceOnDefaultCharset, it never writes a byte
            @Override public void write(int b) {
                throw new OutOfMemoryError("Java heap space");
            }
        }));
        try {
            life.endsAnyway(WindowEnd.RESTART, () -> hidden.set(true));
        } finally {
            System.setErr(err);
        }
        assertTrue(hidden.get(), "the windows went");
    }
}
