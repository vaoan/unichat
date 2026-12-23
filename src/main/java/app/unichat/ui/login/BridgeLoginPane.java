package app.unichat.ui.login;

import app.unichat.api.SignIns;
import app.unichat.service.QrCodes;
import app.unichat.service.SignInCopy;
import app.unichat.service.SignInFields;
import app.unichat.support.Errors;

import app.unichat.api.BrowserSignIn;

import app.unichat.api.Core;

import app.unichat.api.BridgeSignIn;

import app.unichat.ui.Clipboards;
import app.unichat.ui.Icons;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import app.unichat.api.BridgeCookies;
import app.unichat.api.BrowserSession;
import app.unichat.api.CookieSpec;
import app.unichat.api.SessionCookies;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputControl;
import javafx.scene.image.ImageView;
import javafx.scene.image.PixelWriter;
import javafx.scene.image.WritableImage;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Dynamic login: asks the network's bridge which login methods and steps it has (BridgeSignIn) and shows each step
 * with its own screen (QR, code, emoji, form, cookies) and translated copy (SignInCopy). Nothing per network is
 * hardcoded here, so new or changed bridge login methods show up by themselves.
 */
final class BridgeLoginPane extends StackPane {
    private final Network network;
    private final BridgeSignIn api;
    private final Supplier<@Nullable Window> owner;
    private final Runnable onConnected;
    private final Runnable onUseBotChat;
    private volatile boolean closed;
    private volatile BrowserSignIn.@Nullable ChromeRun chromeLogin;
    private volatile BridgeSignIn.@Nullable Step current;
    private @Nullable String lastStepId;
    private int stepNumber;

    /**
     * @param onConnected  the login finished ("Listo")
     * @param onUseBotChat the bridge asked for something Unichat can't collect: fall back to the bot chat
     */
    BridgeLoginPane(Network network, BridgeSignIn api, Supplier<@Nullable Window> owner, Runnable onConnected, Runnable onUseBotChat) {
        this.network = network;
        this.api = api;
        this.owner = owner;
        this.onConnected = onConnected;
        this.onUseBotChat = onUseBotChat;
        getStyleClass().add("bridge-login");
        loadFlows();
    }

    /** Leaving the screen: stop waiting and cancel the login on the bridge. */
    void dispose() {
        closed = true;
        BrowserSignIn.ChromeRun chrome = chromeLogin;
        if (chrome != null) chrome.cancel();
        BridgeSignIn.Step s = current;
        if (s != null && !s.isComplete()) Thread.ofVirtual().start(() -> api.cancel(s));
    }

    // ---------------------------------------------------------------- choosing a method

    private void loadFlows() {
        show(waiting(I18n.t("login.pane.findingFlows", network.displayName())));
        background(() -> {
            List<SignInCopy.Choice> choices = SignInCopy.choices(network, api.flows());
            Platform.runLater(() -> {
                if (closed) return;
                if (choices.isEmpty()) error(I18n.t("login.pane.noFlows"), null); // NOPMD: GuardLogStatement, error() shows it on screen; no logger
                else if (choices.size() == 1) begin(choices.get(0).flow()); // nothing to choose: straight in
                else showChoices(choices);
            });
        });
    }

    private void showChoices(List<SignInCopy.Choice> choices) {
        Label heading = new Label(I18n.t("login.pane.howToConnect", network.displayName()));
        heading.getStyleClass().add("wizard-instructions");
        heading.setWrapText(true);
        VBox list = new VBox(8, heading);
        VBox more = new VBox(8);
        for (SignInCopy.Choice c : choices) (c.advanced() ? more : list).getChildren().add(choiceCard(c));
        if (!more.getChildren().isEmpty()) {
            Nodes.show(more, false);
            Button toggle = new Button(I18n.t("login.pane.moreOptions"));
            toggle.getStyleClass().add("link-button");
            toggle.setOnAction(e -> {
                boolean open = !more.isVisible();
                Nodes.show(more, open);
                toggle.setText(open ? I18n.t("login.pane.fewerOptions") : I18n.t("login.pane.moreOptions"));
            });
            list.getChildren().addAll(toggle, more);
        }
        show(scroll(list));
    }

