package app.unichat.assist;

import java.util.List;

import app.unichat.api.AiPreferences;

import app.unichat.api.ReadyTone;

import app.unichat.api.FixMode;

import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import java.nio.file.Path;
import org.jspecify.annotations.Nullable;

/** Ajustes → Escribir con IA. Off until the person turns it on: it sends their chats to another company's service. */
public final class AiSettings {
    private AiSettings() {}

    /** What the instructions are until the person writes their own: in the language in use now. */
    public static String defaultInstructions() { return I18n.t("ai.defaultInstructions"); }

    public static boolean enabled() { return Settings.get().getBool("ai.enabled", false); }

    public static void setEnabled(boolean on) { Settings.get().setBool("ai.enabled", on); }

    /** The chosen program; before any choice, the first one installed. */
    public static AiEngine engine() {
        String saved = Settings.get().getString("ai.engine", "");
        for (AiEngine e : AiEngine.values()) {
            if (e.name().equals(saved)) return e;
        }
        return AiEngine.CLAUDE.find() == null && AiEngine.CODEX.find() != null ? AiEngine.CODEX : AiEngine.CLAUDE;
    }

    public static void setEngine(AiEngine e) { Settings.get().set("ai.engine", e.name()); }

    public static String instructions() {
        String saved = Settings.get().getString("ai.instructions");
        return saved != null ? saved : defaultInstructions();
    }

    public static void setInstructions(String text) { Settings.get().set("ai.instructions", text); }

    /** Voice notes being answered are transcribed (on this computer, Whisper) so a draft knows what they said. */
    public static boolean hearVoiceNotes() { return Settings.get().getBool("ai.voiceNotes", true); }

    public static void setHearVoiceNotes(boolean on) { Settings.get().setBool("ai.voiceNotes", on); }

    /** Each draft first learns how the person writes from what's new ({@link StyleLearner}): one more call then. */
    public static boolean learnStyle() { return Settings.get().getBool("ai.learnStyle", true); }

    public static void setLearnStyle(boolean on) { Settings.get().setBool("ai.learnStyle", on); }

    public static FixMode fixMode() { return Settings.get().getEnum("ai.fixMode", FixMode.OFF); }

    public static void setFixMode(FixMode mode) { Settings.get().set("ai.fixMode", mode.name()); }

    /**
     * A message that waited to be corrected while others wrote goes as an answer to what was last said when it was
     * written, so the thread reads right (on unless turned off).
     */
    public static boolean keepThread() { return Settings.get().getBool("ai.keepThread", true); }

    public static void setKeepThread(boolean on) { Settings.get().setBool("ai.keepThread", on); }

    /** The sound when a draft or a fix is ready. */
    public static ReadyTone readyTone() { return Settings.get().getEnum("ai.readySound", ReadyTone.CHIME); }

    public static void setReadyTone(ReadyTone t) { Settings.get().set("ai.readySound", t.name()); }

    /** 0–100. */
    public static int readyVolume() { return Math.min(100, Settings.get().getInt("ai.readyVolume", 60, 0)); }

    public static void setReadyVolume(int v) { Settings.get().set("ai.readyVolume", Integer.toString(Math.max(0, Math.min(100, v)))); }

    /** The folder it may read, or null. */
    public static @Nullable Path folder() {
        String f = Settings.get().getString("ai.folder", "");
        return f.isBlank() ? null : Path.of(f);
    }

    public static void setFolder(@Nullable Path folder) { Settings.get().set("ai.folder", folder == null ? "" : folder.toString()); }

    /** These choices as the window asks for them. */
    public static final AiPreferences ROLE = new AiPreferences() {
        @Override public boolean enabled() { return AiSettings.enabled(); }
        @Override public void setEnabled(boolean on) { AiSettings.setEnabled(on); }
        @Override public List<String> programs() { return java.util.Arrays.stream(AiEngine.values()).map(Enum::name).toList(); }
        @Override public String programLabel(String program) { return AiEngine.valueOf(program).label(); }
        @Override public String program() { return engine().name(); }
        @Override public void setProgram(String program) { setEngine(AiEngine.valueOf(program)); }
        @Override public boolean programInstalled() { return engine().find() != null; }
        @Override public String instructions() { return AiSettings.instructions(); }
        @Override public void setInstructions(String text) { AiSettings.setInstructions(text); }
        @Override public boolean hearVoiceNotes() { return AiSettings.hearVoiceNotes(); }
        @Override public void setHearVoiceNotes(boolean on) { AiSettings.setHearVoiceNotes(on); }
        @Override public boolean learnStyle() { return AiSettings.learnStyle(); }
        @Override public void setLearnStyle(boolean on) { AiSettings.setLearnStyle(on); }
        @Override public FixMode fixMode() { return AiSettings.fixMode(); }
        @Override public void setFixMode(FixMode mode) { AiSettings.setFixMode(mode); }
        @Override public boolean keepThread() { return AiSettings.keepThread(); }
        @Override public void setKeepThread(boolean on) { AiSettings.setKeepThread(on); }
        @Override public ReadyTone readyTone() { return AiSettings.readyTone(); }
        @Override public void setReadyTone(ReadyTone tone) { AiSettings.setReadyTone(tone); }
        @Override public int readyVolume() { return AiSettings.readyVolume(); }
        @Override public void setReadyVolume(int volume) { AiSettings.setReadyVolume(volume); }
        @Override public @Nullable Path folder() { return AiSettings.folder(); }
        @Override public void setFolder(@Nullable Path folder) { AiSettings.setFolder(folder); }
        @Override public void playReady() { ReadySound.play(); }
    };
}
