package app.unichat.service;

import app.unichat.model.MediaLibrary;
import app.unichat.model.VoiceNote;
import org.jspecify.annotations.Nullable;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Sending and changing messages; a null {@code replyToId} replies to nothing. */
public interface ChatMessaging {
    CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId);
    default CompletableFuture<Void> sendFile(String chatId, Path file, @Nullable String replyToId) {
        return sendFile(chatId, file, replyToId, SendAs.AS_IS, p -> { });
    }
    /**
     * {@code as}: as it is, as a photo or as a document ({@link SendAs}); {@code progress} gets how much of it went up,
     * 0 to 1, on any thread.
     */
    CompletableFuture<Void> sendFile(String chatId, Path file, @Nullable String replyToId, SendAs as,
                                     java.util.function.DoubleConsumer progress);
    /**
     * As {@link #sendFile(String, Path, String, SendAs, java.util.function.DoubleConsumer)}, for a sender that sends it
     * again itself when the network doesn't take it ({@link UploadQueue}): the service doesn't, or it would go twice.
     */
    default CompletableFuture<Void> sendQueuedFile(String chatId, Path file, @Nullable String replyToId, SendAs as,
                                                   java.util.function.DoubleConsumer progress) {
        return sendFile(chatId, file, replyToId, as, progress);
    }
    CompletableFuture<Void> editMessage(String chatId, String messageId, String newText);
    CompletableFuture<Void> deleteMessage(String chatId, String messageId);
    /** Adds the reaction if the user has not reacted with this emoji, otherwise removes it. */
    CompletableFuture<Void> toggleReaction(String chatId, String messageId, String emoji);
    void sendTyping(String chatId, boolean typing);
    /** Sends a favourite/recent sticker; {@code item.info()} lets the bridge resend the native sticker. */
    CompletableFuture<Void> sendSticker(String chatId, MediaLibrary.Item item, @Nullable String replyToId);
    /**
     * A copy of {@code message} sent as one's own to {@code chatId}, of any network ({@link Forwarding}); {@code gifs}: a
     * GIF that came as a video goes as a real GIF where a video wouldn't play by itself.
     */
    CompletableFuture<Void> forward(String chatId, app.unichat.model.Message message, boolean gifs);
    /** A recorded voice note; a network without them gets it as an audio file. */
    CompletableFuture<Void> sendVoice(String chatId, VoiceNote note, @Nullable String replyToId);

    /** Sends a GIF (mp4 or gif file) from the GIF tab. */
    default CompletableFuture<Void> sendGif(String chatId, Path file, String mime, int width, int height, @Nullable String replyToId) {
        return sendFile(chatId, file, replyToId);
    }
}
