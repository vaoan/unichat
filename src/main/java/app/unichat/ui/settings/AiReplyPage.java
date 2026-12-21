package app.unichat.ui.settings;

import app.unichat.api.StyleStore;

import app.unichat.api.Core;

import app.unichat.api.ReadyTone;

import app.unichat.api.FixMode;

import app.unichat.ui.Labels;
import app.unichat.ui.timeline.AiReplyButton;
import app.unichat.support.I18n;
import java.io.File;
import java.nio.file.Path;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Slider;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;

/** Ajustes → Escribir con IA. */
final class AiReplyPage {
    private AiReplyPage() {}

    static Node build() {
        Label intro = new Label(I18n.t("settings.ai.intro"));
        intro.setWrapText(true);
        Label privacy = Labels.help(I18n.t("settings.ai.privacy"));

        Label found = Labels.help("");
        Runnable refresh = () -> {
            String e = Core.ai().program();
            found.setText(Core.ai().programInstalled() ? I18n.t("settings.ai.installed") : I18n.t("settings.ai.notInstalled", Core.ai().programLabel(e)));
        };
        refresh.run();
        Node engines = SettingsForm.chips(I18n.t("settings.ai.program"), Core.ai().programs(), Core.ai()::programLabel, Core.ai().program(), e -> {
            Core.ai().setProgram(e);
            refresh.run();
        });

        TextArea instructions = new TextArea(Core.ai().instructions());
        instructions.setWrapText(true);
        instructions.setPrefRowCount(6);
        instructions.setAccessibleText(I18n.t("settings.ai.instructionsAccessible"));
        instructions.textProperty().addListener((o, a, t) -> Core.ai().setInstructions(t));
        Label instructionsHelp = new Label(I18n.t("settings.ai.instructionsHelp"));
        instructionsHelp.getStyleClass().add("settings-help");
        instructionsHelp.setWrapText(true); // at 160 % it was cut short

        return SettingsForm.page(I18n.t("settings.nav.ai"), intro, privacy,
                SettingsForm.group(I18n.t("settings.ai.groupGeneral"),
                        SettingsForm.row(I18n.t("settings.ai.show"), I18n.t("settings.ai.showHelp"), SettingsForm.toggle(Core.ai().enabled(), on -> {
                            Core.ai().setEnabled(on);
                            AiReplyButton.SHOWN.set(on);
                        })),
                        SettingsForm.row(I18n.t("settings.ai.programRow"), I18n.t("settings.ai.programHelp"), new VBox(4, engines, found)),
                        SettingsForm.row(I18n.t("settings.ai.folder"), I18n.t("settings.ai.folderHelp"), folderControl()),
                        SettingsForm.row(I18n.t("settings.ai.voiceNotes"), I18n.t("settings.ai.voiceNotesHelp"),
                                SettingsForm.toggle(Core.ai().hearVoiceNotes(), Core.ai()::setHearVoiceNotes)),
                        SettingsForm.row(I18n.t("settings.ai.learnStyle"), I18n.t("settings.ai.learnStyleHelp"),
                                SettingsForm.toggle(Core.ai().learnStyle(), Core.ai()::setLearnStyle)),
                        SettingsForm.row(I18n.t("settings.ai.fixMode"), I18n.t("settings.ai.fixModeHelp"),
                                SettingsForm.chips(I18n.t("settings.ai.fixMode"), List.of(FixMode.values()),
                                        m -> I18n.t("settings.ai.fixMode." + m.name()), Core.ai().fixMode(), Core.ai()::setFixMode)),
                        SettingsForm.row(I18n.t("settings.ai.keepThread"), I18n.t("settings.ai.keepThreadHelp"),
                                SettingsForm.toggle(Core.ai().keepThread(), Core.ai()::setKeepThread))),
                readySound(),
                new VBox(6, new Label(I18n.t("settings.ai.instructions")), instructions, instructionsHelp),
                learnedBox());
    }

    /** The sound when a draft or a fix is ready: which one, how loud, and a way to hear it. */
    private static Node readySound() {
        Slider volume = new Slider(0, 100, Core.ai().readyVolume());
        volume.setPrefWidth(200);
        volume.setAccessibleText(I18n.t("settings.ai.readyVolume"));
        volume.valueProperty().addListener((o, a, v) -> Core.ai().setReadyVolume(v.intValue()));
        volume.valueChangingProperty().addListener((o, a, changing) -> { if (!changing) Core.ai().playReady(); });
        Node tones = SettingsForm.chips(I18n.t("settings.ai.readySound"), List.of(ReadyTone.values()),
                t -> I18n.t("settings.ai.tone." + t.name()), Core.ai().readyTone(), t -> {
                    Core.ai().setReadyTone(t);
                    Core.ai().playReady();
                });
        Button tryIt = new Button(I18n.t("settings.ai.tryIt"));
        HBox volumeRow = new HBox(8, volume, tryIt);
        volumeRow.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        tryIt.getStyleClass().add("secondary-button");
        tryIt.setOnAction(e -> Core.ai().playReady());
        return SettingsForm.group(I18n.t("settings.ai.groupSound"),
                SettingsForm.row(I18n.t("settings.ai.readySound"), I18n.t("settings.ai.readySoundHelp"), tones),
                SettingsForm.row(I18n.t("settings.ai.readyVolume"), null, volumeRow));
    }

    /** What was learned of how the person writes (writing-style.md): to read, fix by hand, or forget. */
    private static Node learnedBox() {
        StyleStore style = Core.style();
        TextArea learned = new TextArea(style.text());
        learned.setWrapText(true);
        learned.setPrefRowCount(6);
        learned.setAccessibleText(I18n.t("settings.ai.learnedAccessible"));
        learned.textProperty().addListener((o, a, t) -> style.save(t));
        LastLearnedBox last = new LastLearnedBox(style, learned::setText);
        Button forget = new Button(I18n.t("settings.ai.forget"));
        forget.getStyleClass().add("secondary-button");
        forget.setOnAction(e -> {
            style.forget();
            learned.clear();
            last.refresh();
        });
        Label help = Labels.help(I18n.t("settings.ai.learnedHelp"));
        return new VBox(16, new VBox(6, new Label(I18n.t("settings.ai.learned")), learned, help, forget), last.node());
    }

    private static Node folderControl() {
        Label name = new Label();
        Button remove = new Button(I18n.t("settings.ai.remove"));
        Runnable show = () -> {
            Path f = Core.ai().folder();
            name.setText(f == null ? I18n.t("settings.ai.none") : f.toString());
            remove.setDisable(f == null);
        };
        show.run();
        Button choose = new Button(I18n.t("settings.ai.choose"));
        choose.setOnAction(e -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle(I18n.t("settings.ai.chooserTitle"));
            Path current = Core.ai().folder();
            if (current != null && current.toFile().isDirectory()) chooser.setInitialDirectory(current.toFile());
            File picked = chooser.showDialog(choose.getScene().getWindow());
            if (picked != null) {
                Core.ai().setFolder(picked.toPath());
                show.run();
            }
        });
        remove.setOnAction(e -> {
            Core.ai().setFolder(null);
            show.run();
        });
        name.setWrapText(true);
        HBox buttons = new HBox(6, choose, remove);
        return new VBox(4, name, buttons);
    }
}
