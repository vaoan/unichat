package app.unichat.ui.login;

import app.unichat.api.SignIns;
import app.unichat.ui.Labels;
import app.unichat.ui.Theme;
import app.unichat.model.Network;
import app.unichat.support.Folders;
import app.unichat.support.I18n;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.net.CookieHandler;
import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.Predicate;

/**
 * Modal window showing a network's real login page ({@link SignIns.Embed}). The user signs in as on the website
 * (password, 2FA, checkpoints, captchas); the window tells the core what the page shows, and closes itself once the core
 * says it has the session (every required cookie, a token the page holds, what its pages send). Values are never logged.
 */
public final class LoginWebView {
    /**
     * JavaFX's HTTP client keeps the handler it first saw for good (HTTP2Loader.HTTP_CLIENT), so a second window's cookies
     * went to the first window's store and it waited forever. Every window goes through this one, which forwards to its own.
     */
    private static final class CurrentCookies extends CookieHandler {
        volatile @Nullable CookieManager store;

        @Override
        public Map<String, java.util.List<String>> get(java.net.URI uri, Map<String, java.util.List<String>> headers) throws IOException {
            CookieManager s = store;
            return s == null ? Map.of() : s.get(uri, headers);
        }

        @Override
        public void put(java.net.URI uri, Map<String, java.util.List<String>> headers) throws IOException {
            CookieManager s = store;
            if (s != null) s.put(uri, headers);
        }
    }

    private static final CurrentCookies COOKIES = new CurrentCookies();

    private static void stopCookies(CookieManager manager, CookieHandler previous) {
        if (COOKIES.store != manager) return; // somebody else's window by now
        COOKIES.store = null;
        CookieHandler.setDefault(previous);
    }

    private LoginWebView() {}

    /** The single open login window; only one may swap the JVM-wide cookie handler at a time. */
    private static @Nullable Stage openStage;

    /** True while a login window is open. */
    public static boolean isOpen() { return openStage != null; }

    /**
     * Opens {@code embed}'s site as its browser; every {@code everyMs} and after each page load runs its script and tells
     * {@code seen} what the page shows (where it is, its cookies, HttpOnly ones too, and what the script returned). The
     * window closes once {@code seen} says the core has what it needs. Values are never logged.
     */
    public static void open(@Nullable Window owner, SignIns.Embed embed, Predicate<SignIns.Seen> seen, Runnable onCancel) {
        openWindow(owner, embed.network(), embed.url(), embed.userAgent(), embed.everyMs(),
                (engine, manager) -> seen.test(look(engine, manager, embed.script())), onCancel);
    }

    /** The page as it is now: {@code script} run in it ("" for none; null back when the page can't run it yet). */
    private static SignIns.Seen look(WebEngine engine, CookieManager manager, String script) {
        String returned = null;
        if (!script.isEmpty()) {
            try {
                returned = engine.executeScript(script) instanceof String r ? r : null;
            } catch (RuntimeException e) {
                returned = null; // page not ready yet
            }
        }
        List<SignIns.SiteCookie> cookies = new ArrayList<>();
        for (HttpCookie c : manager.getCookieStore().getCookies()) {
            if (!c.hasExpired()) cookies.add(new SignIns.SiteCookie(c.getName(), c.getValue(), c.getDomain() == null ? "" : c.getDomain()));
        }
        String at = engine.getLocation();
        return new SignIns.Seen(at == null ? "" : at, cookies, returned);
    }

    /** Fresh local storage per window (another account can log in; nothing stays behind). */
    private static @Nullable Path freshStorage(WebEngine engine) {
        Path storage = null;
        try {
            storage = Files.createTempDirectory("unichat-login");
            engine.setUserDataDirectory(storage.toFile());
        } catch (IOException | RuntimeException ignored) {
            // Default storage: login still works.
        }
        return storage;
    }

    private static HBox cancelBar(Network network, Button cancel) {
        Label hint = Labels.help(I18n.t("login.web.hint", network.displayName()));
        cancel.setAccessibleText(I18n.t("login.web.cancelA11y", network.displayName()));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox bar = new HBox(10, hint, spacer, cancel);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(10, 14, 10, 14));
        bar.getStyleClass().add("settings-row");
        return bar;
    }

    /** The window: shows {@code url}; every {@code everyMs} and after each page load asks {@code finish} whether the login is done. */
    @SuppressFBWarnings(value = "THROWS_METHOD_THROWS_RUNTIMEEXCEPTION", justification = "the failure is thrown again once the global cookie handler is put back")
    private static void openWindow(@Nullable Window owner, Network network, String url, String userAgent, long everyMs,
                                   BiPredicate<WebEngine, CookieManager> finish, Runnable onCancel) {
        Stage open = openStage;
        if (open != null) { // never swap the global handler twice
            open.toFront();
            open.requestFocus();
            return;
        }
        CookieHandler previous = CookieHandler.getDefault();
        CookieManager manager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);

        WebView web = new WebView();
        web.setContextMenuEnabled(false);
        WebEngine engine = web.getEngine();
        engine.setUserAgent(userAgent);
        Path storageDir = freshStorage(engine);
        web.setAccessibleText(I18n.t("login.web.pageA11y", network.displayName()));

        Stage stage = new Stage();
        if (owner != null) stage.initOwner(owner);
        stage.initModality(Modality.WINDOW_MODAL);
        stage.setTitle(I18n.t("login.web.title", network.displayName()));

        Button cancel = new Button(I18n.t("common.cancel"));
        HBox bar = cancelBar(network, cancel);

        BorderPane root = new BorderPane(web);
        root.setTop(bar);
        root.getStyleClass().add("settings-root");
        Scene scene = new Scene(root, 520, 760);
        Theme.register(scene);
        stage.setScene(scene);

        boolean[] finished = {false};
        Timeline poll = new Timeline();

        Runnable check = () -> {
            if (finished[0]) return;
            if (finish.test(engine, manager)) {
                finished[0] = true;
                stage.close();
            }
        };

        poll.getKeyFrames().add(new KeyFrame(Duration.millis((double) everyMs), e -> check.run()));
        poll.setCycleCount(Animation.INDEFINITE);
        engine.getLoadWorker().stateProperty().addListener((o, a, s) -> {
            if (s == Worker.State.SUCCEEDED) check.run();
        });

        cancel.setOnAction(e -> {
            if (!finished[0]) {
                finished[0] = true;
                stage.close();
                onCancel.run();
            }
        });
        stage.setOnHidden(e -> {
            poll.stop();
            engine.load("about:blank");
            stopCookies(manager, previous);
            openStage = null;
            Folders.deleteQuietly(storageDir);
            if (!finished[0]) {
                finished[0] = true; // closed with the window button
                Platform.runLater(onCancel);
            }
        });

        // Install the global handler only after all risky setup succeeded; undo on failure.
        // WebView reads the JVM-wide default handler: give it a fresh, empty store while open.
        COOKIES.store = manager;
        CookieHandler.setDefault(COOKIES);
        openStage = stage;
        try {
            stage.show();
            poll.play();
            engine.load(url);
        } catch (RuntimeException ex) {
            poll.stop();
            stage.close(); // no orphan modal window
            stopCookies(manager, previous);
            openStage = null;
            throw ex;
        }
    }
}
