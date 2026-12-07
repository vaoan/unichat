package app.unichat.ui.settings;

import app.unichat.cloud.Cloud;
import app.unichat.cloud.CloudAccount;
import app.unichat.cloud.CloudAccount.Service;
import app.unichat.cloud.DropboxLogin;
import app.unichat.cloud.PCloudLogin;
import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.ui.Browser;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;

import static app.unichat.ui.settings.SettingsForm.actions;
import static app.unichat.ui.settings.SettingsForm.chips;
import static app.unichat.ui.settings.SettingsForm.group;
import static app.unichat.ui.settings.SettingsForm.stacked;

/**
 * Connecting the person's cloud account: the service, then its browser sign-in (pCloud, Dropbox) or its address, login
 * and secret (WebDAV), tried before it's kept. Ajustes → Nube and "Recuperar desde la nube" show the same form.
 */
final class CloudConnectForm {
    private CloudConnectForm() {}

    /**
     * Which service. pCloud: "Conectar con pCloud" signs in in the browser (works with two-step verification); the rest:
     * address (typed only for "Otro"), login and password or key, tried by "Conectar". Connected, the account is saved
     * and said, then {@code connected} runs (on the FX thread).
     */
    static Node build(Consumer<String> toast, Runnable connected) {
        Service[] chosen = {Service.PCLOUD};
        Label status = Labels.help("");
        Nodes.show(status, false);
        Consumer<CloudAccount> tryIt = a -> {
            say(status, I18n.t("settings.cloud.trying"));
            var _ = Cloud.verify(a).whenComplete((ok, err) -> Platform.runLater(() -> {
                if (err != null) {
                    say(status, I18n.t("settings.cloud.failed", Errors.message(Errors.unwrap(err))));
                    return;
                }
                ok.save();
                toast.accept(I18n.t("settings.cloud.connected", I18n.t("settings.cloud.service." + ok.service().name())));
                connected.run();
            }));
        };
        Node pcloud = signInForm(PCLOUD, status, tryIt);
        Node dropbox = signInForm(DROPBOX, status, tryIt);
        Node dav = davForm(chosen, status, tryIt);
        Node services = chips(I18n.t("settings.cloud.service"), List.of(Service.values()),
                s -> I18n.t("settings.cloud.service." + s.name()), Service.PCLOUD, s -> {
                    chosen[0] = s;
                    Nodes.show(pcloud, s == Service.PCLOUD);
                    Nodes.show(dropbox, s == Service.DROPBOX);
                    Nodes.show(dav, s == Service.ICEDRIVE || s == Service.OTHER);
                    if (dav.lookup(".cloud-url") instanceof TextField url) {
                        url.setDisable(s != Service.OTHER);
                        url.setText(s.url == null ? "" : s.url);
                    }
                    if (dav.lookup(".cloud-secret-help") instanceof Label help) help.setText(I18n.t("settings.cloud.secretHelp." + s.name()));
                });
        Nodes.show(dav, false);
        Nodes.show(dropbox, false);
        return group(I18n.t("settings.cloud.account"), stacked(I18n.t("settings.cloud.service"), null, services), pcloud, dropbox, dav,
                actions(status));
    }

    /** Opens a web page in the person's browser; tests put a recorder here. */
    static Consumer<String> browser = Browser::open; // NOPMD: MutableStaticState, a seam tests swap

    /**
     * A service signed in to through the browser: its app's key (until Unichat's own is set), the page where the person
     * gets one (null: only said in the help), and how to start.
     */
    private record SignIn(Service service, String keySetting, java.util.function.Supplier<String> key, @Nullable String keyPage, Start start) {}

    @FunctionalInterface
    private interface Start {
        java.util.concurrent.CompletableFuture<CloudAccount> start(String key, Consumer<java.net.URI> browser) throws java.io.IOException;
    }

    private static final SignIn PCLOUD = new SignIn(Service.PCLOUD, "cloud.pcloudClientId", PCloudLogin::clientId, null, PCloudLogin::start);
    private static final SignIn DROPBOX = new SignIn(Service.DROPBOX, "cloud.dropboxAppKey", DropboxLogin::appKey, DropboxLogin.APPS,
            DropboxLogin::start);

