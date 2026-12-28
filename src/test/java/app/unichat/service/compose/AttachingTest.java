package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.api.ProtectionLevel;
import app.unichat.model.Message;
import app.unichat.model.RoomFeatures;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.SendAs;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.DoubleConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Attaching, pasting and formatting as the core decides them for a window's box. */
class AttachingTest {
    /** The demo, telling what was sent as a file and what went to the uploads. */
    static final class FileSent extends ScriptedChatService {
        final List<String> files = new CopyOnWriteArrayList<>();

        @Override public CompletableFuture<Void> sendFile(String chatId, Path file, @Nullable String replyToId, SendAs as,
                                                          DoubleConsumer progress) {
            files.add(chatId + ":" + file.getFileName() + ":" + as + (replyToId == null ? "" : "↩" + replyToId));
            return CompletableFuture.completedFuture(null);
        }
    }

    @TempDir Path dir;
    private final FileSent svc = new FileSent();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), later, Clock.systemUTC(), Runnable::run);
    private final MessageBox box = views.composing().box("w");
    private String chat;

    @BeforeEach
    void setUp() {
        chat = svc.chats().get(0).id();
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void theClipOffersTheWaysInWhatsAppsOrder() {
        List<MessageBox.Way> ways = box.view(chat).attach();
        assertEquals(List.of("file", "photo", "document", "moving", "batch", "photoBatch", "protected"),
                ways.stream().map(MessageBox.Way::id).toList());
        MessageBox.Way photo = ways.get(1);
        assertEquals(I18n.t("composer.attach.photo"), photo.label());
        assertTrue(photo.many() && photo.extensions().contains("heic"), "several photos, pictures and videos only");
        assertTrue(ways.getFirst().extensions().isEmpty() && !ways.getFirst().many(), "a file: any one");
        assertTrue(ways.get(3).extensions().contains("tgs"), "a moving picture takes animated stickers");
        assertEquals(List.of("protected"), ways.stream().filter(MessageBox.Way::sheet).map(MessageBox.Way::id).toList(),
                "only the protected photo opens its sheet: the core says so, the window never reads the id");
        assertTrue(box.view(null).attach().isEmpty(), "no chat, nothing to attach to");
    }

    @Test
    void oneFileGoesAtOnceAnsweringTheReplyAndManyThroughTheUploads() throws Exception {
        Message theirs = svc.messages(chat).stream().filter(m -> !m.outgoing()).findFirst().orElseThrow();
        box.reply(chat, theirs.id());
        box.attach(chat, "photo", List.of(dir.resolve("a.jpg"))).get();
        assertEquals(List.of(chat + ":a.jpg:PHOTO↩" + theirs.id()), svc.files);
        assertEquals(MessageBox.Mode.NONE, box.view(chat).mode(), "the box leaves its reply, as a sent text does");
        svc.files.clear();
        List<app.unichat.service.UploadQueue.Upload> queued = new CopyOnWriteArrayList<>();
        var was = app.unichat.service.FileSendings.current();
        app.unichat.service.FileSendings.use(s -> new app.unichat.service.FileSending() {
            @Override public void addAll(List<app.unichat.service.UploadQueue.Upload> uploads) { queued.addAll(uploads); }

            @Override public CompletableFuture<Void> protectAndSend(String c, Path p,
                                                                                          ProtectionLevel l) {
                return CompletableFuture.completedFuture(null);
            }
        });
        try {
            box.attach(chat, "batch", List.of(dir.resolve("b.pdf"))).get();
            assertTrue(svc.files.isEmpty(), "a batch's file goes through the uploads, even alone");
            assertEquals(List.of(dir.resolve("b.pdf")), queued.stream().map(app.unichat.service.UploadQueue.Upload::file).toList());
            queued.clear();
            box.attach(chat, "file", List.of(dir.resolve("c.pdf"), dir.resolve("d.pdf"))).get();
            assertEquals(2, queued.size(), "many go through the uploads");
            assertTrue(svc.files.isEmpty());
        } finally {
            app.unichat.service.FileSendings.use(was);
        }
    }

    @Test
    void aFileWaitsForTheTextsBeingCorrectedBeforeIt() throws Exception {
        views.composing().correctNever();
        views.composing().queue(chat, "el pie de foto");
        var going = box.attach(chat, "file", List.of(dir.resolve("a.jpg")));
        assertTrue(svc.files.isEmpty(), "in its turn, behind the caption");
        app.unichat.api.Writing writing = views.composing().writing("w");
        writing.sendQueuedNow(chat, writing.view(chat).queued().getFirst().n());
        going.get();
        assertEquals(List.of(chat + ":a.jpg:AS_IS"), svc.files);
    }

    @Test
    void anUnknownWayIsRefused() {
        assertTrue(box.attach(chat, "../../x", List.of(dir.resolve("a"))).isCompletedExceptionally());
        assertTrue(box.attach(chat, "protected", List.of(dir.resolve("a"))).isCompletedExceptionally(), "its sheet sends it");
        assertTrue(svc.files.isEmpty());
    }

    @Test
    void pastedFilesWinThenTextOverAPicture() {
        assertEquals("files", box.paste(true, true, true), "a file manager copies names and an icon too");
        assertEquals("text", box.paste(false, true, true), "an office program copies a picture of the text");
        assertEquals("image", box.paste(false, false, true));
        assertEquals("text", box.paste(false, false, false));
    }

    @Test
    void aPastedPictureIsKeptAndGoesAsAPhoto() throws Exception {
        box.pasteImage(chat, new byte[] {1, 2, 3}).get();
        assertEquals(1, svc.files.size());
        assertTrue(svc.files.getFirst().matches(java.util.regex.Pattern.quote(chat) + ":image-\\d{8}-\\d{6}\\.png:PHOTO"), svc.files.toString());
        Path sending = Core.preferences().dir().resolve("cache").resolve("sending");
        try (var found = Files.walk(sending)) {
            List<Path> kept = found.filter(f -> app.unichat.support.PathParts.name(f).startsWith("image-")).toList();
            assertTrue(!kept.isEmpty() && kept.stream().allMatch(f -> f.startsWith(sending)), "kept with what's made for sending");
            for (Path f : kept) Files.deleteIfExists(f);
        }
    }

    @Test
    void theFormatsAreTheNetworksAndTheirKeysAlwaysTheBoxs() throws Exception {
        app.unichat.Present.of(svc.chat(chat)).setFeatures(RoomFeatures.parse(new ObjectMapper().readTree("{\"formatting\":{\"bold\":2}}")));
        MessageBox.BoxView v = box.view(chat);
        assertEquals(List.of(new MessageBox.Format("BOLD", I18n.t("composer.format.bold"), "Shortcut+B")), v.formats());
        assertEquals(app.unichat.api.KeyAction.UNDERLINE, Core.keys().action("Shortcut+U", app.unichat.api.KeyState.of(
                app.unichat.api.KeyState.Zone.COMPOSER, app.unichat.api.KeyState.Flag.CHAT_OPEN)), "taken even where not shown");
        assertEquals(new MessageBox.FormatEdit("*hola* mundo", 1, 5), box.format(chat, "BOLD", "hola mundo", 0, 4));
        assertEquals(new MessageBox.FormatEdit("hola mundo", 0, 4), box.format(chat, "UNDERLINE", "hola mundo", 0, 4),
                "a format the chat doesn't show changes nothing");
        assertEquals(new MessageBox.FormatEdit("hola**", 5, 5), box.format(chat, "BOLD", "hola", 9, 20),
                "a selection past the end is cut to the end, where the marks go");
    }

    @Test
    void theProtectedPhotosSheetSaysWhenItCantAndKeepsTheLevel() throws Exception {
        Core.use(new Protection(false, false));
        assertEquals(I18n.t("cloak.unsupported"), box.protectSheet().refusal());
        Core.use(new Protection(true, true));
        assertEquals(I18n.t("cloak.busy"), box.protectSheet().refusal());
        Core.use(new Protection(true, false));
        Core.preferences().set(Protecting.LEVEL_KEY, "MEDIUM");
        MessageBox.ProtectSheet sheet = box.protectSheet();
        assertEquals("", sheet.refusal());
        assertEquals(List.of("LIGHT", "MEDIUM", "STRONG"), sheet.levels().stream().map(MessageBox.Level::id).toList());
        assertEquals("MEDIUM", sheet.chosen(), "medium to begin with");
        List<String> said = new CopyOnWriteArrayList<>();
        views.bars("w").onToast(t -> said.add(t.text()));
        box.protect(chat, "NONE", dir.resolve("a.png")).get();
        assertEquals(1, said.size(), "a level there isn't is refused, said: " + said);
        assertEquals("MEDIUM", box.protectSheet().chosen(), "and isn't remembered");
        Core.use(app.unichat.api.ImageProtection.NONE);
    }

    /** An image protection that can or can't install, idle or busy. */
    private record Protection(boolean can, boolean busy) implements app.unichat.api.ImageProtection {
        @Override public app.unichat.api.Protection status() {
            return busy ? new app.unichat.api.Protection(app.unichat.api.Protection.Phase.PROTECTING, "a.png", ProtectionLevel.LIGHT,
                    null, 0.5, 1, null) : app.unichat.api.Protection.IDLE;
        }
        @Override public void addListener(Runnable l) { /* never changes */ }
        @Override public void removeListener(Runnable l) { /* never changes */ }
        @Override public CompletableFuture<@Nullable Path> start(Path in, Path out, ProtectionLevel level) {
            return CompletableFuture.completedFuture(null);
        }
        @Override public void cancel() { /* nothing */ }
        @Override public void dismiss() { /* nothing */ }
        @Override public boolean canInstall() { return can; }
        @Override public boolean installed() { return true; }
        @Override public long downloadMb() { return 0; }
    }
}
