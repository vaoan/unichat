package app.unichat.service;

import app.unichat.support.SafeFile;

import java.io.IOException;
import java.nio.file.Path;

/**
 * A small JSON file of the core's, written owner-only outside its owner's lock: each write carries the version it was
 * made at, and one older than what's on disk is dropped, so writes from two threads never put an older state back.
 */
final class KeptFile {
    private final Path file;
    private final String what;
    /** The latest version on disk; guarded by this. */
    private long written;

    /** @param what what it holds, for the log */
    KeptFile(Path file, String what) {
        this.file = file;
        this.what = what;
    }

    Path path() { return file; }

    /** {@code bytes}, made at {@code version} (increasing), unless a later one is there already. Never throws. */
    synchronized void write(byte[] bytes, long version) {
        if (version <= written) return;
        try {
            SafeFile.replace(file, bytes, true);
            written = version;
        } catch (IOException e) {
            System.err.println(what + ": " + file.getFileName() + " not saved: " + e.getClass().getSimpleName());
        }
    }
}
