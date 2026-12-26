package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.Network;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A busy account's syncs that change nothing a chat shows (the same typing again, someone else's receipt, the same
 * counts) tell no change and work nothing out again; what changes a chat or a room's state does.
 */
class SyncChangesTest {
    private static final String ME = "@me:example.org";
    private static final String ROOM = "!general:example.org";
    private final SyncProcessor proc = new SyncProcessor(ME);

    private static JsonNode json(String s) {
        try {
            return MatrixClient.JSON.readTree(s.replace('\'', '"'));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private SyncProcessor.Result sync(String room, String body) {
        synchronized (proc) {
            return proc.process(json("{'rooms':{'join':{'" + room + "':" + body + "}}}"), true);
        }
    }

    private static String member(String user, String name) {
        return "{'type':'m.room.member','state_key':'" + user + "','sender':'" + user + "','event_id':'$m" + user.substring(1, 4)
                + "','origin_server_ts':1,'content':{'membership':'join','displayname':'" + name + "'}}";
    }

    private static final String TYPING = "{'ephemeral':{'events':[{'type':'m.typing','content':{'user_ids':['@ana:example.org']}}]}}";
    private static final String RECEIPT = "{'ephemeral':{'events':[{'type':'m.receipt','content':{'$1':{'m.read':{'@ana:example.org':{'ts':5}}}}}]},"
            + "'unread_notifications':{'notification_count':0,'highlight_count':0}}";

    private void joined() {
        assertTrue(sync(ROOM, "{'state':{'events':[" + member(ME, "Yo") + "," + member("@ana:example.org", "Ana") + "]},"
                + "'timeline':{'events':[{'type':'m.room.message','event_id':'$1','sender':'@ana:example.org','origin_server_ts':10,"
                + "'content':{'msgtype':'m.text','body':'hola'}}]}}").chatsChanged, "a room arriving is a change");
    }

    @Test
    void aSyncThatChangesNoChatTellsNoChange() {
        joined();
        assertTrue(sync(ROOM, TYPING).chatsChanged, "someone starting to type is shown");
        SyncProcessor.Result again = sync(ROOM, TYPING);
        assertFalse(again.chatsChanged, "the same typing again shows nothing new");
        assertEquals(java.util.Set.of(ROOM), again.typingHeard, "though it was heard (its end isn't always said)");
        assertTrue(sync(ROOM, "{'ephemeral':{'events':[{'type':'m.typing','content':{'user_ids':[]}}]}}").chatsChanged, "and its end is");
        for (int i = 0; i < 5; i++) assertFalse(sync(ROOM, RECEIPT).chatsChanged, "someone else's receipt and the same counts");
        assertTrue(sync(ROOM, "{'timeline':{'events':[{'type':'m.room.message','event_id':'$2','sender':'@ana:example.org',"
                + "'origin_server_ts':20,'content':{'msgtype':'m.text','body':'¿vienes?'}}]}}").chatsChanged, "a message is");
        assertTrue(sync(ROOM, "{'unread_notifications':{'notification_count':3,'highlight_count':0}}").chatsChanged, "new counts are");
    }

    private static String bridge(String channel) {
        return "{'state':{'events':[{'type':'m.bridge','state_key':'b','sender':'@whatsappbot:example.org','event_id':'$b" + channel
                + "','origin_server_ts':3,'content':{'protocol':{'id':'whatsapp'},'channel':{'id':'" + channel + "'}}}]}}";
    }

    @Test
    void theRoomsStampMovesOnlyWithAChange() {
        joined();
        SyncProcessor.Stamp before;
        synchronized (proc) {
            before = proc.stamp();
        }
        sync(ROOM, RECEIPT);
        sync(ROOM, RECEIPT);
        synchronized (proc) {
            assertEquals(before, proc.stamp(), "nothing changed");
        }
        sync(ROOM, bridge("c1"));
        synchronized (proc) {
            before = proc.stamp();
        }
        sync(ROOM, bridge("c2")); // the bridge's channel: no chat shows it, the servers' walk reads it
        synchronized (proc) {
            assertNotEquals(before, proc.stamp(), "a room's state is a change, shown or not");
            proc.removeRoom(ROOM);
            SyncProcessor.Stamp gone = proc.stamp();
            assertNotEquals(before, gone, "a room gone is one");
        }
    }

    @Test
    void theServersOfTheRoomsAreWorkedOutOncePerChange() {
        joined();
        MatrixCore core = new MatrixCore(new MatrixClient("http://127.0.0.1:9", "tok"), proc, ME, "example.org", "tok");
        DiscordServers discord = new DiscordServers(core, new BotChat(core, new MessageSender(core, new MediaDownloader(core.client, core.io))), List::of);
        Map<String, String> first;
        synchronized (proc) {
            first = discord.serverSpaces();
        }
        for (int i = 0; i < 5; i++) {
            sync(ROOM, RECEIPT);
            synchronized (proc) {
                assertSame(first, discord.serverSpaces(), "a sync that changed nothing");
            }
        }
        assertEquals(1, discord.walks());
        sync(ROOM, TYPING);
        synchronized (proc) {
            var _ = discord.serverSpaces();
        }
        assertEquals(2, discord.walks(), "a chat changed: worked out again");
    }

    @Test
    void theRoomsAreLookedThroughForNamesOncePerChange() {
        joined();
        MatrixCore core = new MatrixCore(new MatrixClient("http://127.0.0.1:9", "tok"), proc, ME, "example.org", "tok");
        Profiles profiles = new Profiles(core);
        profiles.fetchMissing();
        for (int i = 0; i < 5; i++) {
            sync(ROOM, RECEIPT);
            profiles.fetchMissing();
        }
        assertEquals(1, profiles.looks(), "five syncs that changed nothing");
        sync(ROOM, "{'state':{'events':[" + member("@beto:example.org", "") + "]}}");
        profiles.fetchMissing();
        assertEquals(2, profiles.looks(), "someone joined: looked through again");
        assertEquals(Network.MATRIX, Present.of(proc.room(ROOM)).chat.network());
    }

    @Test
    void aRoomsKeyAskedAgainIsTheOneItHas() {
        joined();
        synchronized (proc) {
            MatrixRoom room = Present.of(proc.room(ROOM));
            String key = proc.prefKey(room);
            assertSame(key, proc.prefKey(room), "nothing made again after every sync");
        }
    }
}
