package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.Sheet;
import app.unichat.service.pages.Book;
import app.unichat.service.pages.Context;
import app.unichat.service.pages.Drawn;
import app.unichat.service.pages.Form;
import app.unichat.service.pages.PageMaker;
import app.unichat.service.pages.Step;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A window's settings as the core keeps them: the pages, the one it shows, what it sets and presses, and who is told. */
class WindowSettingsTest {
    @TempDir
    Path dir;
    private final ToldService svc = new ToldService();
    private final WindowStates states = WindowStates.inMemory();
    private final ManualLater later = new ManualLater();
    private final Preferences before = Core.preferences();

    private WindowViews views() {
        Core.use(new MemoryPreferences(dir));
        return WindowViews.start(svc, states, later, Clock.system(ZoneId.systemDefault()));
    }

    /** Window {@code window}'s settings over {@code book}, pages of the test's own. */
    private static SettingsPages pages(WindowViews views, String window, Book book) {
        views.useBook(book);
        return views.settings(window);
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        Core.use(before);
        svc.stop();
    }

    @Test
    void theNavIsTheThirteenPagesInOrderWithTheOneShown() {
        SettingsPages s = views().settings("w");
        s.show("privacy");
        List<SettingsPages.Nav> nav = s.nav();
        assertEquals(List.of("accounts", "profile", "appearance", "accessibility", "notifications", "privacy", "networks",
                "cloud", "speech", "ai", "gifs", "shortcuts", "about"), nav.stream().map(SettingsPages.Nav::id).toList());
        assertEquals(List.of("privacy"), nav.stream().filter(SettingsPages.Nav::current).map(SettingsPages.Nav::id).toList());
        assertEquals(I18n.t("settings.nav.privacy"), nav.get(5).title());
    }

