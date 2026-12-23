package app.unichat.ui.login;

import app.unichat.service.SignInTexts;
import app.unichat.support.Errors;

import app.unichat.api.CloudSync;

import app.unichat.api.BridgeSignIn;

import app.unichat.api.Core;

import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import app.unichat.ui.LoadingView;
import app.unichat.ui.NetworkIcons;
import app.unichat.ui.Nodes;
import app.unichat.ui.Showing;
import app.unichat.service.Accounts;
import app.unichat.ui.settings.CloudPage;
import app.unichat.ui.settings.RecoverPane;
import app.unichat.ui.settings.SettingsRow;
import javafx.scene.layout.FlowPane;
import app.unichat.ui.chats.ChatMenus;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.BridgeAccess;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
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
 * The settings page "accounts": every connected account one per row, "Agregar cuenta" (add account) → pick a network (one per row,
 * any number of accounts per network) → a login wizard that drives the bridge bot behind the scenes and shows
 * its QR code, asks for cookies/e-mail/codes, and confirms when the account is connected.
 */
public final class AccountsPane extends VBox {
    private final ChatService svc;
    private final Consumer<String> toast;
    private final Consumer<String> openChatId;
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

    public AccountsPane(ChatService svc, Consumer<String> toast, Consumer<String> openChatId) {
        this.svc = svc;
        this.toast = toast;
        this.openChatId = openChatId;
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
        showList();
        // A round reads the other computers' files again: what's missing here follows it while the page shows, on the
        // session's cloud of the moment (one given while the page is open too).
        Showing.whileShowing(this, () -> {
            CloudPage.addUseListener(onCloudGiven);
            followCloud();
        }, () -> {
            CloudPage.removeUseListener(onCloudGiven);
            unfollowCloud();
        });
    }

    @SuppressWarnings("UnnecessaryLambda") // one instance: the remove takes away what the add added
    private final Runnable onRound = () -> Platform.runLater(this::missingMaybeChanged);
    @SuppressWarnings("UnnecessaryLambda") // one instance: the remove takes away what the add added
    private final Runnable onCloudGiven = () -> Platform.runLater(this::followCloud);
    /** The cloud whose rounds the list follows now; null while none (or while the page can't be seen). */
    private @Nullable CloudSync followed;

    /** Follows the session's cloud now, and looks at what's missing with it. FX thread. */
    private void followCloud() {
        CloudSync now = CloudPage.current();
        if (now != followed) {
            unfollowCloud();
            if (now != null) now.addListener(onRound);
            followed = now;
        }
        missingMaybeChanged(); // what a round found while the page couldn't be seen
    }

    private void unfollowCloud() {
        CloudSync was = followed;
        if (was != null) was.removeListener(onRound);
        followed = null;
    }

    /** Stops listening to the service; called when the sheet closes. */
    public void dispose() {
        LoginWizard w = wizard;
        if (w != null) w.dispose();
        wizard = null;
        BridgeLoginPane pane = bridgeLogin;
        if (pane != null) pane.dispose();
        bridgeLogin = null;
        recover = null;
    }

    /** "Recuperar desde la nube" while it shows: told when the accounts change (its sign-in lines). */
    private @Nullable RecoverPane recover;

    /** The dynamic login on screen (local server), if any. */
    private @Nullable BridgeLoginPane bridgeLogin;

    /** The vault's sign-ins on the list, while there are any. */
    private @Nullable SharedSignInLines sharedLines;

    /** What's missing here as the list shows it, and its rows while there are any. */
    private List<MissingHere.Item> missingShown = List.of();
    private @Nullable MissingHereList missingList;

    /** Re-reads accounts if the list is showing (accountsChanged), unless a PIN is being typed. The wizard updates itself. */
    public void refresh() {
        RecoverPane r = recover;
        if (r != null) r.refresh();
        if (listIdle()) showList();
    }

    /** Whether the list shows with nothing under way in it: no wizard, no page of its own, no PIN typed, no warning open. */
    private boolean listIdle() {
        SharedSignInLines lines = sharedLines;
        MissingHereList missing = missingList;
        return wizard == null && onBack == null && (lines == null || !lines.typing()) && (missing == null || !missing.asking());
    }

    /** A cloud round ended: the list drawn again only when what's missing here changed. */
    private void missingMaybeChanged() {
        if (getScene() != null && listIdle() && !missing().equals(missingShown)) showList();
    }

    /** What the person has on their other computers and not here ({@link MissingHere}); nothing without a cloud. */
    private List<MissingHere.Item> missing() {
        CloudSync cloud = CloudPage.current();
        return MissingHere.of(cloud == null ? List.of() : cloud.computers(), svc);
    }

    private void setView(String heading, Node content, @Nullable Runnable backAction) {
        title.setText(heading);
        onBack = backAction;
        Nodes.show(back, backAction != null);
        body.getChildren().setAll(content);
    }

    // ------------------------------------------------------------------ 1. accounts list

