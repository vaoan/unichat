package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.SpeechEngine;
import app.unichat.api.SpeechModel;
import app.unichat.api.SpeechSettings;

/** Speech settings kept in memory, Whisper bundled; the model counts as downloaded once SMALL is chosen. */
public final class FakeSpeech implements SpeechSettings {
    private volatile SpeechEngine engine = SpeechEngine.WHISPER;
    private volatile SpeechModel model = SpeechModel.BASE;

    @Override public SpeechEngine engine() { return engine; }
    @Override public void setEngine(SpeechEngine e) { engine = e; }
    @Override public SpeechModel model() { return model; }
    @Override public void setModel(SpeechModel m) { model = m; }
    @Override public boolean modelInstalled() { return model == SpeechModel.SMALL; }
    @Override public String command() { return Core.preferences().sttCommand(); }
    @Override public boolean whisperBundled() { return true; }
}
