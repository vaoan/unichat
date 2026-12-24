package app.unichat.desk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

@DisabledOnOs(OS.WINDOWS)
class NativeBarHotkeyTest {
    @TempDir Path dir;

    @Test
    void theHelpersShortcutBringsTheWindowAndItIsToldWhetherItsOn() throws Exception {
        Path told = dir.resolve("recibido.txt");
        CountDownLatch pressed = new CountDownLatch(1);
        NativeBar bar = FakeHelper.recording(dir, told, "hotkey", pressed::countDown); // records what it's told, then reports the key
        try {
            bar.setGlobalShortcut(true);
            pressed.await();
            assertEquals("hotkey\t1", Files.readString(told).strip());
        } finally {
            bar.close();
        }
    }

    @Test
    void aLeftClickOnTheIconBringsTheWindow() throws Exception {
        CountDownLatch shown = new CountDownLatch(1);
        NativeBar bar = FakeHelper.saying(dir, "show", shown::countDown);
        try {
            shown.await();
        } finally {
            bar.close();
        }
    }
}
