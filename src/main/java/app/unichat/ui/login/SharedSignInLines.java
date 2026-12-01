package app.unichat.ui.login;

import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignsInShared;
import app.unichat.support.I18n;
import app.unichat.ui.Labels;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextFormatter;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Ajustes → Cuentas, above the accounts: each account signed in by itself from what the vault carries, one line each
 * (network, account, how it went, the bridge's words when it failed); on a failure "Iniciar sesión de nuevo", which
 * starts that network's login as by hand; while one waits for X Chat's PIN, a box for it (four digits, masked), sent
 * with Enter or "Terminar", given up with "Cancelar". The PIN is never kept: the box empties as it's sent.
 */
public final class SharedSignInLines extends VBox {
    private final List<PasswordField> pins = new ArrayList<>();

    /**
     * @param outcomes the latest of each account ({@code BridgeAccess.sharedSignIns})
     * @param again    starts a network's login
     * @param signIns  where a PIN goes ({@code BridgeAccess.sharedSignIn})
     * @param toast    says how a PIN went
     */
    SharedSignInLines(List<SignInOutcome> outcomes, Consumer<Network> again, SignsInShared signIns, Consumer<String> toast) {
        getStyleClass().add("settings-group");
        for (SignInOutcome o : outcomes) getChildren().add(line(o, again, signIns, toast));
    }

    /** Whether a PIN is being typed: the list isn't drawn again meanwhile, or what was typed would go. */
    boolean typing() {
        return pins.stream().anyMatch(p -> !p.getText().isEmpty() || p.isFocused());
    }

    private HBox line(SignInOutcome o, Consumer<Network> again, SignsInShared signIns, Consumer<String> toast) {
        Label name = new Label(o.network().displayName());
        name.getStyleClass().add("settings-label");
        Label account = Labels.help(o.shown());
        Label state = Labels.help(state(o));
        VBox text = new VBox(2, name, account, state);
        String why = o.why();
        if (why != null) text.getChildren().add(Labels.help(why));
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(12, AccountsPane.networkIcon(o.network(), 34), text);
        // Under the texts: beside them, buttons squeezed the texts into a column at 160 %.
        if (o.state() == SignInOutcome.State.FAILED) {
            Button b = button(I18n.t("sharedSignIn.again"), () -> again.accept(o.network()));
            b.setAccessibleText(I18n.t("sharedSignIn.againA11y", o.network().displayName()));
            text.getChildren().add(b);
        } else if (o.state() == SignInOutcome.State.NEEDS_PIN) {
            text.getChildren().add(pinRow(o, signIns, toast));
        }
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("settings-row", "shared-sign-in-line");
        row.setAccessibleText(said(o));
        return row;
    }

    /** The PIN's box, "Terminar" (only with four digits) and "Cancelar". */
    private FlowPane pinRow(SignInOutcome o, SignsInShared signIns, Consumer<String> toast) {
        PasswordField pin = new PasswordField();
        pin.setTextFormatter(new TextFormatter<>(c -> {
            if (!c.getControlNewText().matches("[0-9]{0,4}")) c.setText(""); // anything but up to four digits isn't taken
            return c;
        }));
        pin.setPromptText(I18n.t("sharedSignIn.pinPrompt"));
        pin.setAccessibleText(I18n.t("sharedSignIn.pinA11y", o.network().displayName()));
        pin.setPrefColumnCount(5);
        pin.setMinWidth(USE_PREF_SIZE);
        pins.add(pin);
        Button send = button(I18n.t("sharedSignIn.sendPin"), null);
        Button cancel = button(I18n.t("common.cancel"), null);
        send.disableProperty().bind(pin.textProperty().length().isNotEqualTo(4));
        Runnable submit = () -> {
            String typed = pin.getText();
            if (typed.length() != 4) return;
            pin.clear();
            pin.setDisable(true);
            var _ = signIns.submitPin(o.network(), o.account(), typed).thenAccept(r -> Platform.runLater(() -> {
                pin.setDisable(false);
                toast.accept(said(r));
            }));
        };
        pin.setOnAction(e -> submit.run());
        send.setOnAction(e -> submit.run());
        cancel.setOnAction(e -> {
            pin.clear();
            var _ = signIns.cancelPin(o.network(), o.account()).thenAccept(r -> Platform.runLater(() -> toast.accept(said(r))));
        });
        FlowPane box = new FlowPane(8, 6, pin, send, cancel);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    /** A button that Enter fires too (as Space does), when it has the focus. */
    private static Button button(String label, @org.jspecify.annotations.Nullable Runnable action) {
        Button b = new Button(label);
        b.getStyleClass().add("secondary-button");
        b.setMinWidth(USE_PREF_SIZE);
        if (action != null) b.setOnAction(e -> action.run());
        b.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                b.fire();
                e.consume();
            }
        });
        return b;
    }

    /** How it went, in the person's words (a notice's title). */
    public static String state(SignInOutcome o) {
        return switch (o.state()) {
            case SIGNING_IN -> I18n.t("sharedSignIn.signingIn");
            case SIGNED_IN -> I18n.t("sharedSignIn.signedIn");
            case FAILED -> I18n.t("sharedSignIn.failed");
            case NEEDS_PIN -> I18n.t("sharedSignIn.needsPin");
        };
    }

    /** One outcome as one line (a toast, a screen reader): network, account, how it went, why. */
    public static String said(SignInOutcome o) {
        String why = o.why();
        return who(o) + ": " + state(o) + (why == null ? "" : " (" + why + ")");
    }

    /** Who it was, for a notice's body: network and account, by its name where the bridge gave one. */
    public static String who(SignInOutcome o) {
        return o.network().displayName() + " · " + o.shown();
    }
}