    /**
     * A whole-width card that wraps its text (a Button's graphic can't follow the width): focusable, announced as a
     * button, and activated by click, Enter or Space.
     */
    private HBox choiceCard(SignInCopy.Choice c) {
        Label title = new Label(c.title());
        title.getStyleClass().add("settings-label");
        title.setWrapText(true);
        Label sub = Labels.help(c.subtitle() == null ? "" : c.subtitle());
        VBox text = new VBox(2, title, sub);
        text.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(text, Priority.ALWAYS);
        Node arrow = Icons.icon(Icons.BACK, 14);
        arrow.setRotate(180);
        HBox card = new HBox(12, text, arrow);
        card.setAlignment(Pos.CENTER_LEFT);
        card.getStyleClass().addAll("picker-row", "login-choice");
        card.setFocusTraversable(true);
        card.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        card.setAccessibleText(c.title() + ". " + (c.subtitle() == null ? "" : c.subtitle()));
        card.setCursor(javafx.scene.Cursor.HAND);
        card.setOnMouseClicked(e -> begin(c.flow()));
        card.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER || e.getCode() == javafx.scene.input.KeyCode.SPACE) {
                e.consume();
                begin(c.flow());
            }
        });
        return card;
    }

    private void begin(BridgeSignIn.Flow flow) {
        show(waiting(I18n.t("login.pane.preparing")));
        stepNumber = 0;
        lastStepId = null;
        background(() -> {
            BridgeSignIn.Step s = api.start(flow.id());
            Platform.runLater(() -> render(s));
        });
    }

    // ---------------------------------------------------------------- steps

    private void render(BridgeSignIn.Step s) {
        if (closed) return;
        current = s;
        if (!s.stepId().equals(lastStepId)) stepNumber++; // a refreshed QR is the same step
        lastStepId = s.stepId();
        SignInCopy.StepText text = SignInCopy.step(network, s);
        if (s.isComplete()) {
            showComplete(text);
            return;
        }
        Node body = switch (s.type()) {
            case "display_and_wait" -> displayAndWait(s);
            case "user_input" -> form(s);
            case "cookies" -> cookies(s);
            default -> unsupported();
        };
        Label step = new Label(I18n.t("login.pane.step", stepNumber));
        step.getStyleClass().add("settings-help");
        Label title = new Label(text.title());
        title.getStyleClass().add("wizard-instructions");
        title.setWrapText(true);
        VBox box = new VBox(10, step, title);
        if (!text.steps().isEmpty()) box.getChildren().add(numbered(text.steps()));
        box.getChildren().add(body);
        show(scroll(box));
    }

    private Node displayAndWait(BridgeSignIn.Step s) {
        BridgeSignIn.Display d = s.display();
        String data = d == null ? null : d.data();
        Node shown;
        if (d != null && "qr".equals(d.type()) && data != null) {
            ImageView qr = new ImageView(qr(data, 260));
            qr.setAccessibleText(I18n.t("login.wizard.qrA11y", network.displayName()));
            StackPane boxed = new StackPane(qr);
            boxed.getStyleClass().add("qr-box");
            boxed.setMaxWidth(USE_PREF_SIZE);
            Label renew = new Label(I18n.t("login.pane.qrRenews"));
            renew.getStyleClass().add("settings-help");
            shown = new VBox(8, boxed, renew);
        } else if (d != null && ("code".equals(d.type()) || "emoji".equals(d.type())) && data != null) {
            Label code = new Label(data);
            code.getStyleClass().add("emoji".equals(d.type()) ? "login-emoji" : "login-code");
            code.setAccessibleText("emoji".equals(d.type()) ? I18n.t("login.pane.emojiA11y", data) : I18n.t("login.pane.codeA11y", data));
            HBox row = new HBox(12, code);
            row.setAlignment(Pos.CENTER_LEFT);
            if ("code".equals(d.type())) {
                Button copy = new Button(I18n.t("common.copy"));
                copy.getStyleClass().add("secondary-button");
                copy.setOnAction(e -> {
                    Clipboards.copy(data);
                    copy.setText(I18n.t("common.copied"));
                });
                row.getChildren().add(copy);
            }
            shown = row;
        } else {
            shown = waiting(I18n.t("login.pane.waitingFor", network.displayName()));
        }
        HBox waitingRow = new HBox(8, spinner(16), Labels.help(I18n.t("login.pane.waitingPhone")));
        waitingRow.setAlignment(Pos.CENTER_LEFT);
        background(() -> {
            BridgeSignIn.Step next = api.await(s);
            Platform.runLater(() -> render(next));
        });
        return new VBox(14, shown, waitingRow);
    }

    private Node form(BridgeSignIn.Step s) {
        VBox box = new VBox(10);
        Map<BridgeSignIn.Field, Object> inputs = new LinkedHashMap<>();
        for (BridgeSignIn.Field f : s.fields()) {
            Label l = new Label(SignInFields.label(f));
            l.getStyleClass().add("settings-label");
            Node input = input(f);
            inputs.put(f, input);
            box.getChildren().addAll(l, input);
            if (f.description() != null && !f.description().isBlank() && "select".equals(f.type())) {
                box.getChildren().add(Labels.help(f.description()));
            }
        }
        Label problem = Labels.help("");
        problem.getStyleClass().setAll("label", "login-error");
        Nodes.show(problem, false);
        Button next = new Button(I18n.t("common.continue"));
        next.getStyleClass().add("primary-button");
        next.setDefaultButton(true);
        next.setOnAction(e -> {
            Map<String, String> values = new LinkedHashMap<>();
            for (var en : inputs.entrySet()) {
                BridgeSignIn.Field f = en.getKey();
                String v = SignInFields.cleaned(f, en.getValue() instanceof ComboBox<?> cb ? String.valueOf(cb.getValue())
                        : ((TextInputControl) en.getValue()).getText());
                if (v.isEmpty() && f.optional()) continue;
                String why = SignInFields.invalid(f, v);
                if (why != null) {
                    problem.setText(why);
                    Nodes.show(problem, true);
                    if (en.getValue() instanceof Node n) n.requestFocus();
                    return;
                }
                values.put(f.id(), v);
            }
            next.setDisable(true);
            next.setText(I18n.t("login.pane.sending"));
            submit(s, values);
        });
        box.getChildren().addAll(problem, next);
        inputs.values().stream().findFirst().ifPresent(n -> Platform.runLater(((Node) n)::requestFocus));
        return box;
    }

    /** Where field {@code f} is answered: a list to choose from, or a box to type in. */
    private static Node input(BridgeSignIn.Field f) {
        SignIns.Input kind = SignInFields.input(f);
        if (kind == SignIns.Input.CHOICE) {
            ComboBox<String> cb = new ComboBox<>();
            cb.getItems().setAll(f.options());
            String given = f.defaultValue();
            cb.setValue(given != null ? given : f.options().get(0));
            cb.setAccessibleText(SignInCopy.fieldLabel(f));
            return cb;
        }
        TextInputControl t = kind == SignIns.Input.PASSWORD ? new PasswordField() : new TextField();
        t.getStyleClass().add("login-field");
        if (kind == SignIns.Input.CODE) t.getStyleClass().add("login-code-input");
        String given = f.defaultValue();
        if (given != null) t.setText(given);
        t.setPromptText(SignInFields.placeholder(f));
        t.setAccessibleText(SignInCopy.fieldLabel(f));
        return t;
    }

    private Node cookies(BridgeSignIn.Step s) {
        BridgeSignIn.CookieParams params = s.cookies();
        if (params == null) return unsupported(); // nothing to collect
        if (BridgeCookies.needsWindowCapture(params)) return capture(s, params);
        if (!BridgeCookies.canCollect(params)) return unsupported();
        CookieSpec spec = BridgeCookies.spec(network, params);
        VBox found = new VBox(8, new HBox(8, spinner(16), Labels.help(I18n.t("login.pane.searchingSessions"))));
        Label status = Labels.help("");
        Nodes.show(status, false);
        java.util.function.Consumer<SessionCookies> send = cookies -> {
            show(waiting(I18n.t("login.pane.connecting")));
            submit(s, BridgeCookies.values(params, cookies));
        };
        Button here = new Button(I18n.t("login.pane.signInHere"));
        here.getStyleClass().add("secondary-button");
        here.setMaxWidth(Double.MAX_VALUE);
        here.setAccessibleText(I18n.t("login.pane.openWindowA11y", network.displayName()));
        here.setOnAction(e -> LoginWebView.open(owner.get(), network, spec, send, () -> { }));
        Button file = CookieFileButton.create(network, path -> Core.browserSignIn().fromCookieTxt(path, spec), send, text -> {
            status.setText(text);
            Nodes.show(status, true);
        });
        var _ = Core.browserSignIn().findSessions(spec).whenComplete((sessions, err) -> Platform.runLater(() -> {
            if (closed) return;
            found.getChildren().clear();
            List<BrowserSession> list = err != null || sessions == null ? List.of() : sessions;
            if (list.isEmpty()) found.getChildren().add(Labels.help(I18n.t("login.pane.noOpenSession")));
            for (BrowserSession bs : list) {
                Button use = new Button(bs.profile() == null ? I18n.t("login.pane.useMySession", bs.browser())
                        : I18n.t("login.pane.useMySessionProfile", bs.browser(), bs.profile()));
                use.getStyleClass().add("primary-button");
                use.setMaxWidth(Double.MAX_VALUE);
                use.setOnAction(e -> send.accept(bs.cookies()));
                found.getChildren().add(use);
            }
        }));
        return new VBox(10, found, here, file, status);
    }

    /** This network needs what its page sends while you use it: only signing in here can get that. */
    private Node capture(BridgeSignIn.Step s, BridgeSignIn.CookieParams params) {
        Label why = Labels.help(I18n.t("login.pane.captureWhy", network.displayName()));
        Button here = new Button(I18n.t("login.pane.signInTo", network.displayName()));
        here.getStyleClass().add("primary-button");
        here.setMaxWidth(Double.MAX_VALUE);
        here.setAccessibleText(I18n.t("login.pane.openWindowA11y", network.displayName()));
        here.setOnAction(e -> openCapture(s, params));
        java.nio.file.Path browser = Core.browserSignIn().chromeFor(network);
        if (browser == null) return new VBox(10, why, here);
        why.setText(I18n.t("login.pane.chromeWhy", network.displayName()));
        Button chrome = new Button(I18n.t("login.pane.signInChrome"));
        chrome.getStyleClass().add("primary-button");
        chrome.setMaxWidth(Double.MAX_VALUE);
        chrome.setAccessibleText(I18n.t("login.pane.chromeA11y", network.displayName()));
        chrome.setOnAction(e -> signInWithChrome(s, params, browser));
        here.setText(I18n.t("login.pane.emailPasswordHere"));
        here.getStyleClass().setAll("button", "secondary-button");
        return new VBox(10, why, chrome, here);
    }

    private void signInWithChrome(BridgeSignIn.Step s, BridgeSignIn.CookieParams params, java.nio.file.Path browser) {
        BrowserSignIn.ChromeRun login = Core.browserSignIn().chrome(network, params, browser);
        chromeLogin = login;
        Label wait = Labels.help(I18n.t("login.pane.chromeWait"));
        Button cancel = new Button(I18n.t("common.cancel"));
        cancel.getStyleClass().add("secondary-button");
        cancel.setOnAction(e -> login.cancel());
        show(new VBox(10, new HBox(8, spinner(16), wait), cancel));
        background(() -> {
            Map<String, String> values;
            try {
                values = login.run();
            } catch (InterruptedException e) {
                values = null;
            }
            if (values == null) {
                if (!closed) Platform.runLater(() -> render(s)); // closed or cancelled: the same choice again
                return;
            }
            Platform.runLater(() -> show(waiting(I18n.t("login.pane.connecting"))));
            submit(s, values);
        });
    }

    private void openCapture(BridgeSignIn.Step s, BridgeSignIn.CookieParams params) {
        LoginWebView.openCapturing(owner.get(), network, params, values -> {
            show(waiting(I18n.t("login.pane.connecting")));
            submit(s, values);
        }, () -> { });
    }

    /** Sends a step's answers and shows what the bridge asks next. */
    private void submit(BridgeSignIn.Step s, Map<String, String> values) {
        background(() -> {
            BridgeSignIn.Step after = api.submit(s, values);
            Platform.runLater(() -> render(after));
        });
    }

    private Node unsupported() {
        Label why = Labels.help(I18n.t("login.pane.unsupported"));
        Button bot = new Button(I18n.t("login.pane.useBotChat"));
        bot.getStyleClass().add("primary-button");
        bot.setOnAction(e -> onUseBotChat.run());
        return new VBox(10, why, bot);
    }

    private void showComplete(SignInCopy.StepText text) {
        Label check = new Label("✓");
        check.getStyleClass().add("login-done");
        Label title = new Label(text.title());
        title.getStyleClass().add("wizard-instructions");
        Label sub = Labels.help(I18n.t("login.pane.chatsComing"));
        Button done = new Button(I18n.t("common.done"));
        done.getStyleClass().add("primary-button");
        done.setDefaultButton(true);
        done.setOnAction(e -> onConnected.run());
        VBox box = new VBox(12, check, title, sub, done);
        box.setAlignment(Pos.CENTER);
        show(box);
        Platform.runLater(done::requestFocus);
    }

    // ---------------------------------------------------------------- helpers

    private void error(String message, @Nullable Throwable cause) {
        if (closed) return;
        String detail = cause instanceof BridgeSignIn.BridgeLoginException b ? b.getMessage()
                : cause != null ? Errors.shown(cause) : null;
        Label what = new Label(message);
        what.getStyleClass().add("wizard-instructions");
        what.setWrapText(true);
        VBox box = new VBox(10, what);
        if (detail != null && !detail.isBlank()) {
            Label d = Labels.help(I18n.t("login.pane.detail", detail));
            box.getChildren().add(d);
        }
        Button retry = new Button(I18n.t("login.wizard.retry"));
        retry.getStyleClass().add("primary-button");
        retry.setOnAction(e -> loadFlows());
        box.getChildren().add(retry);
        show(box);
    }

    /** Runs blocking bridge calls off the FX thread; failures become a friendly error screen. */
    private void background(ThrowingRunnable r) {
        Thread.ofPlatform().daemon().name("bridge-login").start(() -> { // can block for minutes
            try {
                r.run();
            } catch (Exception e) {
                if (closed) return;
                Platform.runLater(() -> error(I18n.t("login.pane.failed", network.displayName()), e));
            }
        });
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception; // NOPMD: SignatureDeclareThrowsException, a callback: any login step, shown by background()
    }

    private void show(Node n) {
        setAlignment(n instanceof ScrollPane ? Pos.TOP_LEFT : Pos.CENTER);
        getChildren().setAll(n);
    }

    /** Content from the top, scrolling when it doesn't fit (a QR plus steps is taller than small windows). */
    private static ScrollPane scroll(Node content) {
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        sp.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE);
        sp.getStyleClass().add("login-scroll");
        return sp;
    }

    private static VBox numbered(List<String> steps) {
        VBox box = new VBox(6);
        for (int i = 0; i < steps.size(); i++) {
            Label l = Labels.help((i + 1) + ". " + steps.get(i));
            l.getStyleClass().setAll("label", "login-step-line");
            box.getChildren().add(l);
        }
        return box;
    }

    private static Node waiting(String text) {
        VBox box = new VBox(12, spinner(36), Labels.help(text));
        box.setAlignment(Pos.CENTER);
        return box;
    }

    private static ProgressIndicator spinner(double size) {
        ProgressIndicator p = new ProgressIndicator();
        p.setMaxSize(size, size);
        return p;
    }


    /** QR as black modules on white, about {@code size} px (whole pixels per module). */
    static WritableImage qr(String data, int size) {
        SignIns.Qr m = QrCodes.modules(data);
        int scale = Math.max(1, size / m.size());
        WritableImage img = new WritableImage(m.size() * scale, m.size() * scale);
        PixelWriter w = img.getPixelWriter();
        for (int y = 0; y < m.size() * scale; y++) {
            String row = m.rows().get(y / scale);
            for (int x = 0; x < m.size() * scale; x++) w.setColor(x, y, row.charAt(x / scale) == '1' ? Color.BLACK : Color.WHITE);
        }
        return img;
    }
}
