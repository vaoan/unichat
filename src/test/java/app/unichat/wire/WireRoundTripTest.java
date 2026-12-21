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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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

        default String twice(String s) { return greet(s) + greet(s); }
    }

    @FunctionalInterface
    interface Till {
        int total();
    }

    static final class RealShop implements Shop {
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
        @Override public void removeListener(Consumer<String> l) { listeners.remove(l); }
        @Override public void shout(String what) { for (Consumer<String> l : listeners) l.accept(what); }
        @Override public Till till() { return () -> 42; }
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

    @Test
    void aRoleHandedOutIsCalledThereToo() {
        Till t = shop.till();
        assertEquals(42, t.total());
        assertSame(t, t, "a proxy");
    }
}
