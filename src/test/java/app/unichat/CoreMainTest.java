package app.unichat;

import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import app.unichat.api.Welcome;
import app.unichat.service.ChatService;
import app.unichat.service.Session;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireClient;
import org.junit.jupiter.api.AfterEach;

import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The core alone, in-process: what it follows of the person's choices, and signing in and out with no window. */
class CoreMainTest {
    @AfterEach
    void noSessionLeft() {
        Settings.get().clearSession(); // the demo signed in here is no later test's session
    }

    /** With no window at all, a message is still noticed and counted: the core is the whole Unichat. */
    @Test
    void aMessageWithNoWindowIsNoticedAndCounted() throws Exception {
        app.unichat.service.ScriptedChatService svc = new app.unichat.service.ScriptedChatService();
        Told system = new Told();
        try (CoreMain.Running _ = new CoreMain.Running(svc, system)) {
            app.unichat.model.Chat chat = svc.chats().stream().filter(c -> !c.archived() && !c.muted() && !c.space()
                    && !c.bridgeBot() && !c.lowPriority() && !c.isUnread()).findFirst().orElseThrow();
            int before = system.counts.take();
            svc.receive(chat.id(), "hola");
            app.unichat.api.Notice n = system.shown.take();
            assertEquals(chat.id(), n.chatId());
            assertEquals(app.unichat.api.Notice.Kind.MESSAGE, n.kind());
            assertEquals(before + 1, system.counts.take(), "the count follows");
        }
    }

    /** Asked to open its window (the tray, a notice, Unichat opened again), the core starts one when none is there. */
    @Test
    void theCoreStartsItsWindowWhenNoneIsThere() throws Exception {
        java.util.concurrent.atomic.AtomicInteger started = new java.util.concurrent.atomic.AtomicInteger();
        try (CoreMain.Running core = new CoreMain.Running(null, app.unichat.api.SystemNotices.NONE, () -> {
            started.incrementAndGet();
            return () -> true;
        })) {
            core.opener().open(null);
            core.opener().open(null);
            assertEquals(1, started.get(), "one window, on its way");
        }
    }

    /** The core opening its window asks the computer's side to bring it to the front (macOS: the menu-bar helper). */
    @Test
    void theCoreOpeningItsWindowAsksTheComputerToBringIt() throws Exception {
        java.util.concurrent.atomic.AtomicInteger forward = new java.util.concurrent.atomic.AtomicInteger();
        CoreMain.Side side = new CoreMain.Side(app.unichat.api.SystemNotices.NONE, s -> new Session.Shown() { }, () -> { },
                forward::incrementAndGet);
        try (CoreMain.Running core = new CoreMain.Running(null, side, () -> () -> true)) {
            core.opener().open(null);
            assertEquals(1, forward.get());
        }
    }

    /** "Salir" in a window ends the whole Unichat: the window asks the core, and the core's quit runs. */
    @Test
    void aWindowAsksTheCoreToQuit() throws Exception {
        java.util.concurrent.CountDownLatch quit = new java.util.concurrent.CountDownLatch(1);
        CoreMain.Side side = new CoreMain.Side(app.unichat.api.SystemNotices.NONE, s -> new Session.Shown() { }, quit::countDown);
        try (CoreMain.Running core = new CoreMain.Running(null, side, () -> () -> true);
             WireClient window = WireClient.connect(core.server().address(), core.server().token())) {
            window.role(CoreRoles.WELCOME, Welcome.class).quit();
            quit.await();
        }
    }

    /** What the chats save is told to the computer's side (the tray) with no window at all. */
    @Test
    void whatTheChatsSaveReachesTheComputerWithNoWindow() throws Exception {
        java.util.concurrent.BlockingQueue<String> told = new java.util.concurrent.LinkedBlockingQueue<>();
        java.util.concurrent.atomic.AtomicReference<@Nullable Session> watched = new java.util.concurrent.atomic.AtomicReference<>();
        CoreMain.Side side = new CoreMain.Side(app.unichat.api.SystemNotices.NONE, s -> {
            watched.set(s);
            return new Session.Shown() {
                @Override public void downloads(int done, int total) { told.add(done + "/" + total); }
            };
        }, () -> { });
        app.unichat.service.MockChatService svc = new app.unichat.service.MockChatService();
        try (CoreMain.Running _ = new CoreMain.Running(svc, side, () -> () -> true)) {
            SessionCore session = (SessionCore) java.util.Objects.requireNonNull(watched.get(), "the session's computer side");
            session.saving().changed(1, 3);
            assertEquals("1/3", told.take());
        }
    }