    public void showList() {
        Node had = focused();
        dispose();
        VBox rows = new VBox(0);
        rows.getStyleClass().add("settings-group");
        List<Account> accounts = svc.accounts().stream().filter(a -> a.status() != AccountStatus.NEEDS_LOGIN)
                .sorted(java.util.Comparator.comparing((Account a) -> a.network()).thenComparing(Accounts::name))
                .toList();
        if (accounts.isEmpty()) {
            Label empty = Labels.help(I18n.t("accounts.empty"));
            HBox row = new HBox(empty);
            row.getStyleClass().add("settings-row");
            rows.getChildren().add(row);
        }
        for (Account a : accounts) rows.getChildren().add(accountRow(a));
        // Under the accounts, in the same scroll: what the other computers have and this one doesn't, while there's any.
        VBox listed = new VBox(16, rows);
        missingShown = missing();
        missingList = null;
        if (!missingShown.isEmpty()) {
            MissingHereList missing = new MissingHereList(missingShown, this::startLogin, Instant.now());
            missingList = missing;
            listed.getChildren().add(missing);
        }
        Button add = new Button(I18n.t("accounts.add"));
        add.setGraphic(Icons.icon(Icons.PLUS, 16));
        add.getStyleClass().add("primary-button");
        add.setOnAction(e -> showPicker());
        ScrollPane scroll = new ScrollPane(listed);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("sheet-scroll");
        setVgrow(scroll, Priority.ALWAYS);
        Label sub = new Label(I18n.n("accounts.count", accounts.size()));
        sub.getStyleClass().add("sheet-subtitle");
        FlowPane buttons = new FlowPane(8, 8, add);
        if (accounts.isEmpty() && RecoverPane.offered(svc)) {
            // A fresh Unichat: what the person has on another computer, next to signing in to a network.
            Button recoverIt = new Button(I18n.t("recover.button"));
            recoverIt.getStyleClass().add("secondary-button");
            recoverIt.setAccessibleText(I18n.t("recover.button"));
            recoverIt.setOnAction(e -> showRecover());
            Nodes.enterFires(recoverIt);
            buttons.getChildren().add(recoverIt);
        }
        VBox content = new VBox(12, sub, scroll, buttons);
        // What signed in by itself from the vault, and what couldn't, above the accounts while there's any.
        sharedLines = null;
        BridgeAccess m = svc.bridgeAccess();
        if (m != null && !m.sharedSignIns().isEmpty()) {
            SharedSignInLines lines = new SharedSignInLines(m.sharedSignIns(), this::startLogin, m.sharedSignIn(), toast);
            sharedLines = lines;
            content.getChildren().add(1, lines);
        }
        setView(I18n.t("accounts.title"), content, null);
        Platform.runLater(() -> {
            if (!onScreen(had)) add.requestFocus(); // the focus stays on what the person had, while it's still there
        });
    }

    private @Nullable Node focused() {
        Scene scene = getScene();
        return scene == null ? null : scene.getFocusOwner();
    }

    /** Whether {@code n} is still in this pane's scene (a node of the list drawn before isn't). */
    private boolean onScreen(@Nullable Node n) {
        Scene scene = getScene();
        if (n == null || scene == null) return false;
        for (Node at = n; at != null; at = at.getParent()) if (at == scene.getRoot()) return true;
        return false;
    }

    /** "Recuperar desde la nube": connect the cloud, open the vault, and what it carries comes here. */
    public void showRecover() {
        dispose();
        CloudSync cloud = CloudPage.current();
        if (cloud == null) { // no cloud in this session (the demo): nothing to recover from
            showList();
            return;
        }
        RecoverPane pane = new RecoverPane(cloud, svc, toast);
        pane.onSignInAgain(this::startLogin);
        recover = pane;
        ScrollPane scroll = new ScrollPane(pane);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("login-scroll"); // the whole height: a list's cap left it floating mid-page
        setView(I18n.t("recover.title"), scroll, this::showList);
    }

