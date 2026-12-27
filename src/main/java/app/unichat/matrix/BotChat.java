package app.unichat.matrix;

import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.service.ChatService.Listener;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static app.unichat.matrix.BridgeProtocol.botCommand;
import static app.unichat.matrix.BridgeProtocol.brokenRoom;
import static app.unichat.matrix.BridgeProtocol.mergeDirect;
import static app.unichat.matrix.MatrixClient.CLIENT;
import static app.unichat.support.Urls.enc;

/** The chat with each bridge's bot: finds or creates it, sends commands and waits for their replies. */
final class BotChat {
    private final MatrixCore core;
    private final MatrixClient client;
    private final SyncProcessor proc;
    private final String userId;
    private final String serverName;
    private final MessageSender sender;
    /** One command at a time per bridge: replies are matched by order in the bot chat. */
    private final Map<Network, Object> botLocks = new ConcurrentHashMap<>();

    BotChat(MatrixCore core, MessageSender sender) {
        this.core = core;
        this.client = core.client;
        this.proc = core.proc;
        this.userId = core.userId;
        this.serverName = core.serverName;
        this.sender = sender;
    }

    String botId(Network n) { return "@" + n.botLocalpart() + ":" + serverName; }

    /** The chat with {@code n}'s bridge bot, created when there's none (logins through the bridge API don't make one). */
    String room(Network n) throws IOException, InterruptedException {
        String roomId = find(n);
        if (roomId != null) return roomId;
        String bot = botId(n);
        ObjectNode body = MatrixClient.JSON.createObjectNode();
        body.put("is_direct", true);
        body.put("preset", "trusted_private_chat");
        body.putArray("invite").add(bot);
        roomId = client.post(CLIENT + "/createRoom", body).path("room_id").asText(null);
        if (roomId == null) throw new MatrixException(0, null, I18n.t("bot.createFailed"));
        addDirect(bot, roomId);
        waitForJoin(roomId, bot);
        return roomId;
    }

    private void abandon(String roomId) {
        for (String step : List.of("/leave", "/forget")) {
            try {
                client.post(CLIENT + "/rooms/" + enc(roomId) + step, null);
            } catch (Exception ignored) {
                // A broken room may refuse even this; dropping it locally is what matters.
            }
        }
        synchronized (proc) {
            proc.removeRoom(roomId);
        }
        // If the server still lists it as joined, never pick it as the bot chat again.
        Settings.get().addToSet("matrix.brokenRooms", roomId);
        core.fire(Listener::chatsChanged);
    }

    /** The errcode of {@link #query}'s failure when the bot didn't answer in time (it may still, later). */
    static final String NO_REPLY = "UNICHAT_BOT_NO_REPLY";

    /** Whether {@code e} is a {@link #query} the bot didn't answer in time. */
    static boolean noReply(MatrixException e) { return NO_REPLY.equals(e.errcode()); }

    /** Sends a command to {@code n}'s bridge bot and returns its next reply (up to 20 s). */
    String query(Network n, String command) throws IOException, InterruptedException {
        return query(n, command, Duration.ofSeconds(20));
    }

    String query(Network n, String command, Duration patience) throws IOException, InterruptedException {
        synchronized (botLocks.computeIfAbsent(n, k -> new Object())) {
            return queryLocked(n, command, patience);
        }
    }

    /** Sends a command through the existing bot chat and returns its next reply; null with no chat, or no reply in 10 s. */
    @Nullable String ask(Network n, String command) throws IOException, InterruptedException {
        return ask(n, command, Duration.ofSeconds(10));
    }

    @Nullable String ask(Network n, String command, Duration patience) throws IOException, InterruptedException {
        synchronized (botLocks.computeIfAbsent(n, k -> new Object())) {
            String roomId = find(n);
            if (roomId == null) return null;
            int before = messageCount(roomId);
            send(roomId, botCommand(n, command));
            return awaitReply(roomId, before, patience);
        }
    }

