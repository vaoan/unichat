package app.unichat.ui.login;

import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.support.I18n;
import app.unichat.ui.Labels;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * Ajustes → Cuentas, above the accounts: each account signed in by itself from what the vault carries, one line each
 * (network, account, how it went, the bridge's words when it failed), and on a failure "Iniciar sesión de nuevo", which
 * starts that network's login as by hand.
 */
public final class SharedSignInLines extends VBox {
    /**
     * @param outcomes the latest of each account ({@code BridgeAccess.sharedSignIns})
     * @param again    starts a network's login
     */
    SharedSignInLines(List<SignInOutcome> outcomes, Consumer<Network> again) {
        getStyleClass().add("settings-group");
        for (SignInOutcome o : outcomes) getChildren().add(line(o, again));
    }

    private static HBox line(SignInOutcome o, Consumer<Network> again) {
        Label name = new Label(o.network().displayName());
        name.getStyleClass().add("settings-label");
        Label account = Labels.help(o.account());
        Label state = Labels.help(state(o));
        VBox text = new VBox(2, name, account, state);
        String why = o.why();
        if (why != null) text.getChildren().add(Labels.help(why));
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(12, AccountsPane.networkIcon(o.network(), 34), text);
        if (o.state() == SignInOutcome.State.FAILED) {
            Button b = new Button(I18n.t("sharedSignIn.again"));
            b.getStyleClass().add("secondary-button");
            b.setMinWidth(USE_PREF_SIZE);
            b.setAccessibleText(I18n.t("sharedSignIn.againA11y", o.network().displayName()));
            b.setOnAction(e -> again.accept(o.network()));
            b.setOnKeyPressed(e -> {
                if (e.getCode() == KeyCode.ENTER) {
                    b.fire();
                    e.consume();
                }
            });
            text.getChildren().add(b); // under the texts: beside them it squeezed them into a column at 160 %
        }
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("settings-row", "shared-sign-in-line");
        row.setAccessibleText(said(o));
        return row;
    }

    /** How it went, in the person's words (a notice's title). */
    public static String state(SignInOutcome o) {
        return switch (o.state()) {
            case SIGNING_IN -> I18n.t("sharedSignIn.signingIn");
            case SIGNED_IN -> I18n.t("sharedSignIn.signedIn");
            case FAILED -> I18n.t("sharedSignIn.failed");
        };
    }

    /** One outcome as one line (a toast, a notice, a screen reader): network, account, how it went, why. */
    public static String said(SignInOutcome o) {
        String why = o.why();
        return who(o) + ": " + state(o) + (why == null ? "" : " (" + why + ")");
    }

    /** Who it was, for a notice's body: network and account. */
    public static String who(SignInOutcome o) {
        return o.network().displayName() + " · " + o.account();
    }
}
