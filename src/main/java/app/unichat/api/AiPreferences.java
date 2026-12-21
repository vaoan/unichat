package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;

/** Ajustes → IA: which program writes, how, and what it may read. */
public interface AiPreferences {
    /** Off, with the defaults: until the app sets the real one, and in tests. */
    AiPreferences NONE = new AiPreferences() {
        @Override public boolean enabled() { return false; }
        @Override public void setEnabled(boolean on) { /* kept nowhere */ }
        @Override public List<String> programs() { return List.of(); }
        @Override public String programLabel(String program) { return program; }
        @Override public String program() { return ""; }
        @Override public void setProgram(String program) { /* kept nowhere */ }
        @Override public boolean programInstalled() { return false; }
        @Override public String instructions() { return ""; }
        @Override public void setInstructions(String text) { /* kept nowhere */ }
        @Override public boolean hearVoiceNotes() { return false; }
        @Override public void setHearVoiceNotes(boolean on) { /* kept nowhere */ }
        @Override public boolean learnStyle() { return false; }
        @Override public void setLearnStyle(boolean on) { /* kept nowhere */ }
        @Override public FixMode fixMode() { return FixMode.OFF; }
        @Override public void setFixMode(FixMode mode) { /* kept nowhere */ }
        @Override public boolean keepThread() { return false; }
        @Override public void setKeepThread(boolean on) { /* kept nowhere */ }
        @Override public ReadyTone readyTone() { return ReadyTone.OFF; }
        @Override public void setReadyTone(ReadyTone tone) { /* kept nowhere */ }
        @Override public int readyVolume() { return 0; }
        @Override public void setReadyVolume(int volume) { /* kept nowhere */ }
        @Override public @Nullable Path folder() { return null; }
        @Override public void setFolder(@Nullable Path folder) { /* kept nowhere */ }
        @Override public void playReady() { /* silent */ }
    };

    /** Whether the AI's buttons show. */
    boolean enabled();

    void setEnabled(boolean on);

    /** The programs that can write, by their names. */
    List<String> programs();

    /** {@code program} as the person reads it ("Claude Code"). */
    String programLabel(String program);

    /** The chosen program's name; before any choice, the first one installed. */
    String program();

    void setProgram(String program);

    /** Whether the chosen program is on this computer. */
    boolean programInstalled();

    /** What the person asks of every draft. */
    String instructions();

    void setInstructions(String text);

    boolean hearVoiceNotes();

    void setHearVoiceNotes(boolean on);

    boolean learnStyle();

    void setLearnStyle(boolean on);

    FixMode fixMode();

    void setFixMode(FixMode mode);

    /** A reply waiting to be corrected answers what was last said when it was written. */
    boolean keepThread();

    void setKeepThread(boolean on);

    ReadyTone readyTone();

    void setReadyTone(ReadyTone tone);

    /** 0 to 100. */
    int readyVolume();

    void setReadyVolume(int volume);

    /** The folder the program may read for a draft; null: none. */
    @Nullable Path folder();

    void setFolder(@Nullable Path folder);

    /** The chosen tone at the chosen volume: a draft or a correction is ready. */
    void playReady();
}
