package app.unichat.stt;

import app.unichat.api.SpeechSettings;

import app.unichat.api.SpeechModel;

import app.unichat.api.SpeechEngine;

import app.unichat.settings.Settings;

/** The voice-to-text choices of {@link Settings} that need this package's types (Ajustes → Voz a texto). */
public final class SttSettings {
    /** These choices as the window asks for them. */
    public static final SpeechSettings ROLE = new SpeechSettings() {
        @Override public SpeechEngine engine() { return SpeechEngine.valueOf(SttSettings.engine().name()); }
        @Override public void setEngine(SpeechEngine e) { SttSettings.setEngine(Transcriber.Engine.valueOf(e.name())); }
        @Override public SpeechModel model() { return SpeechModel.valueOf(SttSettings.model().name()); }
        @Override public void setModel(SpeechModel m) { SttSettings.setModel(WhisperModel.valueOf(m.name())); }
        @Override public boolean modelInstalled() { return SttSettings.model().isInstalled(Transcriber.modelsDir()); }
        @Override public String command() { return SttSettings.command(); }
        @Override public boolean whisperBundled() { return Transcriber.whisperBinary() != null; }
    };

    private SttSettings() {}

    public static Transcriber.Engine engine() {
        return "CUSTOM".equals(Settings.get().getString("stt.engine", "WHISPER")) ? Transcriber.Engine.CUSTOM : Transcriber.Engine.WHISPER;
    }

    public static void setEngine(Transcriber.Engine e) { Settings.get().set("stt.engine", e.name()); }

    public static WhisperModel model() {
        return "BASE".equals(Settings.get().getString("stt.model", "SMALL")) ? WhisperModel.BASE : WhisperModel.SMALL;
    }

    public static void setModel(WhisperModel m) { Settings.get().set("stt.model", m.name()); }

    /**
     * The person's own command, its placeholders by their English names ({file}, {language}, {original}): one saved
     * with the old Spanish ones ({archivo}, {idioma}) is rewritten to them once, here, and runs the same.
     */
    public static String command() {
        Settings s = Settings.get();
        String saved = s.sttCommand();
        String now = saved.replace("{archivo}", "{file}").replace("{idioma}", "{language}");
        if (!now.equals(saved)) s.setSttCommand(now);
        return now;
    }
}
