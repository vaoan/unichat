package app.unichat.matrix;

import app.unichat.Present;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A loaded message by its id comes from the room's own index, the same object the timeline holds, never a copy of it. */
class LoadedByIdTest {
    @Test
    void aLoadedMessageIsFoundByItsId() throws Exception {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:9", "@me:example.org", "t");
        svc.processor().process(MatrixClient.JSON.readTree("""
                {"rooms":{"join":{"!c:example.org":{"timeline":{"events":[
                  {"type":"m.room.message","event_id":"$1","sender":"@a:example.org","origin_server_ts":1000,
                   "content":{"msgtype":"m.text","body":"hola"}},
                  {"type":"m.room.message","event_id":"$2","sender":"@a:example.org","origin_server_ts":2000,
                   "content":{"msgtype":"m.text","body":"¿vienes?"}}]}}}}}"""), false);
        assertEquals("¿vienes?", Present.of(svc.loaded("!c:example.org", "$2")).body());
        assertSame(svc.messages("!c:example.org").get(0), svc.loaded("!c:example.org", "$1"), "the timeline's own");
        assertNull(svc.loaded("!c:example.org", "$none"));
        assertNull(svc.loaded("!other:example.org", "$1"), "another chat's ids are its own");
    }
}
