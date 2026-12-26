package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.ImageProtection;
import app.unichat.api.ProtectionLevel;
import app.unichat.support.I18n;
import app.unichat.support.PathParts;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The core's own {@link FileSending}: {@code svc}'s queue as it is when the files come, and pictures it protects first. */
final class QueueSending implements FileSending {
    private final ChatMessaging svc;

    QueueSending(ChatMessaging svc) { this.svc = svc; }

    @Override
    public void addAll(List<UploadQueue.Upload> uploads) {
        UploadQueue.of(svc).addAll(uploads);
    }

    @Override
    public CompletableFuture<Void> protectAndSend(String chatId, Path picture, ProtectionLevel level) {
        ImageProtection protection = Core.protection();
        if (protection.status().busy()) return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("cloak.busy")));
        CompletableFuture<@Nullable Path> started = protection.start(picture, protectedCopy(picture), level);
        if (started.isCompletedExceptionally()) return started.thenAccept(p -> { }); // another started first: its refusal is said
        var _ = started.thenAccept(done -> { // null: cancelled or failed, the bar says so
            if (done != null) addAll(List.of(new UploadQueue.Upload(chatId, done, null, SendAs.DOCUMENT)));
        });
        return CompletableFuture.completedFuture(null);
    }

    /** With the photos made for sending (deleted after a day), under the picture's own name as a PNG. */
    static Path protectedCopy(Path in) {
        String name = PathParts.name(in);
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        return Core.preferences().dir().resolve("cache").resolve("sending").resolve("protected-" + System.currentTimeMillis())
                .resolve(base + ".png");
    }
}
