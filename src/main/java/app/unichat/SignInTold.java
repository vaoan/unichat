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

    /** This computer let Telegram in on {@code computer}, another of the person's: a toast and a desktop notice. */
    void letIn(String computer) {
        String line = SignInTexts.letIn(computer);
        toast.accept(line);
        notice.show(app.unichat.model.Network.TELEGRAM.displayName(), line, SignInOutcome.State.SIGNED_IN);
    }

    @Override
    public void accept(SignInOutcome o) {
        // "Signing in" is no news, nor what it's measured against: a failure tried again is told once.
        if (o.state() == SignInOutcome.State.SIGNING_IN || o.equals(told.put(o.network().protocolId() + "/" + o.account(), o))) return;
        toast.accept(SignInTexts.said(o));
        notice.show(SignInTexts.state(o), SignInTexts.who(o), o.state());
    }
}
