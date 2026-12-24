package app.unichat.service;

import app.unichat.model.Network;
import app.unichat.support.I18n;

/** What every window says of a sign-in: how one from the vault went, who it was, and which way a network signs in. */
public final class SignInTexts {
    private SignInTexts() {}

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

    /** Which way {@code n} signs in (a QR, the browser…), "" for a network with none. */
    public static String method(Network n) {
        return switch (n) {
            case WHATSAPP, SIGNAL, TELEGRAM, DISCORD -> I18n.t("login.method.qr");
            case INSTAGRAM, MESSENGER, X, LINKEDIN -> I18n.t("login.method.browser");
            case GOOGLE_MESSAGES -> I18n.t("login.method.google");
            case SLACK -> I18n.t("login.method.slack");
            default -> "";
        };
    }
}
