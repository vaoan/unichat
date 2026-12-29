package app.unichat.wire;

import app.unichat.api.Transcript;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A role called across the wire is the role called here: values, futures, failures, listeners and the roles it hands out. */
class WireRoundTripTest {
    /** A role as the boundary's are: plain values, a future, a listener, another role handed out. */
    interface Shop {
        String greet(String name);

        int count(List<String> items);

        @Nullable String nothing();

        CompletableFuture<Integer> later(int n);

        CompletableFuture<String> failsLater();

        void fails() throws IOException;

        Chat chat(String id);

        List<Message> messages(Chat chat);

        Transcript transcript(boolean done);

        Map<String, Instant> when(Path p);

        void addListener(Consumer<String> l);

        void removeListener(Consumer<String> l);

        void shout(String what);

        Till till();

        /** Answers once the shop lets it ({@code RealShop.hold}): a core that hangs. */
        String held() throws InterruptedException;

        /** Whether {@code t} is the till this shop handed out. */
        boolean ours(Till t);

        /** Asks {@code what} for a word: a callback that answers, which the wire can't carry. */
        void ask(java.util.function.Supplier<String> what);

        java.util.Optional<Chat> maybe(boolean there);

        CompletableFuture<Integer> job(java.util.function.DoubleConsumer progress);

        /** The one told of trouble: another replaces it, null takes it away. */
        void onTrouble(@Nullable Consumer<String> told);

        CompletableFuture<java.util.Optional<String>> maybeLater(boolean there);

        default String twice(String s) { return greet(s) + greet(s); }

        /** Sends {@code text}: what a window could send a number for. */
        void sendText(String chatId, String text);

        /** A receipt the shop gets wrong: its id null where the contract says never. */
        Receipt broken();

        /** A job the shop never finishes. */
        CompletableFuture<Integer> never();
    }

    /** A value whose id is never null. */
    record Receipt(String id) {}

    @FunctionalInterface
    interface Till {
        int total();
    }

    static final class RealShop implements Shop {
        final List<String> sent = new CopyOnWriteArrayList<>();

        @Override public void sendText(String chatId, String text) { sent.add(chatId + " " + text); }

        @Override public CompletableFuture<Integer> never() { return new CompletableFuture<>(); }

        @SuppressWarnings("NullAway") // the broken answer the test wants the contract to catch
        @Override public Receipt broken() { return new Receipt(null); }

        volatile @Nullable Consumer<String> trouble;

        @Override public void onTrouble(@Nullable Consumer<String> told) {
            trouble = told;
            if (told == null) removed.countDown();
        }

        @Override public CompletableFuture<Integer> job(java.util.function.DoubleConsumer progress) {
            progress.accept(0.5);
            return CompletableFuture.completedFuture(7);
        }

        @Override public java.util.Optional<Chat> maybe(boolean there) { return there ? java.util.Optional.of(new Chat("!x")) : java.util.Optional.empty(); }

        @Override public CompletableFuture<java.util.Optional<String>> maybeLater(boolean there) {
            return CompletableFuture.completedFuture(there ? java.util.Optional.of("hola") : java.util.Optional.empty());
        }

        final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();

        @Override public String greet(String name) { return "hola " + name; }
        @Override public int count(List<String> items) { return items.size(); }
        @Override public @Nullable String nothing() { return null; }
        @Override public CompletableFuture<Integer> later(int n) { return CompletableFuture.supplyAsync(() -> n * 2); }
        @Override public CompletableFuture<String> failsLater() { return CompletableFuture.failedFuture(new IOException("sin red")); }
        @Override public void fails() throws IOException { throw new IOException("roto"); }
        @Override public Chat chat(String id) {
            Chat c = new Chat(id);
            c.setTitle("Ana");
            c.setNetwork(Network.WHATSAPP);
            c.setUnreadCount(3);
            return c;
        }
        @Override public List<Message> messages(Chat chat) {
            Message m = new Message("m1", chat.id(), "@ana", "Ana", false, Instant.ofEpochSecond(100));
            m.setBody("hola " + chat.title());
            return List.of(m);
        }
        @Override public Transcript transcript(boolean done) { return done ? new Transcript.Done("texto") : new Transcript.Working("oyendo"); }
        @Override public Map<String, Instant> when(Path p) { return Map.of(p.toString(), Instant.ofEpochSecond(5)); }
        @Override public void addListener(Consumer<String> l) { listeners.add(l); }
        /** Counted down by each listener the core takes away (a listener removed, the one told of trouble set to null). */
        volatile java.util.concurrent.CountDownLatch removed = new java.util.concurrent.CountDownLatch(0);

