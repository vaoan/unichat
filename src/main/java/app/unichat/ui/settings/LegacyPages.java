package app.unichat.ui.settings;

import app.unichat.api.Core;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Labels;
import app.unichat.ui.chats.Avatar;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.function.Consumer;

import static app.unichat.ui.settings.SettingsForm.group;
import static app.unichat.ui.settings.SettingsForm.page;
import static app.unichat.ui.settings.SettingsForm.row;

/**
 * The settings pages this window still builds itself while they move to the core, one by one ({@code SettingsWindow.OWN});
 * it goes once the last has moved.
 */
final class LegacyPages {
    private LegacyPages() {}

    static Node build(String id, ChatService svc, Stage stage, Runnable onLogout, Consumer<String> toast) {
        return switch (id) {
            case "networks" -> NetworksPage.build(svc, toast);
            case "cloud" -> CloudPage.build(toast);
            case "ai" -> AiReplyPage.build();
            default -> accountPage(svc, () -> {
                stage.close();
                onLogout.run();
            });
        };
    }

    private static Node accountPage(ChatService svc, Runnable logout) {
        Avatar a = new Avatar(64);
        a.set(svc.myDisplayName(), svc.myUserId(), null, svc);
        Label name = new Label(svc.myDisplayName());
        name.getStyleClass().add("settings-title");
        Label id = new Label(svc.myUserId());
        id.getStyleClass().add("settings-help");
        Label backend = Labels.help("demo".equals(Core.preferences().backend())
                ? I18n.t("settings.profile.demo")
                : I18n.t("settings.profile.server", Core.preferences().homeserver()));
        HBox who = new HBox(16, a, new VBox(4, name, id, backend));
        who.setAlignment(Pos.CENTER_LEFT);
        Button out = new Button(I18n.t("settings.profile.logout"));
        out.getStyleClass().add("danger-button");
        out.setOnAction(e -> logout.run());
        return page(I18n.t("settings.nav.profile"), who, group(I18n.t("settings.profile.session"), row(I18n.t("settings.profile.logoutRow"),
                I18n.t("settings.profile.logoutHelp"), out)));
    }
}
