package app.unichat.ui.settings;

import app.unichat.service.CloudTexts;
import app.unichat.api.CloudSync;

import app.unichat.api.Core;
import app.unichat.model.Network;
import app.unichat.service.BridgeAccess;
import app.unichat.service.ChatService;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import app.unichat.ui.Showing;
import app.unichat.ui.login.MissingHere;
import app.unichat.ui.login.MissingHereList;
import app.unichat.ui.login.SharedSignInLines;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static app.unichat.ui.settings.SettingsForm.actions;
import static app.unichat.ui.settings.SettingsForm.group;
import static app.unichat.ui.settings.SettingsForm.stacked;

/**
 * "Recuperar desde la nube" on a fresh Unichat: connect the cloud (skipped when one is), a first round, then by how the
 * vault stands here: open, what came and the accounts signing in by themselves; there but not open, its form (the same
 * as Ajustes → Nube → Bóveda's); none, what came plain and that sessions travel only in a vault, with where to make one.
 * Listens to the cloud only while shown, reading its status in the UI thread's turn; a step under way (the connect form,
 * a round it waits for) is never redrawn by a round.
 */
public final class RecoverPane extends VBox {
    private final CloudSync cloud;
    private final ChatService svc;
    private final Consumer<String> toast;
    private final VBox body = new VBox(16);
    private Consumer<Network> again = n -> { };
    /** The state last drawn: a round finding another draws it, unless {@link #inStep}. */
    private CloudSync.@Nullable VaultState shown;
    private boolean inStep;
    /** Which wait is the last asked for: an older answer draws nothing. */
    private int asked;
    private @Nullable SharedSignInLines lines;
    private final VBox signIns = new VBox(8);
    private @Nullable MissingHereList missing;
    /** Its last step: what the other computers have and this one doesn't, while there's any. */
    private final VBox missingBox = new VBox(8);

    public RecoverPane(CloudSync cloud, ChatService svc, Consumer<String> toast) {
        this.cloud = cloud;
        this.svc = svc;
        this.toast = toast;
        getStyleClass().add("recover-pane");
        setSpacing(16);
        getChildren().addAll(Labels.help(I18n.t("recover.intro")), body);
        Runnable listener = () -> Platform.runLater(this::stateMaybeChanged);
        Showing.whileShowing(body, () -> {
            cloud.addListener(listener);
            stateMaybeChanged();
        }, () -> cloud.removeListener(listener));
        if (Core.cloudAccounts().saved() == null) connect();
        else round();
    }

    /** Whether there's anything to recover into: a session with its own cloud and bridges (never the demo). */
    public static boolean offered(ChatService svc) {
        return svc.bridgeAccess() != null && CloudPage.current() != null;
    }

    /** What "Iniciar sesión de nuevo" on an account that failed to sign in by itself starts. */
    public void onSignInAgain(Consumer<Network> start) {
        again = start;
    }

    /** The accounts changed: the sign-in lines drawn again, unless a PIN is being typed or a warning is open. FX thread. */
    public void refresh() {
        SharedSignInLines l = lines;
        MissingHereList m = missing;
        if (shown == CloudSync.VaultState.OPEN && (l == null || !l.typing()) && (m == null || !m.asking())) drawSignIns();
    }

    private void stateMaybeChanged() {
        CloudSync.Status s = cloud.status();
        if (!inStep && shown != null && s.connected() && s.vault() != shown) drawState();
    }

    private void connect() {
        inStep = true;
        show(CloudConnectForm.build(toast, this::round));
    }

    /** A round, then what it found. */
    private void round() {
        inStep = true;
        int mine = ++asked;
        ProgressBar working = new ProgressBar();
        working.setMaxWidth(Double.MAX_VALUE);
        working.setAccessibleText(I18n.t("recover.reading"));
        Showing.spinWhileSeen(working);
        show(actions(new VBox(8, Labels.help(I18n.t("recover.reading")), working)));
        var _ = cloud.syncNow().whenComplete((s, err) -> Platform.runLater(() -> {
            if (mine == asked) drawState();
        }));
    }