        @Override public void removeListener(Consumer<String> l) {
            listeners.remove(l);
            removed.countDown();
        }
        @Override public void shout(String what) { for (Consumer<String> l : listeners) l.accept(what); }
        private final Till till = () -> 42;

        @Override public Till till() { return till; }

        @Override public boolean ours(Till t) { return t == till; }

        /** Let go to answer {@link #held}. */
        final java.util.concurrent.CountDownLatch hold = new java.util.concurrent.CountDownLatch(1);

        @Override public String held() throws InterruptedException {
            hold.await();
            return "ya";
        }

        @Override public void ask(java.util.function.Supplier<String> what) { var _ = what.get(); }
    }

    private final RealShop real = new RealShop();
    private WireServer server;
    private WireClient client;
    private Shop shop;

    @BeforeEach
    void start() throws IOException {
        server = WireServer.start(Map.of("shop", new WireServer.Role(Shop.class, real)));
        client = WireClient.connect(server.address(), server.token());
        shop = client.role("shop", Shop.class);
    }

    @AfterEach
    void stop() {
        client.close();
        server.close();
    }

    @Test
    void plainValuesGoAndComeBack() {
        assertEquals("hola Ana", shop.greet("Ana"));
        assertEquals(2, shop.count(List.of("a", "b")));
        assertNull(shop.nothing());
        assertEquals("hola Bohola Bo", shop.twice("Bo"));
        Path x = Path.of("chats", "x").toAbsolutePath();
        assertEquals(Map.of(x.toString(), Instant.ofEpochSecond(5)), shop.when(x));
    }

    @Test
    void theModelCrossesAsACopy() {
        Chat c = shop.chat("!c");
        assertEquals("!c", c.id());
        assertEquals("Ana", c.title());
        assertEquals(Network.WHATSAPP, c.network());
        assertEquals(3, c.unreadCount());
        Message m = shop.messages(c).getFirst();
        assertEquals("hola Ana", m.body());
        assertEquals(Instant.ofEpochSecond(100), m.timestamp());
        assertEquals("!c", m.chatId());
    }

    @Test
    void oneOfASealedFamilyArrivesAsItself() {
        assertEquals(new Transcript.Done("texto"), shop.transcript(true));
        assertInstanceOf(Transcript.Working.class, shop.transcript(false));
    }

    @Test
    void aFutureEndsAsItDidThere() throws Exception {
        assertEquals(42, shop.later(21).get());
        ExecutionException e = assertThrows(ExecutionException.class, () -> shop.failsLater().get());
        assertInstanceOf(IOException.class, e.getCause());
        assertEquals("sin red", app.unichat.Present.of(e.getCause()).getMessage());
    }

    @Test
    void aFailureIsTheOneDeclared() {
        IOException e = assertThrows(IOException.class, shop::fails);
        assertEquals("roto", e.getMessage());
    }

    @Test
    void aListenerHearsWhatHappensThereUntilItsRemoved() throws Exception {
        java.util.concurrent.BlockingQueue<String> heard = new LinkedBlockingQueue<>();
        Consumer<String> l = heard::add;
        shop.addListener(l);
        shop.shout("uno");
        assertEquals("uno", heard.take());
        shop.removeListener(l);
        assertTrue(real.listeners.isEmpty(), "the same listener removed there");
    }

    /** A window let go is freed: a callback it removed is held by neither side, or the window it belongs to stays in memory. */
    @Test
    void aRemovedListenerIsHeldByNeitherSide() {
        Consumer<String> l = x -> { };
        shop.addListener(l);
        assertEquals(1, client.callbacksHeld());
        assertEquals(1, server.callbacksHeld());
        shop.removeListener(l);
        assertEquals(0, client.callbacksHeld(), "the window's side");
        assertEquals(0, server.callbacksHeld(), "the core's side");
    }

    @Test
    void aRoleHandedOutIsCalledThereToo() {
        Till t = shop.till();
        assertEquals(42, t.total());
        assertSame(t, t, "a proxy");
    }

