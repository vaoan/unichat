package app.unichat.stt;

import app.unichat.api.SpeechEngine;
import app.unichat.api.SpeechModel;
import app.unichat.api.SpeechSettings;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Voice notes to text as the window reads and sets it ({@link SttSettings#ROLE}); the model's file, there or not. */
class SpeechSettingsRoleTest {
    private static final SpeechSettings ROLE = SttSettings.ROLE;

    @AfterEach
    void back() {
        Settings.get().clear("stt.engine");
        Settings.get().clear("stt.model");
    }

    @Test
    void theEngineAndModelChosenAreTheOnesRead() {
        ROLE.setEngine(SpeechEngine.CUSTOM);
        assertEquals(SpeechEngine.CUSTOM, ROLE.engine());
        ROLE.setEngine(SpeechEngine.WHISPER);
        assertEquals(SpeechEngine.WHISPER, ROLE.engine());
        ROLE.setModel(SpeechModel.SMALL);
        assertEquals(SpeechModel.SMALL, ROLE.model());
        assertEquals(SttSettings.command(), ROLE.command());
        assertEquals(Transcriber.whisperBinary() != null, ROLE.whisperBundled());
        assertEquals(SttSettings.model().isInstalled(Transcriber.modelsDir()), ROLE.modelInstalled());
    }

    @Test
    void aModelIsInstalledOnlyWithItsWholeFile(@TempDir Path models) throws Exception {
        WhisperModel m = WhisperModel.BASE;
        assertFalse(m.isInstalled(models));
        Files.write(m.path(models), new byte[10]);
        assertFalse(m.isInstalled(models), "a file cut short is downloaded again");
        try (var f = new java.io.RandomAccessFile(m.path(models).toFile(), "rw")) {
            f.setLength(m.size());
        }
        assertTrue(m.isInstalled(models));
        assertEquals(m.path(models), m.ensure(models, p -> { throw new AssertionError("nothing to fetch"); }));
    }
}
