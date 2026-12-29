package app.unichat.wire;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.ChatReader;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.management.ManagementFactory;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Run in a JVM of its own with a small heap ({@code WireMemoryTest}): a core whose chat list is as big as the person's
 * (~3 900 chats, ~6.5 MB of JSON), asked for it by {@link #WINDOWS} connections at once, as a burst of changes at start
 * did, each connection kept open afterwards as a window's are, its answers built as many at once as the first argument
 * says ({@link WireServer.Limits#answering}). Says the heap used once they're answered (after a collection) and ends
 * with 0; out of memory, the JVM ends with 3 ({@code -XX:+ExitOnOutOfMemoryError}).
 */
final class WireMemoryProbe {
    /** The person's account had ~3 900 chats. */
    static final int CHATS = 3900;
    /** Calls at once, each on a connection of its own (the heap dump had ~60 connections' buffers). */
    static final int WINDOWS = 40;

    private WireMemoryProbe() {}

    @SuppressFBWarnings(value = "UNENCRYPTED_SOCKET", justification = "plain HTTP to the probe's own core on 127.0.0.1, as a window speaks to it")
    public static void main(String[] args) throws IOException, InterruptedException, ExecutionException {
        List<Chat> chats = chats();
        ChatReader inbox = new ChatReader() {
            @Override public List<Chat> chats() { return new ArrayList<>(chats); }
            @Override public @Nullable Chat chat(String chatId) { return null; }
            @Override public List<app.unichat.model.Message> messages(String chatId) { return List.of(); }
            @Override public CompletableFuture<Boolean> loadOlder(String chatId) { return CompletableFuture.completedFuture(false); }
        };
        List<Socket> open = new ArrayList<>();
        try (WireServer server = WireServer.start(Map.of("chat", new WireServer.Role(ChatReader.class, inbox)), 0,
                WireServer.Limits.DEFAULT.withAnswering(app.unichat.Present.of(app.unichat.support.Numbers.intOf(args[0]))), java.nio.file.Files.createTempDirectory("uploads"));
             ExecutorService windows = Executors.newVirtualThreadPerTaskExecutor()) {
            CountDownLatch together = new CountDownLatch(1);
            List<CompletableFuture<Long>> answers = new ArrayList<>();
            for (int i = 0; i < WINDOWS; i++) {
                Socket s = new Socket(server.address().getHost(), server.address().getPort()); // NOPMD: CloseResource, kept open as a window's until this JVM ends
                open.add(s);
                answers.add(CompletableFuture.supplyAsync(() -> ask(s, server, together), windows));
            }
            together.countDown();
            long bytes = 0;
            for (CompletableFuture<Long> a : answers) bytes = a.get();
            ManagementFactory.getMemoryMXBean().gc(); // what is still held, with every connection open
            long used = ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
            System.out.println("answer=" + bytes + " used=" + used / (1 << 20) + " connections=" + open.size());
        }
    }

    /** One call on {@code s} once all are ready, its answer read through and dropped: the answer's length. */
    private static long ask(Socket s, WireServer server, CountDownLatch together) {
        byte[] call = "{\"role\":\"chat\",\"method\":\"chats\",\"args\":[]}".getBytes(StandardCharsets.UTF_8);
        String head = "POST /rpc HTTP/1.1\r\nHost: 127.0.0.1:" + server.address().getPort() + "\r\nAuthorization: Bearer " + server.token()
                + "\r\n" + WireServer.CONTRACT + ": " + Contract.CURRENT + "\r\nContent-Type: application/json\r\nContent-Length: " + call.length + "\r\n\r\n";
        long length = -1;
        try {
            together.await();
            OutputStream out = s.getOutputStream(); // NOPMD: CloseResource, the socket's: closing it would close the connection
            out.write(head.getBytes(StandardCharsets.US_ASCII));
            out.write(call);
            out.flush();
            InputStream in = s.getInputStream(); // NOPMD: CloseResource, the socket's: closing it would close the connection
            for (String line = line(in); !line.isEmpty(); line = line(in)) {
                if (line.regionMatches(true, 0, "Content-length:", 0, 15)) length = app.unichat.Present.of(app.unichat.support.Numbers.longOf(line.substring(15).trim()));
            }
            if (length >= 0) in.skipNBytes(length);
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
        if (length < 0) throw new IllegalStateException("an answer without its length");
        return length;
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c = in.read(); c != '\n'; c = in.read()) {
            if (c < 0) throw new IOException("the core closed the connection");
            if (c != '\r') b.append((char) c);
        }
        return b.toString();
    }

    /** Chats as a busy account's: a name, a preview, an avatar, a topic. About 1.7 KB of JSON each. */
    static List<Chat> chats() {
        List<Chat> out = new ArrayList<>();
        for (int i = 0; i < CHATS; i++) {
            Chat c = new Chat("!room" + i + ":example.org");
            c.setNetwork(i % 2 == 0 ? Network.MESSENGER : Network.WHATSAPP);
            c.setTitle("A chat with a fairly long name, number " + i);
            c.setAvatarUrl("mxc://example.org/" + "a".repeat(40) + i);
            c.setLastPreview(("the last message said something of a usual length, " + i + " ").repeat(8));
            c.setLastActivity(Instant.ofEpochSecond(1_700_000_000L + i));
            c.setTopic(("a topic that runs on for a while " + i + " ").repeat(8));
            out.add(c);
        }
        return out;
    }
}
