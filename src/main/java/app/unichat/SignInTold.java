package app.unichat;

import app.unichat.service.SignInOutcome;
import app.unichat.ui.login.SharedSignInLines;

import java.util.function.Consumer;

/**
 * Each account that ended signing in by itself from the vault, or that waits for the person's PIN: one line as a toast in
 * the window and a desktop notice (which decides by its kind whether to show: {@code Notifier.sharedSignIn}).
 */
final class SignInTold implements Consumer<SignInOutcome> {
    /** A desktop notice: its title, its body and what it's about. */
    @FunctionalInterface
    interface Notice {
        void show(String title, String body, SignInOutcome.State state);
    }

    private final Consumer<String> toast;
    private final Notice notice;

    SignInTold(Consumer<String> toast, Notice notice) {
        this.toast = toast;
        this.notice = notice;
    }

    @Override
    public void accept(SignInOutcome o) {
        toast.accept(SharedSignInLines.said(o));
        notice.show(SharedSignInLines.state(o), SharedSignInLines.who(o), o.state());
    }
}
