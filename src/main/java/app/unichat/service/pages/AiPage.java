package app.unichat.service.pages;

import app.unichat.api.AiPreferences;
import app.unichat.api.Core;
import app.unichat.api.FixMode;
import app.unichat.api.ReadyTone;
import app.unichat.api.SettingsPages.Range;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.StyleStore;
import app.unichat.support.Folders;
import app.unichat.support.I18n;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static app.unichat.service.pages.AppearancePage.option;

/** Ajustes → Escribir con IA: the buttons, the program, what it may read, the sound when done, and what it learned. */
final class AiPage implements PageMaker {
    private static final Range VOLUME = new Range(0, 100, 1);
    private final LearnedGroup learned = new LearnedGroup();

    @Override public String id() { return "ai"; }

    @Override public String titleKey() { return "settings.nav.ai"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        AiPreferences ai = Core.ai();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.text(I18n.t("settings.ai.intro"), Tone.PLAIN);
        f.text(I18n.t("settings.ai.privacy"), Tone.HELP);
        f.group(I18n.t("settings.ai.groupGeneral"));
        f.toggle("ai.show", I18n.t("settings.ai.show"), I18n.t("settings.ai.showHelp"), ai.enabled(), ai::setEnabled);
        f.choice("ai.program", I18n.t("settings.ai.programRow"), ai.programInstalled() ? I18n.t("settings.ai.installed")
                        : I18n.t("settings.ai.notInstalled", ai.programLabel(ai.program())),
                ai.programs().stream().map(p -> option(p, ai.programLabel(p))).toList(), ai.program(), ai::setProgram)
                .a11y(I18n.t("settings.ai.program"));
        folder(f, c, ai);
        f.toggle("ai.voiceNotes", I18n.t("settings.ai.voiceNotes"), I18n.t("settings.ai.voiceNotesHelp"), ai.hearVoiceNotes(),
                ai::setHearVoiceNotes);
        f.toggle("ai.learnStyle", I18n.t("settings.ai.learnStyle"), I18n.t("settings.ai.learnStyleHelp"), ai.learnStyle(),
                ai::setLearnStyle);
        f.choice("ai.fixMode", I18n.t("settings.ai.fixMode"), I18n.t("settings.ai.fixModeHelp"),
                List.of(FixMode.values()).stream().map(m -> option(m.name(), I18n.t("settings.ai.fixMode." + m.name()))).toList(),
                ai.fixMode().name(), v -> ai.setFixMode(FixMode.valueOf(v)));
        f.toggle("ai.keepThread", I18n.t("settings.ai.keepThread"), I18n.t("settings.ai.keepThreadHelp"), ai.keepThread(),
                ai::setKeepThread);
        sound(f, ai);
        f.group(I18n.t("settings.ai.instructions"));
        f.area("ai.instructions", I18n.t("settings.ai.instructions"), I18n.t("settings.ai.instructionsHelp"), ai.instructions(), "",
                ai::setInstructions).a11y(I18n.t("settings.ai.instructionsAccessible"));
        StyleStore style = Core.style();
        f.group(I18n.t("settings.ai.learned"));
        f.area("ai.learned", I18n.t("settings.ai.learned"), I18n.t("settings.ai.learnedHelp"), style.text(), "", style::save)
                .a11y(I18n.t("settings.ai.learnedAccessible"));
        f.button("ai.forget", I18n.t("settings.ai.forget"), Tone.PLAIN, () -> {
            style.forget();
            return CompletableFuture.completedFuture("");
        });
        learned.add(f);
        return f.done();
    }

    /** The folder the AI may read: chosen by a window's own dialog or the core's picker, and removed. */
    private void folder(Form f, Context c, AiPreferences ai) {
        Path now = ai.folder();
        Path home = Path.of(System.getProperty("user.home"));
        f.folder("ai.folder", I18n.t("settings.ai.folder"), I18n.t("settings.ai.folderHelp"),
                now == null ? I18n.t("settings.ai.none") : Folders.shown(now), c.onThisDisk(), ai::setFolder, () -> {
                    c.steps().begin(id(), new FolderStep(id(), home, now != null ? now : home, ai::setFolder));
                    return CompletableFuture.completedFuture("");
                });
        if (now != null) {
            f.button("ai.folder.remove", I18n.t("settings.ai.remove"), Tone.PLAIN, () -> {
                ai.setFolder(null);
                return CompletableFuture.completedFuture("");
            });
        }
    }

    /** The sound when a draft or a fix is ready: which one, how loud (heard as it's set), and a way to hear it. */
    private static void sound(Form f, AiPreferences ai) {
        f.group(I18n.t("settings.ai.groupSound"));
        f.choice("ai.readySound", I18n.t("settings.ai.readySound"), I18n.t("settings.ai.readySoundHelp"),
                List.of(ReadyTone.values()).stream().map(t -> option(t.name(), I18n.t("settings.ai.tone." + t.name()))).toList(),
                ai.readyTone().name(), v -> {
                    ai.setReadyTone(ReadyTone.valueOf(v));
                    ai.playReady();
                });
        f.slider("ai.readyVolume", I18n.t("settings.ai.readyVolume"), "", VOLUME, ai.readyVolume(), v -> {
            ai.setReadyVolume((int) Math.round(v));
            ai.playReady();
        });
        f.button("ai.tryIt", I18n.t("settings.ai.tryIt"), Tone.PLAIN, () -> {
            ai.playReady();
            return CompletableFuture.completedFuture("");
        });
    }
}