    /** What the core told the computer. */
    static final class Told implements app.unichat.api.SystemNotices {
        final java.util.concurrent.BlockingQueue<app.unichat.api.Notice> shown = new java.util.concurrent.LinkedBlockingQueue<>();
        final java.util.concurrent.BlockingQueue<Integer> counts = new java.util.concurrent.LinkedBlockingQueue<>();

        @Override public boolean show(app.unichat.api.Notice n) { return shown.add(n); }
        @Override public void count(int unread) { counts.add(unread); }
        @Override public void say(String text) { /* not heard here */ }
    }

    /** Only the core's own windows (the owner's token, with paths) name a folder by its path; in one program, the Java window. */
    @Test
    void onlyTheCoresOwnWindowsAreOnThisDisk() throws Exception {
        try (CoreMain.Running core = new CoreMain.Running(null);
             WireClient window = WireClient.connect(core.server().address(), core.server().token(), "another-java")) {
            assertFalse(app.unichat.service.WindowStates.shared().onThisDisk("another-java"), "not before it speaks");
            assertFalse(window.role(CoreRoles.WELCOME, Welcome.class).signedIn());
            assertTrue(app.unichat.service.WindowStates.shared().onThisDisk("another-java"), "the owner's token, with paths");
            assertTrue(app.unichat.service.WindowStates.shared().onThisDisk(app.unichat.service.JavaWindowOpener.ID), "reserved");
            assertFalse(app.unichat.service.WindowStates.shared().onThisDisk("tab-1"));
        }
        assertTrue(app.unichat.service.WindowStates.shared().onThisDisk(app.unichat.service.JavaWindowOpener.ID), "one program again");
        assertFalse(app.unichat.service.WindowStates.shared().onThisDisk("tab-1"), "a tab is served by a server of its own");
    }

    @Test
    void withNoSessionTheCoreWaitsForASignIn() throws Exception {
        try (CoreMain.Running core = new CoreMain.Running(null);
             WireClient window = WireClient.connect(core.server().address(), core.server().token())) {
            assertFalse(window.role(CoreRoles.WELCOME, Welcome.class).signedIn());
            ChatService chat = window.role(CoreRoles.CHAT, ChatService.class);
            assertThrows(RuntimeException.class, chat::chats, "no chats served before a sign-in");
        }
    }

    @Test
    void aSignInServesTheSessionsRoles() throws Exception {
        try (CoreMain.Running core = new CoreMain.Running(null);
             WireClient window = WireClient.connect(core.server().address(), core.server().token())) {
            Welcome welcome = window.role(CoreRoles.WELCOME, Welcome.class);
            assertTrue(welcome.demo().get().signedIn());
            assertTrue(welcome.signedIn());
            assertFalse(window.role(CoreRoles.CHAT, ChatService.class).chats().isEmpty(), "the session's chats");
        }
    }

    /** Two windows on one core: a sign-in from either is heard by both (each window's listener is its own). */
    @Test
    void everyWindowHearsTheSignIn() throws Exception {
        try (CoreMain.Running core = new CoreMain.Running(null);
             WireClient one = WireClient.connect(core.server().address(), core.server().token());
             WireClient two = WireClient.connect(core.server().address(), core.server().token())) {
            java.util.concurrent.BlockingQueue<String> heard = new java.util.concurrent.LinkedBlockingQueue<>();
            one.role(CoreRoles.WELCOME, Welcome.class).onSignedIn(() -> heard.add("one"));
            two.role(CoreRoles.WELCOME, Welcome.class).onSignedIn(() -> heard.add("two"));
            two.role(CoreRoles.WELCOME, Welcome.class).demo().get();
            java.util.List<String> both = new java.util.ArrayList<>(java.util.List.of(heard.take()));
            both.add(heard.take());
            both.sort(java.util.Comparator.naturalOrder());
            assertEquals(java.util.List.of("one", "two"), both);
        }
    }