    /**
     * The bot's next message in {@code roomId} (after {@code before} of its messages), as soon as a sync brings it
     * ({@link SyncProcessor#process} wakes this); null if none comes within {@code patience}.
     */
    private @Nullable String awaitReply(String roomId, int before, Duration patience) throws InterruptedException {
        long deadline = System.nanoTime() + patience.toNanos();
        synchronized (proc) {
            String reply = replyAfter(roomId, before);
            while (reply == null) {
                long left = deadline - System.nanoTime();
                if (left <= 0) return null;
                java.util.concurrent.TimeUnit.NANOSECONDS.timedWait(proc, left);
                reply = replyAfter(roomId, before);
            }
            return reply;
        }
    }

    private String queryLocked(Network n, String command, Duration patience) throws IOException, InterruptedException {
        String roomId = room(n);
        int before = messageCount(roomId);
        try {
            send(roomId, botCommand(n, command));
        } catch (RuntimeException | IOException e) {
            if (!brokenRoom(e)) throw e;
            // The homeserver lost this room's state (nothing can be sent there any more): start a fresh bot chat.
            abandon(roomId);
            roomId = room(n);
            before = messageCount(roomId);
            send(roomId, botCommand(n, command));
        }
        String reply = awaitReply(roomId, before, patience);
        if (reply != null) return reply;
        throw new MatrixException(0, NO_REPLY, I18n.t("bot.noReply", n.displayName()));
    }

    @Nullable String find(Network n) {
        Set<String> broken = Settings.get().getSet("matrix.brokenRooms");
        synchronized (proc) {
            for (MatrixRoom r : proc.rooms()) {
                if (r.chat.bridgeBot() && r.chat.network() == n && !r.invite && !broken.contains(r.id)) return r.id;
            }
        }
        return null;
    }

    int messageCount(String roomId) {
        synchronized (proc) {
            MatrixRoom r = proc.room(roomId);
            return r == null ? 0 : (int) r.timeline.stream().filter(m -> !m.outgoing()).count();
        }
    }

    @Nullable String replyAfter(String roomId, int before) {
        synchronized (proc) {
            MatrixRoom r = proc.room(roomId);
            if (r == null) return null;
            List<Message> incoming = r.timeline.stream().filter(m -> !m.outgoing()).toList();
            return incoming.size() > before ? incoming.get(incoming.size() - 1).body() : null;
        }
    }

    void send(String roomId, String text) throws IOException {
        boolean known;
        synchronized (proc) {
            known = proc.room(roomId) != null;
        }
        if (known) {
            sender.sendText(roomId, text, null).join();
        } else {
            // Not in the sync yet: no chat to show an echo in.
            client.sendEvent(roomId, "m.room.message", core.newTxnId(), MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", text));
        }
    }

    void addDirect(String otherUser, String roomId) throws IOException {
        ObjectNode cached;
        synchronized (proc) {
            cached = proc.directContentCopy();
        }
        String path = CLIENT + "/user/" + enc(userId) + "/account_data/m.direct";
        @Nullable JsonNode server = null;
        try {
            server = client.get(path);
        } catch (MatrixException e) {
            // Only "none on the server yet" may fall back to the cached copy: the PUT replaces the whole list, so
            // writing it after any other failure would drop the direct chats the cache doesn't know of.
            if (e.status() != 404 && !"M_NOT_FOUND".equals(e.errcode())) throw e;
        }
        client.put(path, mergeDirect(server, cached, otherUser, roomId));
    }

    private void waitForJoin(String roomId, String user) throws InterruptedException {
        for (int i = 0; i < 20; i++) {
            try {
                JsonNode m = client.get(CLIENT + "/rooms/" + enc(roomId) + "/state/m.room.member/" + enc(user));
                if ("join".equals(m.path("membership").asText())) return;
            } catch (Exception ignored) {
                // not yet
            }
            Thread.sleep(1000);
        }
    }
}
