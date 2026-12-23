package app.unichat.ui.settings;

import app.unichat.api.Core;
import app.unichat.api.GifProviderInfo;
import app.unichat.api.Preferences;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Browser;
import app.unichat.ui.Labels;
import app.unichat.ui.chats.Avatar;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

import java.util.List;
import java.util.function.Consumer;

import static app.unichat.ui.settings.SettingsForm.group;
import static app.unichat.ui.settings.SettingsForm.page;
import static app.unichat.ui.settings.SettingsForm.row;
import static app.unichat.ui.settings.SettingsForm.toggle;

/**
 * The settings pages this window still builds itself while they move to the core, one by one ({@code SettingsWindow.OWN});
 * it goes once the last has moved.
 */
final class LegacyPages {
    private LegacyPages() {}

    static Node build(String id, ChatService svc, Stage stage, Runnable onAppearanceChanged, Runnable onLogout, Consumer<String> toast) {
        return switch (id) {
            case "appearance" -> AppearancePages.appearance(onAppearanceChanged);
            case "accessibility" -> AppearancePages.accessibility(onAppearanceChanged);
            case "privacy" -> PrivacyPage.build();
            case "networks" -> NetworksPage.build(svc, toast);
            case "cloud" -> CloudPage.build(toast);
            case "speech" -> SpeechPage.build();
            case "ai" -> AiReplyPage.build();
            case "gifs" -> gifsPage();
            case "about" -> AboutPage.build();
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

    /**
     * GIF search providers: each one on/off with the user's own free key. Only the search text goes to them.
     * Adding a provider = an adapter + a line in the core's GifProviders.
     */
    private static Node gifsPage() {
        Preferences s = Core.preferences();
        List<Node> groups = new java.util.ArrayList<>();
        Label intro = Labels.help(I18n.t("settings.gifs.intro"));
        groups.add(intro);
        for (GifProviderInfo k : Core.gifs().providers()) {
            String enabledKey = "gif." + k.id() + ".enabled";
            String keyKey = "gif." + k.id() + ".key";
            PasswordField key = new PasswordField();
            key.setText(s.getString(keyKey, ""));
            key.setPromptText(I18n.t("settings.gifs.keyPrompt"));
            key.setAccessibleText(I18n.t("settings.gifs.keyOf", k.name()));
            key.textProperty().addListener((o, a, b) -> s.set(keyKey, b.strip()));
            javafx.scene.control.Hyperlink get = new javafx.scene.control.Hyperlink(I18n.t("settings.gifs.getKey"));
            get.setAccessibleText(I18n.t("settings.gifs.getKeyOf", k.name()));
            get.setOnAction(e -> Browser.open(k.keyUrl())); // the address is in the tooltip too
            get.setTooltip(new javafx.scene.control.Tooltip(k.keyUrl()));
            groups.add(group(k.name(),
                    row(I18n.t("settings.gifs.use", k.name()), null, toggle("true".equals(s.getString(enabledKey, "false")), v -> s.set(enabledKey, v.toString()))),
                    row(I18n.t("settings.gifs.key"), null, key),
                    row(I18n.t("settings.gifs.noKey"), k.keyUrl(), get)));
        }
        return page(I18n.t("settings.nav.gifs"), groups.toArray(new Node[0]));
    }
}
