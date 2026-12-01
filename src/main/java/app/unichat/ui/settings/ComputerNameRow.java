package app.unichat.ui.settings;

import app.unichat.cloud.Cloud;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;

/**
 * "Este equipo: <nombre> · Cambiar nombre" on the open vault's page: this computer's name in the vault, changed in place
 * (Enter saves, Esc leaves it as it was). The name shown comes from the account: through {@link CloudTexts#computer}.
 */
final class ComputerNameRow extends VBox {
    private final Cloud cloud;
    private final Runnable renamed;
    private final FlowPane row = new FlowPane(8, 6);
    private final Label error = Labels.help("");
    private final String name;

    /**
     * @param name this computer's name in the vault now
     * @param renamed after the name changed (the page draws itself again)
     */
    ComputerNameRow(Cloud cloud, String name, Runnable renamed) {
        super(6);
        this.cloud = cloud;
        this.renamed = renamed;
        this.name = name;
        getStyleClass().add("vault-computer-name");
        error.getStyleClass().add("login-error");
        Nodes.show(error, false);
        getChildren().addAll(row, error);
        showName();
    }

    private void showName() {
        Label line = new Label(I18n.t("settings.vault.thisComputer", CloudTexts.computer(name)));
        line.setWrapText(true);
        Button rename = new Button(I18n.t("settings.vault.rename"));
        rename.getStyleClass().add("secondary-button");
        rename.setOnAction(e -> edit());
        rename.setOnKeyPressed(e -> { // Enter as well as Space: JavaFX's button takes only Space
            if (e.getCode() == KeyCode.ENTER) {
                e.consume();
                rename.fire();
            }
        });
        row.getChildren().setAll(line, rename);
    }

    private void edit() {
        TextField field = new TextField(name);
        field.setAccessibleText(I18n.t("settings.vault.renameField"));
        field.setPrefColumnCount(20);
        Button save = new Button(I18n.t("settings.vault.renameSave"));
        save.getStyleClass().add("primary-button");
        Button cancel = new Button(I18n.t("folders.dialog.cancel"));
        cancel.getStyleClass().add("secondary-button");
        field.setOnAction(e -> save(field, save));
        save.setOnAction(e -> save(field, save));
        cancel.setOnAction(e -> back());
        field.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                e.consume();
                back();
            }
        });
        row.getChildren().setAll(field, save, cancel);
        field.requestFocus();
        field.selectAll();
    }

    private void save(TextField field, Button save) {
        save.setDisable(true);
        field.setDisable(true);
        var _ = cloud.vault().renameHere(field.getText()).whenComplete((ok, err) -> Platform.runLater(() -> {
            if (err != null) {
                save.setDisable(false);
                field.setDisable(false);
                error.setText(Errors.message(Errors.unwrap(err)));
                Nodes.show(error, true);
                field.requestFocus();
                return;
            }
            var _ = cloud.syncNow(); // its file in the vault says the new name now
            renamed.run();
        }));
    }

    /** Left as it was: the name shown again, the focus back on "Cambiar nombre". */
    private void back() {
        Nodes.show(error, false);
        showName();
        row.getChildren().get(1).requestFocus();
    }
}
