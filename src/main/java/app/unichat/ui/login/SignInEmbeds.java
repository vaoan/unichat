package app.unichat.ui.login;

import app.unichat.api.SignIns;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.function.Predicate;

/**
 * The site the core's sign-in asks this window to sign in to inside itself ({@link SignIns.Embed}), opened in the
 * window's own login window; what it shows goes to the core ({@link SignIns#seen}), which says when it's enough.
 */
public final class SignInEmbeds {
    private SignInEmbeds() {}

    /** Opens {@code embed} over {@code owner}; {@code seen} hears what it shows. One login window at a time. */
    public static void open(@Nullable Window owner, SignIns.Embed embed, Predicate<SignIns.Seen> seen) {
        if (LoginWebView.isOpen()) return;
        LoginWebView.open(owner, embed, seen, () -> { });
    }
}
