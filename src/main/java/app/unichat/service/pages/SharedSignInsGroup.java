package app.unichat.service.pages;

import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState.Sheet;
import app.unichat.service.BridgeAccess;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInTexts;
import app.unichat.support.I18n;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Each account signed in by itself from what the vault carries, one line each (network, account, how it went, the
 * bridge's words when it failed); a failure offers "Iniciar sesión de nuevo" (that network's sign-in, as by hand), and
 * one waiting for X Chat's PIN asks for it: four digits, checked here, sent to the bridge and never kept.
 */
final class SharedSignInsGroup {
    /** What each window typed as a PIN, by window and line ("w 0"): gone as it's sent. */
    private final Map<String, String> pins = new ConcurrentHashMap<>();

    /** Its group in {@code f}, while the vault signed anything in here. */
    void add(Form f, Context c) {
        if (outcomes(c).isEmpty()) return;
        f.group(I18n.t("recover.signInsTitle"), I18n.t("recover.signingIn"));
        lines(f, c);
    }

    /** Its lines, in the group {@code f} is in. */
    void lines(Form f, Context c) {
        BridgeAccess bridge = c.svc().bridgeAccess();
        if (bridge == null) return;
        List<SignInOutcome> outcomes = bridge.sharedSignIns();
        for (int i = 0; i < outcomes.size(); i++) line(f, c, bridge, outcomes.get(i), "signIn." + i);
    }

    private static List<SignInOutcome> outcomes(Context c) {
        BridgeAccess bridge = c.svc().bridgeAccess();
        return bridge == null ? List.of() : bridge.sharedSignIns();
    }

    private void line(Form f, Context c, BridgeAccess bridge, SignInOutcome o, String id) {
        String why = o.why();
        String network = o.network().displayName();
        f.text(id, network + " · " + o.shown(), SignInTexts.state(o) + (why == null ? "" : " — " + why),
                o.state() == SignInOutcome.State.FAILED || o.state() == SignInOutcome.State.NEEDS_PASSWORD ? Tone.WARNING : Tone.PLAIN).a11y(SignInTexts.said(o));
        if (o.state() == SignInOutcome.State.FAILED || o.state() == SignInOutcome.State.NEEDS_PASSWORD) {
            // Its sign-in: a new one, or the one left at Telegram's two-step password, opened at that step.
            boolean password = o.state() == SignInOutcome.State.NEEDS_PASSWORD;
            f.button(id + ".again", password ? I18n.t("alerts.typePassword") : I18n.t("sharedSignIn.again"), Tone.PLAIN, () -> {
                c.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, o.network(), SignIns.PAGE));
                return CompletableFuture.completedFuture("");
            }).a11y(password ? I18n.t("alerts.typePasswordA11y", network) : I18n.t("sharedSignIn.againA11y", network));
        } else if (o.state() == SignInOutcome.State.NEEDS_PIN) {
            String key = c.window() + " " + id;
            f.secret(id + ".pin", I18n.t("sharedSignIn.pinPrompt"), "", "", pins.containsKey(key), v -> pins.put(key, v))
                    .a11y(I18n.t("sharedSignIn.pinA11y", network));
            f.button(id + ".send", I18n.t("sharedSignIn.sendPin"), Tone.PRIMARY, () -> send(c, bridge, o, key));
            f.button(id + ".cancel", I18n.t("common.cancel"), Tone.PLAIN, () -> {
                pins.remove(key);
                return said(c, bridge.sharedSignIn().cancelPin(o.network(), o.account()));
            });
        }
    }

    /** The PIN typed, if it's four digits: sent, and gone from here whatever the bridge says. */
    private CompletableFuture<String> send(Context c, BridgeAccess bridge, SignInOutcome o, String key) {
        String pin = pins.remove(key);
        if (pin == null || !pin.matches("[0-9]{4}")) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(I18n.t("sharedSignIn.pinShape")));
        }
        return said(c, bridge.sharedSignIn().submitPin(o.network(), o.account(), pin));
    }

    /** How it went, said as a toast; the lines are drawn again. */
    private static CompletableFuture<String> said(Context c, CompletableFuture<SignInOutcome> going) {
        return going.thenApply(r -> {
            c.toast().accept(SignInTexts.said(r));
            c.changed().run();
            return "";
        });
    }

    /** What {@code window} typed goes (it left the page). */
    void forget(String window) {
        pins.keySet().removeIf(k -> k.startsWith(window + " "));
    }
}
