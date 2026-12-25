package app.unichat.support;

import java.nio.file.Path;

/** Where files a window on another computer hands the core are kept: the core deletes what it reads from there. */
public final class UploadFolder {
    private UploadFolder() {}

    /** The uploads' folder, under the data folder's cache. */
    public static Path path() {
        return DataDir.of().resolve("cache").resolve("uploads");
    }

    /**
     * Deletes {@code file} if it is one of them (and its own folder, once empty); a file of the person's own is never
     * touched. Uploads hold what's private (a cookies.txt): one nobody reads goes at once, not a day later.
     */
    public static void discard(Path file) {
        if (!holds(file)) return;
        try {
            java.nio.file.Files.deleteIfExists(file);
            Path folder = file.getParent();
            if (folder != null && holds(folder) && !folder.toRealPath().equals(path().toRealPath())) {
                try (var left = java.nio.file.Files.list(folder)) {
                    if (left.findAny().isEmpty()) java.nio.file.Files.deleteIfExists(folder);
                }
            }
        } catch (java.io.IOException e) {
            // the uploads' own tidying takes it within a day
        }
    }

    /** Whether {@code file} is one of them: its real place under the uploads' folder (a link elsewhere isn't). */
    public static boolean holds(Path file) {
        try {
            return file.toRealPath().startsWith(path().toRealPath());
        } catch (java.io.IOException gone) {
            return false; // not there (or the folder isn't): nothing of ours to delete
        }
    }
}