    /** What the cloud's status says now (read here, never one handed from another thread). */
    private void drawState() {
        inStep = false;
        CloudSync.Status s = cloud.status();
        String error = s.error();
        if (error != null || !s.connected()) {
            shown = null;
            show(line(I18n.t("recover.failed", error == null ? I18n.t("recover.notConnected") : error)), retry());
            return;
        }
        shown = s.vault();
        switch (s.vault()) {
            case OPEN -> drawApplied(true);
            case NONE -> drawApplied(false);
            case LOCKED -> drawLocked(I18n.t("recover.locked"));
            case DECLINED -> drawLocked(I18n.t("settings.vault.declined"));
            case REMOVED -> drawLocked(I18n.t("settings.vault.removed"));
            case UNRECOGNIZED -> drawLocked(I18n.t("settings.vault.unrecognized"));
            case MISSING -> show(line(I18n.t("settings.vault.missing")), line(I18n.t("recover.seeCloud")));
        }
    }

    /** The vault there, not open here: its ways in, as Ajustes → Nube → Bóveda asks for them. */
    private void drawLocked(String why) {
        int mine = ++asked;
        show(line(why));
        var _ = cloud.vault().vaultView().whenComplete((v, err) -> Platform.runLater(() -> {
            if (mine != asked) return;
            if (err != null) {
                show(line(I18n.t("settings.vault.unreadable", Errors.message(Errors.unwrap(err)))), retry());
                return;
            }
            show(line(why), group(I18n.t("settings.vault.title"), new VaultOpenForm(cloud, v.ways(), this::round)));
        }));
    }

    /**
     * What came, by part, as the state carries them (a part the round's notice says didn't open is marked, never ticked);
     * open, the accounts signing in; none, that sessions need a vault.
     */
    private void drawApplied(boolean open) {
        VBox came = new VBox(6);
        for (CloudTexts.Came p : CloudTexts.came(open, Core.cloudAccounts().settings(), Core.cloudAccounts().media(), cloud.status().vaultNotice())) {
            Label l = new Label(CloudTexts.cameLine(p));
            l.setWrapText(true);
            l.setMinHeight(USE_PREF_SIZE);
            l.setAccessibleText(CloudTexts.cameText(p));
            if (!p.opened()) l.getStyleClass().add("recover-unopened");
            came.getChildren().add(l);
        }
        List<Node> rows = new ArrayList<>(List.of(stacked(I18n.t("recover.applied"), I18n.t("recover.appliedHelp"), came)));
        if (open) {
            drawSignIns();
            rows.add(stacked(I18n.t("recover.signInsTitle"), I18n.t("recover.signingIn"), signIns));
        } else {
            Button look = new Button(I18n.t("recover.lookAgain"));
            look.getStyleClass().add("secondary-button");
            look.setOnAction(e -> round());
            Nodes.enterFires(look);
            rows.add(stacked(I18n.t("recover.noVaultTitle"), I18n.t("recover.noVault"), look));
        }
        Node applied = group(I18n.t("recover.title"), rows.toArray(new Node[0]));
        if (open) show(applied, missingBox); // under what came, a group of its own
        else show(applied);
    }

    private void drawSignIns() {
        lines = null;
        signIns.getChildren().clear();
        BridgeAccess m = svc.bridgeAccess();
        if (m != null && !m.sharedSignIns().isEmpty()) {
            SharedSignInLines l = new SharedSignInLines(m.sharedSignIns(), again, m.sharedSignIn(), toast);
            lines = l;
            signIns.getChildren().add(l);
        }
        missing = null;
        missingBox.getChildren().clear();
        List<MissingHere.Item> items = MissingHere.of(cloud.computers(), svc);
        Nodes.show(missingBox, !items.isEmpty());
        if (!items.isEmpty()) {
            MissingHereList list = new MissingHereList(items, again, Instant.now());
            missing = list;
            missingBox.getChildren().add(list);
        }
    }

    private void show(Node... rows) {
        body.getChildren().setAll(rows);
    }

    private Node retry() {
        Button b = new Button(I18n.t("settings.vault.retry"));
        b.getStyleClass().add("secondary-button");
        b.setOnAction(e -> round());
        Nodes.enterFires(b);
        return actions(b);
    }

    private static Node line(String text) {
        return actions(Labels.help(text));
    }
}
