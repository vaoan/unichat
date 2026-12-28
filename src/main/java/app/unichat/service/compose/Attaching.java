package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.service.ChatService;
import app.unichat.service.FileSendings;
import app.unichat.service.SendAs;
import app.unichat.service.UploadQueue;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The ways to attach, as WhatsApp and Telegram offer them: a file as it is, photos and videos (pictures made into photos
 * the network shows as such, several at once), a document (the original, never a photo), a moving picture (a video or
 * GIF as an animated WebP that plays by itself), many files or many photos one by one, and a photo protected against AI.
 * What pasting sends, and where a pasted picture is kept.
 */
final class Attaching {
    static final String FILE = "file";
    static final String PROTECTED = "protected";
    static final String FILES = "files";
    static final String IMAGE = "image";
    static final String TEXT = "text";
    static final List<String> PHOTOS = List.of("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "mp4", "mov", "m4v", "webm", "mkv");
    static final List<String> MOVING = List.of("mp4", "mov", "m4v", "webm", "mkv", "gif", "webp", "tgs", "json");

    /** One way: its id, label, icon, chooser's title, whether it takes photos only, moving pictures only, a batch, and how they go. */
    private enum Way {
        AS_FILE(FILE, "composer.attach.file", "attach", "composer.attach", Kind.ANY, false, SendAs.AS_IS),
        PHOTO("photo", "composer.attach.photo", "image", "composer.attach.photo", Kind.PHOTOS, false, SendAs.PHOTO),
        DOCUMENT("document", "composer.attach.document", "file", "composer.attach", Kind.ANY, false, SendAs.DOCUMENT),
        MOVING_PICTURE("moving", "composer.attach.moving", "replay", "composer.attach.moving", Kind.MOVING, false, SendAs.MOVING),
        BATCH("batch", "composer.attach.batch", "upload", "composer.attach.batch", Kind.ANY, true, SendAs.AS_IS),
        PHOTO_BATCH("photoBatch", "composer.attach.photoBatch", "camera", "composer.attach.photoBatch", Kind.PHOTOS, true, SendAs.PHOTO),
        PROTECT(PROTECTED, "composer.attach.protected", "shield", "cloak.choose", Kind.PHOTOS, false, SendAs.AS_IS);

        final String id;
        final String label;
        final String icon;
        final String title;
        final Kind kind;
        final boolean batch;
        final SendAs as;

        Way(String id, String label, String icon, String title, Kind kind, boolean batch, SendAs as) {
            this.id = id;
            this.label = label;
            this.icon = icon;
            this.title = title;
            this.kind = kind;
            this.batch = batch;
            this.as = as;
        }
    }

    /** Which files a way's chooser shows. */
    private enum Kind { ANY, PHOTOS, MOVING }

    private Attaching() {}

    /** The ways, in the clip's menu order. */
    static List<MessageBox.Way> ways() {
        List<MessageBox.Way> out = new ArrayList<>();
        for (Way w : Way.values()) {
            String filter = w.kind == Kind.PHOTOS ? I18n.t("composer.attach.photos")
                    : w.kind == Kind.MOVING ? I18n.t("composer.attach.movingFiles") : "";
            List<String> ext = w.kind == Kind.PHOTOS ? PHOTOS : w.kind == Kind.MOVING ? MOVING : List.of();
            out.add(new MessageBox.Way(w.id, I18n.t(w.label), w.icon, I18n.t(w.title), filter, ext,
                    w.batch || (w.kind == Kind.PHOTOS && w != Way.PROTECT), w == Way.PROTECT));
        }
        return List.copyOf(out);
    }

    private static @Nullable Way way(String id) {
        for (Way w : Way.values()) if (w.id.equals(id)) return w;
        return null;
    }

    /**
     * Sends {@code files} to {@code chatId} as way {@code wayId} says, in the chat's turn ({@code inTurn}); one alone goes
     * at once (unless the way is a batch), several through the session's uploads, the first answering {@code reply}.
     * Refused for an unknown way or the protected photo (its sheet sends it).
     */
    static CompletableFuture<Void> send(ChatService svc, Sending sending, String chatId, String wayId, List<Path> files,
                                        @Nullable String reply, Consumer<Throwable> failed) {
        Way w = way(wayId);
        if (w == null || w == Way.PROTECT) return CompletableFuture.failedFuture(new IllegalArgumentException("no way to attach: " + wayId));
        if (files.isEmpty()) return CompletableFuture.completedFuture(null);
        List<Path> chosen = List.copyOf(files);
        CompletableFuture<Void> done = new CompletableFuture<>();
        // In its turn: behind texts still being corrected before they go, so a caption sent first arrives first.
        sending.inTurn(chatId, () -> {
            if (chosen.size() == 1 && !w.batch) {
                var _ = svc.sendFile(chatId, chosen.getFirst(), reply, w.as, p -> { }).whenComplete((v, err) -> {
                    if (err != null) failed.accept(err);
                    done.complete(null);
                });
                return;
            }
            List<UploadQueue.Upload> uploads = new ArrayList<>();
            for (Path f : chosen) uploads.add(new UploadQueue.Upload(chatId, f, uploads.isEmpty() ? reply : null, w.as));
            FileSendings.of(svc).addAll(uploads); // the core's queue, which the task bars show
            done.complete(null);
        });
        return done;
    }

    /** What pasting does with what was copied ({@link MessageBox#paste}). */
    static String paste(boolean files, boolean text, boolean image) {
        if (files) return FILES;
        return image && !text ? IMAGE : TEXT;
    }

    /** Where a picture pasted now is kept: with the photos made for sending, deleted after a day. */
    static Path pasted(byte[] png) throws IOException {
        Path dir = Core.preferences().dir().resolve("cache").resolve("sending").resolve("pasted-" + System.currentTimeMillis());
        Files.createDirectories(dir);
        Path file = dir.resolve("image-" + LocalDateTime.now(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT)) + ".png");
        Files.write(file, png);
        return file;
    }

    /** The way a pasted picture goes. */
    static String photo() { return Way.PHOTO.id; }
}
