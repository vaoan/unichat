package app.unichat.service.compose;

import app.unichat.support.Errors;
import app.unichat.support.I18n;

import java.io.IOException;

/**
 * What a window is told of a file that failed: the JDK's file errors name the file by its absolute path on the core's
 * disk, which a window speaking through handles never sees. Those are said in words of their own, the real one logged.
 */
final class FileFailures {
    private FileFailures() {}

    /** The words for {@code err}: a file error's own, without its path; any other's message (a network's "offline"). */
    static String said(Throwable err) {
        IOException io = file(err);
        if (io == null) return Errors.message(err);
        System.err.println("A file failed: " + io); // the person's own log (AppLog's redactor), never a window
        return I18n.t("composer.fileFailed");
    }

    /** {@code e} as an error that names no file: what crosses the wire. */
    static IOException unnamed(IOException e) {
        System.err.println("A file failed: " + e);
        return new IOException(I18n.t("composer.fileFailed"));
    }

    /** The file error behind {@code err}: those name the file by its path ({@code FileSystemException}'s, a stream's). */
    private static @org.jspecify.annotations.Nullable IOException file(Throwable err) {
        for (Throwable t = err; t != null; t = t.getCause()) {
            if (t instanceof java.nio.file.FileSystemException || t instanceof java.io.FileNotFoundException) return (IOException) t;
        }
        return null;
    }
}
