package app.unichat.matrix;

import app.unichat.api.Preferences;
import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.service.ChatService;
import app.unichat.service.Changes;
import app.unichat.service.OlderChats;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Chats a load brings arrive with their history: over a fake homeserver, they notify nothing and leave the unread
 * badge as it was (bridgev2 marks backfill read only past 720 h, so Unichat marks each loaded room read itself). And
 * what Unichat reads by itself for the person (a loaded chat, a read from their other computer) goes privately.
 */
class OlderChatsNotifyTest {
    private static final String ME = "@me:example.org";
    private static final String FRIEND = "@telegram_5:example.org";
    private static final String TG_BOT = "@telegrambot:example.org";

    private HttpServer server;
    private final Changes serverChanges = new Changes();
    /** The live syncs the server answers, in turn; a long poll waits for the next one. */
    private final BlockingQueue<String> live = new LinkedBlockingQueue<>();
    private final AtomicInteger liveAsked = new AtomicInteger();
    private final AtomicInteger liveAnswered = new AtomicInteger();
    /** "join !room", "read !room $event <receipt type>", in order. */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private volatile String initialSync = "{\"next_batch\":\"b0\"}";
    private final List<Message> incoming = new CopyOnWriteArrayList<>();
    private final AtomicInteger chatsChanged = new AtomicInteger();
    private final AtomicInteger readHere = new AtomicInteger();
    /** Each room's newest events as the server has them (its /messages, newest first). */
    private final Map<String, String> onServer = new ConcurrentHashMap<>();
    /** How many read markers the server turns down next. */
    private final AtomicInteger readsRefused = new AtomicInteger();
    /** A room's events as the server has them once a read marker came for it (a message that came meanwhile). */
    private final Map<String, String> onServerAfterRead = new ConcurrentHashMap<>();
    /** Whether the server turns down marking a chat unread. */
    private volatile boolean marksRefused;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    @SuppressWarnings("NullAway.Init") // each test makes it before use; @AfterEach stops it only if made
    private MatrixChatService svc;