    @Test
    void showingAPageIsTheWindowsPlace() {
        WindowViews views = views();
        views.settings("w").show("notifications");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "notifications"), states.of("w").place().sheet());
        assertEquals("notifications", views.settings("w").page().id(), "another role of the same window draws it");
        assertEquals(I18n.t("settings.nav.notifications"), views.settings("w").page().title());
        states.of("w").showSheet(new Sheet(Sheet.Kind.SETTINGS, null, "zz"));
        assertEquals("accounts", views.settings("w").page().id(), "a page no longer there draws the first");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> views.settings("w").show("zz"));
        assertEquals(I18n.t("settings.refused"), e.getMessage());
    }

    /** Opening settings with no page named (a window's gear) shows the first: the window needn't know which. */
    @Test
    void showingNoPageShowsTheFirst() {
        WindowViews views = views();
        views.settings("w").show("");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "accounts"), states.of("w").place().sheet());
    }

    @Test
    void aSetIsHeardByEveryWindowOnce() {
        WindowViews views = views();
        AtomicInteger one = new AtomicInteger();
        AtomicInteger two = new AtomicInteger();
        views.settings("w1").onChanged(one::incrementAndGet);
        views.settings("w2").onChanged(two::incrementAndGet);
        views.settings("w1").show("notifications");
        views.settings("w1").set("notifications.preview", "false");
        assertFalse(Core.preferences().notificationPreview());
        assertEquals(0, one.get(), "told after the pause, not at once");
        later.runDue(100);
        assertEquals(1, one.get());
        assertEquals(1, two.get());
        views.settings("w2").onChanged(null);
        views.settings("w1").set("notifications.preview", "true");
        later.runDue(100);
        assertEquals(2, one.get());
        assertEquals(1, two.get(), "a window that stopped listening hears nothing");
    }

    /** A page of the test's own: a button while {@code shown}, which begins a step that says when it is wiped. */
    private static final class Probe implements PageMaker {
        final AtomicBoolean shown = new AtomicBoolean(true);
        final AtomicBoolean wiped = new AtomicBoolean();

        @Override public String id() { return "probe"; }

        @Override public String titleKey() { return "settings.title"; }

        @Override public boolean listed() { return false; }

        @Override
        public Drawn draw(Context c) {
            Form f = new Form(id(), "Probe");
            f.group("");
            if (shown.get()) {
                f.button("go", "Go", SettingsPages.Tone.PLAIN, () -> {
                    c.steps().begin(id(), new Step() {
                        @Override public Drawn draw(Context c2) {
                            Form s = new Form(id(), "Step");
                            s.back();
                            return s.done();
                        }

                        @Override public void wipe() { wiped.set(true); }
                    });
                    return CompletableFuture.completedFuture("");
                });
            }
            return f.done();
        }
    }

    /** Two pages of the test's own: "from" hops to "to" with a press; "to" follows the cloud and goes back to "from". */
    private static final class Hop implements PageMaker {
        private final String id;
        final List<String> left = new java.util.concurrent.CopyOnWriteArrayList<>();

        Hop(String id) { this.id = id; }

        @Override public String id() { return id; }

        @Override public String titleKey() { return "settings.title"; }

        @Override public boolean listed() { return true; }

        @Override public boolean followsCloud() { return "to".equals(id); }

        @Override public String backTo() { return "to".equals(id) ? "from" : ""; }

        @Override public void left(String window) { left.add(window); }

        @Override
        public Drawn draw(Context c) {
            Form f = new Form(id, id);
            f.button("hop", "Hop", SettingsPages.Tone.PLAIN, () -> {
                c.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, null, "to"));
                return CompletableFuture.completedFuture("");
            });
            return f.done();
        }
    }

    /** A press that shows another page ("Recuperar desde la nube") moves as show does; its back button goes back. */
    @Test
    void aPressThatShowsAnotherPageMovesThereAndBackComesBack() throws Exception {
        WindowViews views = views();
        FakeCloud cloud = new FakeCloud();
        views.useSession(new FakeSession(cloud));
        Hop from = new Hop("from");
        Hop to = new Hop("to");
        SettingsPages s = pages(views, "w", new Book(List.of(from, to)));
        s.onChanged(() -> { });
        s.show("from");
        assertEquals(0, cloud.listening());
        s.press("hop", "").get();
        assertEquals("to", s.page().id());
        assertEquals(List.of("w"), from.left, "what the page left waits no more");
        assertEquals(1, cloud.listening(), "the page shown now follows the cloud");
        s.back();
        assertEquals("from", s.page().id(), "back to the page it was reached from");
        assertEquals(List.of("w"), to.left);
        assertEquals(0, cloud.listening());
        s.back(); // a page reached from none: nothing
        assertEquals("from", s.page().id());
    }

    /** The sheet moved off Settings by any role (the web's ✕, another sheet): the page is left, the cloud unheard, its step wiped. */
    @Test
    void movingOffSettingsLeavesThePageAndEndsItsStep() throws Exception {
        WindowViews views = views();
        FakeCloud cloud = new FakeCloud();
        views.useSession(new FakeSession(cloud));
        Hop to = new Hop("to");
        Probe probe = new Probe();
        SettingsPages s = pages(views, "w", new Book(List.of(to, probe)));
        s.onChanged(() -> { });
        s.show("to");
        assertEquals(1, cloud.listening());
        states.of("w").closeSheet();
        assertEquals(List.of("w"), to.left, "what the page waited for stops (a browser sign-in holds a port)");
        assertEquals(0, cloud.listening(), "nobody looking, the cloud is unheard");
        s.show("probe");
        s.press("go", "").get();
        states.of("w").showSheet(new Sheet(Sheet.Kind.NEW_CHAT, null, ""));
        assertTrue(probe.wiped.get(), "another sheet in its place ends the step");
    }

    /** A window already on a page when the core started (its place restored, a tab reloaded on it) leaves it when it moves. */
    @Test
    void aPageShownBeforeAnyMoveIsLeftToo() throws Exception {
        states.of("w").showSheet(new Sheet(Sheet.Kind.SETTINGS, null, "to")); // before these views hear anything
        WindowViews views = views();
        Hop to = new Hop("to");
        SettingsPages s = pages(views, "w", new Book(List.of(new Hop("from"), to)));
        assertEquals("to", s.page().id());
        s.show("from");
        assertEquals(List.of("w"), to.left);
    }

    /** A tab on its chats listens to its settings from the start: it hears no cloud until it shows a page that follows it. */
    @Test
    void listeningOffSettingsHearsNoCloud() {
        WindowViews views = views();
        FakeCloud cloud = new FakeCloud();
        views.useSession(new FakeSession(cloud));
        SettingsPages s = pages(views, "w", new Book(List.of(new Hop("to"))));
        s.onChanged(() -> { });
        assertEquals(0, cloud.listening(), "the chat list shows, not a page");
    }

    /** A window that stops listening (minimised) leaves nothing: a sign-in in the browser goes on; its close leaves once. */
    @Test
    void stoppingListeningLeavesNothingAndTheCloseLeavesOnce() {
        WindowViews views = views();
        Hop to = new Hop("to");
        SettingsPages s = pages(views, "w", new Book(List.of(new Hop("from"), to)));
        s.show("to");
        s.onChanged(() -> { });
        s.onChanged(null); // minimised
        s.onChanged(null); // and closed: the Java window stops listening on each
        assertEquals(List.of(), to.left, "still on the page");
        s.onChanged(() -> { });
        states.of("w").closeSheet();
        assertEquals(List.of("w"), to.left);
    }

    /** A window gone (a tab closed) leaves the page it showed: that is the only way a closed tab leaves it. */
    @Test
    void aWindowGoneLeavesItsPage() {
        WindowViews views = views();
        Hop to = new Hop("to");
        SettingsPages s = pages(views, "w", new Book(List.of(new Hop("from"), to)));
        s.show("to");
        states.gone("w");
        assertEquals(List.of("w"), to.left);
    }

    /** A session ending (signed out from anywhere) leaves the page every window shows. */
    @Test
    void aSessionEndingLeavesThePagesShown() {
        WindowViews views = views();
        Hop to = new Hop("to");
        SettingsPages s = pages(views, "w", new Book(List.of(new Hop("from"), to)));
        s.show("to");
        WindowViews.forget(svc);
        assertEquals(List.of("w"), to.left);
    }

    /** A move while a window's cloud is being decided waits for it, and comes last: a window on its chats hears no cloud. */
    @Test
    void aMoveWhileTheCloudIsDecidedWaitsForIt() throws Exception {
        WindowViews views = views();
        FakeCloud cloud = new FakeCloud();
        views.useSession(new FakeSession(cloud));
        Gated gated = new Gated();
        SettingsPages s = pages(views, "w", new Book(List.of(gated)));
        s.show("gated");
        gated.armed = true;
        Thread listening = Thread.ofPlatform().start(() -> s.onChanged(() -> { }));
        gated.entered.await();
        Thread moving = Thread.ofPlatform().start(() -> states.of("w").closeSheet());
        while (moving.getState() != Thread.State.BLOCKED && moving.getState() != Thread.State.TERMINATED
                && !Thread.currentThread().isInterrupted()) {
            Thread.onSpinWait(); // the move is either waiting for the decision, or (unlocked) already done
        }
        gated.go.countDown();
        listening.join(); // lesson-ok: test-future-join (a Thread, which JUnit's timeout can interrupt)
        moving.join(); // lesson-ok: test-future-join (a Thread, which JUnit's timeout can interrupt)
        assertEquals(0, cloud.listening(), "the move came last: a window on its chats hears no cloud");
        assertEquals(List.of("w"), gated.left);
    }

    /** A page that follows the cloud and, once armed, holds the first decision until the test lets it go. */
    private static final class Gated implements PageMaker {
        final java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        final java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
        final List<String> left = new java.util.concurrent.CopyOnWriteArrayList<>();
        volatile boolean armed;

        @Override public String id() { return "gated"; }

        @Override public String titleKey() { return "settings.title"; }

        @Override public boolean listed() { return true; }

        @Override
        public boolean followsCloud() {
            if (armed) {
                armed = false;
                entered.countDown();
                try {
                    go.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return true;
        }

        @Override public void left(String window) { left.add(window); }

        @Override public Drawn draw(Context c) { return new Form("gated", "Gated").done(); }
    }

    /** A move told late (two threads) settles on the place as it is now, never the one it carried. */
    @Test
    void aMoveToldLateSettlesOnThePlaceNow() {
        WindowViews views = views();
        Hop from = new Hop("from");
        Hop to = new Hop("to");
        SettingsPages s = pages(views, "w", new Book(List.of(from, to)));
        s.show("from");
        s.show("to");
        Place stale = states.of("w").place().withSheet(new Sheet(Sheet.Kind.SETTINGS, null, "from"));
        views.heard().accept("w", stale);
        assertEquals(List.of(), to.left, "\"to\" is still the page shown");
        s.show("from");
        assertEquals(List.of("w"), to.left);
    }

    /** A window gone (a tab closed) takes its steps with it: nothing it was shown, a recovery code, outlives it. */
    @Test
    void aWindowGoneTakesItsStepsWithIt() throws Exception {
        WindowViews views = views();
        Probe probe = new Probe();
        SettingsPages s = pages(views, "w", new Book(List.of(probe)));
        s.show("probe");
        s.press("go", "").get();
        states.gone("w");
        assertTrue(probe.wiped.get(), "its secrets went with it");
        assertEquals("Probe", s.page().title(), "back, it shows the page itself");
    }

    @Test
    void aPressOnAnItemNoLongerShownIsRefused() {
        WindowViews views = views();
        Probe probe = new Probe();
        SettingsPages s = pages(views, "w", new Book(List.of(probe)));
        s.show("probe");
        assertEquals("go", s.page().groups().getFirst().items().getFirst().id());
        probe.shown.set(false);
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> s.press("go", ""));
        assertEquals(I18n.t("settings.gone"), e.getMessage());
    }

    @Test
    void showingAnotherPageEndsTheStepAndWipesIt() throws Exception {
        WindowViews views = views();
        Probe probe = new Probe();
        SettingsPages s = pages(views, "w", new Book(List.of(probe)));
        s.show("probe");
        s.press("go", "").get();
        assertEquals("Step", s.page().title());
        assertEquals(I18n.t("common.back"), s.page().back());
        s.show("probe");
        assertTrue(probe.wiped.get(), "the step's secrets went with it");
        assertEquals("Probe", s.page().title());
        assertEquals("", s.page().back());
    }

    @Test
    void backLeavesTheStep() throws Exception {
        WindowViews views = views();
        Probe probe = new Probe();
        SettingsPages s = pages(views, "w", new Book(List.of(probe)));
        s.show("probe");
        s.press("go", "").get();
        s.back();
        assertEquals("Probe", s.page().title());
        assertTrue(probe.wiped.get());
        s.back(); // on a page, nothing
        assertEquals("Probe", s.page().title());
    }

    @Test
    void aStepIsTheWindowsOwn() throws Exception {
        WindowViews views = views();
        Probe probe = new Probe();
        Book book = new Book(List.of(probe));
        SettingsPages one = pages(views, "w1", book);
        SettingsPages two = pages(views, "w2", book);
        one.show("probe");
        two.show("probe");
        one.press("go", "").get();
        assertEquals("Step", one.page().title());
        assertEquals("Probe", two.page().title());
        WindowState unused = states.of("w3");
        assertEquals(Sheet.NONE, unused.place().sheet());
    }
}