    /** What may be there or not (a link's preview) goes as it is, there or not, also in a future. */
    @Test
    void whatMayBeThereOrNotGoesAsItIs() throws Exception {
        assertEquals("!x", shop.maybe(true).orElseThrow().id());
        assertTrue(shop.maybe(false).isEmpty());
        assertEquals(java.util.Optional.of("hola"), shop.maybeLater(true).get());
        assertEquals(java.util.Optional.empty(), shop.maybeLater(false).get());
    }

    /** A callback for a job (its progress) is held while the job runs: each picture asks with one, and none may stay. */
    @Test
    void aJobsCallbackIsLetGoWhenTheJobEnds() throws Exception {
        assertEquals(7, shop.job(p -> { }).get());
        assertEquals(0, server.callbacksHeld(), "the core's side");
        assertEquals(0, client.callbacksHeld(), "the window's side");
    }

    /** A callback set with "on…" is the only one there: the one it replaces, or that null takes away, is held by nobody. */
    @Test
    void aCallbackSetInPlaceOfAnotherLetsTheOtherGo() {
        shop.onTrouble(x -> { });
        shop.onTrouble(x -> { });
        assertEquals(1, client.callbacksHeld(), "the window's side holds the latest");
        assertEquals(1, server.callbacksHeld(), "so does the core's");
        assertNotNull(real.trouble, "the core holds it");
        shop.onTrouble(null);
        assertNull(real.trouble, "null reaches the core as null");
        assertEquals(0, client.callbacksHeld());
        assertEquals(0, server.callbacksHeld());
    }

    /** A role the core handed out, given back, is the core's own (an AI program to learn with), not a callback to the window. */
    @Test
    void aRoleHandedOutComesBackAsItself() {
        assertTrue(shop.ours(shop.till()));
    }

