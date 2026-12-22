package app.unichat.ui.settings;

import app.unichat.service.CloudTexts;
import app.unichat.api.CloudSync;

import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import app.unichat.ui.Showing;
import app.unichat.api.CloudAccounts;
import app.unichat.api.Core;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

import static app.unichat.ui.settings.SettingsForm.group;
import static app.unichat.ui.settings.SettingsForm.page;
import static app.unichat.ui.settings.SettingsForm.row;
import static app.unichat.ui.settings.SettingsForm.stacked;
import static app.unichat.ui.settings.SettingsForm.toggle;

/**
 * Ajustes → Nube: the person's own storage (pCloud, Icedrive, any WebDAV). Connecting tries the login first and says
 * why it didn't work; once connected, what's kept the same everywhere and what goes up, and how the last round went.
 */
public final class CloudPage {
    /** The app's sync, given when the window is built; null in a session without one (the demo). */
    private static @Nullable CloudSync cloud;

    private CloudPage() {}

    /** Told when the session's cloud is given or taken (any thread): a page open meanwhile follows the new one. */
    private static final List<Runnable> USED = new CopyOnWriteArrayList<>();

    public static void use(@Nullable CloudSync c) {
        cloud = c;
        for (Runnable r : USED) r.run();
    }

    /** {@code r} told each time {@link #use} is called, until {@link #removeUseListener}. */
    public static void addUseListener(Runnable r) {
        USED.add(r);
    }

    public static void removeUseListener(Runnable r) {
        USED.remove(r);
    }

    /** The session's cloud, null without one (the demo): what "Recuperar desde la nube" works with. */
    public static @Nullable CloudSync current() {
        return cloud;
    }

    static Node build(Consumer<String> toast) {
        Label intro = Labels.help(I18n.t("settings.cloud.intro"));
        if (cloud == null) return page(I18n.t("settings.nav.cloud"), intro, Labels.help(I18n.t("settings.cloud.unavailable")));
        VBox account = new VBox();
        Runnable[] redraw = {null};
        redraw[0] = () -> {
            CloudSync now = cloud; // the session's now: the page may outlive the one it was built in
            if (now == null) return;
            CloudAccounts.Connected saved = Core.cloudAccounts().saved();
            if (saved == null) account.getChildren().setAll(CloudConnectForm.build(toast, () -> {
                CloudSync c = cloud; // the session's when it connected
                if (c != null) { var _ = c.syncNow(); }
                redraw[0].run();
            }));
            else account.getChildren().setAll(new VBox(16, connected(now, saved, redraw[0]), VaultPage.build(now)));
        };
        redraw[0].run();
        return page(I18n.t("settings.nav.cloud"), intro, account,
                group(I18n.t("settings.cloud.what"),
                        row(I18n.t("settings.cloud.settings"), I18n.t("settings.cloud.settingsHelp"),
                                toggle(Core.cloudAccounts().settings(), Core.cloudAccounts()::setSettings)),
                        row(I18n.t("settings.cloud.media"), I18n.t("settings.cloud.mediaHelp"),
                                toggle(Core.cloudAccounts().media(), Core.cloudAccounts()::setMedia))));
    }

    /**
     * Who's connected, how the last round went (kept current while shown), "Sincronizar ahora" and "Desconectar". {@code c} is this
     * page's: the field may be another session's (or none) by the time a round tells.
     */
    private static Node connected(CloudSync c, CloudAccounts.Connected a, Runnable redraw) {
        Label who = new Label(I18n.t("settings.cloud.as", I18n.t("settings.cloud.service." + a.service().name()), a.user()));
        who.setWrapText(true);
        who.setMinHeight(Region.USE_PREF_SIZE);
        Label state = new Label();
        state.setWrapText(true);
        state.setMinHeight(Region.USE_PREF_SIZE);
        javafx.scene.control.ProgressBar working = new javafx.scene.control.ProgressBar();
        working.setMaxWidth(Double.MAX_VALUE);
        Showing.spinWhileSeen(working);
        Button now = new Button(I18n.t("settings.cloud.syncNow"));
        Button verify = new Button(I18n.t("settings.cloud.verifyNow"));
        verify.getStyleClass().add("secondary-button");
        Runnable show = () -> {
            CloudSync.Status st = c.status();
            state.setText(statusText(st, Instant.now()));
            CloudSync.Activity act = st.now();
            Nodes.show(working, act != null);
            boolean counted = act != null && (act.step() == CloudSync.Step.UPLOADING || act.step() == CloudSync.Step.VERIFYING);
            if (act != null) working.setProgress(counted && act.total() > 0 ? (double) act.done() / act.total()
                    : javafx.scene.control.ProgressBar.INDETERMINATE_PROGRESS);
            working.setAccessibleText(state.getText());
            now.setDisable(act != null); // one round at a time
            verify.setDisable(act != null);
        };
        Runnable listener = () -> Platform.runLater(show);
        // Only while it can be seen: a closed window keeps its scene, and its page kept hearing every round. Seen again
        // (restored, unlocked) it draws what it missed at once, or it kept saying "syncing" with its buttons off.
        Showing.whileShowing(state, () -> {
            c.addListener(listener);
            show.run();
        }, () -> c.removeListener(listener));
        show.run();
        now.getStyleClass().add("secondary-button");
        now.setOnAction(e -> {
            now.setDisable(true);
            state.setText(I18n.t("settings.cloud.syncing"));
            var _ = c.syncNow();
        });
        verify.setOnAction(e -> {
            verify.setDisable(true);
            now.setDisable(true);
            var _ = c.verifyNow();
        });
        Button off = new Button(I18n.t("settings.cloud.disconnect"));
        off.getStyleClass().add("secondary-button");
        off.setOnAction(e -> {
            Core.cloudAccounts().forget();
            redraw.run();
        });
        return group(I18n.t("settings.cloud.account"), stacked(I18n.t("settings.cloud.connectedTitle"), null,
                new VBox(8, who, state, working, new FlowPane(8, 6, now, verify, off))));
    }

    /** "Al día · hace 2 min · 28 archivos subidos", or the step going on (CloudTexts). */
    static String statusText(CloudSync.Status s, Instant now) {
        return CloudTexts.status(s, now);
    }
}
