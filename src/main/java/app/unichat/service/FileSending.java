package app.unichat.service;

import app.unichat.api.ProtectionLevel;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Where a window's files to send go: the session's upload queue in the core ({@link UploadQueue}), reached through the
 * wire by a window in another process, so the task bars every window draws show them going ({@link FileSendings}).
 */
public interface FileSending {
    /** Adds {@code uploads} to the session's batch; the first starts at once if nothing is going up. */
    void addAll(List<UploadQueue.Upload> uploads);

    /**
     * Protects {@code picture} against AI at {@code level} in the core, then sends it to {@code chatId} as a file through
     * the session's batch (the protection's bar says how it goes, and why it didn't); refused while another is protected.
     */
    CompletableFuture<Void> protectAndSend(String chatId, Path picture, ProtectionLevel level);
}
