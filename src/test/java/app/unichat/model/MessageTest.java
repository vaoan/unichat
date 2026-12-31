package app.unichat.model;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MessageTest {
    private static Message message() {
        return new Message("$1", "!c", "@a", "Ana", false, Instant.EPOCH);
    }

    /**
     * A WhatsApp Business account's promotions (Animals Veterinaria) come with Windows line ends ({@code \r\n}): a
     * {@code \r} left in the preview is a line break in the chat list's one-line label, and its row grew three lines tall.
     */
    @Test
    void windowsLineEndsBecomeOneLineEnd() {
        Message m = message();
        m.setBody("¡HOT DAY!\r\n¡No dejes pasar!\r\n\r\n15% OFF\rhoy");
        assertEquals("¡HOT DAY!\n¡No dejes pasar!\n\n15% OFF\nhoy", m.body());
        assertFalse(m.preview().contains("\r"), m.preview());
        assertFalse(m.preview().contains("\n"), m.preview());
    }

    /** The HTML and its plain text are a stranger's too: cleaned the same way as the body. */
    @Test
    void theHtmlIsCleanedLikeTheBody() {
        Message m = message();
        m.setHtml("<b>a</b>\r<br>" + Character.toString(0x202E) + "b");
        m.setHtmlText("a\rb\u0007");
        assertEquals("<b>a</b>\n<br>b", m.html());
        assertEquals("a\nb", m.htmlText());
    }

    /** A field added to Message without a value here, or without a line in withId, fails this. */
    @Test
    void withIdCopiesEveryField() throws Exception {
        Message m = message();
        m.setType(MessageType.VIDEO);
        m.setBody("texto");
        m.setMediaUrl("mxc://s/v");
        m.setExternalUrl("https://example.org/reel");
        m.setMediaInfo(new ObjectMapper().readTree("{\"duration\":3}"));
        m.setVoiceWaveform(List.of(0, 512));
        m.setFileName("v.mp4");
        m.setMimeType("video/mp4");
        m.setFileSize(5);
        m.setSize(6, 7);
        m.setReplyToId("$0");
        m.setEdited(true);
        m.setDeleted(true);
        m.setStatus(MessageStatus.FAILED, "No se pudo enviar: sin conexión con Discord");
        m.addReaction("mxc://s/e", "@b");
        m.setReactionName("mxc://s/e", ":e:");
        m.setHtml("<b>h</b>");
        m.setLinkPreviews(List.of(LinkPreview.of("https://a.example/", null, null)));
        m.setHtmlText("h");

        Message copy = m.withId("$2");

        assertEquals("$2", copy.id());
        for (Field f : Message.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getName().equals("id")) continue;
            f.setAccessible(true); // NOPMD: AvoidAccessibilityAlteration, the test reaches a private part to check it
            assertNotNull(f.get(m), "give " + f.getName() + " a value above");
            assertEquals(f.get(m), f.get(copy), f.getName());
        }
    }

    @Test
    void reactionsAreASnapshotInTheOrderTheyCame() {
        Message m = message();
        m.addReaction("👍", "@a");
        m.addReaction("❤️", "@a");
        m.addReaction("👍", "@b");
        Map<String, Set<String>> before = m.reactions();

        m.addReaction("😂", "@c");
        m.removeReaction("👍", "@a");

        assertEquals(List.of("👍", "❤️"), List.copyOf(before.keySet()));
        assertEquals(List.of("@a", "@b"), List.copyOf(before.get("👍")));
        assertEquals(List.of("👍", "❤️", "😂"), List.copyOf(m.reactions().keySet()));
        assertEquals(Set.of("@b"), m.reactions().get("👍"));
    }

    @Test
    void reactionsCantBeChangedFromOutside() {
        Message m = message();
        m.addReaction("👍", "@a");
        assertThrows(UnsupportedOperationException.class, () -> m.reactions().clear());
        Set<String> users = m.reactions().get("👍");
        assertNotNull(users, "the reaction is there");
        assertThrows(UnsupportedOperationException.class, () -> users.add("@b"));
    }

    @Test
    void addingTwiceAndRemovingWhatIsntThereChangeNothing() {
        Message m = message();
        m.addReaction("👍", "@a");
        m.addReaction("👍", "@a");
        assertEquals(Set.of("@a"), m.reactions().get("👍"));
        m.removeReaction("👍", "@b");
        m.removeReaction("😂", "@a");
        assertEquals(Set.of("@a"), m.reactions().get("👍"));
    }

    @Test
    void anEmojiWithNobodyLeftGoes() {
        Message m = message();
        m.addReaction("👍", "@a");
        m.removeReaction("👍", "@a");
        assertTrue(m.reactions().isEmpty());
        m.addReaction("👍", "@a");
        m.markDeleted();
        assertTrue(m.reactions().isEmpty(), "a message deleted keeps no reactions");
    }

    @Test
    void togglingAddsThenRemoves() {
        Message m = message();
        assertTrue(m.toggleReaction("👍", "@a"));
        assertFalse(m.toggleReaction("👍", "@a"));
        assertTrue(m.reactions().isEmpty());
    }

    @Test
    void aNewReactionChangesTheRevision() {
        Message m = message();
        int before = m.revision();
        m.addReaction("👍", "@a");
        assertNotEquals(before, m.revision());
    }

    /**
     * Telegram's bridge sends Lottie stickers as their JSON labelled video/lottie+json: not a video for the player (which
     * can't read it) but an animation drawn as the other stickers are. A WebM sticker still plays as one.
     */
    @Test
    void aLottieStickerIsntAVideoToPlay() {
        Message m = message();
        m.setType(MessageType.STICKER);
        m.setMediaUrl("mxc://s/l");
        m.setMimeType("video/lottie+json");
        assertFalse(m.playsInline());
        m.setMimeType("video/webm");
        assertTrue(m.playsInline());
    }
    /**
     * A GIF that came as an MP4 (WhatsApp's, Telegram's) and a video sticker are moving pictures, drawn frame by frame:
     * JavaFX's player on Windows ended or failed about half the time on them. A short clip still plays as a video, and a
     * WebM clip is drawn too (JavaFX can't play it), though it isn't a moving picture.
     */
    @Test
    void aGifThatCameAsAVideoIsAMovingPictureDrawnFrameByFrame() throws Exception {
        Message gif = message();
        app.unichat.matrix.TestMessages.apply(gif, "m.video", "{\"body\":\"g\",\"url\":\"mxc://media-whatsapp.localhost/g\","
                + "\"info\":{\"mimetype\":\"video/mp4\",\"fi.mau.gif\":true,\"w\":512,\"h\":512}}");
        assertTrue(gif.isMovingPicture());
        assertTrue(gif.playsAsFrames());

        Message sticker = media(MessageType.STICKER, "video/mp4", null);
        sticker.setMediaUrl("mxc://s/st");
        assertTrue(sticker.isMovingPicture());
        assertTrue(sticker.playsAsFrames());

        Message clip = message();
        app.unichat.matrix.TestMessages.apply(clip, "m.video", "{\"body\":\"c\",\"url\":\"mxc://s/c\","
                + "\"info\":{\"mimetype\":\"video/mp4\",\"size\":1000,\"duration\":3000}}");
        assertTrue(clip.playsInline());
        assertFalse(clip.isMovingPicture());
        assertFalse(clip.playsAsFrames());

        Message webm = message();
        app.unichat.matrix.TestMessages.apply(webm, "m.video", "{\"body\":\"w\",\"url\":\"mxc://s/w\","
                + "\"info\":{\"mimetype\":\"video/webm\",\"size\":1000,\"duration\":3000}}");
        assertFalse(webm.isMovingPicture());
        assertTrue(webm.playsAsFrames());
    }

    private static Message media(MessageType type, @org.jspecify.annotations.Nullable String mime, @org.jspecify.annotations.Nullable String name) {
        Message m = new Message("1", "!c", "@a", "a", false, Instant.now());
        m.setType(type);
        m.setMimeType(mime);
        m.setFileName(name);
        return m;
    }

    @Test
    void stickersGifsAndWebpSkipStaticThumbnails() {
        assertTrue(media(MessageType.STICKER, null, null).mayBeAnimated());
        assertTrue(media(MessageType.IMAGE, "image/gif", null).mayBeAnimated());
        assertTrue(media(MessageType.IMAGE, "image/webp", null).mayBeAnimated());
        assertTrue(media(MessageType.IMAGE, "video/mp4", null).mayBeAnimated(), "a saved GIF that came as an MP4");
        assertFalse(media(MessageType.IMAGE, "image/jpeg", null).mayBeAnimated(), "photos keep using server thumbnails");
    }

    @Test
    void aVoiceNoteIsOggAudioAndShowsNoName() {
        assertTrue(media(MessageType.AUDIO, "audio/ogg; codecs=opus", "voice.ogg").isVoiceNote());
        assertTrue(media(MessageType.AUDIO, "AUDIO/OGG", "x").isVoiceNote());
        assertNull(media(MessageType.AUDIO, "audio/ogg", "voice.ogg").audioName(), "a voice note needs no name");
        assertEquals("song.mp3", media(MessageType.AUDIO, "audio/mpeg", "song.mp3").audioName());
        assertNull(media(MessageType.AUDIO, "audio/mpeg", null).audioName());
        assertFalse(media(MessageType.FILE, "audio/ogg", "a.ogg").isVoiceNote(), "an Ogg sent as a file is a file");
    }
}
