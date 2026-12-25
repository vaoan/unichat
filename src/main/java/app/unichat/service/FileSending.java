package app.unichat.service;

import java.util.List;

/**
 * Where a window's files to send go: the session's upload queue in the core ({@link UploadQueue}), reached through the
 * wire by a window in another process, so the task bars every window draws show them going ({@link FileSendings}).
 */
@FunctionalInterface
public interface FileSending {
    /** Adds {@code uploads} to the session's batch; the first starts at once if nothing is going up. */
    void addAll(List<UploadQueue.Upload> uploads);
}
