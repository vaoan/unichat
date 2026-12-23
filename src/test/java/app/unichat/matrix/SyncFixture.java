package app.unichat.matrix;

import com.fasterxml.jackson.core.JsonGenerator;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A whole /sync of an account of any size, written as it's made (a 100 MB one never in memory): joined rooms of every
 * kind (bridge bot DMs, bridged chats, groups, archived), invites (a bot's among them), left rooms, the account's data
 * after the rooms (as tuwunel orders it) and what Unichat ignores (presence, to-device, device lists). {@code pad}
 * bytes go into each event where no model keeps them (its {@code unsigned}, as small fields), as most of a real sync's
 * bytes do.
 */
record SyncFixture(int rooms, int messages, int pad, String token, int firstRoom, int leftRooms) {
    static final String ME = "@me:s";
    static final String SECRET = "sessionid=SECRETVALUE";

    static SyncFixture small() { return new SyncFixture(24, 6, 40, "s1", 0, 0); }

    /** Rooms of the earlier sync left, and new ones joined. */
    SyncFixture next() { return new SyncFixture(rooms, messages, pad, token + "x", rooms / 2, rooms / 4); }

    static String roomId(int i) { return "!r" + i + ":s"; }

    static boolean botRoom(int i) { return i % 10 == 3; }

    Path write(Path file) throws IOException {
        try (OutputStream out = Files.newOutputStream(file); JsonGenerator g = MatrixClient.JSON.createGenerator(out)) {
            write(g);
        }
        return file;
    }

    String json() throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        try (JsonGenerator g = MatrixClient.JSON.createGenerator(out)) {
            write(g);
        }
        return out.toString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private void write(JsonGenerator g) throws IOException {
        String padding = "p".repeat(pad);
        g.writeStartObject();
        g.writeStringField("next_batch", token);
        g.writeObjectFieldStart("rooms");
        g.writeObjectFieldStart("join");
        for (int i = firstRoom; i < firstRoom + rooms; i++) joined(g, i, padding);
        g.writeEndObject();
        g.writeObjectFieldStart("invite");
        invite(g, "!inv" + token + ":s", "@alice:s");
        invite(g, "!invbot" + token + ":s", "@whatsappbot:s");
        g.writeEndObject();
        g.writeObjectFieldStart("leave");
        for (int i = 0; i < leftRooms; i++) {
            g.writeObjectFieldStart(roomId(i));
            g.writeObjectFieldStart("timeline");
            g.writeArrayFieldStart("events");
            member(g, ME, "leave", padding);
            g.writeEndArray();
            g.writeEndObject();
            g.writeEndObject();
        }
        g.writeEndObject();
        g.writeEndObject(); // rooms
        g.writeObjectFieldStart("presence");
        g.writeArrayFieldStart("events");
        g.writeStartObject();
        g.writeStringField("type", "m.presence");
        g.writeStringField("sender", "@alice:s");
        g.writeEndObject();
        g.writeEndArray();
        g.writeEndObject();
        accountData(g);
        g.writeObjectFieldStart("to_device");
        g.writeArrayFieldStart("events");
        g.writeStartObject();
        g.writeStringField("type", "m.room_key_request");
        g.writeObjectFieldStart("content");
        g.writeStringField("pad", padding);
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndArray();
        g.writeEndObject();
        g.writeObjectFieldStart("device_lists");
        g.writeArrayFieldStart("changed");
        g.writeString("@alice:s");
        g.writeEndArray();
        g.writeEndObject();
        g.writeEndObject();
    }

    private void accountData(JsonGenerator g) throws IOException {
        g.writeObjectFieldStart("account_data");
        g.writeArrayFieldStart("events");
        g.writeStartObject();
        g.writeStringField("type", "m.direct");
        g.writeObjectFieldStart("content");
        g.writeArrayFieldStart("@whatsapp_1:s");
        for (int i = firstRoom; i < firstRoom + rooms; i++) if (i % 10 == 1) g.writeString(roomId(i));
        g.writeEndArray();
        g.writeEndObject();
        g.writeEndObject();
        g.writeStartObject();
        g.writeStringField("type", "m.push_rules");
        g.writeObjectFieldStart("content");
        g.writeObjectFieldStart("global");
        g.writeArrayFieldStart("room");
        g.writeStartObject();
        g.writeStringField("rule_id", roomId(firstRoom + 2));
        g.writeBooleanField("enabled", true);
        g.writeArrayFieldStart("actions");
        g.writeEndArray();
        g.writeEndObject();
        g.writeEndArray();
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndArray();
        g.writeEndObject();
    }

    private void joined(JsonGenerator g, int i, String padding) throws IOException {
        String other = botRoom(i) ? "@whatsappbot:s" : i % 10 == 1 ? "@whatsapp_1:s" : "@telegram_" + i + ":s";
        g.writeObjectFieldStart(roomId(i));
        g.writeObjectFieldStart("summary");
        g.writeArrayFieldStart("m.heroes");
        g.writeString(other);
        g.writeEndArray();
        g.writeNumberField("m.joined_member_count", i % 4 == 0 ? 3 : 2);
        g.writeEndObject();
        g.writeObjectFieldStart("state");
        g.writeArrayFieldStart("events");
        state(g, "m.room.create", "", "creator", ME, padding);
        if (i % 4 == 0) state(g, "m.room.name", "", "name", "Group " + i, padding);
        if (i % 10 == 2) {
            g.writeStartObject();
            g.writeStringField("type", "m.bridge");
            g.writeStringField("state_key", "whatsapp" + i);
            g.writeStringField("sender", "@whatsappbot:s");
            g.writeStringField("event_id", "$b" + i);
            g.writeObjectFieldStart("content");
            g.writeObjectFieldStart("protocol");
            g.writeStringField("id", "whatsapp");
            g.writeEndObject();
            g.writeObjectFieldStart("channel");
            g.writeStringField("id", "c" + i);
            g.writeEndObject();
            g.writeEndObject();
            g.writeEndObject();
        }
        member(g, ME, "join", padding);
        member(g, other, "join", padding);
        if (i % 4 == 0) member(g, "@alice:s", "join", padding);
        state(g, "x.padding", "", "pad", padding, padding);
        // A message-type event among the state (servers send none, a stranger's might): bot rooms blank it.
        if (botRoom(i)) message(g, "$s" + i, other, 0, "state " + SECRET, padding);
        g.writeEndArray();
        g.writeEndObject();
        g.writeObjectFieldStart("timeline");
        g.writeBooleanField("limited", i % 3 == 0);
        g.writeStringField("prev_batch", "p" + i);
        g.writeArrayFieldStart("events");
        for (int m = 0; m < messages; m++) {
            String body = botRoom(i) ? "login " + SECRET : "hello " + i + "." + m;
            message(g, "$e" + i + "." + m, m % 2 == 0 ? other : ME, 1_700_000_000_000L + i * 1000L + m, body, padding);
        }
        if (messages > 1) {
            reaction(g, "$x" + i, "$e" + i + ".0", padding);
            edit(g, "$y" + i, ME, "$e" + i + ".1", padding);
        }
        g.writeEndArray();
        g.writeEndObject();
        g.writeObjectFieldStart("ephemeral");
        g.writeArrayFieldStart("events");
        g.writeStartObject();
        g.writeStringField("type", "m.receipt");
        g.writeObjectFieldStart("content");
        g.writeObjectFieldStart("$e" + i + ".0");
        g.writeObjectFieldStart("m.read");
        g.writeObjectFieldStart(ME);
        g.writeNumberField("ts", 1_700_000_000_000L + i * 1000L + 5);
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndArray();
        g.writeEndObject();
        g.writeObjectFieldStart("account_data");
        g.writeArrayFieldStart("events");
        g.writeStartObject();
        g.writeStringField("type", "m.tag");
        g.writeObjectFieldStart("content");
        g.writeObjectFieldStart("tags");
        if (i % 5 == 0) emptyField(g, "u.archived");
        if (i % 7 == 0) emptyField(g, "m.favourite");
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndArray();
        g.writeEndObject();
        g.writeObjectFieldStart("unread_notifications");
        g.writeNumberField("notification_count", i % 3);
        g.writeNumberField("highlight_count", i % 2);
        g.writeEndObject();
        g.writeEndObject();
    }

    private static void invite(JsonGenerator g, String id, String inviter) throws IOException {
        g.writeObjectFieldStart(id);
        g.writeObjectFieldStart("invite_state");
        g.writeArrayFieldStart("events");
        g.writeStartObject();
        g.writeStringField("type", "m.room.member");
        g.writeStringField("state_key", ME);
        g.writeStringField("sender", inviter);
        g.writeObjectFieldStart("content");
        g.writeStringField("membership", "invite");
        g.writeBooleanField("is_direct", true);
        g.writeEndObject();
        g.writeEndObject();
        g.writeStartObject();
        g.writeStringField("type", "m.room.message");
        g.writeStringField("sender", inviter);
        g.writeObjectFieldStart("content");
        g.writeStringField("body", "invite " + SECRET);
        g.writeEndObject();
        g.writeEndObject();
        g.writeEndArray();
        g.writeEndObject();
        g.writeEndObject();
    }

    private static void state(JsonGenerator g, String type, String key, String field, String value, String padding) throws IOException {
        g.writeStartObject();
        g.writeStringField("type", type);
        g.writeStringField("state_key", key);
        g.writeStringField("sender", ME);
        g.writeStringField("event_id", "$" + type + value.hashCode());
        g.writeNumberField("origin_server_ts", 1);
        g.writeObjectFieldStart("content");
        g.writeStringField(field, value);
        g.writeEndObject();
        unsigned(g, padding);
        g.writeEndObject();
    }

    private static void member(JsonGenerator g, String user, String membership, String padding) throws IOException {
        g.writeStartObject();
        g.writeStringField("type", "m.room.member");
        g.writeStringField("state_key", user);
        g.writeStringField("sender", user);
        g.writeStringField("event_id", "$m" + user.hashCode() + membership);
        g.writeNumberField("origin_server_ts", 1);
        g.writeObjectFieldStart("content");
        g.writeStringField("membership", membership);
        g.writeStringField("displayname", user.substring(1, user.indexOf(':')) + " (WA)");
        g.writeEndObject();
        unsigned(g, padding);
        g.writeEndObject();
    }

    private static void message(JsonGenerator g, String id, String sender, long ts, String body, String padding) throws IOException {
        g.writeStartObject();
        g.writeStringField("type", "m.room.message");
        g.writeStringField("event_id", id);
        g.writeStringField("sender", sender);
        g.writeNumberField("origin_server_ts", ts);
        g.writeObjectFieldStart("content");
        g.writeStringField("msgtype", "m.text");
        g.writeStringField("body", body);
        g.writeStringField("format", "org.matrix.custom.html");
        g.writeStringField("formatted_body", "<b>" + body + "</b>");
        g.writeEndObject();
        unsigned(g, padding);
        g.writeEndObject();
    }

    private static void reaction(JsonGenerator g, String id, String target, String padding) throws IOException {
        g.writeStartObject();
        g.writeStringField("type", "m.reaction");
        g.writeStringField("event_id", id);
        g.writeStringField("sender", "@alice:s");
        g.writeNumberField("origin_server_ts", 1_700_000_000_001L);
        g.writeObjectFieldStart("content");
        g.writeObjectFieldStart("m.relates_to");
        g.writeStringField("rel_type", "m.annotation");
        g.writeStringField("event_id", target);
        g.writeStringField("key", "👍");
        g.writeEndObject();
        g.writeEndObject();
        unsigned(g, padding);
        g.writeEndObject();
    }

    private static void edit(JsonGenerator g, String id, String sender, String target, String padding) throws IOException {
        g.writeStartObject();
        g.writeStringField("type", "m.room.message");
        g.writeStringField("event_id", id);
        g.writeStringField("sender", sender);
        g.writeNumberField("origin_server_ts", 1_700_000_000_002L);
        g.writeObjectFieldStart("content");
        g.writeStringField("msgtype", "m.text");
        g.writeStringField("body", "* edited");
        g.writeObjectFieldStart("m.new_content");
        g.writeStringField("msgtype", "m.text");
        g.writeStringField("body", "edited");
        g.writeEndObject();
        g.writeObjectFieldStart("m.relates_to");
        g.writeStringField("rel_type", "m.replace");
        g.writeStringField("event_id", target);
        g.writeEndObject();
        g.writeEndObject();
        unsigned(g, padding);
        g.writeEndObject();
    }

    private static void emptyField(JsonGenerator g, String name) throws IOException {
        g.writeObjectFieldStart(name);
        g.writeEndObject();
    }

    /** Padding as a real sync's bytes mostly are: many small fields (a tree of them is several times their JSON). */
    private static void unsigned(JsonGenerator g, String padding) throws IOException {
        g.writeObjectFieldStart("unsigned");
        g.writeNumberField("age", 5);
        g.writeObjectFieldStart("x.pad");
        for (int k = 0; k < padding.length() / 12; k++) g.writeNumberField("k" + k, k);
        g.writeEndObject();
        g.writeEndObject();
    }
}