    /**
     * Two windows signing in at once (a slow sign-in in one, the demo in another) must not start two sessions: the one
     * that comes while another is on its way is refused, and once that one failed the next goes ahead.
     */
    @Test
    void aSignInWhileAnotherIsOnItsWayIsRefused() throws Exception {
        java.util.concurrent.CountDownLatch asked = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch answer = new java.util.concurrent.CountDownLatch(1);
        com.sun.net.httpserver.HttpServer slow = com.sun.net.httpserver.HttpServer.create(
                new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(), 0), 0);
        slow.createContext("/", x -> {
            asked.countDown();
            try {
                answer.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            x.sendResponseHeaders(403, -1);
            x.close();
        });
        slow.start();
        try (CoreMain.Running core = new CoreMain.Running(null);
             WireClient one = WireClient.connect(core.server().address(), core.server().token());
             WireClient two = WireClient.connect(core.server().address(), core.server().token())) {
            var onItsWay = one.role(CoreRoles.WELCOME, Welcome.class)
                    .login("http://127.0.0.1:" + slow.getAddress().getPort(), "ana", "secreta");
            asked.await();
            Welcome other = two.role(CoreRoles.WELCOME, Welcome.class);
            assertThrows(java.util.concurrent.ExecutionException.class, () -> other.demo().get(), "one sign-in at a time");
            answer.countDown();
            assertThrows(java.util.concurrent.ExecutionException.class, onItsWay::get, "the slow one failed");
            assertTrue(other.demo().get().signedIn(), "and the next goes ahead");
        } finally {
            answer.countDown();
            slow.stop(0);
        }
    }

    @Test
    void signingOutLeavesTheCoreWaitingForTheNext() throws Exception {
        try (CoreMain.Running core = new CoreMain.Running(null);
             WireClient window = WireClient.connect(core.server().address(), core.server().token())) {
            Welcome welcome = window.role(CoreRoles.WELCOME, Welcome.class);
            java.util.concurrent.BlockingQueue<String> heard = new java.util.concurrent.LinkedBlockingQueue<>();
            welcome.onSignedOut(() -> heard.add("out"));
            welcome.demo().get();
            window.role(CoreRoles.SESSION, Session.class).logout().get();
            assertEquals("out", heard.take());
            assertFalse(welcome.signedIn());
            assertThrows(RuntimeException.class, () -> window.role(CoreRoles.CHAT, ChatService.class).chats(), "withdrawn");
            welcome.demo().get();
            assertFalse(window.role(CoreRoles.CHAT, ChatService.class).chats().isEmpty(), "the next sign-in serves them again");
        }
    }

    @Test
    void aSessionSavedIsRunAtOnce() throws Exception {
        try (CoreMain.Running core = new CoreMain.Running(SessionCore.demo());
             WireClient window = WireClient.connect(core.server().address(), core.server().token())) {
            assertTrue(window.role(CoreRoles.WELCOME, Welcome.class).signedIn());
            assertFalse(window.role(CoreRoles.CHAT, ChatService.class).chats().isEmpty());
        }
    }

    /** The language chosen in a window alone is the core's setting: the core speaks it from then on (its toasts, notices). */
    @Test
    void theCoreSpeaksTheLanguageJustChosen() {
        Settings s = Settings.get();
        String before = s.language();
        java.util.Locale was = I18n.locale();
        Consumer<@Nullable String> following = CoreMain.followLanguage(s);
        try {
            s.set("ui.language", "es");
            assertEquals("es", I18n.locale().getLanguage());
            s.set("ui.language", "en");
            assertEquals("en", I18n.locale().getLanguage());
        } finally {
            s.removeListener(following);
            s.set("ui.language", before);
            I18n.use(was.toLanguageTag());
        }
    }
}