    /**
     * "Conectar con …": the browser opens the service's page; "Cancelar" while it waits there. Without the app's key it
     * opens the page where the person gets one instead, and says so.
     */
    private static Node signInForm(SignIn how, Label status, Consumer<CloudAccount> tryIt) {
        String name = how.service().name();
        TextField key = new TextField(Settings.get().getString(how.keySetting(), ""));
        key.setAccessibleText(I18n.t("settings.cloud.appKey." + name));
        String redirect = how.service() == Service.DROPBOX ? DropboxLogin.REDIRECT : PCloudLogin.REDIRECT;
        Node keyRow = stacked(I18n.t("settings.cloud.appKey." + name), I18n.t("settings.cloud.appKeyHelp." + name, redirect), key);
        Nodes.show(keyRow, how.key().get().isEmpty() || !Settings.get().getString(how.keySetting(), "").isEmpty());
        Button connect = new Button(I18n.t("settings.cloud.connectWith", I18n.t("settings.cloud.service." + name)));
        connect.getStyleClass().add("primary-button");
        Button cancel = new Button(I18n.t("folders.dialog.cancel"));
        cancel.getStyleClass().add("secondary-button");
        Nodes.show(cancel, false);
        java.util.concurrent.CompletableFuture<?>[] waiting = {null};
        connect.setOnAction(e -> {
            Settings.get().set(how.keySetting(), key.getText().isBlank() ? null : key.getText().strip());
            if (how.key().get().isEmpty()) {
                say(status, I18n.t("settings.cloud.noAppKey." + name));
                if (how.keyPage() != null) browser.accept(how.keyPage());
                return;
            }
            try {
                var login = how.start().start(how.key().get(), uri -> browser.accept(uri.toString()));
                waiting[0] = login;
                connect.setDisable(true);
                Nodes.show(cancel, true);
                say(status, I18n.t("settings.cloud.inBrowser"));
                var _ = login.whenComplete((a, err) -> Platform.runLater(() -> {
                    connect.setDisable(false);
                    Nodes.show(cancel, false);
                    if (err instanceof java.util.concurrent.CancellationException) say(status, "");
                    else if (err != null) say(status, I18n.t("settings.cloud.failed", Errors.message(Errors.unwrap(err))));
                    else tryIt.accept(a);
                }));
            } catch (java.io.IOException ex) {
                say(status, I18n.t("settings.cloud.portBusy", PCloudLogin.PORT));
            }
        });
        cancel.setOnAction(e -> {
            if (waiting[0] != null) waiting[0].cancel(false);
        });
        cancelWhenGone(connect, () -> waiting[0]);
        Label help = Labels.help(I18n.t("settings.cloud.signInHelp." + name));
        return new VBox(keyRow, actions(new VBox(8, help, new FlowPane(8, 6, connect, cancel))));
    }

    /**
     * A sign-in waiting in the browser is cancelled when its page goes (another page of Ajustes) or its window closes:
     * nobody is left to hear it, and it holds the port the next one needs.
     */
    static void cancelWhenGone(Node page, java.util.function.Supplier<java.util.concurrent.Future<?>> waiting) {
        page.sceneProperty().flatMap(javafx.scene.Scene::windowProperty).flatMap(javafx.stage.Window::showingProperty).orElse(false)
                .addListener((o, was, showing) -> {
                    java.util.concurrent.Future<?> w = waiting.get();
                    if (!showing && w != null) w.cancel(false);
                });
    }

    /** Address, login and password or key for a WebDAV service; "Conectar" tries them. */
    private static Node davForm(Service[] chosen, Label status, Consumer<CloudAccount> tryIt) {
        TextField url = new TextField();
        url.getStyleClass().add("cloud-url");
        url.setPromptText("https://…");
        TextField user = new TextField();
        user.setPromptText(I18n.t("settings.cloud.userPrompt"));
        PasswordField secret = new PasswordField();
        Label secretHelp = Labels.help("");
        secretHelp.getStyleClass().add("cloud-secret-help");
        Button connect = new Button(I18n.t("settings.cloud.connect"));
        connect.getStyleClass().add("primary-button");
        connect.setOnAction(e -> {
            CloudAccount a = new CloudAccount(chosen[0], url.getText().strip(), user.getText().strip(), secret.getText());
            if (a.url().isEmpty() || a.user().isEmpty() || a.secret().isEmpty()) {
                say(status, I18n.t("settings.cloud.missing"));
                return;
            }
            tryIt.accept(a);
        });
        url.setAccessibleText(I18n.t("settings.cloud.url"));
        user.setAccessibleText(I18n.t("settings.cloud.user"));
        secret.setAccessibleText(I18n.t("settings.cloud.secret"));
        return new VBox(stacked(I18n.t("settings.cloud.url"), null, url),
                stacked(I18n.t("settings.cloud.user"), null, user),
                stacked(I18n.t("settings.cloud.secret"), null, new VBox(4, secret, secretHelp)),
                actions(connect));
    }

    private static void say(Label status, String text) {
        status.setText(text);
        Nodes.show(status, true);
    }
}
