package app.unichat;

import app.unichat.api.Welcome;
import app.unichat.api.WindowEnd;
import app.unichat.api.WindowState;
import app.unichat.support.ErrLines;
import app.unichat.ui.FxWait;
import app.unichat.ui.WindowLife;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * How the app's window ends, each way with its reason ({@link UnichatApp.Ends}): in one program and as a window alone,
 * "Salir" is the person's, the tray's or another window's is the core's, a snapshot's is done. Its window's life here
 * has a fake core: each reason told to it is listed.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class UnichatAppEndsUiTest {
    private final List<WindowEnd> told = new CopyOnWriteArrayList<>();
    private final List<String> did = new CopyOnWriteArrayList<>();
    /** Every stage a life was made on, closed after. */
    private final List<Stage> stages = new CopyOnWriteArrayList<>();

    /** A fake of {@code type} whose {@code method} runs {@code does} with its first argument, and nothing else. */
    private static <T> T fake(Class<T> type, String method, java.util.function.Consumer<Object[]> does) {
        return type.cast(java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {type}, (proxy, m, args) -> {
            if (method.equals(m.getName())) does.accept(args == null ? new Object[0] : args);
            return null;
        }));
    }

    private WindowLife life() throws InterruptedException {
        FxWait.toolkit();
        return FxWait.fx(() -> {
            Stage stage = new Stage();
            stages.add(stage);
            WindowLife l = new WindowLife(stage, fake(WindowState.class, "ending", a -> told.add((WindowEnd) a[0])), () -> null, () -> { });
            l.endOnClose(then -> {
                then.run();
                did.add("ended");
            });
            return l;
        });
    }

    /**
     * Starting again (Recovery) ends the app's window first: its reason said, its windows hidden, then its core told
     * RESTART, before the next run starts and this one ends (the review: this was read from the source text).
     */
    @Test
    void startingAgainSaysItsReasonHidesTheWindowsThenTellsTheCore() throws InterruptedException {
        WindowLife l = life();
        try (ErrLines err = new ErrLines()) {
            UnichatApp.endsWhenStartingAgain(l, () -> did.add("windows gone, the core told " + told));
            Recovery.steps("a test", () -> did.add("next"), () -> did.add("end"));
            assertEquals(List.of(WindowEnd.RESTART), told, "its core told why");
            assertEquals(List.of("windows gone, the core told []", "next", "end"), did);
            assertEquals(1L, err.count("The window ends: " + WindowEnd.RESTART.why() + "."), "the window's log says it");
        } finally {
            Recovery.beforeEnding(() -> { });
        }
    }

    @AfterEach
    void closed() throws InterruptedException {
        FxWait.onFx(() -> stages.forEach(Stage::close));
    }

    /** Each way of {@code ends}, on a life of its own: what its core was told. */
    private List<List<WindowEnd>> eachWay(Function<WindowLife, UnichatApp.Ends> ends) throws InterruptedException {
        List<List<WindowEnd>> all = new java.util.ArrayList<>();
        for (Function<UnichatApp.Ends, Runnable> way : List.<Function<UnichatApp.Ends, Runnable>>of(UnichatApp.Ends::quit,
                UnichatApp.Ends::coreQuits, UnichatApp.Ends::done)) {
            told.clear();
            try (ErrLines _ = new ErrLines()) {
                WindowLife l = life();
                way.apply(ends.apply(l)).run();
            }
            all.add(List.copyOf(told));
        }
        return all;
    }

    @Test
    void inOneProgramEachWaySaysItsReason() throws Exception {
        assertEquals(List.of(List.of(WindowEnd.QUIT), List.of(WindowEnd.CORE_QUIT), List.of(WindowEnd.DONE)),
                eachWay(UnichatApp.Ends::oneProgram));
    }

    @Test
    void aWindowAloneSaysItsReasonThenAsksItsCoreToQuit() throws Exception {
        Welcome core = fake(Welcome.class, "quit", a -> did.add("core asked to quit"));
        assertEquals(List.of(List.of(WindowEnd.QUIT), List.of(WindowEnd.CORE_QUIT), List.of(WindowEnd.DONE)),
                eachWay(l -> UnichatApp.Ends.twoPrograms(l, core)));
        assertEquals(List.of("core asked to quit", "ended", "core asked to quit", "ended", "ended"), did,
                "quitting asks the core after the window's reason, a snapshot's end only ends the window");
    }

    /** What one way said in the window's own log. */
    @Test
    void theWindowsOwnLogSaysIt() throws Exception {
        try (ErrLines err = new ErrLines()) {
            UnichatApp.Ends.oneProgram(life()).coreQuits().run();
            assertEquals("The window ends: " + WindowEnd.CORE_QUIT.why() + ".", err.awaitLine("The window ends"));
        }
    }
}
