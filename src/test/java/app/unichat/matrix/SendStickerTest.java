package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.MediaLibrary;
import app.unichat.service.StickerMode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import java.util.concurrent.ExecutionException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A favourite sticker goes out as m.sticker keeping its info (bridges resend the native sticker from it). */
class SendStickerTest {
    private HttpServer server;
    private volatile @Nullable String path;
    private volatile @Nullable String body;
    private final java.util.List<String> puts = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Every event's content sent, in order. */
    private final java.util.List<String> sentBodies = new java.util.concurrent.CopyOnWriteArrayList<>();
    private volatile boolean failRedactions;
    private volatile @Nullable String uploadedType;
    /** The bytes of the last upload. */
    private final AtomicReference<byte @Nullable []> uploaded = new AtomicReference<>();
    /** The last upload's query: the name it went up under. */
    private volatile @Nullable String uploadedQuery;
    /** What the fake server serves as any media; null = a 16 px GIF. */
    private volatile java.nio.file.@Nullable Path served;

    @BeforeEach
    void fakeHomeserver() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/_matrix/client/v1/media/download/", ex -> {
            java.io.ByteArrayOutputStream gif = new java.io.ByteArrayOutputStream();
            if (served != null) gif.write(java.nio.file.Files.readAllBytes(served));
            else javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(16, 16, java.awt.image.BufferedImage.TYPE_INT_RGB), "gif", gif);
            ex.getResponseHeaders().add("Content-Type", served != null ? "video/webm" : "image/gif");
            ex.sendResponseHeaders(200, gif.size());
            try (OutputStream o = ex.getResponseBody()) {
                o.write(gif.toByteArray());
            }
        });
        server.createContext("/_matrix/media/v3/upload", ex -> {
            uploadedType = ex.getRequestHeaders().getFirst("Content-Type");
            uploaded.set(ex.getRequestBody().readAllBytes());
            uploadedQuery = ex.getRequestURI().getQuery();
            byte[] b = "{\"content_uri\":\"mxc://s/converted\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.createContext("/", ex -> {
            if ("PUT".equals(ex.getRequestMethod())) {
                path = ex.getRequestURI().getPath();
                puts.add(path);
                body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (path.contains("/send/")) sentBodies.add(body);
                if (failRedactions && path.contains("/redact/")) {
                    ex.sendResponseHeaders(500, -1);
                    ex.close();
                    return;
                }
            }
            byte[] b = "{\"event_id\":\"$s1\"}".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsMSticherWithTheOriginalInfo() throws Exception {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"image/webp","w":512,"h":512,"fi.mau.bridged_sticker":{"network":"telegram","id":"123","emoji":"😂"}}""");
        svc.sendSticker("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/abc", "image/webp", 512, 512, info), null)
                .get();
        assertTrue(Present.of(path).contains("/send/m.sticker/"), path);
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("mxc://s/abc", sent.path("url").asText());
        assertEquals("telegram", sent.path("info").path("fi.mau.bridged_sticker").path("network").asText());
        assertEquals("image/webp", sent.path("info").path("mimetype").asText());
    }

    @Test
    void withoutInfoItStillDescribesTheImage() throws Exception {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        svc.sendSticker("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/x", "image/png", 160, 120, null), null)
                .get();
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("image/png", sent.path("info").path("mimetype").asText());
        assertEquals(160, sent.path("info").path("w").asInt());
    }

    @Test
    void aGifStickerGoesToWhatsappConvertedToAFormatItTakes() throws Exception {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        app.unichat.model.RoomFeatures wa = app.unichat.model.RoomFeatures.parse(MatrixClient.JSON.readTree(
                "{\"id\":\"wa\",\"file\":{\"m.sticker\":{\"mime_types\":{\"image/webp\":2,\"image/png\":1}}}}"));
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"image/gif","w":256,"h":256,"size":999,"fi.mau.bridged_sticker":{"network":"telegram","id":"1"}}""");
        svc.sender().sendStickerFor("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/gif", "image/gif", 256, 256, info), wa, null)
                .get();
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("mxc://s/converted", sent.path("url").asText());
        String mime = sent.path("info").path("mimetype").asText();
        assertEquals(StickerConverter.gif2webp() != null ? "image/webp" : "image/png", mime);
        assertEquals(mime, uploadedType);
        assertTrue(sent.path("info").path("fi.mau.bridged_sticker").isMissingNode(), "it's no longer that network's sticker");
        assertNotEquals(999, sent.path("info").path("size").asLong(), "size describes the new file");
        assertEquals("mxc://s/gif", sent.path("info").path(MediaLibrary.ORIGINAL).path("url").asText(),
                "the copy names what it was made from: seen back in the chat, it's that sticker, not a new recent");
    }

    private JsonNode sendAs(StickerMode mode) throws JsonProcessingException, InterruptedException, ExecutionException {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        app.unichat.model.RoomFeatures wa = app.unichat.model.RoomFeatures.parse(MatrixClient.JSON.readTree(
                "{\"id\":\"wa\",\"file\":{\"m.sticker\":{\"mime_types\":{\"image/webp\":2}},\"m.video\":{\"mime_types\":{\"video/mp4\":2}}}}"));
        svc.sender().sendStickerAs("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/gif", "image/gif", 16, 16, null), wa, mode, null)
                .get();
        assertTrue(Present.of(path).contains("/send/m.room.message/"), path);
        assertEquals("video/mp4", uploadedType);
        return MatrixClient.JSON.readTree(body);
    }

    @Test
    void chosenGifGoesAsALoopingWhatsappGif() throws Exception {
        JsonNode sent = sendAs(StickerMode.GIF);
        assertEquals("m.video", sent.path("msgtype").asText());
        assertEquals("video/mp4", sent.path("info").path("mimetype").asText());
        assertTrue(sent.path("info").path("fi.mau.gif").asBoolean(), "WhatsApp plays it as a GIF");
    }

    @Test
    void chosenVideoGoesAsAPlainVideo() throws Exception {
        JsonNode sent = sendAs(StickerMode.VIDEO);
        assertEquals("m.video", sent.path("msgtype").asText());
        assertTrue(sent.path("info").path("fi.mau.gif").isMissingNode());
    }

    @Test
    void aBridgesDirectMediaAlwaysGoesAsACopy() {
        for (String bridge : new String[] {"telegram", "discord", "whatsapp", "facebook", "twitter"}) {
            assertTrue(MessageSender.needsCopy("mxc://media-" + bridge + ".localhost/abc"), bridge
                    + ": served by its bridge alone (Discord's asks our server even for its own: Remote media not found)");
        }
        assertFalse(MessageSender.needsCopy("mxc://localhost/abc"), "on our server: every bridge reads it");
        assertFalse(MessageSender.needsCopy("https://example.org/a.webp"));
    }

    @Test
    void aTelegramGifStickerGoesBackToTelegramInAFormatItTakesStillNamingTheOriginal() throws Exception {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        svc.processor().process(MatrixClient.JSON.readTree("""
                {"rooms":{"join":{"!c:example.org":{"state":{"events":[
                  {"type":"m.bridge","state_key":"x","sender":"@telegrambot:example.org","event_id":"$b","origin_server_ts":1,
                   "content":{"protocol":{"id":"telegram"},"com.beeper.room_type":"dm"}}]}}}}}"""), false);
        app.unichat.model.RoomFeatures tg = app.unichat.model.RoomFeatures.parse(MatrixClient.JSON.readTree(
                "{\"id\":\"tg\",\"file\":{\"m.sticker\":{\"mime_types\":{\"image/webp\":2,\"image/png\":1,\"video/webm\":2}}}}"));
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"image/gif","w":256,"h":256,"duration":1300,
                 "fi.mau.bridged_sticker":{"network":"telegram","id":"55","pack_url":"https://t.me/addstickers/Cats"}}""");
        svc.sender().sendStickerFor("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER,
                "mxc://s/gif", "image/gif", 256, 256, info), tg, "$q").get();
        JsonNode sent = MatrixClient.JSON.readTree(body);
        String mime = sent.path("info").path("mimetype").asText();
        assertTrue(tg.acceptsMime(app.unichat.model.RoomFeatures.STICKER, mime), "the bridge refuses image/gif before looking for the original: " + mime);
        assertEquals("55", sent.path("info").path("fi.mau.bridged_sticker").path("id").asText(), "how the bridge finds the original");
        assertEquals("$q", sent.path("m.relates_to").path("m.in_reply_to").path("event_id").asText());
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aTelegramVideoStickerGoesToDiscordAsAnAnimatedWebpThatPlaysByItself(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path ffmpeg = Present.orSkip(app.unichat.video.Ffmpeg.find(), "no ffmpeg");
        org.junit.jupiter.api.Assumptions.assumeTrue(app.unichat.video.AnimatedWebp.img2webp() != null, "no img2webp");
        served = dir.resolve("s.webm");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=64x64:d=1:r=10",
                "-c:v", "libvpx-vp9", served.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(p.waitFor() == 0, "this ffmpeg can't make a WebM");
        MatrixChatService svc = chatOn("discord");
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"video/webm","w":64,"h":64,"fi.mau.bridged_sticker":{"network":"telegram","id":"7","pack_url":"https://t.me/addstickers/X"}}""");
        svc.sender().sendStickerFor("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/webm", "video/webm", 64, 64, info),
                app.unichat.model.RoomFeatures.UNKNOWN, null).get();
        assertEquals("image/webp", uploadedType, "Discord shows a WebM as a video to press play on; an animated WebP plays by itself");
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("mxc://s/converted", sent.path("url").asText());
        assertEquals("image/webp", sent.path("info").path("mimetype").asText());
    }

    /** A GIF sticker (Telegram's Lottie ones come so) went to Discord as the GIF: as an animated WebP it weighs less. */
    @Test
    void anAnimatedGifStickerGoesToDiscordAsAnAnimatedWebp(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(StickerConverter.gif2webp() != null, "no gif2webp");
        served = app.unichat.TestPictures.gif(dir.resolve("s.gif"), 32, 32, 3);
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"image/gif","w":32,"h":32,"fi.mau.bridged_sticker":{"network":"telegram","id":"5","pack_url":"https://t.me/addstickers/X"}}""");
        chatOn("discord").sender().sendStickerFor("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/gifsticker", "image/gif", 32, 32, info),
                app.unichat.model.RoomFeatures.UNKNOWN, null).get();
        assertEquals("image/webp", uploadedType);
        assertEquals("image/webp", MatrixClient.JSON.readTree(body).path("info").path("mimetype").asText());
    }

    @Test
    void aStickerLabelledWebmThatIsReallyAGifGoesAsTheGifItIs() throws Exception {
        // Telegram's bridge converts its WebM stickers (convert_from_webm) and still calls them video/webm: ffmpeg,
        // told to read a WebM, said "Invalid data found when processing input" and the label went on to Discord.
        MatrixChatService svc = chatOn("discord");
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"video/webm","w":16,"h":16,"fi.mau.bridged_sticker":{"network":"telegram","id":"8","pack_url":"https://t.me/addstickers/X"}}""");
        svc.sender().sendStickerFor("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/labelled", "video/webm", 16, 16, info),
                app.unichat.model.RoomFeatures.UNKNOWN, null).get();
        // The fake server's file is a still GIF: it goes as the picture it is (a still one as a PNG), never as its WebM label.
        assertEquals("image/png", uploadedType, "what the file is, not its label");
        assertEquals("image/png", MatrixClient.JSON.readTree(body).path("info").path("mimetype").asText());
    }

    private MatrixChatService telegramChat() throws JsonProcessingException {
        return chatOn("telegram");
    }

    private MatrixChatService chatOn(String protocol) throws JsonProcessingException {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        svc.processor().process(MatrixClient.JSON.readTree("""
                {"rooms":{"join":{"!c:example.org":{"state":{"events":[
                  {"type":"m.bridge","state_key":"x","sender":"@%sbot:example.org","event_id":"$b","origin_server_ts":1,
                   "content":{"protocol":{"id":"%s"},"com.beeper.room_type":"dm"}}]}}}}}""".formatted(protocol, protocol)), false);
        return svc;
    }

    /** Telegram's own capabilities: WebP "fully supported", yet its bridge passes a WebP through an ffmpeg that may lack WebP. */
    private static final String TELEGRAM_FEATURES =
            "{\"id\":\"tg\",\"file\":{\"m.sticker\":{\"mime_types\":{\"image/webp\":2,\"video/webm\":2,\"image/png\":1,\"image/jpeg\":1}}}}";

    @Test
    void aStickerFromAnotherNetworkGoesToTelegramAsAPngItsBridgeEncodesWithoutFfmpeg() throws Exception {
        MatrixChatService svc = telegramChat();
        app.unichat.model.RoomFeatures tg = app.unichat.model.RoomFeatures.parse(MatrixClient.JSON.readTree(TELEGRAM_FEATURES));
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"image/webp","w":190,"h":190,"fi.mau.bridged_sticker":{"network":"whatsapp","id":"9"}}""");
        svc.sender().sendStickerFor("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/wa", "image/webp", 190, 190, info), tg, null)
                .get();
        assertEquals("image/png", uploadedType);
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("mxc://s/converted", sent.path("url").asText());
        assertEquals("image/png", sent.path("info").path("mimetype").asText());
        assertTrue(sent.path("info").path("fi.mau.bridged_sticker").isMissingNode());
    }

    @Test
    void aStillGifFromDiscordGoesToTelegramAsAPng() throws Exception {
        MatrixChatService svc = telegramChat();
        app.unichat.model.RoomFeatures tg = app.unichat.model.RoomFeatures.parse(MatrixClient.JSON.readTree(TELEGRAM_FEATURES));
        svc.sender().sendStickerFor("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER,
                "mxc://s/discord", "image/gif", 160, 160, null), tg, null).get();
        assertEquals("image/png", uploadedType, "one frame: nothing to animate");
        assertEquals("image/png", MatrixClient.JSON.readTree(body).path("info").path("mimetype").asText());
    }

    @Test
    void aStickerFromAnotherBridgeGoesAsACopyOnOurServer() throws Exception {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        JsonNode info = MatrixClient.JSON.readTree("""
                {"mimetype":"image/webp","w":512,"h":512,"thumbnail_url":"mxc://s/t","fi.mau.bridged_sticker":{"network":"telegram","id":"123"}}""");
        svc.sender().sendStickerEvent("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/abc", "image/webp", 512, 512, info),
                app.unichat.model.RoomFeatures.UNKNOWN, true, null).get();
        assertEquals("image/gif", uploadedType, "the fake server's file is a GIF: it goes as what it is, whatever the label");
        assertTrue(Present.of(path).contains("/send/m.sticker/"), path);
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertNotEquals("mxc://s/abc", sent.path("url").asText());
        assertTrue(sent.path("url").asText().startsWith("mxc://"));
        assertTrue(sent.path("info").path("fi.mau.bridged_sticker").isMissingNode(), "no longer that network's own sticker");
        assertTrue(sent.path("info").path("thumbnail_url").isMissingNode(), "the other bridge couldn't read it either");
        assertEquals(512, sent.path("info").path("w").asInt());
    }

    @Test
    void aForwardedPhotoFromAnotherBridgeGoesAsACopyOnOurServer() throws Exception {
        MatrixChatService svc = chatOn("discord");
        app.unichat.model.Message m = new app.unichat.model.Message("$p", "!x:example.org", "@telegram_1:example.org", "Ana", false, java.time.Instant.EPOCH);
        m.setType(app.unichat.model.MessageType.IMAGE);
        m.setFileName("foto.gif");
        m.setMediaUrl("mxc://media-telegram.localhost/foto");
        m.setMimeType("image/gif");
        // Seen in the chat already: in the media cache, as the bridge served it (no bridge runs here).
        java.nio.file.Path media = app.unichat.settings.Settings.get().cacheDir().resolve("media");
        java.nio.file.Files.createDirectories(media);
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(8, 8, java.awt.image.BufferedImage.TYPE_INT_RGB), "gif",
                media.resolve(app.unichat.support.Hashes.sha256(MediaDownloader.cacheKey(Present.of(m.mediaUrl()), 0, 0)) + ".gif").toFile());
        svc.forward("!c:example.org", m, true).get();
        assertTrue(Present.of(path).contains("/send/m.room.message/"), path);
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("mxc://s/converted", sent.path("url").asText(), "Discord's bridge can't read Telegram's direct media");
        assertEquals("image/gif", uploadedType);
        assertEquals("m.image", sent.path("msgtype").asText());
    }

    /** Telegram's GIFs are silent MP4s marked as GIFs: Discord showed them as videos to press play on. */
    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aGifThatCameAsAVideoGoesToDiscordAsAnAnimatedWebpAndToTelegramAsItIs(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path ffmpeg = Present.orSkip(app.unichat.video.Ffmpeg.find(), "no ffmpeg");
        org.junit.jupiter.api.Assumptions.assumeTrue(app.unichat.support.BundledTools.find("unichat.img2webp", null, "img2webp") != null, "no img2webp");
        served = dir.resolve("gif.mp4");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=64x64:d=1:r=10",
                "-pix_fmt", "yuv420p", "-an", served.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(p.waitFor() == 0, "this ffmpeg can't make an MP4");
        app.unichat.model.Message m = new app.unichat.model.Message("$g", "!x:example.org", "@telegram_1:example.org", "Buga", false, java.time.Instant.EPOCH);
        m.setType(app.unichat.model.MessageType.VIDEO);
        m.setFileName("gif.mp4");
        m.setMediaUrl("mxc://s/gifvideo");
        m.setMimeType("video/mp4");
        m.setSize(64, 64);
        m.setMediaInfo(MatrixClient.JSON.readTree("{\"mimetype\":\"video/mp4\",\"duration\":1000,\"fi.mau.gif\":true,\"fi.mau.loop\":true}"));

        chatOn("discord").forward("!c:example.org", m, true).get();
        assertEquals("image/webp", uploadedType, "an animated WebP, which Discord plays by itself");
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("m.image", sent.path("msgtype").asText());
        assertEquals("image/webp", sent.path("info").path("mimetype").asText());
        assertEquals("gif.webp", sent.path("filename").asText());

        uploadedType = null;
        chatOn("telegram").forward("!c:example.org", m, true).get();
        assertNull(uploadedType, "Telegram shows its own as a GIF: it goes as it is");
        assertEquals("m.video", MatrixClient.JSON.readTree(body).path("msgtype").asText());
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aSavedGifThatIsAnMp4GoesToDiscordAsAnAnimatedWebpAndToTelegramAsItIs(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        // From the GIF panel (a favourite from Telegram, a provider's MP4): Discord showed it as a video with a play button.
        java.nio.file.Path ffmpeg = Present.orSkip(app.unichat.video.Ffmpeg.find(), "no ffmpeg");
        org.junit.jupiter.api.Assumptions.assumeTrue(app.unichat.support.BundledTools.find("unichat.img2webp", null, "img2webp") != null, "no img2webp");
        java.nio.file.Path mp4 = dir.resolve("gif.mp4");
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=64x64:d=1:r=10",
                "-pix_fmt", "yuv420p", "-an", mp4.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(p.waitFor() == 0, "this ffmpeg can't make an MP4");

        chatOn("discord").sendGif("!c:example.org", mp4, "video/mp4", 64, 64, null).get();
        assertEquals("image/webp", uploadedType, "an animated WebP, which Discord plays by itself");
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("m.image", sent.path("msgtype").asText());
        assertTrue(sent.path("info").path("fi.mau.gif").asBoolean(), "still a GIF");

        uploadedType = null;
        chatOn("telegram").sendGif("!c:example.org", mp4, "video/mp4", 64, 64, null).get();
        assertEquals("video/mp4", uploadedType, "Telegram shows its own as a GIF: it goes as it is");
        assertEquals("m.video", MatrixClient.JSON.readTree(body).path("msgtype").asText());
    }

    /** A stranger's sticker whose event names no type: forwarding it threw (Set.of's contains(null)) and the echo stayed sending. */
    @Test
    void aForwardedStickerThatSaysNoTypeGoesAsWhatItsBytesAre() throws Exception {
        app.unichat.model.Message m = new app.unichat.model.Message("$n", "!x:example.org", "@discord_1:example.org", "Ana", false, java.time.Instant.EPOCH);
        m.setType(app.unichat.model.MessageType.STICKER);
        m.setMediaUrl("mxc://s/untyped");
        m.setSize(16, 16);
        chatOn("telegram").forward("!c:example.org", m, true).get();
        assertTrue(Present.of(path).contains("/send/m.sticker/"), path);
        assertEquals("image/png", uploadedType, "a still GIF goes to Telegram as the PNG its bridge encodes");
    }

    @Test
    void aForwardedFileMustBeAtAMediaAddress() throws Exception {
        MatrixChatService svc = chatOn("telegram");
        app.unichat.model.Message m = new app.unichat.model.Message("$f", "!x:example.org", "@whatsapp_1:example.org", "Ana", false, java.time.Instant.EPOCH);
        m.setType(app.unichat.model.MessageType.FILE);
        m.setMediaUrl("file:///etc/passwd");
        assertTrue(svc.forward("!c:example.org", m, true).isCompletedExceptionally());
        assertNull(path, "nothing went");
    }

    /**
     * A Telegram voice note forwarded to Telegram: its bridge takes Ogg only as a voice note (room_features as it
     * publishes them), so without the mark it refused it ("unsupported media type (audio/ogg in m.audio)").
     */
    @Test
    void aForwardedVoiceNoteGoesAsAVoiceNoteWithItsWaveform() throws Exception {
        MatrixChatService svc = chatOn("telegram");
        svc.processor().process(MatrixClient.JSON.readTree("""
                {"rooms":{"join":{"!c:example.org":{"state":{"events":[
                  {"type":"com.beeper.room_features","state_key":"","sender":"@telegrambot:example.org","event_id":"$f","origin_server_ts":1,
                   "content":{"id":"tg","file":{
                     "m.audio":{"mime_types":{"audio/mp4":2,"audio/mpeg":2}},
                     "org.matrix.msc3245.voice":{"mime_types":{"audio/mp4":2,"audio/mpeg":2,"audio/ogg":2}}}}}]}}}}}"""), false);
        JsonNode event = MatrixClient.JSON.readTree("""
                {"type":"m.room.message","sender":"@telegram_1:example.org","event_id":"$v","origin_server_ts":1,
                 "content":{"msgtype":"m.audio","body":"audio.ogg","url":"mxc://s/voz",
                  "info":{"mimetype":"audio/ogg","size":3,"duration":33000},
                  "org.matrix.msc1767.audio":{"duration":33000,"waveform":[0,512,1024]},
                  "org.matrix.msc3245.voice":{}}}""");
        app.unichat.model.Message m = new app.unichat.model.Message("$v", "!x:example.org", "@telegram_1:example.org", "Ana", false, java.time.Instant.EPOCH);
        JsonNode content = event.path("content");
        SyncEvents.applyContent(m, "m.audio", content.path("body").asText(), content);
        svc.forward("!c:example.org", m, true).get();
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("m.audio", sent.path("msgtype").asText());
        assertTrue(sent.has("org.matrix.msc3245.voice"), body);
        assertEquals(1024, sent.path("org.matrix.msc1767.audio").path("waveform").get(2).asInt());
        assertEquals(33000, sent.path("org.matrix.msc1767.audio").path("duration").asLong());
    }

    @Test
    void aForwardedTextGoesAsItIs() throws Exception {
        MatrixChatService svc = chatOn("telegram");
        app.unichat.model.Message m = new app.unichat.model.Message("$t", "!x:example.org", "@whatsapp_1:example.org", "Ana", false, java.time.Instant.EPOCH);
        m.setBody("nos vemos");
        svc.forward("!c:example.org", m, true).get();
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("nos vemos", sent.path("body").asText());
        assertNull(uploadedType, "nothing to upload");
    }

    /** A chat on Discord whose re-sends go at once: pauses and settle of zero, run on the calling thread. */
    private MatrixChatService retryingChat() throws JsonProcessingException {
        MatrixChatService svc = chatOn("discord");
        SendAgain again = svc.sender().again();
        again.retrySeconds(0);
        again.settleSeconds(0);
        again.delays((ms, r) -> { if (ms == 0) r.run(); });
        return svc;
    }

    /** The bridge's status for {@code target}, as the sync brings it, handed to the sender as the service does. */
    private static SyncProcessor.Result heard(MatrixChatService svc, String target, String status, String error) throws JsonProcessingException {
        String ev = "{\"rooms\":{\"join\":{\"!c:example.org\":{\"timeline\":{\"events\":[{\"type\":\"com.beeper.message_send_status\","
                + "\"event_id\":\"$st" + System.nanoTime() + "\",\"sender\":\"@discordbot:example.org\",\"origin_server_ts\":2,\"content\":{\"status\":\"" + status + "\","
                + "\"error\":\"" + error + "\",\"m.relates_to\":{\"rel_type\":\"m.reference\",\"event_id\":\"" + target + "\"}}}]}}}}}";
        SyncProcessor.Result r;
        synchronized (svc.processor()) {
            r = svc.processor().process(MatrixClient.JSON.readTree(ev), true);
        }
        svc.sender().heard(r);
        return r;
    }

    private app.unichat.model.@Nullable Message mine(MatrixChatService svc, String id) {
        return Present.of(svc.processor().room("!c:example.org")).byId.get(id);
    }

    /** A message a bridge refused only because it wasn't connected yet goes again, and the failed one is redacted. */
    @Test
    void aMessageTheBridgeWasntReadyForGoesAgainAndTheFailedOneIsRedacted() throws Exception {
        MatrixChatService svc = retryingChat();
        svc.sendText("!c:example.org", "hola", null).get();
        puts.clear();
        heard(svc, "$s1", "FAIL_PERMANENT", "user is not logged in and portal doesn't have webhook");
        assertEquals(2, puts.size(), puts.toString());
        assertTrue(puts.get(0).contains("/send/m.room.message/"), "sent again: " + puts);
        assertTrue(puts.get(1).contains("/redact/") && puts.get(1).contains("s1"), "the failed one redacted: " + puts);
        puts.clear();
        svc.sender().sendAgainWhenReady("$unknown", SendFailure.NOT_READY).get();
        assertTrue(puts.isEmpty(), "only what was sent from here");
    }

    /** A lost connection: the message waits as sending, and goes again once; the bridge's raw text never shows. */
    @Test
    void aTextTheNetworkWasntThereForWaitsThenGoesAgain() throws Exception {
        MatrixChatService svc = chatOn("discord");
        svc.sendText("!c:example.org", "hola", null).get();
        svc.sender().again().ready(chat -> false); // the bridge still reconnecting
        SyncProcessor.Result r = heard(svc, "$s1", "FAIL_RETRIABLE", "read tcp: connection reset by peer");
        app.unichat.model.Message m = Present.of(mine(svc, "$s1"));
        assertEquals(app.unichat.model.MessageStatus.SENDING, m.status(), "waiting for the connection, not failed");
        assertEquals("Esperando conexión…", m.sendNote());
        assertEquals(java.util.Set.of("$s1"), r.sendAgain.keySet());
    }

    /**
     * A file from the box keeps its retry (it had the "not logged in" one); one from the upload queue doesn't, as the
     * queue sends it again itself: the two would send it twice. Each is decided as it's sent, never taken back after.
     */
    @Test
    void aFileFromTheBoxGoesAgainAndOneFromTheQueueIsTheQueues(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        MatrixChatService svc = chatOn("discord");
        java.nio.file.Path file = java.nio.file.Files.writeString(dir.resolve("a.txt"), "x");
        svc.core().statuses.heard("$s1", "SUCCESS"); // the fake server's every event is $s1: its wait ends at once
        svc.sendFile("!c:example.org", file, null, app.unichat.service.SendAs.DOCUMENT, p -> { }).get();
        assertTrue(svc.sender().again().goesAgain("$s1", SendFailure.NOT_READY), "from the box");
        svc.sender().again().cancel("$s1");
        svc.sendQueuedFile("!c:example.org", file, null, app.unichat.service.SendAs.DOCUMENT, p -> { }).get();
        assertFalse(svc.sender().again().goesAgain("$s1", SendFailure.NOT_READY), "the queue's");
    }

    /** Deleted while it waited to go again: it never goes. */
    @Test
    void aMessageDeletedWhileItWaitsNeverGoes() throws Exception {
        MatrixChatService svc = retryingChat();
        svc.sendText("!c:example.org", "hola", null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", "read tcp: connection reset by peer");
        svc.deleteMessage("!c:example.org", "$s1").get();
        puts.clear();
        svc.sender().again().ready(chat -> true);
        svc.sender().again().bridgesChanged();
        assertTrue(puts.isEmpty(), "nothing sent: " + puts);
    }

    /** Edited while it waited: what goes is the edited text, and no edit of a message the network never had. */
    @Test
    void aMessageEditedWhileItWaitsGoesAsEdited() throws Exception {
        MatrixChatService svc = retryingChat();
        svc.sendText("!c:example.org", "hola", null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", "read tcp: connection reset by peer");
        puts.clear();
        svc.editMessage("!c:example.org", "$s1", "hola, *qué tal*").get();
        assertTrue(puts.isEmpty(), "no m.replace: " + puts);
        svc.sender().again().ready(chat -> true);
        svc.sender().again().bridgesChanged();
        JsonNode sent = MatrixClient.JSON.readTree(sentBodies.getLast());
        assertEquals("hola, *qué tal*", sent.path("body").asText());
        assertTrue(sent.path("formatted_body").asText().contains("<strong>"), sent.toString());
    }

    /** Its success heard while it waited (the bridge's own retry went): it never goes. */
    @Test
    void aSuccessHeardWhileItWaitsTakesTheResendBack() throws Exception {
        MatrixChatService svc = retryingChat();
        svc.sendText("!c:example.org", "hola", null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", "read tcp: connection reset by peer");
        heard(svc, "$s1", "SUCCESS", "");
        puts.clear();
        svc.sender().again().ready(chat -> true);
        svc.sender().again().bridgesChanged();
        assertTrue(puts.isEmpty(), "nothing sent: " + puts);
        assertEquals(app.unichat.model.MessageStatus.SENT, Present.of(mine(svc, "$s1")).status());
    }

    /** Given up (an hour, or the account logged out), it shows failed with why in the person's words. */
    @Test
    void oneGivenUpShowsFailedSayingWhy() throws Exception {
        MatrixChatService svc = retryingChat();
        svc.sendText("!c:example.org", "hola", null).get();
        svc.sender().again().loggedOut(chat -> true);
        heard(svc, "$s1", "FAIL_RETRIABLE", "read tcp: connection reset by peer");
        app.unichat.model.Message m = Present.of(mine(svc, "$s1"));
        assertEquals(app.unichat.model.MessageStatus.FAILED, m.status());
        assertEquals("No se pudo enviar: vuelve a iniciar sesión en Discord", m.sendNote());
    }

    /** Sent again, the old one leaves the chat even if our server didn't take its redaction: it isn't still going. */
    @Test
    void aFailedRedactionStillTakesTheOldOneOutOfTheChat() throws Exception {
        MatrixChatService svc = retryingChat();
        svc.sendText("!c:example.org", "hola", null).get();
        failRedactions = true;
        heard(svc, "$s1", "FAIL_RETRIABLE", "read tcp: connection reset by peer");
        assertTrue(puts.stream().anyMatch(p -> p.contains("/redact/")), puts.toString());
        assertNull(mine(svc, "$s1"), "not left showing as sending");
    }

    @Test
    void inReplyModeTheStickerAnswers() throws Exception {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        svc.sendSticker("!c:example.org", new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/abc", "image/webp", 512, 512, null), "$original")
                .get();
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("$original", sent.path("m.relates_to").path("m.in_reply_to").path("event_id").asText());
    }

    /**
     * "Imagen en movimiento" in the attach menu: the chosen file (a video, a GIF, a Lottie sticker) goes as an animated
     * WebP picture (m.image), which Discord and WhatsApp play by themselves, named as the file was.
     */
    @Test
    void aFileSentAsAMovingPictureGoesAsAnAnimatedWebpPicture(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(app.unichat.video.LottieStickersTest.tool() != null, "no lottieconverter");
        org.junit.jupiter.api.Assumptions.assumeTrue(app.unichat.video.AnimatedWebp.img2webp() != null, "no img2webp");
        java.nio.file.Path tgs = app.unichat.video.LottieStickersTest.tgs(dir, app.unichat.video.LottieStickersTest.json());
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        svc.sendFile("!c:example.org", tgs, null, app.unichat.service.SendAs.MOVING, p -> { }).get();
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("m.image", sent.path("msgtype").asText());
        assertEquals("image/webp", sent.path("info").path("mimetype").asText());
        assertEquals("image/webp", uploadedType);
        assertEquals("sticker.webp", sent.path("body").asText(), "named as the file was");
        assertTrue(sent.path("info").path("w").asInt() > 0, "its size, for the chat to make room");
    }

    /**
     * A favourite from Discord (or a provider's GIF) that is a WebM, sent to Telegram from the GIF tab: its bridge
     * answered "unsupported media type (video/webm in fi.mau.gif)", as WhatsApp's would (both take only video/mp4 so).
     */
    @Test
    void aWebmGifGoesToTelegramAndWhatsappAsASilentMp4MarkedAsAGif(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path ffmpeg = Present.orSkip(app.unichat.video.Ffmpeg.find(), "no ffmpeg");
        java.nio.file.Path webm = webmWithSound(ffmpeg, dir.resolve("gif.webm"));
        for (String network : java.util.List.of("telegram", "whatsapp")) {
            uploaded.set(null);
            chatOn(network).sendGif("!c:example.org", webm, "video/webm", 64, 48, null).get();
            assertEquals("video/mp4", uploadedType, network);
            java.nio.file.Path sentFile = dir.resolve(network + ".mp4");
            java.nio.file.Files.write(sentFile, Present.of(uploaded.get()));
            assertTrue(app.unichat.support.ImageHeaders.isMp4(sentFile), "what goes up really is an MP4: " + network);
            assertFalse(ffmpegSays(ffmpeg, sentFile).contains("Audio:"), "silent, as Telegram's GIFs are");
            JsonNode sent = MatrixClient.JSON.readTree(body);
            assertEquals("m.video", sent.path("msgtype").asText());
            assertEquals("video/mp4", sent.path("info").path("mimetype").asText());
            assertTrue(sent.path("info").path("fi.mau.gif").asBoolean(), "still a GIF");
            assertEquals("filename=gif.mp4", uploadedQuery, "a name the friend can read, not the cache's converted-<hash>");
            assertEquals("gif.mp4", sent.path("filename").asText());
            assertEquals("gif.mp4", sent.path("body").asText());
        }
    }

    /** Labels lie: a stranger's WebM that says video/mp4, forwarded to Telegram, is still made the MP4 it says it is. */
    @Test
    void aForwardedGifLabelledMp4ThatIsReallyAWebmIsMadeAnMp4(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path ffmpeg = Present.orSkip(app.unichat.video.Ffmpeg.find(), "no ffmpeg");
        served = webmWithSound(ffmpeg, dir.resolve("gif.webm"));
        app.unichat.model.Message m = webmGif("gif.mp4", "video/mp4", "labelled-mp4");
        chatOn("telegram").forward("!c:example.org", m, true).get();
        assertEquals("video/mp4", uploadedType, "it went up converted, not at its own address");
        java.nio.file.Path sentFile = dir.resolve("sent.mp4");
        java.nio.file.Files.write(sentFile, Present.of(uploaded.get()));
        assertTrue(app.unichat.support.ImageHeaders.isMp4(sentFile));
        assertEquals("mxc://s/converted", MatrixClient.JSON.readTree(body).path("url").asText());
    }

    /** A forward that can't be made an MP4 fails saying why, which the forward bar shows ({@code service/Forwarding.Job.refused}). */
    @Test
    void aForwardedWebmGifThatCantBeMadeAnMp4FailsSayingWhy(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        served = java.nio.file.Files.write(dir.resolve("gif.webm"), new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 1, 2, 3});
        String before = System.getProperty("unichat.ffmpeg");
        System.setProperty("unichat.ffmpeg", dir.resolve("no-ffmpeg").toString());
        app.unichat.video.Ffmpeg.setAutoInstall(false);
        try {
            ExecutionException e = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                    () -> chatOn("telegram").forward("!c:example.org", webmGif("gif.webm", "video/webm", "unreadable-webm"), true).get());
            assertEquals(app.unichat.support.I18n.t("gif.cantMakeMp4", "Telegram"),
                    Present.of(app.unichat.service.CantSend.behind(e)).getMessage());
        } finally {
            if (before == null) System.clearProperty("unichat.ffmpeg");
            else System.setProperty("unichat.ffmpeg", before);
            app.unichat.video.Ffmpeg.setAutoInstall(true);
        }
        assertNull(uploadedType, "nothing went up");
        assertTrue(puts.isEmpty(), "nothing was sent: " + puts);
    }

    /** A stranger's GIF video named {@code name} and labelled {@code mime}, at the address the fake serves. */
    private static app.unichat.model.Message webmGif(String name, String mime, String id) throws JsonProcessingException {
        app.unichat.model.Message m = new app.unichat.model.Message("$w", "!x:example.org", "@someone:example.org", "Ana", false, java.time.Instant.EPOCH);
        m.setType(app.unichat.model.MessageType.VIDEO);
        m.setFileName(name);
        m.setMediaUrl("mxc://s/" + id); // one cached file per test
        m.setMimeType(mime);
        m.setSize(64, 48);
        m.setMediaInfo(MatrixClient.JSON.readTree("{\"mimetype\":\"" + mime + "\",\"fi.mau.gif\":true}"));
        return m;
    }

    @Test
    void aGifThatIsAlreadyAnMp4GoesToTelegramUntouched(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path mp4 = java.nio.file.Files.write(dir.resolve("gif.webm"), // its name and label say WebM; its bytes don't
                new byte[]{0, 0, 0, 24, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 2, 0, 'i', 's', 'o', 'm', 'm', 'p', '4', '1'});
        chatOn("telegram").sendGif("!c:example.org", mp4, "video/webm", 64, 48, null).get();
        assertEquals("video/mp4", uploadedType);
        assertTrue(java.util.Arrays.equals(java.nio.file.Files.readAllBytes(mp4), uploaded.get()), "the file itself, no ffmpeg");
        assertTrue(MatrixClient.JSON.readTree(body).path("info").path("fi.mau.gif").asBoolean());
    }

    /** Without ffmpeg nothing the bridge would refuse goes: the send fails saying why (an animated WebP isn't a GIF there). */
    @Test
    void aWebmGifThatCantBeMadeAnMp4IsNotSentAndSaysWhy(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path webm = java.nio.file.Files.write(dir.resolve("gif.webm"), new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 1, 2, 3});
        String before = System.getProperty("unichat.ffmpeg");
        System.setProperty("unichat.ffmpeg", dir.resolve("no-ffmpeg").toString());
        app.unichat.video.Ffmpeg.setAutoInstall(false);
        try {
            ExecutionException e = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                    () -> chatOn("telegram").sendGif("!c:example.org", webm, "video/webm", 64, 48, null).get());
            app.unichat.service.CantSend cant = Present.of(app.unichat.service.CantSend.behind(e));
            assertTrue(Present.of(cant.getMessage()).contains("Telegram"), cant.getMessage());
        } finally {
            if (before == null) System.clearProperty("unichat.ffmpeg");
            else System.setProperty("unichat.ffmpeg", before);
            app.unichat.video.Ffmpeg.setAutoInstall(true);
        }
        assertNull(uploadedType, "nothing went up");
        assertTrue(puts.isEmpty(), "nothing was sent: " + puts);
    }

    /** ffmpeg there but failing (a file that only begins like a WebM): the same, nothing sent. */
    @Test
    void aWebmGifFfmpegCantReadIsNotSentEither(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        Present.orSkip(app.unichat.video.Ffmpeg.find(), "no ffmpeg");
        java.nio.file.Path webm = java.nio.file.Files.write(dir.resolve("gif.webm"), new byte[]{0x1A, 0x45, (byte) 0xDF, (byte) 0xA3, 1, 2, 3});
        ExecutionException e = org.junit.jupiter.api.Assertions.assertThrows(ExecutionException.class,
                () -> chatOn("whatsapp").sendGif("!c:example.org", webm, "video/webm", 64, 48, null).get());
        assertTrue(Present.of(Present.of(app.unichat.service.CantSend.behind(e)).getMessage()).contains("WhatsApp"));
        assertNull(uploadedType, "nothing went up");
        assertTrue(puts.isEmpty(), "nothing was sent: " + puts);
    }

    /** A stranger's GIF video that is a WebM, forwarded to Telegram, goes as the MP4 its bridge takes as a GIF. */
    @Test
    void aForwardedWebmGifGoesToTelegramAsAnMp4(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path ffmpeg = Present.orSkip(app.unichat.video.Ffmpeg.find(), "no ffmpeg");
        served = webmWithSound(ffmpeg, dir.resolve("gif.webm"));
        chatOn("telegram").forward("!c:example.org", webmGif("gif.webm", "video/webm", "real-webm"), true).get();
        assertEquals("video/mp4", uploadedType);
        java.nio.file.Path sentFile = dir.resolve("sent.mp4");
        java.nio.file.Files.write(sentFile, Present.of(uploaded.get()));
        assertTrue(app.unichat.support.ImageHeaders.isMp4(sentFile));
        JsonNode sent = MatrixClient.JSON.readTree(body);
        assertEquals("m.video", sent.path("msgtype").asText());
        assertEquals("video/mp4", sent.path("info").path("mimetype").asText());
        assertEquals("gif.mp4", sent.path("filename").asText());
        assertEquals("mxc://s/converted", sent.path("url").asText());
        assertTrue(sent.path("info").path("fi.mau.gif").asBoolean());
    }

    /** A 1 s VP9 WebM with an Opus track, skipping the test where this ffmpeg can't make one. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own ffmpeg with its own fixed arguments; nothing from outside")
    private static java.nio.file.Path webmWithSound(java.nio.file.Path ffmpeg, java.nio.file.Path out) throws java.io.IOException, InterruptedException {
        Process p = new ProcessBuilder(ffmpeg.toString(), "-y", "-loglevel", "error", "-f", "lavfi", "-i", "testsrc=s=64x48:d=1:r=10",
                "-f", "lavfi", "-i", "sine=d=1", "-c:v", "libvpx-vp9", "-c:a", "libopus", "-shortest", out.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        org.junit.jupiter.api.Assumptions.assumeTrue(p.waitFor() == 0, "this ffmpeg can't make a WebM");
        return out;
    }

    /** What ffmpeg says of {@code file} (its streams). */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own ffmpeg on its own file")
    private static String ffmpegSays(java.nio.file.Path ffmpeg, java.nio.file.Path file) throws java.io.IOException, InterruptedException {
        return app.unichat.support.Processes.capture(new ProcessBuilder(ffmpeg.toString(), "-hide_banner", "-nostdin", "-i", file.toString())
                .redirectErrorStream(true), Long.MAX_VALUE).out();
    }
}