    private Node accountRow(Account a) {
        Label icon = networkIcon(a.network(), 34);
        Label name = new Label(Accounts.name(a));
        name.getStyleClass().add("settings-label");
        Label detail = new Label(a.network().displayName() + (Accounts.name(a).equals(a.label()) ? "" : " · " + a.label()));
        detail.getStyleClass().add("settings-help");
        VBox text = new VBox(2, name, detail);
        HBox.setHgrow(text, Priority.ALWAYS);
        Label status = statusPill(a.status());
        Button more = Icons.iconButton(Icons.MORE, I18n.t("accounts.optionsA11y", Accounts.name(a)), null);
        more.setOnAction(e -> accountMenu(a).show(more, Side.BOTTOM, 0, 4));
        // Its buttons, state and menu beside the name while it keeps room to read, under it otherwise (at 160 %, a
        // Telegram row's beside them left "demo_telegram" 64 px).
        HBox actions = new HBox(12, status, more);
        actions.setAlignment(Pos.CENTER_LEFT);
        HBox who = new HBox(12, icon, text);
        who.setAlignment(Pos.CENTER_LEFT);
        BridgeAccess m = svc.bridgeAccess();
        if (a.network() == Network.DISCORD && m != null) {
            // Discord bridges no server by default: choosing them is part of connecting Discord.
            Button servers = new Button(I18n.t("accounts.servers"));
            servers.getStyleClass().add("secondary-button");
            servers.setMinWidth(USE_PREF_SIZE);
            servers.setAccessibleText(I18n.t("accounts.serversA11y"));
            servers.setOnAction(e -> showDiscordServers(m));
            actions.getChildren().addFirst(servers);
        }
        if (a.network() == Network.TELEGRAM && a.status() == AccountStatus.CONNECTED) {
            // Telegram lists your chats only once, at login: this goes through the list again.
            Button sync = new Button(I18n.t("accounts.syncChats"));
            sync.getStyleClass().add("secondary-button");
            sync.setMinWidth(USE_PREF_SIZE);
            sync.setAccessibleText(I18n.t("accounts.syncChatsA11y"));
            sync.setOnAction(e -> {
                sync.setDisable(true);
                toast.accept(I18n.t("accounts.syncing"));
                var _ = svc.syncChats(Network.TELEGRAM).whenComplete((r, err) -> Platform.runLater(() -> {
                    sync.setDisable(false);
                    toast.accept(err == null ? I18n.t("accounts.synced") : I18n.t("accounts.syncFailed"));
                }));
            });
            actions.getChildren().addFirst(sync);
        }
        SettingsRow row = new SettingsRow(who, actions);
        row.setAccessibleText(Accounts.name(a) + ", " + a.network().displayName() + ", " + status.getText());
        return row;
    }

    private void showDiscordServers(BridgeAccess m) {
        dispose();
        setView(I18n.t("accounts.discordServers"), new DiscordServersPage(m, toast), this::showList);
    }

    private ContextMenu accountMenu(Account a) {
        return new ContextMenu(
                ChatMenus.item(I18n.t("accounts.rename"), () -> showRename(a)),
                ChatMenus.item(I18n.t("accounts.addAnotherOf", a.network().displayName()), () -> startLogin(a.network())),
                new SeparatorMenuItem(),
                ChatMenus.danger(ChatMenus.item(I18n.t("accounts.disconnectMenu"), () -> showDisconnect(a))));
    }

    /** Disconnecting logs the account out on the bridge, so it always asks first. */
    private void showDisconnect(Account a) {
        Label icon = networkIcon(a.network(), 48);
        Label q = new Label(I18n.t("accounts.disconnectQ", a.network().displayName(), Accounts.name(a)));
        q.getStyleClass().add("sheet-title");
        q.setWrapText(true);
        Label info = Labels.help(I18n.t(SignInTexts.qrNetwork(a.network()) ? "accounts.disconnectInfoQr" : "accounts.disconnectInfo"));
        Button cancel = new Button(I18n.t("common.cancel"));
        cancel.getStyleClass().add("secondary-button");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> showList());
        Button confirm = new Button(I18n.t("accounts.disconnect"));
        confirm.getStyleClass().add("danger-button");
        confirm.setOnAction(e -> {
            confirm.setDisable(true);
            var _ = svc.disconnectAccount(a).whenComplete((v, err) -> Platform.runLater(() -> {
                toast.accept(err == null ? I18n.t("accounts.disconnected", Accounts.name(a)) : I18n.t("accounts.disconnectFailed", Errors.shown(err)));
                showList();
            }));
        });
        HBox buttons = new HBox(10, cancel, confirm);
        VBox content = new VBox(14, icon, q, info, buttons);
        setView(I18n.t("accounts.disconnectTitle"), content, this::showList);
        Platform.runLater(cancel::requestFocus);
    }

    private void showRename(Account a) {
        TextField field = new TextField(Core.preferences().accountAlias(a.id()) == null ? "" : Core.preferences().accountAlias(a.id()));
        field.setPromptText(I18n.t("accounts.renamePrompt"));
        field.setAccessibleText(I18n.t("accounts.nameTitle"));
        Label hint = Labels.help(I18n.t("accounts.renameHint", a.network().displayName(), a.label()));
        Button save = new Button(I18n.t("common.save"));
        save.getStyleClass().add("primary-button");
        save.setDefaultButton(true);
        save.setOnAction(e -> {
            Core.preferences().setAccountAlias(a.id(), field.getText());
            showList();
        });
        VBox content = new VBox(12, field, hint, save);
        setView(I18n.t("accounts.nameTitle"), content, this::showList);
        Platform.runLater(field::requestFocus);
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

    private static Label statusPill(AccountStatus s) {
        Label l = new Label(switch (s) {
            case CONNECTED -> I18n.t("accounts.status.connected");
            case CONNECTING -> I18n.t("accounts.status.connecting");
            case NEEDS_LOGIN -> I18n.t("accounts.status.needsLogin");
            case ERROR -> I18n.t("accounts.status.error");
            case NOT_AVAILABLE -> I18n.t("accounts.status.unavailable");
        });
        l.getStyleClass().addAll("status-pill", s == AccountStatus.CONNECTED ? "ok" : "warn");
        l.setMinWidth(USE_PREF_SIZE);
        return l;
    }
}