    @BeforeEach
    void fakeHomeserver() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newCachedThreadPool());
        server.createContext("/", this::handle);
        server.start();
    }

    @AfterEach
    void stop() {
        if (svc != null) svc.stop();
        live.add("{\"next_batch\":\"end\"}");
        server.stop(0);
        io.shutdownNow();
    }

    private void handle(HttpExchange ex) throws IOException {
        String path = ex.getRequestURI().getPath();
        String query = String.valueOf(ex.getRequestURI().getRawQuery());
        String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
        String answer = "{}";
        int status = 200;
        try {
            if (path.endsWith("/sync")) {
                if (!query.contains("since=")) {
                    answer = initialSync;
                } else {
                    liveAsked.incrementAndGet();
                    serverChanges.changed();
                    answer = live.take();
                    liveAnswered.incrementAndGet();
                }
            } else if (path.contains("/join")) {
                requests.add("join " + java.net.URLDecoder.decode(path.replaceAll(".*/(?:join|rooms)/([^/]+).*", "$1"), StandardCharsets.UTF_8));
                answer = "{\"room_id\":\"x\"}";
            } else if (path.endsWith("/messages") && !query.contains("from=")) {
                String room = java.net.URLDecoder.decode(path.replaceAll(".*/rooms/([^/]+)/messages", "$1"), StandardCharsets.UTF_8);
                answer = "{\"chunk\":[" + onServer.getOrDefault(room, "") + "]}";
            } else if (path.endsWith("/read_markers") || path.endsWith("/account_data/m.marked_unread")) {
                status = readOrMark(path, body);
                if (status != 200) answer = "{\"errcode\":\"M_UNKNOWN\"}";
            } else if (path.endsWith("/filter")) {
                answer = "{\"filter_id\":\"f1\"}";
            }
        } catch (InterruptedException e) {
            answer = "{\"next_batch\":\"end\"}";
        } finally {
            serverChanges.changed();
        }
        byte[] b = answer.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(status, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        } catch (IOException gone) {
            // the client dropped it
        }
    }

    /** A read marker or a mark of unread: recorded, and the status answered. */
    private int readOrMark(String path, String body) throws IOException {
        String room = java.net.URLDecoder.decode(path.replaceAll(".*/rooms/([^/]+)/.*", "$1"), StandardCharsets.UTF_8);
        com.fasterxml.jackson.databind.JsonNode sent = MatrixClient.JSON.readTree(body);
        if (path.endsWith("/account_data/m.marked_unread")) {
            requests.add((marksRefused ? "refused mark " : "marked ") + room + " " + sent.path("unread").asBoolean());
            return marksRefused ? 500 : 200;
        }
        if (readsRefused.getAndUpdate(n -> Math.max(0, n - 1)) > 0) {
            requests.add("refused " + room);
            return 500;
        }
        String kind = sent.has("m.read") ? "m.read" : sent.has("m.read.private") ? "m.read.private" : "no receipt";
        requests.add("read " + room + " " + sent.path("m.fully_read").asText() + " " + kind
                + (sent.has("m.read") && sent.has("m.read.private") ? " and m.read.private" : ""));
        String after = onServerAfterRead.remove(room);
        if (after != null) onServer.put(room, after);
        return 200;
    }

    private void start(String token) {
        svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), ME, token);
        svc.addListener(new ChatService.Listener() {
            @Override public void chatsChanged() { chatsChanged.incrementAndGet(); }
            @Override public void messagesChanged(String chatId) { /* not counted */ }
            @Override public void accountsChanged() { /* not counted */ }
            @Override public void connectionChanged(ConnectionState state) { /* not counted */ }
            @Override public void incomingMessage(Chat chat, Message message) { incoming.add(message); }
            @Override public void reminderDue(Chat chat) { /* not counted */ }
            @Override public void readHere(String chatId) { readHere.incrementAndGet(); }
        });
        svc.start();
    }

    /** Answers the live sync now waiting with {@code sync}, then waits until the next one is asked: it was dispatched. */
    private void liveSync(String sync) throws InterruptedException {
        serverChanges.until("a live sync waiting", () -> liveAsked.get() > liveAnswered.get());
        int before = liveAsked.get();
        live.add(sync);
        serverChanges.until("the sync after it asked (this one dispatched)", () -> liveAsked.get() > before);
    }

    /** {@code count} messages from {@code FRIEND}, the oldest {@code oldest} ago and the newest {@code newest} ago. */
    private static String history(int count, Duration newest, Duration oldest) {
        Instant now = Instant.now();
        List<String> events = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Duration age = oldest.minus(oldest.minus(newest).multipliedBy(i).dividedBy(count - 1));
            events.add(RestServer.message("$h" + i, FRIEND, "old message " + i, now.minus(age).toEpochMilli()));
        }
        return String.join(",", events);
    }

    private static String state(String type, String key, String sender, String content) {
        return "{\"type\":\"" + type + "\",\"state_key\":\"" + key + "\",\"sender\":\"" + sender + "\",\"event_id\":\"$s"
                + Math.abs((long) (type + key).hashCode()) + "\",\"origin_server_ts\":1,\"content\":" + content + "}";
    }

    private static String member(String user) {
        return state("m.room.member", user, user, "{\"membership\":\"join\"}");
    }

    /** A Telegram chat joined, with its events and its unread count as the server says it. */
    private static String telegramRoom(String id, String events, int unread) {
        String bridge = state("m.bridge", "fi.mau.telegram://telegram/" + id.hashCode(), "@telegrambot:example.org",
                "{\"protocol\":{\"id\":\"telegram\"},\"channel\":{\"id\":\"" + id.hashCode() + "\"}}");
        return "\"" + id + "\":{\"state\":{\"events\":[" + member(ME) + "," + member(FRIEND) + "," + bridge + "]},"
                + "\"timeline\":{\"events\":[" + events + "]},\"unread_notifications\":{\"notification_count\":" + unread + "}}";
    }

    private static String joined(String... rooms) {
        return "{\"next_batch\":\"n" + System.nanoTime() + "\",\"rooms\":{\"join\":{" + String.join(",", rooms) + "}}}";
    }

    /** What the inbox's badge sums (the core's UnreadCount.inboxUnread: unread, not a bot's chat, not muted or archived). */
    private long inboxUnread() {
        return svc.chats().stream().filter(c -> c.isUnread() && !c.bridgeBot() && !c.muted() && !c.archived() && !c.space()).count();
    }

    @Test
    void aRoomJoinedWithBackfillFiresNoIncomingMessage() throws Exception {
        start("older-notify-backfill");
        String invite = "{\"next_batch\":\"i1\",\"rooms\":{\"invite\":{\"!old:example.org\":{\"invite_state\":{\"events\":["
                + state("m.room.member", ME, FRIEND, "{\"membership\":\"invite\"}") + "]}}}}}";
        liveSync(invite);
        serverChanges.until("the invite joined", () -> requests.stream().anyMatch(r -> r.startsWith("join !old:example.org")));
        int changedBefore = chatsChanged.get();
        liveSync(joined(telegramRoom("!old:example.org", history(50, Duration.ofHours(3), Duration.ofDays(4 * 365)), 0)));
        assertEquals(50, svc.messages("!old:example.org").size());
        assertEquals(List.of(), incoming, "history notifies nothing");
        assertTrue(chatsChanged.get() > changedBefore, "the list heard of the chat");
    }

    @Test
    void aLoadLeavesTheUnreadBadgeAsItWas() throws Exception {
        @Nullable String receipts = app.unichat.settings.Settings.get().getString("privacy.readReceiptsWhen");
        app.unichat.settings.Settings.get().setReadReceipts(Preferences.ReadReceipts.ALWAYS);
        try {
            loadLeavesTheBadge();
        } finally {
            app.unichat.settings.Settings.get().set("privacy.readReceiptsWhen", receipts);
        }
    }

    private void loadLeavesTheBadge() throws InterruptedException, java.util.concurrent.ExecutionException {
        initialSync = joined(telegramRoom("!known:example.org", RestServer.message("$k", FRIEND, "hi", Instant.now().minusSeconds(3600).toEpochMilli()), 2));
        start("older-notify-badge");
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        long before = inboxUnread();
        assertEquals(1, before, "the chat already unread");

        ManualTime time = new ManualTime(Instant.now());
        OlderChatSteps steps = new OlderChatSteps(k -> null, EnumSet.of(Network.TELEGRAM), time::now);
        Map<String, String> written = new ConcurrentHashMap<>();
        OlderChatLoader loader = new OlderChatLoader(steps, (n, command, patience) -> {
            // While the bridge walks the chat list, a chat from the last 30 days arrives, unread by the server's count.
            liveSync(joined(telegramRoom("!loaded:example.org", history(50, Duration.ofDays(1), Duration.ofDays(30)), 50)));
            return "Successfully synced";
        }, new BridgeProvisioner() {
            @Override public void ensure(Network network) { /* there */ }

            @Override public void reconfigure(Network network, java.util.function.Consumer<String> progress) { /* came back */ }
        }, new RoomArrivals(svc::roomIdsOf, time::now, time::later), new OlderChatLoader.SettingsWriter() {
            @Override public @Nullable String get(String key) { return written.get(key); }

            @Override
            public void set(String key, @Nullable String value) {
                if (value == null) written.remove(key);
                else written.put(key, value);
            }
        }, svc::markLoadedRead, id -> {
            Chat c = svc.chat(id);
            return c == null ? null : c.lastActivity();
        }, io);
        svc.useOlderChats(loader);

        var run = time.changes.whenDone(svc.load(List.of(Network.TELEGRAM)));
        time.changes.until("the quiet wait", () -> run.isDone() || time.scheduled() > 0);
        time.advance(OlderChatLoader.QUIET);
        assertEquals(Map.of(Network.TELEGRAM, new OlderChats.Answer.Loaded(1)), run.get());
        assertEquals(before, inboxUnread(), "marked read as it came");
        // Only now that it was marked: its read marker reaches the server, with a private receipt whatever the setting
        // (ALWAYS here): a public m.read would go through the bridge and tell the sender and the phone it was read.
        serverChanges.until("the loaded chat's read marker", () -> requests.stream().anyMatch(r -> r.startsWith("read !loaded:example.org")));
        assertEquals(List.of("read !loaded:example.org $h49 m.read.private"),
                requests.stream().filter(r -> r.startsWith("read !loaded")).toList());

        liveSync(joined(telegramRoom("!loaded:example.org", "", 0)));
        assertEquals(before, inboxUnread(), "the badge is as it was");
        assertEquals(Set.of(), Set.copyOf(incoming), "and nothing notified");

        // The person opening it later reads it: then the public receipt goes, as the setting says.
        svc.markRead("!loaded:example.org");
        serverChanges.until("the receipt of opening it", () -> requests.contains("read !loaded:example.org $h49 m.read"));
    }

    @Test
    void theBridgeBotsReplyDoesntNotify() throws Exception {
        initialSync = "{\"next_batch\":\"b0\",\"rooms\":{\"join\":{\"!tgbot:example.org\":{\"state\":{\"events\":["
                + member(ME) + "," + member(TG_BOT) + "]},\"timeline\":{\"events\":[]}}}}}";
        start("older-notify-bot");
        liveSync("{\"next_batch\":\"r1\",\"rooms\":{\"join\":{\"!tgbot:example.org\":{\"timeline\":{\"events\":["
                + RestServer.message("$bot", TG_BOT, "Successfully synced 100 chats", Instant.now().toEpochMilli()) + "]}}}}}");
        assertEquals(1, svc.messages("!tgbot:example.org").size(), "the reply came");
        assertEquals(List.of(), incoming, "a bridge bot's reply never notifies");
    }

    @Test
    void aReadFromAnotherComputerGoesPrivatelyAndOnlyWhereNothingCameAfterIt() throws Exception {
        @Nullable String receipts = app.unichat.settings.Settings.get().getString("privacy.readReceiptsWhen");
        app.unichat.settings.Settings.get().setReadReceipts(Preferences.ReadReceipts.ALWAYS); // even so: never m.read
        try {
            Instant read = Instant.now().minusSeconds(600);
            initialSync = joined(
                telegramRoom("!a:example.org", RestServer.message("$a1", FRIEND, "hola", read.toEpochMilli()), 1),
                telegramRoom("!b:example.org", RestServer.message("$b1", FRIEND, "hola", read.toEpochMilli()) + ","
                    + RestServer.message("$b2", FRIEND, "¿y luego?", read.plusSeconds(60).toEpochMilli()), 2),
                telegramRoom("!c:example.org", RestServer.message("$c1", FRIEND, "hola", read.toEpochMilli()) + ","
                    + RestServer.message("$c2", ME, "ya voy", read.plusSeconds(60).toEpochMilli()), 1)); // mine, by my server's clock
            onServer.put("!a:example.org", RestServer.message("$a1", FRIEND, "hola", read.toEpochMilli()));
            onServer.put("!c:example.org", RestServer.message("$c2", ME, "ya voy", read.plusSeconds(60).toEpochMilli()) + ","
                + RestServer.message("$c1", FRIEND, "hola", read.toEpochMilli()));
            start("read-up-to-" + System.nanoTime()); // its own: a snapshot of before keeps its messages at the times they had then
            serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
            assertTrue(svc.markReadUpTo("!a:example.org", "$a1").get());
            assertFalse(svc.markReadUpTo("!b:example.org", "$b1").get(), "$b2 came after it");
            assertTrue(svc.markReadUpTo("!a:example.org", "$a1").get(), "the same again: sent once");
            assertTrue(svc.markReadUpTo("!c:example.org", "$c1").get());
            assertEquals(List.of("read !a:example.org $a1 m.read.private", "read !c:example.org $c1 m.read.private"),
                requests.stream().filter(r -> r.startsWith("read ")).sorted().toList(),
                "privately, once, at what someone else sent, and none where a message came after the read (the server would count it all read)");
            assertEquals(0, app.unichat.Present.of(svc.chat("!a:example.org")).unreadCount());
            assertEquals(2, app.unichat.Present.of(svc.chat("!b:example.org")).unreadCount());
        } finally {
            app.unichat.settings.Settings.get().set("privacy.readReceiptsWhen", receipts);
        }
    }

    @Test
    void aMessageTheSyncHasntBroughtIsNeverReadAndAReceiptNotSentGoesWithTheNext() throws Exception {
        Instant read = Instant.now().minusSeconds(600);
        initialSync = joined(telegramRoom("!d:example.org", RestServer.message("$d1", FRIEND, "hola", read.toEpochMilli()), 1));
        onServer.put("!d:example.org", RestServer.message("$d2", FRIEND, "¿estás?", read.plusSeconds(60).toEpochMilli()) + ","
            + RestServer.message("$d1", FRIEND, "hola", read.toEpochMilli())); // on the server, not in a sync yet
        start("read-unsynced-" + System.nanoTime());
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        assertFalse(svc.markReadUpTo("!d:example.org", "$d1").get());
        assertEquals(List.of(), requests.stream().filter(r -> r.startsWith("read ")).toList(), "the server would count $d2 read too");
        assertEquals(1, app.unichat.Present.of(svc.chat("!d:example.org")).unreadCount(), "still unread here");

        onServer.put("!d:example.org", RestServer.message("$d1", FRIEND, "hola", read.toEpochMilli())); // as if $d2 were never sent
        readsRefused.set(1);
        assertFalse(svc.markReadUpTo("!d:example.org", "$d1").get());
        assertEquals(List.of("refused !d:example.org"), requests.stream().filter(r -> r.startsWith("refused ")).toList());
        assertEquals(1, app.unichat.Present.of(svc.chat("!d:example.org")).unreadCount(), "not sent: not read");
        assertTrue(svc.markReadUpTo("!d:example.org", "$d1").get());
        assertEquals(List.of("read !d:example.org $d1 m.read.private"), requests.stream().filter(r -> r.startsWith("read ")).toList(),
            "turned down, the next one sends it");
    }

    /** A chat Unichat reads for the person ("Load older chats") is no read of theirs: it never travels to their other computers. */
    @Test
    void onlyAChatThePersonReadIsTheirs() throws Exception {
        initialSync = joined(telegramRoom("!e:example.org", RestServer.message("$e1", FRIEND, "hola", Instant.now().minusSeconds(60).toEpochMilli()), 1),
            telegramRoom("!f:example.org", RestServer.message("$f1", FRIEND, "hola", Instant.now().minusSeconds(60).toEpochMilli()), 1));
        start("read-by-whom-" + System.nanoTime());
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        svc.markLoadedRead("!e:example.org");
        assertEquals(0, readHere.get());
        svc.markRead("!f:example.org");
        assertEquals(1, readHere.get(), "the person's");
    }

    /** What the server has after the message read but the chat doesn't show as one (an edit of it) leaves it to be read. */
    @Test
    void anEditOnTheServerIsNoMessageAfterTheRead() throws Exception {
        Instant read = Instant.now().minusSeconds(600);
        initialSync = joined(telegramRoom("!g:example.org", RestServer.message("$g1", FRIEND, "hola", read.toEpochMilli()), 1));
        onServer.put("!g:example.org", "{\"type\":\"m.room.message\",\"event_id\":\"$g2\",\"sender\":\"" + FRIEND
            + "\",\"origin_server_ts\":" + read.plusSeconds(30).toEpochMilli() + ",\"content\":{\"msgtype\":\"m.text\",\"body\":\"* hola!\","
            + "\"m.new_content\":{\"msgtype\":\"m.text\",\"body\":\"hola!\"},\"m.relates_to\":{\"rel_type\":\"m.replace\",\"event_id\":\"$g1\"}}},"
            + RestServer.message("$g1", FRIEND, "hola", read.toEpochMilli()));
        start("read-edited-" + System.nanoTime());
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        assertTrue(svc.markReadUpTo("!g:example.org", "$g1").get());
        assertEquals(List.of("read !g:example.org $g1 m.read.private"), requests.stream().filter(r -> r.startsWith("read ")).toList());
        assertEquals(0, app.unichat.Present.of(svc.chat("!g:example.org")).unreadCount());
    }

    /** One still encrypted after the message read is a message after it (the server counts it): never read with it. */
    @Test
    void anEncryptedMessageAfterTheReadIsNeverReadWithIt() throws Exception {
        Instant read = Instant.now().minusSeconds(600);
        String encrypted = "{\"type\":\"m.room.encrypted\",\"event_id\":\"$e2\",\"sender\":\"" + FRIEND + "\",\"origin_server_ts\":"
            + read.plusSeconds(30).toEpochMilli() + ",\"content\":{\"algorithm\":\"m.megolm.v1.aes-sha2\"}}";
        initialSync = joined(telegramRoom("!e:example.org", RestServer.message("$e1", FRIEND, "hola", read.toEpochMilli()) + "," + encrypted, 2));
        onServer.put("!e:example.org", encrypted + "," + RestServer.message("$e1", FRIEND, "hola", read.toEpochMilli()));
        start("read-encrypted-" + System.nanoTime());
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        assertFalse(svc.markReadUpTo("!e:example.org", "$e1").get(), "the newest someone sent here is $e1, there $e2");
        assertEquals(List.of(), requests.stream().filter(r -> r.startsWith("read ")).toList());
        assertEquals(2, app.unichat.Present.of(svc.chat("!e:example.org")).unreadCount());
    }

    /** One that reached the server as the receipt went is read with it there: the chat is marked unread, so it's still seen. */
    @Test
    void aMessageThatCameAsTheReceiptWentLeavesTheChatMarkedUnread() throws Exception {
        Instant read = Instant.now().minusSeconds(600);
        String first = RestServer.message("$h1", FRIEND, "hola", read.toEpochMilli());
        initialSync = joined(telegramRoom("!h:example.org", first, 1));
        onServer.put("!h:example.org", first);
        onServerAfterRead.put("!h:example.org", RestServer.message("$h2", FRIEND, "¿estás?", read.plusSeconds(60).toEpochMilli()) + "," + first);
        start("read-raced-" + System.nanoTime());
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        assertFalse(svc.markReadUpTo("!h:example.org", "$h1").get(), "read past it on the server");
        assertEquals(List.of("read !h:example.org $h1 m.read.private", "marked !h:example.org true"),
            requests.stream().filter(r -> r.startsWith("read ") || r.startsWith("marked ")).toList());
        assertTrue(app.unichat.Present.of(svc.chat("!h:example.org")).isUnread());
        liveSync(joined(telegramRoom("!h:example.org", RestServer.message("$h2", FRIEND, "¿estás?", read.plusSeconds(60).toEpochMilli()), 0)));
        assertTrue(svc.markReadUpTo("!h:example.org", "$h2").get(), "the other computer read it too, later");
        assertEquals(List.of("read !h:example.org $h1 m.read.private", "marked !h:example.org true", "read !h:example.org $h2 m.read.private",
            "marked !h:example.org false"), requests.stream().filter(r -> r.startsWith("read ") || r.startsWith("marked ")).toList());
        assertFalse(app.unichat.Present.of(svc.chat("!h:example.org")).isUnread(), "read as far as all: the mark goes");
    }

    @Test
    void aMarkTheServerTurnsDownLeavesTheChatUnreadHere() throws Exception {
        Instant read = Instant.now().minusSeconds(600);
        String first = RestServer.message("$i1", FRIEND, "hola", read.toEpochMilli());
        initialSync = joined(telegramRoom("!i:example.org", first, 1));
        onServer.put("!i:example.org", first);
        onServerAfterRead.put("!i:example.org", RestServer.message("$i2", FRIEND, "¿estás?", read.plusSeconds(60).toEpochMilli()) + "," + first);
        marksRefused = true;
        start("mark-refused-" + System.nanoTime());
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        assertFalse(svc.markReadUpTo("!i:example.org", "$i1").get(), "read past it, whatever the mark");
        assertEquals(List.of("refused mark !i:example.org true"), requests.stream().filter(r -> r.startsWith("refused mark")).toList());
        liveSync(joined(telegramRoom("!i:example.org", RestServer.message("$i2", FRIEND, "¿estás?", read.plusSeconds(60).toEpochMilli()), 0)));
        assertTrue(app.unichat.Present.of(svc.chat("!i:example.org")).isUnread(), "its server counts none: marked here");
    }

    /** A reaction is no message, encrypted too (it says so in the clear): one after the read leaves it to be read. */
    @Test
    void anEncryptedReactionAfterTheReadIsNoMessageAfterIt() throws Exception {
        Instant read = Instant.now().minusSeconds(600);
        String first = RestServer.message("$j1", FRIEND, "hola", read.toEpochMilli());
        initialSync = joined(telegramRoom("!j:example.org", first, 1));
        onServer.put("!j:example.org", "{\"type\":\"m.room.encrypted\",\"event_id\":\"$j2\",\"sender\":\"" + FRIEND + "\",\"origin_server_ts\":"
            + read.plusSeconds(30).toEpochMilli() + ",\"content\":{\"algorithm\":\"m.megolm.v1.aes-sha2\","
            + "\"m.relates_to\":{\"rel_type\":\"m.annotation\",\"event_id\":\"$j1\"}}}," + first);
        start("read-reacted-" + System.nanoTime());
        serverChanges.until("the first live sync asked", () -> liveAsked.get() >= 1);
        assertTrue(svc.markReadUpTo("!j:example.org", "$j1").get());
        assertEquals(List.of("read !j:example.org $j1 m.read.private"), requests.stream().filter(r -> r.startsWith("read ")).toList());
    }
}
