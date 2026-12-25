package app.unichat.ui.login;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.DiscordToken;
import app.unichat.api.SignIns;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.function.Consumer;

/**
 * The site the core's sign-in asks this window to sign in to inside itself ({@link SignIns.Embed}), opened in the
 * window's own login window; what it gives is handed back as the embed's mode says.
 */
public final class SignInEmbeds {
    private SignInEmbeds() {}

    /** Opens {@code embed} over {@code owner}; {@code captured} hears what it gave. One login window at a time. */
    public static void open(@Nullable Window owner, SignIns.Embed embed, Consumer<Map<String, String>> captured) {
        if (LoginWebView.isOpen()) return;
        switch (embed.mode()) {
            case COOKIES -> LoginWebView.open(owner, embed.network(), embed.spec(), cookies -> captured.accept(cookies.values()), () -> { });
            case CAPTURE -> {
                BridgeSignIn.CookieParams params = embed.params();
                if (params != null) LoginWebView.openCapturing(owner, embed.network(), params, captured, () -> { });
            }
            case TOKEN -> LoginWebView.openForToken(owner, embed.network(), DiscordToken.LOGIN_URL, DiscordToken.EXTRACT_JS,
                    DiscordToken::isToken, token -> captured.accept(Map.of(SignIns.Embed.TOKEN, token)), () -> { });
        }
    }
}
