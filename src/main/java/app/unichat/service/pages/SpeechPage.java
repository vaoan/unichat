package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.SpeechEngine;
import app.unichat.api.SpeechModel;
import app.unichat.api.SpeechSettings;
import app.unichat.support.I18n;

import java.util.List;

import static app.unichat.service.pages.AppearancePage.option;

/** Ajustes → Voz a texto: voice notes to text with what's on this computer, the bundled Whisper or the person's own command. */
final class SpeechPage implements PageMaker {
    @Override public String id() { return "speech"; }

    @Override public String titleKey() { return "settings.nav.speech"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Preferences s = Core.preferences();
        SpeechSettings speech = Core.speech();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.text(I18n.t("settings.speech.intro"), Tone.HELP);
        f.group(I18n.t("settings.speech.groupEngine"));
        f.choice("speech.engine", I18n.t("settings.speech.how"),
                I18n.t(speech.whisperBundled() ? "settings.speech.bundled" : "settings.speech.notBundled"),
                List.of(option(SpeechEngine.WHISPER.name(), I18n.t("settings.speech.engineWhisper")),
                        option(SpeechEngine.CUSTOM.name(), I18n.t("settings.speech.engineCommand"))),
                speech.engine().name(), v -> speech.setEngine(SpeechEngine.valueOf(v)));
        f.group("Whisper", I18n.t("settings.speech.modelHelp"));
        f.choice("speech.model", I18n.t("settings.speech.modelRow"),
                I18n.t(speech.modelInstalled() ? "settings.speech.downloaded" : "settings.speech.downloadsFirst"),
                List.of(option(SpeechModel.BASE.name(), I18n.t("settings.speech.modelFast")),
                        option(SpeechModel.SMALL.name(), I18n.t("settings.speech.modelAccurate"))),
                speech.model().name(), v -> speech.setModel(SpeechModel.valueOf(v)));
        f.choice("speech.language", I18n.t("settings.speech.languageRow"), I18n.t("settings.speech.languageHelp"),
                List.of(option("auto", I18n.t("settings.speech.langAuto")), option("es", I18n.t("settings.speech.langEs")),
                        option("en", I18n.t("settings.speech.langEn")), option("pt", I18n.t("settings.speech.langPt"))),
                s.sttLanguage(), s::setSttLanguage);
        f.group(I18n.t("settings.speech.groupCommand"));
        if (c.onThisDisk()) {
            f.field("speech.command", I18n.t("settings.speech.command"), I18n.t("settings.speech.commandHelp"), speech.command(),
                    I18n.t("settings.speech.commandExample"), v -> s.setSttCommand(v.strip()))
                    .a11y(I18n.t("settings.speech.ownCommand"));
        } else {
            // A program the core runs: a window elsewhere (a page, with only its token) sees it, never sets it.
            f.text(I18n.t("settings.speech.commandHere", speech.command().isBlank() ? I18n.t("settings.speech.noCommand") : speech.command()),
                    Tone.HELP);
        }
        return f.done();
    }
}
