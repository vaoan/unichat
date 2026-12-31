package app.unichat.service;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import org.junit.jupiter.api.Test;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the core gives a window for media that isn't a message, and the names files are saved under. */
class MediaStandInsTest {
    private static Message media(MessageType type, @Nullable String fileName, @Nullable String mime) {
        Message m = new Message("$1", "!c", "@a", "Ana", false, Instant.parse("2026-10-26T15:04:05Z"));
        m.setType(type);
        m.setMediaUrl("mxc://s/abc");
        m.setMimeType(mime);
        m.setFileName(fileName);
        return m;
    }

    private static final ZoneId BOGOTA = ZoneId.of("America/Bogota");

    @Test
    void keepsTheOriginalName() {
        assertEquals("factura marzo.pdf", MediaStandIns.saveName(media(MessageType.FILE, "factura marzo.pdf", "application/pdf"), BOGOTA));
    }

    @Test
    void neverAPathOutsideTheChosenFolder() {
        assertEquals("passwd", MediaStandIns.saveName(media(MessageType.FILE, "../../etc/passwd", null), BOGOTA));
        assertEquals("evil.exe", MediaStandIns.saveName(media(MessageType.FILE, "C:\\Windows\\evil.exe", null), BOGOTA));
    }

    @Test
    void namedFromTheMessageTimeWhenThereIsNoName() {
        assertEquals("image-20261026-100405.jpg", MediaStandIns.saveName(media(MessageType.IMAGE, null, "image/jpeg"), BOGOTA));
        assertEquals("sticker-20261026-100405.webp", MediaStandIns.saveName(media(MessageType.STICKER, "sticker", "image/webp"), BOGOTA));
        assertEquals("video-20261026-100405.mp4", MediaStandIns.saveName(media(MessageType.VIDEO, "", "video/mp4"), BOGOTA));
    }

    @Test
    void addsTheExtensionWhenTheNameHasNone() {
        assertEquals("foto.png", MediaStandIns.saveName(media(MessageType.IMAGE, "foto", "image/png"), BOGOTA));
    }

    @Test
    void theMimeParametersDontHideTheExtension() {
        assertEquals("nota.ogg", MediaStandIns.saveName(media(MessageType.AUDIO, "nota", "audio/ogg; codecs=opus"), BOGOTA));
        assertEquals("audio-20261026-100405.ogg", MediaStandIns.saveName(media(MessageType.AUDIO, null, "AUDIO/OGG;codecs=opus"), BOGOTA));
    }

    @Test
    void knowsWhatTheDownloaderKnows() {
        assertEquals("grabacion.wav", MediaStandIns.saveName(media(MessageType.AUDIO, "grabacion", "audio/wav"), BOGOTA));
        assertEquals("clip.mov", MediaStandIns.saveName(media(MessageType.VIDEO, "clip", "video/quicktime"), BOGOTA), "a saved file keeps its real type");
    }

    @Test
    void namesWindowsWouldMisreadAreCleaned() {
        assertEquals("C_evil.exe", MediaStandIns.saveName(media(MessageType.FILE, "C:evil.exe", null), BOGOTA));
        assertEquals("foo.txt_ads", MediaStandIns.saveName(media(MessageType.FILE, "foo.txt:ads", null), BOGOTA));
        assertEquals("a_b_.pdf", MediaStandIns.saveName(media(MessageType.FILE, "a<b>.pdf", null), BOGOTA));
        assertEquals("_CON.txt", MediaStandIns.saveName(media(MessageType.FILE, "CON.txt", null), BOGOTA));
        assertEquals("nota", MediaStandIns.saveName(media(MessageType.FILE, "nota. . ", null), BOGOTA));
        assertTrue(MediaStandIns.saveName(media(MessageType.FILE, "x".repeat(400) + ".pdf", null), BOGOTA).length() <= 200);
        assertTrue(MediaStandIns.saveName(media(MessageType.FILE, "x".repeat(400) + ".pdf", null), BOGOTA).endsWith(".pdf"));
    }

    @Test
    void aLinksFileIsNamedByItsAddressDecodedWithoutItsQuery() {
        assertEquals("mi clip+1.mp4", MediaStandIns.nameOf("https://x.example/a/mi%20clip+1.mp4?t=3#x"));
        assertEquals("https://x.example/", MediaStandIns.nameOf("https://x.example/"), "no name: the address");
        assertEquals("a%zz.mp4", MediaStandIns.nameOf("https://x.example/a%zz.mp4"), "a stranger's address that isn't encoded right is named as written");
    }

