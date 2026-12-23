package app.unichat.support;

import java.nio.file.Path;

/** Where files a window on another computer hands the core are kept: the core deletes what it reads from there. */
public final class UploadFolder {
    private UploadFolder() {}

    /** The uploads' folder, under the data folder's cache. */
    public static Path path() {
        return DataDir.of().resolve("cache").resolve("uploads");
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
