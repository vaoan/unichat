package app.unichat.ui.login;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.Core;
import app.unichat.model.Network;
import app.unichat.service.Accounts;
import app.unichat.service.BridgeAccess;
import app.unichat.service.ChatService;
import app.unichat.service.SignInTexts;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import app.unichat.ui.LoadingView;
import app.unichat.ui.NetworkIcons;
import app.unichat.ui.Nodes;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

/**
 * Adding an account, as this window draws it until the sign-in is the core's ({@code Sheet(SETTINGS, network,
 * "addAccount")}): pick a network (one per row, any number of accounts per network), then a login wizard that drives
 * the bridge behind the scenes, shows its QR code, asks for cookies/e-mail/codes and says when the account is
 * connected. The accounts' list is the core's page ({@code service/pages/AccountsPage}); going back to it is
 * {@code toList}.
 */
public final class AccountsPane extends VBox {
    private final ChatService svc;
    private final Consumer<String> toast;
    private final Consumer<String> openChatId;
    private final Runnable toList;
    private final StackPane body = new StackPane();
    private final Label title = new Label();
    private final Button back;
    private @Nullable Runnable onBack;
    private @Nullable LoginWizard wizard;
    private final LoginChoosers choosers;
    private final LoginWizard.Navigation navigation = new LoginWizard.Navigation() {
        @Override public void openBotChat(String chatId) {
            dispose();
            openChatId.accept(chatId);
        }
        @Override public void showPicker() { AccountsPane.this.showPicker(); }
        @Override public void showList() { AccountsPane.this.showList(); }
        @Override public void startLogin(Network n) { AccountsPane.this.startLogin(n); }
        @Override public void setBack(Runnable action) { onBack = action; }
    };

    /** @param toList shows the core's accounts page again (the sign-in done, or left with its back button) */
    public AccountsPane(ChatService svc, Consumer<String> toast, Consumer<String> openChatId, Runnable toList) {
        this.svc = svc;
        this.toast = toast;
        this.openChatId = openChatId;
        this.toList = toList;
        this.choosers = new LoginChoosers(svc, toast, this::setView, this::getScene, () -> wizard);
        getStyleClass().add("accounts-sheet");
        setSpacing(14);

        title.getStyleClass().add("sheet-title");
        back = Icons.iconButton(Icons.BACK, I18n.t("common.back"), () -> {
            Runnable action = onBack;
            if (action != null) action.run();
        });
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox head = new HBox(6, back, title, grow);
        head.setAlignment(Pos.CENTER_LEFT);
        setVgrow(body, Priority.ALWAYS);
        getChildren().addAll(head, body);
        showPicker();
    }

    /** Stops listening to the service; called when the sheet closes. */
    public void dispose() {
        LoginWizard w = wizard;
        if (w != null) w.dispose();
        wizard = null;
        BridgeLoginPane pane = bridgeLogin;
        if (pane != null) pane.dispose();
        bridgeLogin = null;
    }

    /** The dynamic login on screen (local server), if any. */
    private @Nullable BridgeLoginPane bridgeLogin;

    private void setView(String heading, Node content, @Nullable Runnable backAction) {
        title.setText(heading);
        onBack = backAction;
        Nodes.show(back, backAction != null);
        body.getChildren().setAll(content);
    }

    /** Back to the core's accounts page. */
    public void showList() {
        dispose();
        toList.run();
    }

    // ------------------------------------------------------------------ 2. network picker

    public void showPicker() {
        dispose();
        VBox rows = new VBox(0);
        rows.getStyleClass().add("settings-group");
        List<Network> available = svc.availableNetworks();
        for (Network n : Network.values()) {
            if (!n.isBridged()) continue;
            boolean ok = available.contains(n);
            int count = Accounts.of(svc, n).size();
            Label icon = networkIcon(n, 34);
            Label name = new Label(n.displayName());
            name.getStyleClass().add("settings-label");
            Label method = new Label(ok ? SignInTexts.method(n) : I18n.t("accounts.bridgeMissing"));
            method.getStyleClass().add("settings-help");
            VBox text = new VBox(2, name, method);
            HBox.setHgrow(text, Priority.ALWAYS);
            HBox row = new HBox(12, icon, text);
            if (count > 0) {
                Label c = new Label(I18n.n("accounts.connectedCount", count));
                c.getStyleClass().addAll("status-pill", "ok");
                c.setMinWidth(USE_PREF_SIZE);
                row.getChildren().add(c);
            }
            row.getChildren().add(Icons.icon(Icons.BACK, 14));
            row.getChildren().get(row.getChildren().size() - 1).setRotate(180);
            row.setAlignment(Pos.CENTER_LEFT);
            Button b = new Button();
            b.setGraphic(row);
            b.setMaxWidth(Double.MAX_VALUE);
            row.prefWidthProperty().bind(b.widthProperty().subtract(24));
            b.getStyleClass().add("picker-row");
            b.setDisable(!ok);
            b.setAccessibleText(n.displayName() + ", " + method.getText() + (count > 0 ? ", " + I18n.t("accounts.connectedA11y", count) : ""));
            b.setOnAction(e -> startLogin(n));
            rows.getChildren().add(b);
        }
        ScrollPane scroll = new ScrollPane(rows);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("sheet-scroll");
        setVgrow(scroll, Priority.ALWAYS);
        Label sub = new Label(I18n.t("accounts.pickNetwork"));
        sub.setWrapText(true);
        sub.getStyleClass().add("sheet-subtitle");
        sub.setMinHeight(USE_PREF_SIZE);
        // Unofficial bridges: said once, calmly, before the person picks a network (the same text is in Acerca de).
        Label risk = Labels.help(I18n.t("accounts.riskNotice"));
        risk.getStyleClass().add("risk-notice");
        risk.setMinHeight(USE_PREF_SIZE);
        setView(I18n.t("accounts.add"), new VBox(12, sub, risk, scroll), this::showList);
    }

