package app.unichat.ui.timeline;

import app.unichat.api.MessageBox;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.io.File;
import java.util.function.Consumer;

/**
 * "Foto protegida contra IA": how hard (a sheet in the window's overlay, which also says what the first time
 * downloads), then the picture; {@link CloakJob} protects it with {@link CloakBar} on top, and it goes to the chat as a
 * file through the upload queue.
 */
public final class CloakSend {
    private static final double WIDTH = 460;

    private final MessageBox box;
    private final Consumer<Node> show;
    private final Runnable hide;
    private final Consumer<String> toast;

    public CloakSend(MessageBox box, Consumer<Node> show, Runnable hide, Consumer<String> toast) {
        this.box = box;
        this.show = show;
        this.hide = hide;
        this.toast = toast;
    }

    /** Asks for the level, then the picture, for {@code chatId}; {@code after} runs once the sheet closes. */
    public void open(String chatId, Runnable after) {
        MessageBox.ProtectSheet sheet = box.protectSheet();
        if (!sheet.refusal().isEmpty()) {
            toast.accept(sheet.refusal());
            return;
        }
        Label title = new Label(sheet.title());
        title.getStyleClass().add("sheet-title");
        Label intro = wrapped(sheet.intro());
        ToggleGroup levels = new ToggleGroup();
        VBox choices = new VBox(8);
        for (MessageBox.Level l : sheet.levels()) {
            RadioButton r = new RadioButton(l.label());
            r.setToggleGroup(levels);
            r.setUserData(l.id());
            r.setSelected(l.id().equals(sheet.chosen()));
            Label help = wrapped(l.help());
            help.getStyleClass().add("settings-help");
            r.setAccessibleHelp(help.getText());
            choices.getChildren().add(new VBox(2, r, help));
        }
        VBox card = new VBox(12, title, intro, choices);
        if (!sheet.download().isEmpty()) card.getChildren().add(wrapped(sheet.download()));
        Button cancel = new Button(sheet.cancel());
        cancel.getStyleClass().add("secondary-button");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> hide.run());
        Button go = new Button(sheet.choose());
        go.getStyleClass().add("primary-button");
        go.setDefaultButton(true);
        go.setMinWidth(Region.USE_PREF_SIZE);
        cancel.setMinWidth(Region.USE_PREF_SIZE);
        go.setOnAction(e -> {
            String level = (String) levels.getSelectedToggle().getUserData();
            javafx.stage.Window w = go.getScene().getWindow();
            hide.run();
            choosePicture(w, chatId, level, sheet);
        });
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        card.getChildren().add(new HBox(10, grow, cancel, go));
        card.getStyleClass().addAll("card", "folder-dialog");
        card.setPrefWidth(WIDTH);
        card.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) Platform.runLater(after);
        });
        show.accept(new Group(card));
        Platform.runLater(() -> ((Node) levels.getSelectedToggle()).requestFocus());
    }

    private void choosePicture(javafx.stage.Window w, String chatId, String level, MessageBox.ProtectSheet sheet) {
        File f = Composer.chooser(sheet.choose(), sheet.filterLabel(), sheet.extensions()).showOpenDialog(w);
        if (f == null) return;
        // The core protects it and sends it once protected, whatever happens to this window meanwhile; it says what failed.
        var _ = box.protect(chatId, level, f.toPath());
    }

    private static Label wrapped(String text) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }
}
