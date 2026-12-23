package app.unichat.ui.settings;


import app.unichat.cloud.VaultFixture;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextInputControl;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;


/** What "Recover from the cloud"'s tests share: an account in memory, and how they look and click in the window. */
abstract class VaultPageTestBase { // NOPMD: AbstractClassWithoutAbstractMethod, a base for the vault page's tests, never run alone
    protected static final String PASSWORD = "una contraseña larga";

    @TempDir
    Path dir;
    protected VaultFixture account;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    protected Stage stage;

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void start() throws Exception {
        account = new VaultFixture(dir);
    }

    @AfterEach
    void stop() throws Exception {
        app.unichat.support.Seen.reset(true);
        if (stage != null) FxWait.onFx(stage::close);
        CloudPage.use(null);
        account.close();
    }

    protected Parent root() {
        return stage.getScene().getRoot();
    }

    /** Every node showing under the window, as a screen reader or the Tab key would find them. */
    protected List<Node> showing() {
        List<Node> out = new ArrayList<>();
        walk(((ScrollPane) root()).getContent(), out);
        return out;
    }

    private static void walk(Node n, List<Node> out) {
        if (!n.isVisible() || !n.isManaged()) return;
        out.add(n);
        if (n instanceof Parent p) for (Node c : p.getChildrenUnmodifiable()) walk(c, out);
    }

    protected ButtonBase button(String text) {
        return showing().stream().filter(n -> n instanceof ButtonBase b && text.equals(b.getText())).map(n -> (ButtonBase) n).findFirst()
            .orElseThrow(() -> new AssertionError("no button " + text));
    }

    protected boolean hasButton(String text) {
        return showing().stream().anyMatch(n -> n instanceof ButtonBase b && text.equals(b.getText()));
    }

    protected TextInputControl field(String accessible) {
        return showing().stream().filter(n -> n instanceof TextInputControl t && accessible.equals(t.getAccessibleText()))
            .map(n -> (TextInputControl) n).findFirst().orElseThrow(() -> new AssertionError("no field " + accessible));
    }

    protected boolean says(String text) {
        return showing().stream().anyMatch(n -> n instanceof Labeled l && l.getText() != null && l.getText().contains(text));
    }

    protected void waitFor(String what) {
        FxWait.until("the page to say \"" + what + "\"", () -> says(what));
    }

    protected void click(String text) throws InterruptedException {
        FxWait.onFx(() -> button(text).fire());
    }

    protected void type(String accessible, String text) throws InterruptedException {
        FxWait.onFx(() -> field(accessible).setText(text));
    }


}
