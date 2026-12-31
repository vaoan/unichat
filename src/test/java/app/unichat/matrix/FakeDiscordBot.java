package app.unichat.matrix;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A homeserver whose only room is the Discord bot's chat: every message sent there is a command, kept in {@link #commands},
 * and the bot answers each with the next of {@link #answers} (the last from then on), on a thread of its own after the
 * send returns. {@link #discord} is a {@link DiscordServers} over it, with no account connected unless the accounts given say so.
 */
final class FakeDiscordBot implements AutoCloseable {
    private static final String ME = "@me:example.org";
    private static final String BOT = "@discordbot:example.org";
    private static final String ROOM = "!discordbot:example.org";

    final SyncProcessor proc = new SyncProcessor(ME);
    final List<String> commands = Collections.synchronizedList(new ArrayList<>());
    final List<String> answers = Collections.synchronizedList(new ArrayList<>());
    final DiscordServers discord;
    final MatrixCore core;
    final BotChat bots;
    private final AtomicInteger events = new AtomicInteger();
    private final ExecutorService botThread = Executors.newSingleThreadExecutor();
    private final HttpServer server;

    FakeDiscordBot() throws IOException {
        this(List::of);
    }

    /** With the accounts {@code accounts} gives (Discord connected or not). */
    FakeDiscordBot(java.util.function.Supplier<List<app.unichat.model.Account>> accounts) throws IOException {
        synchronized (proc) {
            proc.process(MatrixClient.JSON.readTree(("{'rooms':{'join':{'" + ROOM + "':{'state':{'events':["
                    + member(ME) + "," + member(BOT) + "]},'timeline':{'events':[]}}}}}").replace('\'', '"')), false);
        }
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            commands.add(MatrixClient.JSON.readTree(body).path("body").asText());
            String answer = answers.size() > 1 ? answers.removeFirst() : answers.getFirst();
            botThread.execute(() -> reply(answer));
            byte[] out = ("{\"event_id\":\"$e" + events.incrementAndGet() + "\"}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, out.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(out);
            }
        });
        server.start();
        MatrixClient client = new MatrixClient("http://127.0.0.1:" + server.getAddress().getPort(), "tok");
        core = new MatrixCore(client, proc, ME, "example.org", "tok");
        bots = new BotChat(core, new MessageSender(core, new MediaDownloader(core.client, core.io)));
        discord = new DiscordServers(core, bots, accounts,
                java.nio.file.Files.createTempDirectory("discord-choices").resolve("discord-servers.json"));
    }

    @Override
    public void close() {
        discord.upkeep().stop();
        server.stop(0);
        botThread.shutdownNow();
    }

    private static String member(String user) {
        return "{'type':'m.room.member','state_key':'" + user + "','sender':'" + user + "','event_id':'$m" + user.hashCode()
                + "','origin_server_ts':1,'content':{'membership':'join'}}";
    }

    private void reply(String text) {
        String event = ("{'rooms':{'join':{'" + ROOM + "':{'timeline':{'events':[{'type':'m.room.message','event_id':'$r"
                + events.incrementAndGet() + "','sender':'" + BOT + "','origin_server_ts':9,'content':{'msgtype':'m.notice','body':'"
                + text + "'}}]}}}}}").replace('\'', '"');
        try {
            synchronized (proc) {
                proc.process(MatrixClient.JSON.readTree(event), true);
            }
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
