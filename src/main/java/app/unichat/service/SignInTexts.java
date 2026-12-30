package app.unichat.service;

import app.unichat.api.BrowserSession;
import app.unichat.model.Network;
import app.unichat.support.I18n;

import java.util.List;
import java.util.Locale;

/**
 * What every window says of a sign-in: how one from the vault went, who it was, which way a network signs in and what
 * its screens say.
 */
public final class SignInTexts {
    private SignInTexts() {}

    /** How it went, in the person's words (a notice's title). */
    public static String state(SignInOutcome o) {
        String from = o.from();
        return switch (o.state()) {
            case SIGNING_IN -> from == null ? I18n.t("sharedSignIn.signingIn") : I18n.t("telegramHandoff.signingInFrom", from);
            case SIGNED_IN -> I18n.t("sharedSignIn.signedIn");
            case FAILED -> I18n.t("sharedSignIn.failed");
            case NEEDS_PIN -> I18n.t("sharedSignIn.needsPin");
            case NEEDS_PASSWORD -> I18n.t("sharedSignIn.needsPassword");
        };
    }

    /**
     * The notice of a computer that let Telegram in on {@code computer}, another of the person's: where Telegram places the
     * device ({@code country}, "" when it doesn't say), whether its two-step password is still asked there, and how to end
     * it if it wasn't theirs.
     */
    public static String letIn(String computer, String country, boolean passwordPending) {
        String said = country.isBlank() ? I18n.t("telegramHandoff.letInSomewhere", computer) : I18n.t("telegramHandoff.letIn", computer, country);
        return passwordPending ? said + " " + I18n.t("telegramHandoff.letInPassword") : said;
    }

    /** The notice of a computer that let in as many devices as it lets in a day: none more until tomorrow. */
    public static String letInCapped(int devices) {
        return I18n.t("telegramHandoff.capped", devices);
    }

    /** Why Telegram let in from {@code computer} was signed out here: the account let in wasn't the one there. */
    public static String telegramOtherAccount(String computer) {
        return I18n.t("telegramHandoff.otherAccount", computer);
    }

    /** Why Telegram let in from another computer stopped: the account's two-step password, typed here at that step. */
    public static String needsTelegramPassword() {
        return I18n.t("telegramHandoff.needsPassword");
    }

    /** Why Telegram let in from another computer stopped: it refused the two-step password the vault kept. */
    public static String telegramPasswordRefused() {
        return I18n.t("telegramHandoff.passwordRefused");
    }

    /** Why Telegram let in from another computer stopped: it asked for a step Unichat can't answer by itself. */
    public static String telegramCantFinish() {
        return I18n.t("telegramHandoff.cantFinish");
    }

    /** Why an ask to {@code computer} ended: nobody let this computer in before its end. */
    public static String telegramNoAnswer(String computer) {
        return I18n.t("telegramHandoff.noAnswer", computer);
    }

    /** Why an ask to {@code computer} ended: this computer's Telegram bridge stopped answering. */
    public static String telegramBridgeStopped(String computer) {
        return I18n.t("telegramHandoff.bridgeStopped", computer);
    }

    /** Why an ask to {@code computer} ended: the vault didn't take it. */
    public static String telegramVaultDidntAnswer(String computer) {
        return I18n.t("telegramHandoff.vaultDidntAnswer", computer);
    }

    /** Why an ask to {@code computer} ended: this computer's bridge showed no login code to pass on. */
    public static String telegramNoCode(String computer) {
        return I18n.t("telegramHandoff.noCode", computer);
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

    /** What to do on the phone / in the browser. */
    public static String instructions(Network n) {
        return switch (n) {
            case WHATSAPP -> I18n.t("login.instr.whatsapp");
            case SIGNAL -> I18n.t("login.instr.signal");
            case TELEGRAM -> I18n.t("login.instr.telegram");
            case DISCORD -> I18n.t("login.instr.discord");
            case INSTAGRAM, MESSENGER, X, LINKEDIN -> I18n.t("login.instr.curl", site(n));
            case GOOGLE_MESSAGES -> I18n.t("login.instr.googleMessages");
            case SLACK -> I18n.t("login.instr.slack");
            default -> I18n.t("login.instr.default");
        };
    }

    private static String site(Network n) {
        return switch (n) {
            case INSTAGRAM -> "instagram.com";
            case MESSENGER -> "facebook.com";
            case X -> "x.com";
            case LINKEDIN -> "linkedin.com";
            default -> n.displayName();
        };
    }

    /** Card caption for a browser session, e.g. "Use your Instagram session from Firefox (default)". */
    public static String sessionLabel(String net, BrowserSession s) {
        String profile = s.profile() == null || s.profile().isBlank() ? "" : s.profile();
        return profile.isEmpty() ? I18n.t("login.session.label", net, s.browser())
                : I18n.t("login.session.labelProfile", net, s.browser(), profile);
    }

    /** Message shown when a cookies.txt lacks required cookies. */
    public static String missingMessage(Network n, List<String> missing) {
        return I18n.t("login.cookies.missing", String.join(", ", missing), n.displayName());
    }

    /**
     * Whether a bridge's reply says the login went through. The mautrix bridges answer only in English (their login
     * steps' texts), so only their words are read: "Successfully logged in as …", "Login failed: …", "… timed out".
     */
    public static boolean loggedIn(String reply) {
        return reply.toLowerCase(Locale.ROOT).contains("successfully logged in");
    }

    /** Whether a bridge's reply says the login failed, was cancelled or ran out of time. */
    public static boolean failed(String reply) {
        String b = reply.toLowerCase(Locale.ROOT);
        return b.contains("login failed") || b.contains("login cancelled") || b.contains("invalid") || b.contains("timed out");
    }

    /** Whether a bridge's reply asks for something typed: always off a QR network, a password or a code (not the QR's) on one. */
    public static boolean asksInput(String reply, Network n) {
        String b = reply.toLowerCase(Locale.ROOT);
        return !n.qrLogin() || b.contains("password") || (b.contains("code") && !b.contains("qr"));
    }

    public static String promptFor(Network n) {
        return switch (n) {
            case SLACK -> I18n.t("login.prompt.slack");
            case INSTAGRAM, MESSENGER, X, LINKEDIN, GOOGLE_MESSAGES -> I18n.t("login.prompt.curl");
            default -> I18n.t("login.prompt.default");
        };
    }
}
