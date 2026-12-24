package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a screen reader says for the chat list's rows, moved from the Java window with their tests. */
class RowTextsTest {
    private static final ZoneId UTC = ZoneOffset.UTC;
    private static final Instant NOON = Instant.parse("2030-03-04T12:30:00Z");

    private static Chat chat(String title, Network network) {
        Chat c = new Chat("!x");
        c.setTitle(title);
        c.setNetwork(network);
        return c;
    }

    @Test
    void chatDescriptionMentionsNetworkUnreadAndState() {
        Chat c = chat("Familia", Network.WHATSAPP);
        c.setGroup(true);
        c.setUnreadCount(3);
        c.setMuted(true);
        c.setLastSenderName("Laura");
        c.setLastPreview("hola");
        c.setLastActivity(NOON);
        String d = RowTexts.chat(c, null, NOON, UTC);
        assertTrue(d.startsWith("Familia, WhatsApp, grupo, 3 mensajes sin leer"), d);
        assertTrue(d.contains("silenciado") && d.contains("Laura: hola"), d);
    }

    @Test
    void chatDescriptionNamesTheAccountWhenGiven() {
        assertTrue(RowTexts.chat(chat("Ana", Network.TELEGRAM), "Trabajo", NOON, UTC).startsWith("Ana, Telegram (Trabajo)"));
    }

    @Test
    void offerSaysWhatClickingDoes() {
        Chat c = chat("Juegos", Network.DISCORD);
        assertEquals("Juegos, servidor de Discord sin agregar, Agregar", RowTexts.offer(c.title(), c.network(), false));
        assertEquals("Juegos, servidor de Discord sin agregar, Agregando", RowTexts.offer(c.title(), c.network(), true));
    }

    @Test
    void serverSumsItsChannels() {
        Chat c = chat("Juegos", Network.DISCORD);
        Chat latest = chat("#general", Network.DISCORD);
        latest.setLastPreview("hola");
        assertEquals("Juegos, servidor de Discord, 4 sin leer. #general: hola. Abre sus canales", RowTexts.server(c, 4, latest));
        c.setMuted(true);
        assertEquals("Juegos, servidor de Discord, silenciado. Abre sus canales", RowTexts.server(c, 0, null));
        assertEquals("Equipo, grupo de Telegram. Abre sus canales", RowTexts.server(chat("Equipo", Network.TELEGRAM), 0, null));
    }

    @Test
    void unjoinedChannelOffersToJoin() {
        assertEquals("#anuncios, canal sin unirte, Unirse", RowTexts.unjoined("#anuncios"));
    }
}
