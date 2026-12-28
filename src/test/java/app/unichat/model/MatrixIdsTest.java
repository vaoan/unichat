package app.unichat.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A user id's local part and server, read in one place for the sync, the login and the networks. */
class MatrixIdsTest {
    @Test
    void aUserIdsLocalpartAndServer() {
        assertEquals("whatsapp_57300", MatrixIds.localpart("@whatsapp_57300:example.org"));
        assertEquals("example.org", MatrixIds.server("@whatsapp_57300:example.org"));
        assertEquals("example.org:8448", MatrixIds.server("@a:example.org:8448"), "all after the first colon: a port too");
    }

    @Test
    void whatIsntOneIsReadAsLittleAsItSays() {
        assertEquals("", MatrixIds.localpart(null));
        assertEquals("", MatrixIds.server(null));
        assertEquals("ana", MatrixIds.localpart("@ana"));
        assertEquals("", MatrixIds.server("@ana"));
        assertEquals("ana", MatrixIds.localpart("ana:x"));
    }
}
