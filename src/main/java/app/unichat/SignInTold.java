package app.unichat;

import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInTexts;

import java.util.function.Consumer;

/**
 * Each account that ended signing in by itself from the vault, or that waits for the person's PIN: one line as a toast in
 * the window and a desktop notice (which decides by its kind whether to show: {@code desk.Tray.sharedSignIn}); the same
 * outcome again for an account is told once.
 */
final class SignInTold implements Consumer<SignInOutcome> {
    /** A desktop notice: its title, its body and what it's about. */
    @FunctionalInterface
    interface Notice {
        void show(String title, String body, SignInOutcome.State state);
    }

    private final Consumer<String> toast;
    private final Notice notice;
    /** Each account's outcome last told: the vault's entries come every round, a failure tried again is told once. */
    private final java.util.Map<String, SignInOutcome> told = new java.util.concurrent.ConcurrentHashMap<>();

    SignInTold(Consumer<String> toast, Notice notice) {
        this.toast = toast;
        this.notice = notice;
    }

    /** What this computer's Telegram letting in says ({@code line}, in the person's words): a toast and a desktop notice. */
    void telegram(String line) {
        toast.accept(line);
        notice.show(app.unichat.model.Network.TELEGRAM.displayName(), line, SignInOutcome.State.SIGNED_IN);
    }

    @Override
    public void accept(SignInOutcome o) {
        // "Signing in" is no news, nor what it's measured against: a failure tried again is told once.
        if (o.state() == SignInOutcome.State.SIGNING_IN || o.equals(told.put(o.network().protocolId() + "/" + o.account(), o))) return;
        toast.accept(SignInTexts.said(o));
        String why = o.state() == SignInOutcome.State.FAILED || o.state() == SignInOutcome.State.NEEDS_PASSWORD ? o.why() : null;
        notice.show(SignInTexts.state(o), why == null ? SignInTexts.who(o) : SignInTexts.who(o) + ": " + why, o.state());
    }
}
