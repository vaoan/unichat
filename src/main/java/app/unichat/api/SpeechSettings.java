package app.unichat.api;

/** Ajustes → Voz a texto: how voice notes become text on this computer. */
@CoreOnly
public interface SpeechSettings {
    /** Whisper, the small model, nothing installed: until the app sets the real one, and in tests. */
    SpeechSettings NONE = new SpeechSettings() {
        @Override public SpeechEngine engine() { return SpeechEngine.WHISPER; }
        @Override public void setEngine(SpeechEngine e) { /* kept nowhere */ }
        @Override public SpeechModel model() { return SpeechModel.SMALL; }
        @Override public void setModel(SpeechModel m) { /* kept nowhere */ }
        @Override public boolean modelInstalled() { return false; }
        @Override public String command() { return ""; }
        @Override public boolean whisperBundled() { return false; }
    };

    SpeechEngine engine();

    void setEngine(SpeechEngine e);

    SpeechModel model();

    void setModel(SpeechModel m);

    /** Whether the chosen model is already downloaded. */
    boolean modelInstalled();

    /** The person's own command, its placeholders by their English names ({file}, {language}, {original}). */
    String command();

    /** Whether this build carries Whisper. */
    boolean whisperBundled();
}