    @Test
    void aLinksSoundIsAudioAndItsVideoSaysWhetherItsAGif() {
        app.unichat.model.LinkMedia sound = new app.unichat.model.LinkMedia(app.unichat.model.LinkMedia.Kind.AUDIO, "https://x.example/s.mp3", "audio/mpeg", 5);
        Message a = MediaStandIns.link(sound, "!c", 0, 0, false, Instant.EPOCH);
        assertEquals(MessageType.AUDIO, a.type());
        assertEquals("s.mp3", a.audioName());
        app.unichat.model.LinkMedia clip = new app.unichat.model.LinkMedia(app.unichat.model.LinkMedia.Kind.VIDEO, "https://x.example/v.mp4", "video/mp4", 10);
        Message v = MediaStandIns.link(clip, "!c", 320, 240, true, Instant.EPOCH);
        assertEquals(MessageType.VIDEO, v.type());
        assertTrue(v.playsInline(), "a GIF plays by itself");
        assertEquals("!c", v.chatId());
        assertEquals(320, v.width());
    }

    @Test
    void aLibraryItemIsMediaAndAProvidersGifsTileIsItsPreview() {
        app.unichat.model.MediaLibrary.Item sticker = new app.unichat.model.MediaLibrary.Item(app.unichat.model.MediaLibrary.Kind.STICKER, "mxc://s/st", "image/webp", 64, 64, null);
        assertEquals(MessageType.STICKER, MediaStandIns.library(sticker).type());
        assertTrue(MediaStandIns.library(sticker).mayBeAnimated());
        app.unichat.model.MediaLibrary.Item gif = new app.unichat.model.Gif("p", "1", "cat", "https://p.example/s.gif", "https://p.example/g.mp4",
                "https://p.example/g.gif", 10, 10).item();
        Message tile = MediaStandIns.tile(gif);
        assertEquals("https://p.example/s.gif", tile.mediaUrl(), "the provider's preview, not its MP4");
        assertEquals("https://p.example/g.mp4", MediaStandIns.library(gif).mediaUrl(), "seen big and saved: the GIF itself");
        app.unichat.model.MediaLibrary.Item ours = new app.unichat.model.MediaLibrary.Item(app.unichat.model.MediaLibrary.Kind.GIF, "mxc://s/g", "video/mp4", 10, 10, null);
        assertEquals("mxc://s/g", MediaStandIns.tile(ours).mediaUrl(), "one on the server is itself");
    }

    /** A GIF saved as an MP4 opened from the GIF panel as a video with controls: it's a moving picture, as in the chat. */
    @Test
    void aLibraryGifIsAMovingPictureWhateverItsFile() {
        var mp4 = new app.unichat.model.MediaLibrary.Item(app.unichat.model.MediaLibrary.Kind.GIF, "mxc://s/g", "video/mp4", 10, 10, null);
        assertTrue(MediaStandIns.library(mp4).isMovingPicture());
        var gif = new app.unichat.model.MediaLibrary.Item(app.unichat.model.MediaLibrary.Kind.GIF, "mxc://s/h", "image/gif", 10, 10, null);
        assertTrue(MediaStandIns.library(gif).isMovingPicture());
        var sticker = new app.unichat.model.MediaLibrary.Item(app.unichat.model.MediaLibrary.Kind.STICKER, "mxc://s/st", "image/webp", 64, 64, null);
        assertFalse(MediaStandIns.library(sticker).isGif());
    }

    @Test
    void aStrangersLongAddressIsNamedAtOnce() {
        String tail = "a".repeat(64_000);
        // A bound on work, not a wait: the regex it replaced took ~10 s on this; the cut by index takes microseconds.
        String name = org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(java.time.Duration.ofSeconds(1),
                () -> MediaStandIns.nameOf("https://evil.example/x/" + tail + "?q=/" + tail), "the regex took seconds a call (security review)");
        assertEquals(tail, name);
        assertEquals("b.mp4", MediaStandIns.nameOf("https://x.example/a/b.mp4#frag/ment"), "a fragment's slash isn't the name's");
    }

    @Test
    void aSavedGifsTileLoadsItselfNotAPreviewAStrangerNamed() throws Exception {
        com.fasterxml.jackson.databind.JsonNode info = new com.fasterxml.jackson.databind.ObjectMapper().readTree("{\"preview\":\"https://tracker.example/u.gif\"}");
        app.unichat.model.MediaLibrary.Item fromAChat = new app.unichat.model.MediaLibrary.Item(app.unichat.model.MediaLibrary.Kind.GIF, "mxc://s/g", "video/mp4", 10, 10, info);
        assertEquals("mxc://s/g", MediaStandIns.tile(fromAChat).mediaUrl(), "only a provider's GIF shows the provider's preview");
    }

    @Test
    void aPictureInHtmlIsNamedAsAnImageOfThatMoment() {
        assertEquals("image-20261026-100405", MediaStandIns.pictureName("https://x.example/p", Instant.parse("2026-10-26T15:04:05Z"), BOGOTA));
    }
}
