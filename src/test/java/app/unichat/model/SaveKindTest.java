package app.unichat.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SaveKindTest {
    private static Message media(MessageType type, String mime) {
        Message m = new Message("m", "!c", "@a", "A", false, Instant.now());
        m.setType(type);
        m.setMimeType(mime);
        m.setMediaUrl("mxc://s/x");
        return m;
    }

    @Test
    void eachMessageItsKindStickersNone() throws Exception {
        assertEquals(SaveKind.PHOTOS, SaveKind.of(media(MessageType.IMAGE, "image/jpeg")));
        assertEquals(SaveKind.GIFS, SaveKind.of(media(MessageType.IMAGE, "image/gif")));
        assertEquals(SaveKind.VIDEOS, SaveKind.of(media(MessageType.VIDEO, "video/mp4")));
        Message gifVideo = media(MessageType.VIDEO, "video/mp4");
        gifVideo.setMediaInfo(new ObjectMapper().readTree("{\"fi.mau.gif\":true}"));
        assertEquals(SaveKind.GIFS, SaveKind.of(gifVideo), "a GIF the bridge sends as video");
        assertEquals(SaveKind.AUDIO, SaveKind.of(media(MessageType.AUDIO, "audio/ogg")));
        assertEquals(SaveKind.DOCUMENTS, SaveKind.of(media(MessageType.FILE, "application/pdf")));
        assertNull(SaveKind.of(media(MessageType.STICKER, "image/webp")));
        Message text = new Message("t", "!c", "@a", "A", false, Instant.now());
        text.setType(MessageType.TEXT);
        assertNull(SaveKind.of(text));
    }

    @Test
    void aBridgesBotChatNeverOffersNorSavesItsTexts() {
        Chat chat = new Chat("!c");
        assertEquals(java.util.List.of(SaveKind.values()), SaveKind.offered(chat), "a chat offers every kind");
        assertEquals(java.util.Set.of(SaveKind.TEXTS), SaveKind.savedIn(chat, java.util.Set.of(SaveKind.TEXTS)));
        chat.setBridgeBot(true); // where sign-ins send a token, cookies or a password as my messages
        org.junit.jupiter.api.Assertions.assertFalse(SaveKind.offered(chat).contains(SaveKind.TEXTS), "no texts offered");
        assertEquals(java.util.Set.of(SaveKind.PHOTOS), SaveKind.savedIn(chat, java.util.EnumSet.of(SaveKind.TEXTS, SaveKind.PHOTOS)),
                "nor kept, even if the file says so");
    }
}