    // ------------------------------------------------------------------ 3. login wizard

    /** Opens the wizard for {@code n} directly (rail click on an unconnected network). */
    public void startLogin(Network n) {
        dispose();
        // Local server: the bridge itself says how to log in (always up to date). Otherwise: the bot chat.
        BridgeAccess m = svc.bridgeAccess();
        if (m != null && m.bridgeLogin(n) != null) {
            if (n == Network.TELEGRAM && !Core.telegramKeys().saved()) {
                // Telegram won't run without the person's own keys: ask here, not as an error afterwards.
                setView(I18n.t("login.connectTitle", "Telegram"), new TelegramKeysForm(I18n.t("accounts.saveContinue"), () -> startBridgeLogin(m, n)), this::showPicker);
                return;
            }
            startBridgeLogin(m, n);
            return;
        }
        startBotLogin(n);
    }

    private void startBridgeLogin(BridgeAccess m, Network n) {
        LoadingView loading = new LoadingView(I18n.t("accounts.preparing", n.displayName()));
        setView(I18n.t("login.connectTitle", n.displayName()), loading, this::showPicker);
        Thread.ofVirtual().name("prepare-bridge").start(() -> {
            try {
                m.prepareBridge(n);
                Platform.runLater(() -> {
                    if (getScene() == null) return;
                    BridgeSignIn api = m.bridgeLogin(n);
                    if (api == null) { // gone once prepared: said as a failed login step says it
                        loading.fail(I18n.t("login.pane.failed", n.displayName()));
                        return;
                    }
                    BridgeLoginPane pane = new BridgeLoginPane(n, api, () -> Nodes.window(this),
                            () -> {
                                m.loginFinished(n);
                                dispose();
                                showList();
                                toast.accept(I18n.t("login.wizard.connected", n.displayName()));
                            },
                            () -> {
                                dispose();
                                startBotLogin(n);
                            });
                    bridgeLogin = pane;
                    setView(I18n.t("login.connectTitle", n.displayName()), pane, () -> {
                        dispose();
                        showPicker();
                    });
                });
            } catch (Exception e) {
                Platform.runLater(() -> loading.fail(I18n.t("accounts.prepareFailed", n.displayName(), Errors.shown(e))));
            }
        });
    }

    private void startBotLogin(Network n) {
        LoadingView loading = new LoadingView(I18n.t("accounts.preparingLogin", n.displayName()));
        setView(I18n.t("login.connectTitle", n.displayName()), loading, this::showPicker);
        Instant since = Instant.now().minusSeconds(2);
        var _ = svc.addAccount(n).whenComplete((botChatId, err) -> Platform.runLater(() -> {
            if (err != null) {
                loading.fail(I18n.t("accounts.startFailed", Errors.shown(err)));
                return;
            }
            LoginWizard w = new LoginWizard(svc, toast, navigation, n, botChatId, since);
            wizard = w;
            Runnable cancel = () -> {
                w.cancel();
                showPicker();
            };
            if (Core.browserSignIn().isCookieNetwork(n)) {
                choosers.showCookieSources(n, botChatId, cancel);
            } else if (n == Network.DISCORD) {
                choosers.showDiscordChoice(n, botChatId, cancel);
            } else {
                setView(I18n.t("login.connectTitle", n.displayName()), w.root, cancel);
            }
        }));
    }

    static Label networkIcon(Network n, double size) {
        return NetworkIcons.tile(n, size, "network-tile-icon");
    }
}
