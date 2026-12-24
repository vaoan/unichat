package app.unichat.desk;

import app.unichat.Present;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** A shell script standing in for the menu-bar helper (UnichatBar): it records the first line it's told, then answers. */
final class FakeHelper {
    private FakeHelper() {}

    /**
     * A helper in {@code dir} that writes the first line it reads to {@code told}, then says {@code reply} ("show" or
     * "hotkey"), which reaches {@code heard}: when that runs, {@code told} holds the line.
     */
    static NativeBar recording(Path dir, Path told, String reply, Runnable heard) throws IOException {
        return started(dir, "read a; echo \"$a\" > '" + told + "'\necho " + reply, heard);
    }

    /** A helper in {@code dir} that says {@code reply} ("show" or "hotkey") at once, which reaches {@code heard}. */
    static NativeBar saying(Path dir, String reply, Runnable heard) throws IOException {
        return started(dir, "echo " + reply, heard);
    }

    @SuppressWarnings("NullAway") // headless: no AWT menu can be made, and this helper is never asked for one
    private static NativeBar started(Path dir, String script, Runnable heard) throws IOException {
        Path helper = Files.writeString(dir.resolve("helper"), "#!/bin/sh\n" + script + "\ncat >/dev/null\n");
        assertTrue(helper.toFile().setExecutable(true));
        return Present.of(NativeBar.start(helper, null, () -> { }, id -> { }, heard));
    }
}
