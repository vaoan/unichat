package app.unichat.ui.settings;

import app.unichat.api.Preferences;
import app.unichat.api.SpeechModel;

import app.unichat.api.SpeechEngine;

import app.unichat.api.Core;

import app.unichat.ui.Labels;
import app.unichat.support.I18n;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;

import java.util.List;

import static app.unichat.ui.settings.SettingsForm.chips;
import static app.unichat.ui.settings.SettingsForm.group;
import static app.unichat.ui.settings.SettingsForm.page;
import static app.unichat.ui.settings.SettingsForm.row;

/** Ajustes → Voz a texto. */
final class SpeechPage {
    private SpeechPage() {}

    /** Voice notes to text with what's on this computer: the bundled Whisper or the user's own command. */
    static Node build() {
        Preferences s = Core.preferences();
        Label intro = Labels.help(I18n.t("settings.speech.intro"));

        Label modelState = Labels.help("");
        Runnable refreshModel = () -> modelState.setText(Core.speech().modelInstalled()
                ? I18n.t("settings.speech.downloaded") : I18n.t("settings.speech.downloadsFirst"));
        refreshModel.run();
        Node models = chips(I18n.t("settings.speech.model"), List.of(SpeechModel.values()),
                m -> m == SpeechModel.BASE ? I18n.t("settings.speech.modelFast") : I18n.t("settings.speech.modelAccurate"),
                Core.speech().model(), m -> {
                    Core.speech().setModel(m);
                    refreshModel.run();
                });
        Node languages = chips(I18n.t("settings.speech.language"), List.of("auto", "es", "en", "pt"),
                l -> switch (l) {
                    case "es" -> I18n.t("settings.speech.langEs");
                    case "en" -> I18n.t("settings.speech.langEn");
                    case "pt" -> I18n.t("settings.speech.langPt");
                    default -> I18n.t("settings.speech.langAuto");
                }, s.sttLanguage(), s::setSttLanguage);

        TextField command = new TextField(Core.speech().command());
        command.setPromptText(I18n.t("settings.speech.commandExample"));
        command.setPrefColumnCount(16);
        command.setAccessibleText(I18n.t("settings.speech.ownCommand"));
        command.textProperty().addListener((o, a, b) -> s.setSttCommand(b.strip()));
        Node engines = chips(I18n.t("settings.speech.how"), List.of(SpeechEngine.values()),
                e -> e == SpeechEngine.WHISPER ? I18n.t("settings.speech.engineWhisper") : I18n.t("settings.speech.engineCommand"),
                Core.speech().engine(), Core.speech()::setEngine);
        boolean bundled = Core.speech().whisperBundled();
        return page(I18n.t("settings.nav.speech"), intro,
                group(I18n.t("settings.speech.groupEngine"), row(I18n.t("settings.speech.how"),
                        I18n.t(bundled ? "settings.speech.bundled" : "settings.speech.notBundled"), engines)),
                group("Whisper",
                        row(I18n.t("settings.speech.modelRow"), I18n.t("settings.speech.modelHelp"), new VBox(4, models, modelState)),
                        row(I18n.t("settings.speech.languageRow"), I18n.t("settings.speech.languageHelp"), languages)),
                group(I18n.t("settings.speech.groupCommand"),
                        row(I18n.t("settings.speech.command"), I18n.t("settings.speech.commandHelp"), command)));
    }
}