    /** A callback runs where it was made and the core hears nothing back: one that answers is refused, loudly, at once. */
    @Test
    void aCallbackThatAnswersIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> shop.ask(() -> "hola"));
    }

    /** The same role asked for again (a page reloaded) is one handle: handles are never freed, so they must not pile up. */
    @Test
    void theSameRoleHandedOutAgainIsOneHandle() {
        for (int i = 0; i < 5; i++) assertEquals(42, shop.till().total());
        assertEquals(1L, server.rolesHandedOut());
    }

    /**
     * A window that goes (quits, crashes) takes its callbacks with it: the core lets go of what it left registered,
     * and another window on the same core, whose callbacks have the same ids, still hears its own.
     */
    @Test
    void aWindowThatGoesTakesItsCallbacksWithIt() throws Exception {
        try (WireServer s = WireServer.start(Map.of("shop", new WireServer.Role(Shop.class, real)), 0,
                new WireServer.Limits(1 << 20, 1000, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMillis(20)))) {
            WireClient staying = WireClient.connect(s.address(), s.token()); // NOPMD: CloseResource, closed at the end: the test is about when
            WireClient going = WireClient.connect(s.address(), s.token()); // NOPMD: CloseResource, its closing is what the test does
            java.util.concurrent.BlockingQueue<String> heard = new LinkedBlockingQueue<>();
            staying.role("shop", Shop.class).addListener(heard::add);
            going.role("shop", Shop.class).addListener(x -> heard.add("the window that went: " + x));
            going.role("shop", Shop.class).onTrouble(x -> { });
            assertEquals(2, real.listeners.size());
            real.removed = new java.util.concurrent.CountDownLatch(2); // both of the window's: its listener, its on…
            going.close();
            real.removed.await();
            assertEquals(1, real.listeners.size());
            assertNull(real.trouble, "what it set with on… is taken away too");
            assertEquals(1, s.callbacksHeld(), "only the staying window's");
            real.shout("hola");
            assertEquals("hola", heard.take());
            staying.close();
        }
    }

    /**
     * A tab reloaded keeps its window id and opens its events again before the core notices the old ones went: what the
     * page before the reload registered is let go then, never kept for a page that's gone (each reload added a listener).
     */
    @Test
    void aReloadLetsGoOfWhatThePageBeforeItRegistered() throws Exception {
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient(); // NOPMD: CloseResource, shutdownNow in finally: close() waits for open streams
        try (WireServer s = WireServer.start(Map.of("shop", new WireServer.Role(Shop.class, real)))) {
            var _ = events(http, s, "tab"); // the page before the reload: its stream stays open
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"addListener\",\"args\":[{\"callback\":\"load-1\"}]}");
            assertEquals(1, real.listeners.size());
            var _ = events(http, s, "tab"); // the reload, while the old stream is still open
            assertEquals(0, real.listeners.size(), "the page before it registered nothing that stays");
            assertEquals(0, s.callbacksHeld());
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"addListener\",\"args\":[{\"callback\":\"load-2\"}]}");
            assertEquals(1, real.listeners.size(), "the new page's own");
        } finally {
            http.shutdownNow();
        }
    }

    /** The core knows which windows are there, and hears each one go, however it goes (closed, killed). */
    @Test
    void aWindowIsThereWhileItsEventsAreOpenAndItsGoingIsTold() throws Exception {
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient(); // NOPMD: CloseResource, shutdownNow in finally: close() waits for open streams
        // A window gone is noticed by writing to it: a quick ping notices it soon.
        try (WireServer s = WireServer.start(Map.of("shop", new WireServer.Role(Shop.class, real)), 0,
                new WireServer.Limits(1 << 20, 1000, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMillis(20)))) {
            CompletableFuture<String> gone = new CompletableFuture<>();
            s.onGone(gone::complete);
            assertFalse(s.listens("win"));
            var stream = events(http, s, "win");
            assertTrue(s.listens("win"));
            assertFalse(s.listens("other"));
            stream.body().close(); // the window's program ended
            assertEquals("win", gone.get());
            assertFalse(s.listens("win"));
        } finally {
            http.shutdownNow();
        }
    }

    private static java.net.http.HttpResponse<java.io.InputStream> events(java.net.http.HttpClient http, WireServer s, String window)
            throws IOException, InterruptedException {
        var r = http.send(java.net.http.HttpRequest.newBuilder(java.net.URI.create(s.address() + "events?window=" + window
                + "&token=" + s.token() + "&contract=" + Contract.CURRENT)).build(), java.net.http.HttpResponse.BodyHandlers.ofInputStream());
        var _ = r.body().readNBytes(": ready\n\n".length()); // open, and the core has done what opening does
        return r;
    }

    private static void rpc(java.net.http.HttpClient http, WireServer s, String window, String call) throws IOException, InterruptedException {
        var r = http.send(java.net.http.HttpRequest.newBuilder(s.address().resolve("rpc")).header("Authorization", "Bearer " + s.token())
                .header(WireServer.CONTRACT, Contract.CURRENT.toString()).header(WireServer.WINDOW, window)
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(call)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        assertTrue(r.body().contains("\"ok\":true"), r.body());
    }

    /** A core that ends (killed, crashed) is noticed by its window at once, to tell the person and close. */
    @Test
    void aCoreThatGoesIsNoticed() throws Exception {
        CompletableFuture<Void> lost = new CompletableFuture<>();
        client.onLost(() -> lost.complete(null));
        server.close();
        lost.get();
    }

    /** A window that ends by itself was not left by its core: nothing to tell. */
    @Test
    void aWindowClosedByItselfLosesNothing() throws Exception {
        WireClient other = WireClient.connect(server.address(), server.token()); // NOPMD: CloseResource, its closing is what the test does
        boolean[] lost = new boolean[1];
        other.onLost(() -> lost[0] = true);
        other.close();
        server.close(); // would tell, were it still listening
        assertFalse(lost[0]);
    }

    /** A core that hangs doesn't hang its window: a call that gets no answer ends with a failure. */
    @Test
    void aCallTheCoreNeverAnswersEnds() throws Exception {
        try (WireClient impatient = WireClient.connect(server.address(), server.token(), java.time.Duration.ofMillis(200))) {
            Shop s = impatient.role("shop", Shop.class);
            assertThrows(Exception.class, s::held);
        } finally {
            real.hold.countDown();
        }
    }

    @Test
    void aRoleServedLaterCanBeCalled() {
        Shop later = client.role("later", Shop.class);
        assertThrows(RuntimeException.class, () -> later.greet("Ana"), "not served yet");
        server.serve("later", new WireServer.Role(Shop.class, real));
        assertEquals(shop.greet("Ana"), later.greet("Ana"));
    }

    /**
     * The window kept one id per listener whatever the role, and let it go on any role's remove: a listener given to
     * two roles and taken from one stopped hearing the other, which then kept it for good.
     */
    @Test
    void aListenerGivenToTwoRolesAndTakenFromOneStillHearsTheOther() throws InterruptedException {
        RealShop other = new RealShop();
        server.serve("other", new WireServer.Role(Shop.class, other));
        Shop second = client.role("other", Shop.class);
        java.util.concurrent.BlockingQueue<String> heard = new LinkedBlockingQueue<>();
        Consumer<String> l = heard::add;
        shop.addListener(l);
        second.addListener(l);
        second.removeListener(l);
        assertEquals(0, other.listeners.size());
        real.shout("uno");
        assertEquals("uno", heard.take(), "the first role still reaches it");
        shop.removeListener(l);
        assertEquals(0, real.listeners.size(), "and its own remove takes it away");
        assertEquals(0, client.callbacksHeld(), "the window's side");
        assertEquals(0, server.callbacksHeld(), "the core's side");
    }

    /** A callback given to an "on…" and to an "add…" of one role: another in the "on…" leaves the add's in place. */
    @Test
    void anOnReplacedLeavesTheSameCallbacksAddInPlace() throws IOException, InterruptedException {
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient(); // NOPMD: CloseResource, shutdownNow in finally: close() waits for open streams
        try (WireServer s = WireServer.start(Map.of("shop", new WireServer.Role(Shop.class, real)))) {
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"onTrouble\",\"args\":[{\"callback\":\"c1\"}]}");
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"addListener\",\"args\":[{\"callback\":\"c1\"}]}");
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"onTrouble\",\"args\":[{\"callback\":\"c2\"}]}");
            assertEquals(1, real.listeners.size());
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"removeListener\",\"args\":[{\"callback\":\"c1\"}]}");
            assertEquals(0, real.listeners.size(), "the same callback the add gave, so its remove takes it");
            assertEquals(1, s.callbacksHeld(), "only the on…'s c2");
        } finally {
            http.shutdownNow();
        }
    }

    /** Two roles of one kind each with the window's "on…": the second took the first's place, which outlived the window. */
    @Test
    void twoRolesOnsAreEachUndoneWhenTheWindowGoes() throws IOException, InterruptedException {
        RealShop other = new RealShop();
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient(); // NOPMD: CloseResource, shutdownNow in finally: close() waits for open streams
        try (WireServer s = WireServer.start(Map.of("shop", new WireServer.Role(Shop.class, real), "other", new WireServer.Role(Shop.class, other)))) {
            var _ = events(http, s, "tab");
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"onTrouble\",\"args\":[{\"callback\":\"c1\"}]}");
            rpc(http, s, "tab", "{\"role\":\"other\",\"method\":\"onTrouble\",\"args\":[{\"callback\":\"c2\"}]}");
            var _ = events(http, s, "tab"); // a reload: the page before it goes
            assertNull(real.trouble, "the first role's let go");
            assertNull(other.trouble, "and the second's");
        } finally {
            http.shutdownNow();
        }
    }

    /** The window went while its add was on its way to the role: back, the add finds it gone and undoes itself. */
    @Test
    void aWindowGoneWhileItsAddIsOnItsWayLeavesNothing() throws Exception {
        java.util.concurrent.CountDownLatch begun = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch open = new java.util.concurrent.CountDownLatch(1);
        Shop slow = (Shop) java.lang.reflect.Proxy.newProxyInstance(Shop.class.getClassLoader(), new Class<?>[] {Shop.class}, (p, m, a) -> { // NOPMD: UseProperClassLoader, where its interface is
            if (m.getName().equals("addListener")) {
                begun.countDown();
                open.await();
            }
            return m.invoke(real, a);
        });
        java.net.http.HttpClient http = java.net.http.HttpClient.newHttpClient(); // NOPMD: CloseResource, shutdownNow in finally: close() waits for open streams
        try (WireServer s = WireServer.start(Map.of("shop", new WireServer.Role(Shop.class, slow)))) {
            var _ = events(http, s, "tab");
            CompletableFuture<Void> adding = CompletableFuture.runAsync(() -> {
                try {
                    rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"addListener\",\"args\":[{\"callback\":\"c1\"}]}");
                } catch (IOException | InterruptedException e) {
                    throw new java.util.concurrent.CompletionException(e);
                }
            });
            begun.await();
            var _ = events(http, s, "tab"); // a reload: what the page before it registered is let go
            open.countDown();
            adding.get();
            assertEquals(0, real.listeners.size(), "the role holds nothing of the page that went");
            assertEquals(0, s.callbacksHeld());
            rpc(http, s, "tab", "{\"role\":\"shop\",\"method\":\"addListener\",\"args\":[{\"callback\":\"c1\"}]}");
            assertEquals(1, real.listeners.size(), "and the new page's c1 is given");
        } finally {
            http.shutdownNow();
        }
    }

    @Test
    void aRoleWithdrawnIsGoneAndItsCallbacksToo() throws InterruptedException {
        RealShop other = new RealShop();
        server.serve("other", new WireServer.Role(Shop.class, other));
        Shop mine = client.role("other", Shop.class);
        java.util.concurrent.BlockingQueue<String> heard = new LinkedBlockingQueue<>();
        mine.addListener(heard::add);
        other.shout("uno");
        assertEquals("uno", heard.take());
        server.withdraw("other");
        assertThrows(RuntimeException.class, () -> mine.greet("Ana"), "gone");
        assertEquals(0, server.callbacksOf("other"), "its callbacks went with it");
    }

    @Test
    void everyWindowHearsTheRolesChange() throws IOException, InterruptedException {
        try (WireClient second = WireClient.connect(server.address(), server.token())) {
            java.util.concurrent.BlockingQueue<String> first = new LinkedBlockingQueue<>();
            java.util.concurrent.BlockingQueue<String> other = new LinkedBlockingQueue<>();
            client.onRoles(() -> first.add("roles"));
            second.onRoles(() -> other.add("roles"));
            shop.addListener(s -> { }); // both have their events open
            second.role("shop", Shop.class).addListener(s -> { });
            server.serve("later", new WireServer.Role(Shop.class, real));
            assertEquals("roles", first.take());
            assertEquals("roles", other.take());
            server.withdraw("later");
            assertEquals("roles", first.take());
        }
    }

    /** Each window over the wire has its own place in the core, and only it hears its place change. */
    @Test
    void twoWindowsOverTheWireKeepTheirOwnPlace(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        app.unichat.service.WindowStates states = new app.unichat.service.WindowStates(dir.resolve("windows.json"));
        try (WireServer s = WireServer.start(Map.of(CoreRoles.WINDOW,
                     new WireServer.Role(app.unichat.api.WindowState.class, states.of("unnamed"), states::of)));
             WireClient a = WireClient.connect(s.address(), s.token());
             WireClient b = WireClient.connect(s.address(), s.token())) {
            app.unichat.api.WindowState mine = a.role(CoreRoles.WINDOW, app.unichat.api.WindowState.class);
            app.unichat.api.WindowState theirs = b.role(CoreRoles.WINDOW, app.unichat.api.WindowState.class);
            java.util.concurrent.BlockingQueue<app.unichat.api.WindowState.Place> heard = new LinkedBlockingQueue<>();
            java.util.concurrent.BlockingQueue<app.unichat.api.WindowState.Place> heardByB = new LinkedBlockingQueue<>();
            mine.onPlace(heard::add);
            theirs.onPlace(heardByB::add);
            theirs.open("!two");
            mine.open("!one");
            assertEquals("!one", heard.take().chatId());
            assertEquals("!one", mine.place().chatId());
            assertEquals("!two", theirs.place().chatId());
            assertEquals("!two", heardByB.take().chatId());
            theirs.open("!three"); // B's next is its own: A's change never came in between
            assertEquals("!three", heardByB.take().chatId());
            mine.setDraft("!one", "hola");
            assertEquals("hola", theirs.draft("!one"), "a draft is the chat's");
        } finally {
            states.flush(); // its writer is done before the folder goes
        }
    }

    /** A window named by its creator (the Java window is "java") finds its place under that name in the core, as it left it. */
    @Test
    void aWindowNamedByItsCreatorKeepsItsPlaceUnderThatName(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        app.unichat.service.WindowStates states = new app.unichat.service.WindowStates(dir.resolve("windows.json"));
        try (WireServer s = WireServer.start(Map.of(CoreRoles.WINDOW,
                     new WireServer.Role(app.unichat.api.WindowState.class, states.of("unnamed"), states::of)))) {
            try (WireClient java = WireClient.connect(s.address(), s.token(), "java")) {
                app.unichat.api.WindowState mine = java.role(CoreRoles.WINDOW, app.unichat.api.WindowState.class);
                mine.open("!one");
                mine.scrolledTo("!one", "$m7");
            }
            assertEquals("!one", states.of("java").place().chatId(), "kept under the name the window was given");
            try (WireClient again = WireClient.connect(s.address(), s.token(), "java")) {
                app.unichat.api.WindowState mine = again.role(CoreRoles.WINDOW, app.unichat.api.WindowState.class);
                assertEquals("!one", mine.place().chatId(), "the next window of that name finds it");
                assertEquals("$m7", mine.scrolled("!one"));
            }
            assertThrows(IllegalArgumentException.class, () -> WireClient.connect(s.address(), s.token(), "no spaces/or slashes"));
            assertThrows(IllegalArgumentException.class, () -> WireClient.connect(s.address(), s.token(), ""));
        } finally {
            states.flush(); // its writer is done before the folder goes
        }
    }

    @Test
    void anArgumentThatBreaksTheContractIsRefusedBeforeTheCore() throws IOException, InterruptedException {
        String body = "{\"role\":\"shop\",\"method\":\"sendText\",\"args\":[\"!c\",42]}";
        java.net.http.HttpResponse<String> r;
        try (java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build()) {
            r = http.send(java.net.http.HttpRequest.newBuilder(server.address().resolve("rpc"))
                .header("Authorization", "Bearer " + server.token()).header(WireServer.CONTRACT, Contract.CURRENT.toString())
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(), java.net.http.HttpResponse.BodyHandlers.ofString());
        }
        assertTrue(r.body().contains("\"type\":\"contract\""), r.body());
        assertTrue(r.body().contains("$.args[1]: expected string, got number"), r.body());
        assertTrue(real.sent.isEmpty(), "the role never ran");
    }

    @Test
    void inTestsAnAnswerThatBreaksTheContractFailsLoudly() {
        assertTrue(ContractCheck.strict(), "surefire runs the checks strict");
        long walked = ContractCheck.answersWalked();
        RuntimeException e = assertThrows(RuntimeException.class, shop::broken);
        assertTrue(String.valueOf(e.getMessage()).contains("$.value.id: expected string, got null"), String.valueOf(e.getMessage()));
        assertTrue(ContractCheck.answersWalked() > walked, "the answer was walked");
    }

    @Test
    void aDevelopersRunLogsAWrongAnswerAndGoesOn() {
        String was = System.getProperty(ContractCheck.PROPERTY);
        System.setProperty(ContractCheck.PROPERTY, "log");
        try {
            long walked = ContractCheck.answersWalked();
            assertNull(shop.broken().id(), "logged, not refused");
            assertEquals(walked + 1, ContractCheck.answersWalked(), "the core's side walked it");
        } finally {
            System.setProperty(ContractCheck.PROPERTY, was == null ? "strict" : was);
        }
    }

    @Test
    void theShippedAppWalksNoAnswer() {
        String was = System.getProperty(ContractCheck.PROPERTY);
        System.clearProperty(ContractCheck.PROPERTY); // as the installed app runs: walking each answer was most of an idle core's time
        try {
            long walked = ContractCheck.answersWalked();
            assertNull(shop.broken().id(), "answered as the core gave it");
            assertEquals(walked, ContractCheck.answersWalked(), "no answer was walked");
        } finally {
            System.setProperty(ContractCheck.PROPERTY, was == null ? "strict" : was);
        }
    }

    @Test
    void aWindowThatClosesWhileAJobIsPendingClosesAtOnce() throws IOException {
        WireClient leaving = WireClient.connect(server.address(), server.token()); // NOPMD: CloseResource, its closing is what the test does
        CompletableFuture<Integer> pending = leaving.role("shop", Shop.class).never();
        leaving.close(); // hung for good while the core held the job's answer
        assertThrows(ExecutionException.class, pending::get, "the job's answer will never come: it fails");
    }
}
