package app.unichat.ui.login;

import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import app.unichat.api.Welcome;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

import java.util.function.Consumer;

/** First screen: sign in to a Matrix homeserver (with bridges) or open the offline demo. */
public final class LoginView extends StackPane {
    /** Signs in through the core's {@code welcome}; whoever shows the chats hears the sign-in from it, not from here. */
    public LoginView(Welcome welcome, Consumer<String> openLink) {
        getStyleClass().add("login-root");

        javafx.scene.Node logo = Icons.logo(84);
        Label title = new Label(I18n.t("login.welcome"));
        title.getStyleClass().add("login-title");
        Label sub = new Label(I18n.t("login.subtitle"));
        sub.setWrapText(true);
        sub.getStyleClass().add("login-subtitle");

        TextField server = new TextField();
        server.setPromptText(I18n.t("login.server.prompt"));
        TextField user = new TextField();
        user.setPromptText(I18n.t("login.user.prompt"));
        PasswordField pass = new PasswordField();
        pass.setPromptText(I18n.t("login.password.prompt"));
        for (TextField f : new TextField[]{server, user, pass}) f.getStyleClass().add("login-field");

        Label error = new Label();
        error.getStyleClass().add("login-error");
        error.setWrapText(true);
        Nodes.show(error, false);

        ProgressIndicator spin = new ProgressIndicator();
        spin.setPrefSize(18, 18);
        spin.setVisible(false);
        Button login = new Button(I18n.t("login.signIn"));
        login.getStyleClass().add("primary-button");
        login.setDefaultButton(true);
        login.setMaxWidth(Double.MAX_VALUE);
        login.setOnAction(e -> {
            if (server.getText().isBlank() || user.getText().isBlank() || pass.getText().isEmpty()) {
                showError(error, I18n.t("login.fillAll"));
                return;
            }
            login.setDisable(true);
            spin.setVisible(true);
            Nodes.show(error, false);
            var _ = welcome.login(server.getText().trim(), user.getText().trim(), pass.getText())
                    .whenComplete((started, err) -> Platform.runLater(() -> {
                        login.setDisable(false);
                        spin.setVisible(false);
                        if (err != null) showError(error, LoginTexts.rootMessage(err));
                    }));
        });

        // Recommended path: Unichat installs and runs its own server on this computer (no Docker, no passwords).
        boolean local = welcome.localAvailable();
        Button useLocal = new Button(I18n.t("login.useLocal"));
        useLocal.getStyleClass().add("primary-button");
        useLocal.setMaxWidth(Double.MAX_VALUE);
        Label localStatus = new Label(I18n.t("login.localInfo"));
        localStatus.getStyleClass().add("login-subtitle");
        localStatus.setWrapText(true);
        if (local) { // without it the button isn't shown
            useLocal.setOnAction(e -> startLocalServer(welcome, useLocal, login, localStatus, error));
            login.getStyleClass().setAll("button", "secondary-button");
            login.setDefaultButton(false);
            useLocal.setDefaultButton(true);
        }

        Button demo = demoButton(welcome, error);
        Hyperlink help = helpLink(openLink);

        StackPane loginRow = new StackPane(login, spin);
        setAlignment(spin, Pos.CENTER_RIGHT);
        VBox card = new VBox(12, logo, title, sub);
        if (local) card.getChildren().addAll(useLocal, localStatus, new Label(I18n.t("login.orOwnServer")));
        card.getChildren().addAll(server, user, pass, error, loginRow, new Label(I18n.t("login.or")), demo, help);
        card.setAlignment(Pos.CENTER);
        card.getStyleClass().addAll("login-card", "card");
        card.setMaxSize(420, USE_PREF_SIZE);
        getChildren().add(card);
    }

    private static void startLocalServer(Welcome welcome, Button useLocal, Button login, Label localStatus, Label error) {
        useLocal.setDisable(true);
        login.setDisable(true);
        Nodes.show(error, false);
        var _ = welcome.useLocal(msg -> Platform.runLater(() -> localStatus.setText(msg)))
                .whenComplete((started, err) -> Platform.runLater(() -> {
                    if (err == null) return; // whoever shows the chats heard the sign-in
                    useLocal.setDisable(false);
                    login.setDisable(false);
                    localStatus.setText("");
                    showError(error, LoginTexts.rootMessage(err));
                }));
    }

    private static Button demoButton(Welcome welcome, Label error) {
        Button demo = new Button(I18n.t("login.tryDemo"));
        demo.getStyleClass().add("secondary-button");
        demo.setMaxWidth(Double.MAX_VALUE);
        demo.setOnAction(e -> {
            var _ = welcome.demo().whenComplete((started, err) -> {
                if (err != null) Platform.runLater(() -> showError(error, LoginTexts.rootMessage(err)));
            });
        });
        return demo;
    }

    private static Hyperlink helpLink(Consumer<String> openLink) {
        Hyperlink help = new Hyperlink(I18n.t("login.noServerHelp"));
        help.getStyleClass().add("login-help");
        help.setOnAction(e -> openLink.accept("https://github.com/vaoan/unichat/blob/main/docs/BRIDGES.md"));
        return help;
    }

    private static void showError(Label l, String text) {
        l.setText(text);
        Nodes.show(l, true);
    }
}
