package app.unichat.ui.login;

import app.unichat.service.SignInTexts;

import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.Formats;
import app.unichat.ui.Labels;
import app.unichat.ui.Nodes;
import app.unichat.ui.login.MissingHere.Item;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

/**
 * "Falta en este equipo" ({@link MissingHere}), one row each: network, account, what to do and its way in. A device
 * network has "Vincular aquí", that network's login; Google Messages says on which computer it works and when that was last
 * seen, and "Traer aquí" first warns that it stops working there ("Cancelar" has the focus), the login only on a second
 * "Traer aquí". Every name from the cloud is only a {@code Label}'s text.
 */
public final class MissingHereList extends VBox {
    private final Consumer<Network> signIn;
    private final Instant now;
    private boolean asking;

    /**
     * @param items  what's missing, in order ({@link MissingHere#of})
     * @param signIn starts a network's login ({@code AccountsPane.startLogin})
     * @param now    what "visto hace…" counts from
     */
    public MissingHereList(List<Item> items, Consumer<Network> signIn, Instant now) {
        this.signIn = signIn;
        this.now = now;
        Label title = new Label(I18n.t("missingHere.title"));
        title.getStyleClass().add("settings-group-title");
        Label help = Labels.help(I18n.t("missingHere.help"));
        help.setMinHeight(USE_PREF_SIZE); // all its lines at 160 %, never cut with an ellipsis
        VBox rows = new VBox(0);
        rows.getStyleClass().add("settings-group");
        for (Item i : items) rows.getChildren().add(row(i));
        getStyleClass().add("missing-here");
        setSpacing(6);
        getChildren().addAll(title, help, rows);
    }

    /** Whether a warning is open: the list isn't drawn again meanwhile, or the person's answer would go. */
    public boolean asking() {
        return asking;
    }

    private HBox row(Item i) {
        Network n = i.network();
        Label name = new Label(n.displayName());
        name.getStyleClass().add("settings-label");
        String what = what(i);
        VBox text = new VBox(2, name, Labels.help(i.account()), Labels.help(what));
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(12, AccountsPane.networkIcon(n, 34), text);
        // Under the texts, as the sign-in lines: beside them, a button squeezed the texts into a column at 160 %.
        Button action = switch (i.kind()) {
            case LINK_HERE -> Nodes.secondaryButton(I18n.t("missingHere.linkHere"), I18n.t("missingHere.linkHereA11y", n.displayName(), i.account()),
                () -> signIn.accept(n));
            case GOOGLE_MESSAGES_ELSEWHERE -> bringHere(i, text);
        };
        text.getChildren().add(action);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("settings-row", "missing-here-row");
        row.setAccessibleText(n.displayName() + ", " + i.account() + ": " + what + ". " + action.getText());
        return row;
    }

    /** What the row says to do, or where the account is. */
    private String what(Item i) {
        return switch (i.kind()) {
            case LINK_HERE -> SignInTexts.method(i.network());
            case GOOGLE_MESSAGES_ELSEWHERE -> {
                Instant seen = i.seen();
                yield I18n.t("missingHere.elsewhere", computer(i), seen == null ? "" : Formats.ago(seen, now));
            }
        };
    }

    /** "Traer aquí": a warning naming the other computer first, under the texts; the login only from it. */
    private Button bringHere(Item i, VBox text) {
        Network n = i.network();
        String where = computer(i);
        Button bring = Nodes.secondaryButton(I18n.t("missingHere.bringHere"), I18n.t("missingHere.bringHereA11y", n.displayName(), where), null);
        bring.setOnAction(e -> {
            String warns = I18n.t("missingHere.bringWarning", where);
            Label warning = Labels.help(warns);
            warning.getStyleClass().add("risk-notice");
            warning.setMinHeight(USE_PREF_SIZE);
            // A screen reader lands on Cancelar, not on the warning: it says the warning first.
            Button cancel = Nodes.secondaryButton(I18n.t("common.cancel"), (warns.endsWith(".") ? warns : warns + ".") + " " + I18n.t("common.cancel"), null);
            Button sure = Nodes.secondaryButton(I18n.t("missingHere.bringHere"), I18n.t("missingHere.bringSureA11y", n.displayName(), where), () -> {
                asking = false;
                signIn.accept(n);
            });
            FlowPane answers = new FlowPane(8, 6, cancel, sure);
            VBox asked = new VBox(8, warning, answers);
            cancel.setOnAction(c -> {
                asking = false;
                text.getChildren().remove(asked);
                Nodes.show(bring, true);
                bring.requestFocus();
            });
            asking = true;
            Nodes.show(bring, false);
            text.getChildren().add(asked);
            cancel.requestFocus();
        });
        return bring;
    }

    private static String computer(Item i) {
        String c = i.computer();
        return c == null ? "" : c;
    }
}
