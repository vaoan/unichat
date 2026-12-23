package app.unichat.service;

import app.unichat.api.AiPreferences;
import app.unichat.api.FixMode;
import app.unichat.api.ReadyTone;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** The AI's preferences kept in memory, with two programs (only "claude" installed) and the ready sound counted. */
public final class FakeAi implements AiPreferences {
    private volatile boolean enabled = true;
    private volatile String program = "claude";
    private volatile String instructions = "";
    private volatile boolean voiceNotes;
    private volatile boolean learnStyle;
    private volatile FixMode fixMode = FixMode.OFF;
    private volatile boolean keepThread = true;
    private volatile ReadyTone tone = ReadyTone.CHIME;
    private volatile int volume = 70;
    private volatile @Nullable Path folder;
    private final AtomicInteger played = new AtomicInteger();

    /** How many times the ready sound played. */
    public int played() { return played.get(); }

    @Override public boolean enabled() { return enabled; }
    @Override public void setEnabled(boolean on) { enabled = on; }
    @Override public List<String> programs() { return List.of("claude", "codex"); }
    @Override public String programLabel(String p) { return "claude".equals(p) ? "Claude Code" : "Codex"; }
    @Override public String program() { return program; }
    @Override public void setProgram(String p) { program = p; }
    @Override public boolean programInstalled() { return "claude".equals(program); }
    @Override public String instructions() { return instructions; }
    @Override public void setInstructions(String text) { instructions = text; }
    @Override public boolean hearVoiceNotes() { return voiceNotes; }
    @Override public void setHearVoiceNotes(boolean on) { voiceNotes = on; }
    @Override public boolean learnStyle() { return learnStyle; }
    @Override public void setLearnStyle(boolean on) { learnStyle = on; }
    @Override public FixMode fixMode() { return fixMode; }
    @Override public void setFixMode(FixMode mode) { fixMode = mode; }
    @Override public boolean keepThread() { return keepThread; }
    @Override public void setKeepThread(boolean on) { keepThread = on; }
    @Override public ReadyTone readyTone() { return tone; }
    @Override public void setReadyTone(ReadyTone t) { tone = t; }
    @Override public int readyVolume() { return volume; }
    @Override public void setReadyVolume(int v) { volume = v; }
    @Override public @Nullable Path folder() { return folder; }
    @Override public void setFolder(@Nullable Path f) { folder = f; }
    @Override public void playReady() { played.incrementAndGet(); }
}
